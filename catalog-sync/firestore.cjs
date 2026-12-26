'use strict';

const {LIMIT,visibilityFields,key} = require('./public.cjs');
const root='projects/ma-films/databases/(default)/documents';
const endpoint='https://firestore.googleapis.com/v1/'+root+':runQuery';

const projection={
    categories:['cid','id','name','title','category_name'],
    movies:['video_title','title','cat_id','video_id','video_url','url',
        'video_type','type','video_thumbnail','thumbnail','video_description','description',
        'video_duration','duration','date_time','date','total_views','views']
};

const ids=new Set(['cid','id','cat_id','video_id']);
const optionalTypes=new Set(['mapValue','arrayValue','geoPointValue','referenceValue','bytesValue']);

function decode(value,field) {
    if(!value || typeof value!=='object'||Object.keys(value).length!==1) throw Error('Malformed Firestore value');
    const type=Object.keys(value)[0],scalar=value[type];
    if(type==='nullValue'&&scalar===null) return null;
    if(type==='stringValue' && typeof scalar==='string') return scalar;
    if(type==='integerValue' && /^-?\d+$/.test(scalar) && (typeof scalar==='string'||Number.isSafeInteger(scalar))) return scalar;
    if(type==='doubleValue' && Number.isFinite(scalar)&&(!ids.has(field)||Number.isSafeInteger(scalar))) return scalar;
    if(ids.has(field)) throw Error('Unsupported Firestore identifier');
    if(type==='booleanValue' && typeof scalar==='boolean') return scalar;
    if(type==='timestampValue' && typeof scalar==='string') return scalar;
    // Legacy optional metadata can be a map, array or reference. Never stringify
    // it into the catalog, and never silently discard an access restriction.
    if(optionalTypes.has(type)&&!visibilityFields.includes(field)) return undefined;
    throw Error('Unsupported value in public record');
}

function document(collection,doc) {
    const prefix=root+'/'+collection+'/';
    if(typeof doc?.name!=='string'||!doc.name.startsWith(prefix)||!doc.fields) throw Error('Wrong document');
    const id=key(doc.name.slice(prefix.length));
    const row=collection==='movies' ? {vid:id} : {documentId:id};
    for(const field of [...projection[collection],...visibilityFields]) {
        if(!Object.hasOwn(doc.fields,field)) continue;
        const decoded=decode(doc.fields[field],field);
        if(decoded!==undefined) row[field]=decoded;
    }
    return row;
}

// Also support a trusted, already complete export of the two REST collections.
function unpack(input) {
    if(!Array.isArray(input?.categories)||!Array.isArray(input?.movies)) throw Error('Missing collections');
    const output={...input};
    for(const name of Object.keys(projection)) output[name]=input[name].map(r=>{
        if(r?.error) throw Error('Incomplete input');
        return r?.document||r?.fields ? document(name,r.document||r) : r;
    });
    return output;
}

async function fetchCatalog({fetch=globalThis.fetch,pageSize=200,maxReads=LIMIT.movies+LIMIT.categories+2}={}) {
    if(!Number.isInteger(pageSize)||pageSize<1||pageSize>500) throw Error('Invalid page size');
    if(!Number.isSafeInteger(maxReads)||maxReads<1) throw Error('Invalid read budget');
    const result={categories:[],movies:[]};
    let readTime;
    for(const name of Object.keys(projection)) {
        const fields=[...projection[name],...visibilityFields].map(fieldPath=>({fieldPath}));
        let cursor;
        while(true) {
            if(maxReads<1) throw Error('Read budget exhausted before end of catalog');
            const limit=Math.min(maxReads,pageSize,LIMIT[name]+1-result[name].length);
            const structuredQuery={
                from:[{collectionId:name}],select:{fields},
                orderBy:[{field:{fieldPath:'__name__'},direction:'ASCENDING'}],limit
            };
            if(cursor) structuredQuery.startAt={values:[{referenceValue:cursor}],before:false};
            const response=await fetch(endpoint,{
                method:'POST',headers:{'Content-Type':'application/json'},redirect:'error',
                signal:AbortSignal.timeout(30000),body:JSON.stringify({structuredQuery,readTime})
            });
            if(!response.ok) throw Error('Firestore read failed, HTTP '+response.status);
            const page=await response.json();
            if(!Array.isArray(page)||!page.length) throw Error('Missing query response');
            let count=0, lastTime=readTime;
            for(const r of page) {
                if(!r||r.error||r.skippedResults||!Number.isFinite(Date.parse(r.readTime))) {
                    throw Error('Incomplete Firestore query');
                }
                if(readTime && Date.parse(readTime)!==Date.parse(r.readTime)) throw Error('Snapshot changed mid-export');
                if(Date.parse(lastTime)>Date.parse(r.readTime)) throw Error('Read time moved backwards');
                lastTime=r.readTime;
                if(!r.document) {
                    if(page.length!==1) throw Error('Missing document');
                    continue;
                }
                const row=document(name,r.document);
                if(cursor && Buffer.compare(Buffer.from(cursor),Buffer.from(r.document.name))>=0) {
                    throw Error('Firestore cursor did not advance');
                }
                cursor=r.document.name;
                if(++count>limit || result[name].length>=LIMIT[name]) throw Error('Collection size limit');
                result[name].push(row);
            }
            // A streaming first query may advance its timestamp. Pin every
            // later page, including the next collection, to the last one.
            readTime??=lastTime;
            maxReads-=Math.max(1,count);
            if(count<limit) break;
        }
    }
    return result;
}
module.exports={unpack,fetchCatalog};
