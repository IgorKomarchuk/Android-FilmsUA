'use strict';

const {createHash} = require('node:crypto');
const {isIP} = require('node:net');

const LIMIT = {movies:15000, categories:200, shard:2*1024*1024, total:12*1024*1024, partitions:16};
const sha = body => createHash('sha256').update(body).digest('hex');
const positive = ['published','public','active','enabled','visible','available','approved'];
const negative = ['private','disabled','deleted','draft','hidden','pending','archived','blocked','removed','inactive','unlisted','restricted'];
const aliases = name => [name,'is_'+name,'is'+name[0].toUpperCase()+name.slice(1)];
const allowedFlags = positive.flatMap(aliases);
const deniedFlags = negative.flatMap(aliases);
const statuses = ['status','visibility','publicationStatus','publication_status','publish_status','state'];
const visibilityFields = [...allowedFlags,...deniedFlags,...statuses,'deletedAt','deleted_at','archivedAt','archived_at'];

function isPublic(record) {
    // Legacy public documents have no status flags. Any explicit restriction wins.
    const explicit = key => Object.hasOwn(record,key);
    // Offline inputs need the same protection as typed Firestore responses.
    // String([false]) and String(['public']) would otherwise pass as scalar flags.
    if(visibilityFields.some(k=>explicit(k) && record[k]!=null && typeof record[k]==='object')) return false;
    return !deniedFlags.some(k=>explicit(k) && !/^(?:false|0|no)$/i.test(String(record[k]).trim()))
        && !allowedFlags.some(k=>explicit(k) && !/^(?:true|1|yes)$/i.test(String(record[k]).trim()))
        && !statuses.some(k=>explicit(k) && !/^(?:public|published|active|available|approved|visible|enabled|live|1|true)$/i.test(String(record[k]).trim()))
        && !(record.deletedAt || record.deleted_at || record.archivedAt || record.archived_at);
}

function plain(value) {
    if(typeof value !== 'string' && typeof value !== 'number') return '';
    const s = String(value).trim();
    return /^null$/i.test(s) ? '' : s;
}

function text(value, max) {
    const s = plain(value);
    if(s.length>max || /[\x00-\x08\x0b\x0c\x0e-\x1f]|-----BEGIN|AIza[\w-]{20}|bearer\s+[\w.-]+|(?:token|signature|credential|secret|password|api[_-]?key)\s*[:=]|https?:\/\/[^\s]+@/i.test(s)) return '';
    return s;
}

