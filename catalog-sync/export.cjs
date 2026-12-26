'use strict';

const fs=require('node:fs');
const path=require('node:path');
const {parseArgs}=require('node:util');
const {build,key,sha,versionOf,LIMIT}=require('./public.cjs');
const {fetchCatalog,unpack}=require('./firestore.cjs');

function readJSON(file,max=64*1024*1024) {
    const stat=fs.lstatSync(file);
    if(!stat.isFile()||stat.size>max) throw Error('Invalid input file');
    return JSON.parse(fs.readFileSync(file,'utf8').replace(/^\uFEFF/,''));
}

function readPrevious(dir) {
    const v1=path.join(dir,'catalog','v1');
    const m=readJSON(path.join(v1,'manifest.json'),256*1024);
    if(m.schema!==1 || !Array.isArray(m.categories) || m.categories.length>LIMIT.categories ||
        !Array.isArray(m.shards)||!m.shards.length||m.shards.length>LIMIT.partitions||
        m.version!==versionOf(m)||!(m.movieCount>0&&m.movieCount<=LIMIT.movies)) throw Error('Invalid manifest');
    const movies=[],seen=new Set();
    let total=0;
    for(const s of m.shards) {
        if(!/^[a-f0-9]{64}$/.test(s.sha256)||s.file!==s.sha256+'.json'||seen.has(s.file)) throw Error('Invalid shard');
        seen.add(s.file);
        const location=path.join(v1,s.file);
        const stat=fs.lstatSync(location);
        if(!stat.isFile()||stat.size!==s.bytes||s.bytes>LIMIT.shard||(total+=stat.size)>LIMIT.total) throw Error('Shard length mismatch');
        const bytes=fs.readFileSync(location);
        if(sha(bytes)!==s.sha256) throw Error('Shard integrity failure');
        const part=JSON.parse(bytes);
        if(!Array.isArray(part)||!part.length||part.length!==s.count||part.length+movies.length>m.movieCount) throw Error('Invalid shard count');
        movies.push(...part);
    }
    if(movies.length!==m.movieCount) throw Error('Incomplete snapshot');
    return {version:m.version,movies,categories:m.categories};
}

// The previous verified export is the local cache. Upserts are complete documents.
// Only trusted changes at the expected version can be applied, never arbitrary remote input.
function applyDelta(data,delta) {
    if(delta?.baseVersion!==data.version||delta.partial||delta.complete===false||delta.error) throw Error('Stale or incomplete edit');
    function update(collection,id,removed) {
        const map=new Map(data[collection].map(r=>[key(r[id]),r]));
        const changed=delta[collection]??[],deletions=delta[removed]??[];
        if(!Array.isArray(changed)||!Array.isArray(deletions)) throw Error('Invalid edits');
        const seen=new Set();
        for(const entry of deletions) {
            const value=key(entry);
            if(seen.has(value)||!map.delete(value)) throw Error('Unknown or duplicate removal');
            seen.add(value);
        }
        for(const row of changed) {
            const value=key(row[id]);
            if(seen.has(value)) throw Error('Duplicate edit');
            seen.add(value);
            map.set(value,row);
        }
        return [...map.values()];
    }
    return {movies:update('movies','vid','deletedMovies'),categories:update('categories','cid','deletedCategories')};
}

function ensureEmpty(out) {
    if(fs.existsSync(out) && (!fs.lstatSync(out).isDirectory() || fs.readdirSync(out).length)) {
        throw Error('Use a new empty output directory');
    }
}

function stage(out,{manifest,files}) {
    ensureEmpty(out);
    const parent=path.dirname(out);
    fs.mkdirSync(parent,{recursive:true});
    const temp=fs.mkdtempSync(path.join(parent,'.film-catalog-'));
    try {
        const v1=path.join(temp,'catalog','v1');
        fs.mkdirSync(v1,{recursive:true});
        for(const [file,bytes] of files) fs.writeFileSync(path.join(v1,file),bytes,{flag:'wx'});
        fs.writeFileSync(path.join(v1,'manifest.json'),JSON.stringify(manifest),{flag:'wx'});
        readPrevious(temp);
        ensureEmpty(out);
        if(fs.existsSync(out)) fs.renameSync(path.join(temp,'catalog'),path.join(out,'catalog'));
        else fs.renameSync(temp,out);
    } finally {
        // Never touch an existing release or source directory during cleanup.
        if(path.dirname(temp)===parent && path.basename(temp).startsWith('.film-catalog-') && fs.existsSync(temp)) {
            fs.rmSync(temp,{recursive:true,force:true});
        }
    }
    return manifest;
}

async function exportCatalog(options={}) {
    const {out,input,firestore,previous,delta,seed}=options;
    if(!out||[input,firestore,previous].filter(Boolean).length!==1|| (delta&&!previous)) throw Error('Choose exactly one input');
    const target=path.resolve(out);
    ensureEmpty(target);
    let raw;
    if(previous) {
        raw=readPrevious(previous);
        if(delta) raw=applyDelta(raw,delta);
    } else if(firestore) raw=await fetchCatalog(options);
    else raw=unpack(input);
    return stage(target,build(raw,{seed,ads:options.publicAds}));
}

async function main() {
    const {values:v}=parseArgs({options:{
        out:{type:'string'},input:{type:'string'},firestore:{type:'boolean'},
        'max-reads':{type:'string'},previous:{type:'string'},delta:{type:'string'},seed:{type:'string'}
    }});
    const m=await exportCatalog({...v,input:v.input&&readJSON(v.input),delta:v.delta&&readJSON(v.delta),
        maxReads:v['max-reads']===undefined ? undefined : Number(v['max-reads']),
        seed:v.seed===undefined ? undefined : Number(v.seed)});
    console.log(JSON.stringify({version:m.version,movieCount:m.movieCount,categoryCount:m.categories.length,
        shards:m.shards.length,bytes:m.shards.reduce((sum,s)=>sum+s.bytes,0)}));
}

module.exports={build,exportCatalog,readPrevious};
if(require.main===module) main().catch(error=>{
    // Avoid dumping malformed record contents and local paths.
    const safe=error instanceof SyntaxError || error.code ? 'Invalid input, options or location' : error.message;
    console.error('Catalog not written. '+safe);
    process.exitCode=1;
});
