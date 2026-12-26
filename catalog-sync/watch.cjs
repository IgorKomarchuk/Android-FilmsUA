'use strict';

// Local-only bridge. Never expose the publish command or the signing state through HTTP.
const {createPublicKey,verify,randomUUID}=require('node:crypto');
const {spawnSync}=require('node:child_process');
const fs=require('node:fs');
const path=require('node:path');
const {setTimeout:sleep}=require('node:timers/promises');
const {parseArgs}=require('node:util');
const {build,exportCatalog}=require('./export.cjs');
const {fetchCatalog,unpack}=require('./firestore.cjs');
const {sha,versionOf,LIMIT}=require('./public.cjs');

const HOUR=3600000,MAX_READS=4000;
function requireTrue(condition,message) {
    if(!condition) throw Error(message);
}
function parseWatch(argv) {
    const {values:v}=parseArgs({args:argv,options:{
        state:{type:'string'},account:{type:'string'},passes:{type:'string'},input:{type:'string'},
        publish:{type:'boolean'},'dry-run':{type:'boolean'},create:{type:'boolean'},
        phase:{type:'string'},run:{type:'string'}
    }});
    requireTrue(v.state&&path.isAbsolute(v.state)&&Boolean(v.publish)!==Boolean(v['dry-run']),'Specify an absolute --state and either --publish or --dry-run');
    if(v.account) requireTrue(/^[0-9a-f]{32}$/i.test(v.account),'Invalid account ID');
    if(v.input) requireTrue(v['dry-run']&&path.isAbsolute(v.input),'Local files are offline only');
    v.passes=Number(v.passes??(v['dry-run']?1:3));
    requireTrue(Number.isInteger(v.passes)&&v.passes>=1&&v.passes<=3,'Expected one to three passes');
    if(v.phase) requireTrue(['prepare','confirm'].includes(v.phase),'Invalid publisher mode');
    if(v.create) requireTrue(v.publish&&v.phase==='prepare','Creation requires one explicit live invocation');
    if(v.phase==='confirm') requireTrue(v.publish&&/^[a-f0-9-]{36}$/.test(v.run),'Missing pending operation');
    return v;
}

function targetFor(project,base64) {
    const bytes=Buffer.from(base64,'base64');
    requireTrue(/^film-tube-[a-f0-9]{14}$/.test(project)&&bytes.toString('base64')===base64&&
        project==='film-tube-'+sha(bytes).slice(0,14),'Project and public key do not match');
    const key=createPublicKey({key:bytes,format:'der',type:'spki'});
    requireTrue(key.asymmetricKeyType==='rsa'&&key.asymmetricKeyDetails.modulusLength===3072,'Invalid public key');
    return {project,key,origin:'https://'+project+'.pages.dev'};
}
function readTarget(state) {
    return targetFor(...['project-name.txt','public-key.txt'].map(file=>fs.readFileSync(path.join(state,file),'utf8').trim()));
}
function checkChange(ids,prior) {
    const current=new Set(ids);
    // Production ma-films had more than 200 films. Do not replace it with a small seed.
    requireTrue(ids.length>=100 && current.size===ids.length,'Catalog unexpectedly small or duplicated');
    if(prior) requireTrue(prior.filter(id=>current.has(id)).length>=prior.length*0.8,'At least a fifth of the previous catalog would disappear');
}
function reserve(attempts,now) {
    requireTrue(Array.isArray(attempts)&&attempts.every(t=>Number.isSafeInteger(t)&&t>=0&&t<=now),'Invalid upload budget or clock');
    const recent=attempts.filter(t=>t>now-24*HOUR);
    requireTrue(recent.length<3,'Three attempts in the past 24 hours. Wait before retrying');
    return [...recent,now];
}
function atomic(file,record) {
    const tmp=file+'.'+randomUUID()+'.tmp';
    fs.writeFileSync(tmp,JSON.stringify(record),{flag:'wx',mode:0o600});
    fs.renameSync(tmp,file);
}
const json=file=>JSON.parse(fs.readFileSync(file,'utf8').replace(/^\uFEFF/,''));
const optional=(file,fallback)=>fs.existsSync(file)?json(file):fallback;

