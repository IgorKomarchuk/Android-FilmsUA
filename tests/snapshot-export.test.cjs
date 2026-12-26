'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const {createHash} = require('node:crypto');
const {execFileSync} = require('node:child_process');
const {build, exportCatalog, readPrevious} = require('../catalog-sync/export.cjs');

const hash = bytes => createHash('sha256').update(bytes).digest('hex');
const id = 'aB9-_123456';
const base = {categories:[{id:'cc',cid:9,name:'Фільми'}],movies:[{
    vid:'a',cat_id:'cc',video_title:' Старий ',title:'New',
    video_url:'https://youtu.be/'+id+'?si=not-public', url:'https://other.test/m.mp4',
    thumbnail:'https://cdn.test/poster.jpg', video_duration:21, description:'Сюжет',total_views:'17',
    date:'2026-11-12T10:00:00+02:00', privateNote:'never-export'
}, {vid:'b',cat_id:9,title:'Тест',url:'https://cdn.test/movie.mp4',date_time:'2026-12-01'}]};
const readAll = snapshot => snapshot.manifest.shards.flatMap(x=>JSON.parse(snapshot.files.get(x.file)));
function makeDir(t) {
    const root = fs.mkdtempSync(path.join(os.tmpdir(),'film-v1-test-'));
    t.after(()=>{if(path.dirname(root)===path.resolve(os.tmpdir()) && path.basename(root).startsWith('film-v1-test-')) fs.rmSync(root,{recursive:true,force:true})});
    return root;
}

test('stable public projection, old aliases, exact UTF-8 hashes, normalized dates',()=>{
    const snap=build(base), {manifest:m,files}=snap;
    assert.deepEqual(m.categories,[{cid:'9',category_name:'Фільми'}]);
    assert.equal(m.movieCount,2);
    assert.equal(m.schema,1);
    assert.equal(m.version,hash(JSON.stringify({schema:1,movieCount:2,categories:m.categories,shards:m.shards})));
    const a=readAll(snap).find(row=>row.vid==='a');
    assert.equal(a.url,'https://www.youtube.com/watch?v='+id);
    assert.equal(a.video_id,id);
    assert.equal(a.title,'Старий');
    assert.equal(a.views,17);
    assert.equal(a.cat_id,'9');
    assert.equal(a.date_time,'2026-11-12T08:00:00.000Z');
    assert.equal(a.duration,'21');
    assert.equal(a.category_name,'Фільми');
    for(const s of m.shards) {
        const bytes=files.get(s.file);
        assert.equal(s.file,hash(bytes)+'.json');
        assert.equal(s.sha256,hash(bytes));
        assert.equal(s.count,JSON.parse(bytes).length);
        assert.equal(s.bytes,Buffer.byteLength(bytes));
        assert.doesNotMatch(bytes.toString(),/never-export|not-public/);
    }
    assert.equal(build({...base,movies:[...base.movies].reverse()}).manifest.version,m.version);
});

test('deny private records, malformed links, signed URLs and private categories',()=>{
    const records=[
        {published:false},{visibility:'private'},{status:'pending'},{disabled:true},
        {active:false},{deleted:true},{public:'false'},{isPrivate:'true'},{draft:true},
        {cat_id:'blocked'},{url:'https://user:pass@a.test/asset.mp4'},
        {url:'https://127.0.0.1/movie.mp4'},{url:'http://metadata.google.internal/token'},
        {url:'https://cdn.test/movie.mp4?X-Amz-Signature=secret'},{url:'https://cdn.test/a.mp4?token=private'},
        {url:'https://cdn.test/exp=222~hmac=secret/asset.mp4'},{url:'javascript:void(0)'},
        {url:'https://youtube.com/watch?v='+id+'&v='+id},{url:'https://youtube.com.attacker.test/movie.mp4'},
        {url:'https://www.youtube.com/watch?v=invalid'},{status:'unknown'}
    ].map((row,i)=>({vid:'reject'+i,cat_id:9,title:'hidden',url:'https://cdn.test/ok.mp4',...row}));
    const data=build({categories:[...base.categories,{cid:'blocked',name:'Not public',private:true}],
        movies:[...records,{vid:'ok',title:'Safe',video_id:id,cat_id:9,thumbnail:'https://cdn.test/path?secret=p',description:'https://a.test/?token=private'}]});
    const rows=readAll(data);
    assert.deepEqual(rows.map(r=>r.vid),['ok']);
    assert.doesNotMatch(JSON.stringify([data.manifest,rows]),/Not public|hidden|secret|token/);
});