function key(value) {
    const id=text(value,1500);
    if(!id || Buffer.byteLength(id)>1500 || /[\\/\\?#\s@]/.test(id)) throw Error('Missing or invalid catalog ID');
    return id;
}

function optionalID(value) {
    if(value==null) return '';
    if(typeof value!=='string' && !Number.isSafeInteger(value)) throw Error('Unsupported catalog identifier');
    return plain(value) ? key(value) : '';
}

const videoId=/^[a-zA-Z0-9_-]{11}$/;
function youtube(id) {
    if(videoId.test(id)) return {url:'https://www.youtube.com/watch?v='+id,type:'youtube',video_id:id};
}

function parseHTTP(raw) {
    if(!/^https?:\/\//i.test(raw) || raw.length>2048 || /[\\\s\x00-\x1f]/.test(raw)) return;
    let url;
    try { url = new URL(raw); } catch { return; }
    const host=url.hostname;
    if(!host.includes('.') || host.endsWith('.') || url.username || url.password ||
        isIP(host) || host.includes(':') || /(?:^|\.)(localhost|internal|local|lan|home|localdomain|intranet)$/i.test(host)) return;
    // Android java.net.URI rejects malformed DNS labels and raw delimiters
    // that the WHATWG URL parser tolerates. A bad row would invalidate the whole snapshot.
    if(url.href.length>2048 || /[\[\]|^{}]/.test(url.pathname) ||
       !host.split('.').every(label=>/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(label)) ||
       !/^[a-z]/.test(host.split('.').at(-1))) return;
    return url;
}

function staticURL(raw) {
    // Direct links must be public, stable URLs. Never publish a signature or a credential.
    const url=parseHTTP(raw);
    if(!url || url.search || url.hash) return;
    let path;
    try { path = decodeURIComponent(url.pathname); } catch { return; }
    if(/(?:^|[\/~;?&])(?:exp(?:ires)?|hmac|auth|policy|token|sig(?:nature)?|access_token|jwt|secret|key|x-amz-[a-z-]+|x-goog-[a-z-]+)[=/~]|https?:\/\/|[?&#%]|eyJ[\w-]+\.[\w-]+\./i.test(path)) return;
    return url.href;
}

function source(row) {
    const raw=plain(row.video_url)||plain(row.url);
    const type=(plain(row.video_type)||plain(row.type)).toLowerCase();
    if(!raw) return !type || type==='youtube' ? youtube(plain(row.video_id)) : undefined;
    if(type==='youtube' && videoId.test(raw)) return youtube(raw);
    const link=parseHTTP(raw);
    if(!link) return;
    const host=link.hostname.replace(/^www\./,'');
    if(host==='youtu.be') return youtube(link.pathname.slice(1).replace(/\/$/,''));
    if(['youtube.com','m.youtube.com','music.youtube.com','youtube-nocookie.com'].includes(host)) {
        if(link.pathname==='/watch') {
            const ids = link.searchParams.getAll('v');
            return ids.length===1 ? youtube(ids[0]) : undefined;
        }
        const match=/^\/(?:embed|shorts|v|live)\/([\w-]{11})\/?$/.exec(link.pathname);
        return match ? youtube(match[1]) : undefined;
    }
    if(type==='youtube' || /(?:youtube(?:-nocookie)?\.com|youtu\.be)(?:\.|$)/i.test(host)) return;
    const url=staticURL(raw);
    if(url) return {url,type:'direct'};
}

function date(value) {
    const s=plain(value);
    if(!s) return new Date(0).toISOString();
    let ms;
    if(/^\d{10}(?:\d{3})?$/.test(s)) ms=Number(s)*(s.length===10?1000:1);
    else ms=Date.parse(/^\d{4}-\d\d-\d\d[T ]\d\d:\d\d(?::\d\d(?:\.\d+)?)?$/.test(s) ? s.replace(' ','T')+'Z' : s);
    return new Date(Number.isFinite(ms) ? ms : 0).toISOString();
}

function verifyLists(data) {
    if(!data || data.error || data.partial || data.complete===false || data.nextPageToken ||
        !Array.isArray(data.categories) || !Array.isArray(data.movies) ||
        data.categories.length>LIMIT.categories || data.movies.length>LIMIT.movies) {
        throw Error('Catalog is incomplete or exceeds limits');
    }
}

function normalize(input) {
    verifyLists(input);
    const categories=new Map(), aliases=new Map(), blocked=new Set();
    for(const c of input.categories) {
        const keys=[c.cid,c.documentId,c.id].map(optionalID).filter(Boolean);
        const cid=key(keys[0]);
        const name=text(plain(c.category_name)||c.name||c.title,180);
        if(!isPublic(c)||!name||cid==='0') {
            for(const id of keys) blocked.add(id);
            continue;
        }
        if(categories.has(cid)) throw Error('Duplicate category');
        categories.set(cid,{cid,category_name:name});
        for(const id of keys) {
            if(aliases.has(id) && aliases.get(id)!==cid) throw Error('Ambiguous category alias');
            aliases.set(id,cid);
        }
    }

    const movies=[],seen=new Set();
    for(const row of input.movies) {
        const vid=key(optionalID(row.vid)||optionalID(row.documentId)||row.id);
        if(seen.has(vid)) throw Error('Duplicate movie ID');
        seen.add(vid);
        if(!isPublic(row)) continue;
        const title=text(plain(row.video_title)||row.title,512);
        const resolved=source(row);
        if(!title||!resolved) continue;
        const raw=optionalID(row.cat_id);
        if(blocked.has(raw)) continue;
        let cat_id=aliases.get(raw);
        if(!cat_id) {
            if(raw && raw!=='0') continue;
            cat_id='uncategorized';
            if(blocked.has(cat_id)) continue;
            if(!categories.has(cat_id)) categories.set(cat_id,{cid:cat_id,category_name:'Інші'});
        }
        if(blocked.has(cat_id)) continue;
        const views=Number(row.total_views)||Number(row.views)||0;
        movies.push({
            vid,title,cat_id,category_name:categories.get(cat_id).category_name,...resolved,
            date_time:date(plain(row.date_time)||row.date),
            views:Number.isSafeInteger(views)&&views>0 ? views : 0,
            thumbnail:staticURL(plain(row.video_thumbnail)||plain(row.thumbnail))||undefined,
            description:text(plain(row.video_description)||row.description,8192)||undefined,
            duration:text(plain(row.video_duration)||row.duration,64)||undefined
        });
    }
    if(!movies.length || categories.size>LIMIT.categories) throw Error('No publishable movies or too many genres');
    return {categories:[...categories.values()].sort((a,b)=>Buffer.compare(Buffer.from(a.cid),Buffer.from(b.cid))),movies};
}

const {validateAds}=require('./public-ads.cjs');
function versionOf({movieCount,categories,shards,ads}) {
    if(ads!==undefined) return sha(JSON.stringify({schema:1,movieCount,categories,shards,ads:validateAds(ads)}));
    return sha(JSON.stringify({schema:1,movieCount,categories,shards}));
}

function build(input,{seed,now=Date.now(),ads}={}) {
    let {categories,movies}=normalize(input);
    const byID=(a,b)=>Buffer.compare(Buffer.from(a.vid),Buffer.from(b.vid));
    if(seed!==undefined) {
        if(!Number.isInteger(seed)||seed<1||seed>LIMIT.movies) throw Error('Bad seed size');
        movies.sort((a,b)=>b.date_time.localeCompare(a.date_time)||byID(a,b));
        movies=movies.slice(0,seed);
        const used=new Set(movies.map(m=>m.cat_id));
        categories=categories.filter(c=>used.has(c.cid));
    }
    const buckets=Array.from({length:LIMIT.partitions},()=>[]);
    for(const m of movies.sort(byID)) buckets[parseInt(sha(m.vid).slice(0,2),16)%LIMIT.partitions].push(m);
    const shards=[],files=new Map();
    let total=0;
    for(const bucket of buckets) {
        if(!bucket.length) continue;
        const body=Buffer.from(JSON.stringify(bucket));
        total+=body.length;
        if(body.length>LIMIT.shard||total>LIMIT.total) throw Error('Shard or catalog exceeds client limit');
        const sha256=sha(body),file=sha256+'.json';
        files.set(file,body);
        shards.push({file,sha256,count:bucket.length,bytes:body.length});
    }
    const payload={movieCount:movies.length,categories,shards};
    if(ads!==undefined) payload.ads=validateAds(ads);
    const manifest={schema:1,generatedAt:now,version:versionOf(payload),...payload};
    if(Buffer.byteLength(JSON.stringify(manifest))>256*1024) throw Error('Manifest exceeds client limit');
    return {manifest,files};
}
module.exports={build,key,sha,versionOf,LIMIT,visibilityFields};