async function remoteCatalog(target,request=fetch) {
    // These are public, static objects on the single key-bound host. Never follow redirects.
    async function get(file,limit) {
        const url=target.origin+'/catalog/v1/'+file;
        const response=await request(url,{redirect:'error',cache:'no-store',signal:AbortSignal.timeout(60000)});
        if(response.status===404&&file==='manifest.json') return null;
        requireTrue(response.ok&&response.body,'Could not verify published catalog');
        const chunks=[];
        let length=0;
        for await(const chunk of response.body) {
            length+=chunk.length;
            requireTrue(length<=limit,'Remote file too large');
            chunks.push(chunk);
        }
        return Buffer.concat(chunks);
    }
    const bytes=await get('manifest.json',256*1024);
    if(!bytes) return null;
    const signature=await get(sha(bytes)+'.sig',384);
    requireTrue(verify('sha256',bytes,target.key,signature),'Invalid manifest signature');
    const m=JSON.parse(bytes);
    requireTrue(m.schema===1&&m.version===versionOf(m)&&Number.isSafeInteger(m.generatedAt)&&m.movieCount>0&&
        m.movieCount<=LIMIT.movies&&Array.isArray(m.shards)&&m.shards.length<=LIMIT.partitions,'Invalid manifest');
    const ids=[];
    let total=0;
    for(const s of m.shards) {
        requireTrue(/^[a-f0-9]{64}$/.test(s.sha256)&&s.file===s.sha256+'.json'&&Number.isInteger(s.bytes)&&
            s.bytes>0&&s.bytes<=LIMIT.shard&&(total+=s.bytes)<=LIMIT.total,'Invalid shard');
        const body=await get(s.file,s.bytes);
        requireTrue(body.length===s.bytes&&sha(body)===s.sha256,'Invalid shard hash');
        const part=JSON.parse(body);
        requireTrue(Array.isArray(part)&&part.length===s.count&&ids.length+part.length<=LIMIT.movies,'Invalid shard count');
        for(const movie of part) ids.push(movie.vid);
    }
    requireTrue(ids.length===m.movieCount&&new Set(ids).size===ids.length,'Incomplete published snapshot');
    return {version:m.version,generatedAt:m.generatedAt,digest:sha(bytes),ids};
}

function sign(state,dir,check=false) {
    const args=[path.join(__dirname,'sign.cjs'),'--state',state,'--dir',dir];
    if(check) args.push('--verify-only');
    const child=spawnSync(process.execPath,args,{stdio:'ignore',windowsHide:true,timeout:300000});
    requireTrue(!child.error&&child.status===0,'Local signature or public file validation failed');
}
function describe(state,run) {
    const root=path.join(state,'publish');
    const dir=path.join(root,'runs',run);
    return {root,dir,good:path.join(root,'last-good.json'),pending:path.join(root,'pending.json'),
        budget:path.join(root,'attempts.json')};
}