test('incomplete, duplicated or oversized exports are rejected',()=>{
    for(const data of [{...base,complete:false},{...base,partial:true},{...base,movies:[]},
        {...base,movies:[base.movies[0],base.movies[0]]},{...base,movies:[{title:'No ID'}]},
        {...base,movies:new Array(15001).fill(base.movies[1])},
        {...base,categories:new Array(201).fill(base.categories[0])}])assert.throws(()=>build(data));
});

const prefix='projects/ma-films/databases/(default)/documents/';
const row=(collection,key,fields)=>({readTime:'2026-12-17T10:00:00.000000Z',document:{
    name:prefix+collection+'/'+key,fields:Object.fromEntries(Object.entries(fields).map(([k,v])=>[k,
        typeof v==='number'?{integerValue:String(v)}:typeof v==='boolean'?{booleanValue:v}:{stringValue:v}]))}});
const cats=[row('categories','cc',{cid:9,category_name:'Драма'})];
const movies=['a','b'].map(key=>row('movies',key,{cat_id:9,title:key,video_id:id}));
function mock(pages,seen) {
    return async(url,opts)=>{
        assert.equal(url,'https://firestore.googleapis.com/v1/'+prefix.slice(0,-1)+':runQuery');
        assert.equal(opts.method,'POST');
        assert.equal(opts.headers.Authorization,undefined);
        seen.push(JSON.parse(opts.body));
        const page=pages.shift();
        assert.ok(page,'unexpected retry');
        return new Response(JSON.stringify(page),{status:page.error?.code || 200});
    };
}

test('projected reads, pinned snapshot and cursor with no duplicate rows',async t=>{
    const out=path.join(makeDir(t),'generated'),seen=[];
    const result=await exportCatalog({out,firestore:true,fetch:mock([cats,movies,[row('movies','c',{title:'c',cat_id:9,video_id:id})]],seen),pageSize:2});
    assert.equal(result.movieCount,3);
    assert.equal(seen.length,3);
    const q=seen[2].structuredQuery;
    assert.deepEqual(q.startAt,{values:[{referenceValue:prefix+'movies/b'}],before:false});
    assert.deepEqual(q.orderBy,[{field:{fieldPath:'__name__'},direction:'ASCENDING'}]);
    assert.equal(q.limit,2);
    assert.equal(seen[1].readTime,cats[0].readTime);
    assert.equal(seen[2].readTime,seen[1].readTime);
    const fields=q.select.fields.map(f=>f.fieldPath);
    assert.ok(fields.includes('video_url')&&fields.includes('status')&&!fields.includes('privateNote'));
    assert.ok(fs.existsSync(path.join(out,'catalog/v1/manifest.json')));
});

test('aborted and 429 pages do not retry, overwrite or expose partial data',async t=>{
    const root=makeDir(t),prior=path.join(root,'old');
    await exportCatalog({out:prior,input:base});
    const before=readPrevious(prior).version;
    await assert.rejects(exportCatalog({out:prior,input:base}));
    for(const response of [{error:{code:429}},[{error:{status:'RESOURCE_EXHAUSTED'}}],[],movies,
        [{readTime:cats[0].readTime,document:{name:prefix+'settings/config',fields:{}}}]]) {
        const seen=[],out=path.join(root,'next');
        await assert.rejects(exportCatalog({out,firestore:true,fetch:mock([cats,movies,response],seen),pageSize:2}));
        assert.equal(seen.length,3);
        assert.ok(!fs.existsSync(out));
        assert.equal(readPrevious(prior).version,before);
    }
});

test('one offline edit changes one partition, removals work, stale and corrupt input fail',async t=>{
    const root=makeDir(t),previous=path.join(root,'old'),out=path.join(root,'next');
    const sample=Array.from({length:200},(_,n)=>({...base.movies[1],vid:'v'+n}));
    const first=await exportCatalog({out:previous,input:{...base,movies:sample}});
    assert.ok(first.shards.length>=8&&first.shards.length<=16);
    const delta={baseVersion:first.version,movies:[{...sample[11],title:'edited'}]};
    const second=await exportCatalog({out,previous,delta});
    assert.equal(second.shards.filter(x=>!first.shards.some(f=>f.file===x.file)).length,1);
    assert.equal(readPrevious(out).movies.find(m=>m.vid==='v11').title,'edited');
    const third=await exportCatalog({out:path.join(root,'third'),previous:out,delta:{
        baseVersion:second.version,deletedMovies:['v0'],movies:[{...sample[4],published:false}]}});
    assert.equal(third.movieCount,198);
    await assert.rejects(exportCatalog({out:path.join(root,'bad'),previous:out,delta}));
    fs.appendFileSync(path.join(previous,'catalog/v1',first.shards[0].file),' ');
    assert.throws(()=>readPrevious(previous));
});

test('CLI exports offline input and seeds from newest public films',t=>{
    const root=makeDir(t),file=path.join(root,'input.json'),out=path.join(root,'release'),seed=path.join(root,'seed');
    fs.writeFileSync(file,JSON.stringify(base));
    const run=(...args)=>execFileSync(process.execPath,[path.resolve(__dirname,'../catalog-sync/export.cjs'),...args],{encoding:'utf8'});
    run('--input',file,'--out',out);
    run('--previous',out,'--seed','1','--out',seed);
    assert.equal(readPrevious(seed).movies[0].vid,'b');
    assert.equal(readPrevious(seed).movies.length,1);
});
test('a bounded Firestore export stops without partial output or exceeding read budget',async t=>{
    const out=path.join(makeDir(t),'bounded'),seen=[];
    await assert.rejects(exportCatalog({out,firestore:true,maxReads:3,fetch:mock([cats,movies],seen),pageSize:2}),/budget/i);
    assert.equal(seen.length,2);
    assert.ok(!fs.existsSync(out));
    const capped=[];
    await assert.rejects(exportCatalog({out,firestore:true,maxReads:2,fetch:mock([cats,[movies[0]]],capped),pageSize:2}),/budget/i);
    assert.equal(capped[1].structuredQuery.limit,1);
    await assert.rejects(exportCatalog({out,firestore:true,maxReads:0,fetch:mock([],[])}),/budget/i);
});

test('a streaming first page may report advancing read times; subsequent requests use its final timestamp',async t=>{
    const out=path.join(makeDir(t),'pinned'),seen=[];
    const other=row('categories','dd',{cid:10,category_name:'Комедія'});
    other.readTime='2026-12-17T10:00:00.030000Z';
    const documents=movies.map(m=>({...m,readTime:other.readTime}));
    const result=await exportCatalog({out,firestore:true,fetch:mock([[...cats,other],documents],seen)});
    assert.equal(result.movieCount,2);
    assert.equal(seen[1].readTime,other.readTime);
});
test('publisher pins the exact public key, refuses rollback, truncation and excessive daily reads',()=>{
    const {targetFor, checkChange, reserve, parseWatch} = require('../catalog-sync/watch.cjs');
    const {generateKeyPairSync}=require('node:crypto');
    const key=generateKeyPairSync('rsa',{modulusLength:3072}).publicKey.export({format:'der',type:'spki'});
    const project='film-tube-'+hash(key).slice(0,14);
    assert.equal(targetFor(project,key.toString('base64')).origin,'https://'+project+'.pages.dev');
    assert.throws(()=>targetFor(project+'.evil.net',key.toString('base64')));
    assert.throws(()=>targetFor('film-tube-'+hash('different').slice(0,14),key.toString('base64')));
    assert.throws(()=>targetFor(project,'bad'));
    assert.throws(()=>parseWatch(['--state',os.tmpdir(),'--publish','--passes','4']));
    assert.throws(()=>parseWatch(['--state',os.tmpdir()]));
    const ids=Array.from({length:210},(_,i)=>''+i);
    assert.throws(()=>checkChange(ids.slice(0,35),null));
    assert.throws(()=>checkChange(ids.slice(0,150),ids));
    assert.throws(()=>checkChange(ids.map(x=>'r'+x),ids));
    assert.doesNotThrow(()=>checkChange(ids.slice(0,209),ids));
    const t=Date.now();
    assert.throws(()=>reserve([t-3,t-2,t-1],t));
    assert.throws(()=>reserve([t+100],t));
    assert.deepEqual(reserve([t-86400001,t-2,t-1],t),[t-2,t-1,t]);
});

test('offline remote verifier checks manifest RSA signature and each shard before accepting release',async()=>{
    const {targetFor, remoteCatalog} = require('../catalog-sync/watch.cjs');
    const {generateKeyPairSync,sign}=require('node:crypto');
    const pair=generateKeyPairSync('rsa',{modulusLength:3072});
    const key=pair.publicKey.export({format:'der',type:'spki'});
    const target=targetFor('film-tube-'+hash(key).slice(0,14),key.toString('base64'));
    const {manifest,files}=build(base);
    const wire=Buffer.from(JSON.stringify(manifest));
    files.set('manifest.json',wire);
    files.set(hash(wire)+'.sig',sign('sha256',wire,pair.privateKey));
    const fake=async(url,options)=>{
        assert.equal(options.redirect,'error');
        const dest=new URL(url);
        assert.equal(dest.origin,target.origin);
        assert.equal(path.posix.dirname(dest.pathname),'/catalog/v1');
        return new Response(files.get(path.posix.basename(dest.pathname)));
    };
    const live=await remoteCatalog(target,fake);
    assert.equal(live.version,manifest.version);
    assert.deepEqual(live.ids.sort(),['a','b']);
    files.set(manifest.shards[0].file,Buffer.from('[]'));
    await assert.rejects(remoteCatalog(target,fake),/shard/i);
    files.set(hash(wire)+'.sig',Buffer.alloc(384));
    await assert.rejects(remoteCatalog(target,fake),/signature/i);
});