async function prepare(v) {
    if(v['dry-run']) {
        // No private keys, signing, Cloudflare, Firestore or changes to publication state.
        if(!v.input) return {status:'dry-run',project:readTarget(v.state).project};
        const {manifest}=build(unpack(json(v.input)));
        return {status:'dry-run',movieCount:manifest.movieCount,version:manifest.version};
    }
    requireTrue(v.publish&&!v.input,'Live publication requires Firestore');
    const run=randomUUID(),target=readTarget(v.state);
    const {dir,root,good,pending,budget}=describe(v.state,run);
    fs.mkdirSync(root,{recursive:true});
    const last=optional(good,null);
    requireTrue(!last||(!v.create&&last.project===target.project),'Check existing project before publishing');
    const attempts=reserve(optional(budget,[]),Date.now());
    atomic(budget,attempts);
    const previous=v.create ? null : await remoteCatalog(target);
    if(last) requireTrue(previous&&previous.generatedAt>=last.generatedAt,'Previous publication missing or rolled back');
    // No input path option for production. Only a complete projected public query can reach Wrangler.
    // One masked read also prevents a full export when Firestore is already exhausted.
    const ads=await require('./public-ads.cjs').readAds();
    const live=require('./film-tube-curation.cjs').curate(await fetchCatalog({maxReads:MAX_READS-1}),target.project);
    const {manifest,files}=build(live,{ads});
    const ids=[...files.values()].flatMap(bytes=>JSON.parse(bytes).map(row=>row.vid));
    checkChange(ids,previous?.ids);
    if(manifest.version===previous?.version && Date.now()-previous.generatedAt<12*HOUR) {
        atomic(good,{project:target.project,version:previous.version,digest:previous.digest,
            generatedAt:previous.generatedAt,movieCount:previous.ids.length,run:last?.version===previous.version?last.run:null});
        return {status:'unchanged',project:target.project,version:manifest.version};
    }
    requireTrue(!previous||manifest.generatedAt>previous.generatedAt,'Release time must move forwards');
    const candidate=await exportCatalog({out:dir,input:live,publicAds:ads});
    requireTrue(candidate.version===manifest.version,'Candidate changed before staging');
    sign(v.state,dir);
    sign(v.state,dir,true);
    const digest=sha(fs.readFileSync(path.join(dir,'catalog','v1','manifest.json')));
    const entry={run,project:target.project,version:candidate.version,digest,
        movieCount:candidate.movieCount,generatedAt:candidate.generatedAt};
    atomic(pending,entry);
    return {status:'ready',...entry};
}

async function confirm(v) {
    const target=readTarget(v.state);
    const {dir,pending,good}=describe(v.state,v.run);
    const local=json(pending);
    requireTrue(local.run===v.run&&local.project===target.project,'Pending candidate changed');
    sign(v.state,dir,true);
    requireTrue(sha(fs.readFileSync(path.join(dir,'catalog','v1','manifest.json')))===local.digest,'Candidate changed after staging');
    for(const delay of [0,5000,15000,30000]) {
        if(delay) await sleep(delay);
        let active;
        try { active=await remoteCatalog(target); } catch { continue; }
        if(active?.digest!==local.digest||active.version!==local.version) continue;
        atomic(good,local);
        fs.unlinkSync(pending);
        return {status:'verified',...local};
    }
    throw Error('Published catalog not yet verified. Previous local release retained');
}

async function watch(v) {
    const args=['-NoLogo','-NonInteractive','-NoProfile','-File',path.join(__dirname,'publish.ps1'),'-StateRoot',v.state,
        v.publish?'-Publish':'-DryRun'];
    if(v.account) args.push('-AccountId',v.account);
    if(v.input) args.push('-InputJson',v.input);
    for(let i=0;i<v.passes;i++) {
        const child=spawnSync('pwsh',args,{stdio:'inherit',windowsHide:true,timeout:20*60*1000});
        if(i+1===v.passes) process.exitCode=child.status===0?0:1;
        else await sleep((child.status===0?8:12)*HOUR);
    }
}
async function main() {
    const v=parseWatch(process.argv.slice(2));
    if(!v.phase) return watch(v);
    const result=v.phase==='confirm'?await confirm(v):await prepare(v);
    console.log(JSON.stringify(result));
}

module.exports={targetFor,checkChange,reserve,parseWatch,remoteCatalog,prepare};
if(require.main===module) main().catch(error=>{
    const message=error instanceof SyntaxError||error.code?'Invalid configuration or incomplete data':error.message;
    console.error('Catalog operation stopped. '+message);
    process.exitCode=1;
});