test('dry run cannot invoke live fetch, sign or deploy and production forbids local data',async t=>{
    const {parseWatch, prepare}=require('../catalog-sync/watch.cjs');
    const state=makeDir(t);
    const input=path.join(state,'fixture.json');
    fs.writeFileSync(input,JSON.stringify(base));
    assert.throws(()=>parseWatch(['--state',state,'--publish','--input',input]));
    assert.throws(()=>parseWatch(['--state',state,'--dry-run','--create']));
    assert.throws(()=>parseWatch(['--state',state,'--dry-run','--publish']));
    const check=await prepare({state,input,'dry-run':true});
    assert.equal(check.status,'dry-run');
    assert.equal(check.movieCount,2);
    assert.equal(fs.existsSync(path.join(state,'publish')),false);
    assert.deepEqual(fs.readdirSync(state),['fixture.json']);
});

test('unchanged signed origin uses no upload, no duplicate local run and no private signing key',async t=>{
    const {prepare}=require('../catalog-sync/watch.cjs');
    const {generateKeyPairSync,sign}=require('node:crypto');
    const pair=generateKeyPairSync('rsa',{modulusLength:3072});
    const key=pair.publicKey.export({format:'der',type:'spki'});
    const project='film-tube-'+hash(key).slice(0,14);
    const state=makeDir(t);
    fs.writeFileSync(path.join(state,'project-name.txt'),project);
    fs.writeFileSync(path.join(state,'public-key.txt'),key.toString('base64'));
    const input={categories:[{cid:9,category_name:'Драма'}],movies:Array.from({length:120},
        (_,i)=>({vid:'m'+String(i).padStart(3,'0'),title:'Title',cat_id:9,video_id:id}))};
    const {manifest,files}=build(input,{ads:{ads_enabled:true}});
    const bytes=Buffer.from(JSON.stringify(manifest));
    files.set('manifest.json',bytes);
    files.set(hash(bytes)+'.sig',sign('sha256',bytes,pair.privateKey));
    const docs=input.movies.map(({vid,...fields})=>row('movies',vid,fields));
    const previous=global.fetch;
    const seen=[];
    let policyReads=0;
    const pages=mock([cats,docs],seen);
    global.fetch=async(url,opts)=>{
        if(opts.method==='POST') return pages(url,opts);
        const dest=new URL(url);
        if(dest.origin==='https://firestore.googleapis.com'){
            assert.equal(dest.pathname,'/v1/projects/ma-films/databases/(default)/documents/settings/config');
            assert.ok(dest.searchParams.getAll('mask.fieldPaths').every(k=>k.startsWith('ads.')));
            policyReads++;
            return Response.json({fields:{ads:{mapValue:{fields:{ads_enabled:{booleanValue:true}}}}}});
        }
        assert.equal(dest.origin,'https://'+project+'.pages.dev');
        return new Response(files.get(path.posix.basename(dest.pathname)));
    };
    try {
        const result=await prepare({state,publish:true});
        assert.equal(result.status,'unchanged');
        assert.equal(seen.length,2);
        assert.equal(policyReads,1);
        const runs=path.join(state,'publish','runs');
        assert.equal(fs.existsSync(runs)?fs.readdirSync(runs).length:0,0);
        assert.equal(JSON.parse(fs.readFileSync(path.join(state,'publish','last-good.json'))).version,manifest.version);
    } finally { global.fetch=previous; }
});

test('direct links and artwork must round-trip through signing and Android URI validation',()=>{
    const result=build({...base,movies:[
        {...base.movies[1],thumbnail:'https://bad_host.test/a.jpg'},
        {...base.movies[1],vid:'a',url:'https://cdn.test/a[1].mp4'},
        {...base.movies[1],vid:'c',url:'https://cdn.test/'+ 'ф'.repeat(450)+'.mp4'},
        {...base.movies[1],vid:'d',url:'https://cdn.test/a|b.mp4'},
        {...base.movies[1],vid:'e',url:'https://cdn.test/a%2Fvideo.mp4'}
    ]});
    const data=readAll(result);
    assert.deepEqual(data.map(r=>r.vid).sort(),['b','e']);
    assert.ok(!data.find(r=>r.vid==='b').thumbnail);
    assert.equal(build({movies:data,categories:result.manifest.categories}).manifest.version,result.manifest.version);
});
test('legacy Firestore IDs support up to 1500 UTF-8 bytes while the manifest stays within the app limit',()=>{
    const longId='я'.repeat(750);
    assert.equal(readAll(build({...base,movies:[{...base.movies[1],vid:longId}]}))[0].vid,longId);
    assert.throws(()=>build({...base,movies:[{...base.movies[1],vid:longId+'x'}]}));
    const huge=Array.from({length:199},(_,i)=>({cid:String(i)+'m'.repeat(1450),category_name:'Genre'}));
    assert.throws(()=>build({...base,categories:[...base.categories,...huge]}),/manifest/i);
});

test('legacy optional Firestore shapes cannot abort the sync or leak embedded data',async t=>{
    const map={mapValue:{fields:{note:{stringValue:'hidden payload'}}}};
    const first=row('movies','a',{title:'Visible',cat_id:9,video_id:id,description:'Safe fallback'});
    Object.assign(first.document.fields,{
        video_description:map,thumbnail:{arrayValue:{values:[map]}},
        views:{referenceValue:prefix+'settings/config'},duration:{geoPointValue:{latitude:1,longitude:1}},
        date:{bytesValue:'YWJj'},category_name:map
    });
    const second=row('movies','b',{title:'Hidden',cat_id:9,video_id:id,private:true});
    second.document.fields.description=map;
    const out=path.join(makeDir(t),'catalog'),seen=[];
    const saved=await exportCatalog({out,firestore:true,fetch:mock([cats,[first,second]],seen)});
    const result=readPrevious(out);
    assert.equal(saved.movieCount,1);
    assert.equal(result.movies[0].description,'Safe fallback');
    assert.equal(result.movies[0].category_name,'Драма');
    assert.equal(result.movies[0].views,0);
    assert.doesNotMatch(JSON.stringify(result),/hidden payload|Hidden|YWJj|settings/);
    assert.ok(!seen[1].structuredQuery.select.fields.some(field=>field.fieldPath==='category_name'));
});

test('unsupported Firestore visibility and identity types cannot silently publish records',async t=>{
    const root=makeDir(t);
    for(const [name,value] of [
        ['cat_id',{mapValue:{}}],['video_id',{arrayValue:{}}],['cat_id',{booleanValue:false}],
        ['visibility',{arrayValue:{values:[{stringValue:'public'}]}}],['private',{mapValue:{}}],
        ['approved',{booleanValue:true,mapValue:{}}]
    ]) {
        const bad=row('movies','v1',{title:'Reject',cat_id:9,video_id:id});
        bad.document.fields[name]=value;
        const out=path.join(root,name);
        await assert.rejects(exportCatalog({out,firestore:true,fetch:mock([cats,[bad]],[])}));
        assert.ok(!fs.existsSync(out));
    }
    for(const name of ['cid','id','private']) {
        const bad=row('categories','cc',{cid:9,category_name:'Restricted'});
        bad.document.fields[name]={mapValue:{}};
        await assert.rejects(exportCatalog({out:path.join(root,'cc'+name),firestore:true,fetch:mock([[bad],movies],[])}));
    }
});

test('local seeds reject malformed identity and cannot coerce a hidden category or visibility flag',()=>{
    const testMovie=(changes)=>({...base.movies[1],vid:'hidden',...changes});
    for(const value of [[9],{},false]) {
        assert.throws(()=>build({...base,movies:[testMovie({cat_id:value})]}));
        assert.throws(()=>build({...base,categories:[{id:'cc',cid:value,name:'Private'}]}));
        assert.throws(()=>build({...base,movies:[testMovie({vid:value,id:'fallback'})]}));
    }
    const seed=build({categories:[...base.categories,{cid:77,id:'secret',name:'Private',is_private:true}],
        movies:[base.movies[1],testMovie({private:[false]}),{...testMovie({published:[true]}),vid:'p'},
            {...testMovie({status:['public']}),vid:'s'},{...testMovie({cat_id:77}),vid:'x'},
            {...testMovie({cat_id:'secret'}),vid:'y'}]},{seed:20});
    assert.deepEqual(readAll(seed).map(m=>m.vid),['b']);
    assert.deepEqual(seed.manifest.categories,[{cid:'9',category_name:'Фільми'}]);
});
