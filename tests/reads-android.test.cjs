const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const base = path.join(__dirname,'../Restored_Kino/app/src/main/java/com/film/tube');
const read = f => fs.readFileSync(path.join(base, f+'.java'),'utf8');
test('catalog and recommendations only read via the shared limiter or local cache',()=>{
 for(const f of ['MainActivity','ActivityVideoDetail','SearchPanel']){
    const s=read(f);
    assert.doesNotMatch(s,/\.get\(\)/,f);
    assert.doesNotMatch(s,/\.get\(Source\.(?:SERVER|DEFAULT)\)/,f);
    assert.match(s,/FirestoreReads/,f);
 }
});
test('home has cursor paging and recommendations try the device first',()=>{
 const main=read('MainActivity');
 assert.doesNotMatch(main,/\.limit\((200|50)\)/);
 assert.match(main,/\.startAfter\(/);
 assert.doesNotMatch(main,/continueSchema\s*&&\s*!reads\.paused/);
 assert.match(main,/shouldOfferMore\(/);
 assert.match(read('FirestoreReads'),/cacheOnly\(/);
 assert.match(main,/\.limit\(.*limit\(\)\)/);
 const details=read('ActivityVideoDetail');
 assert.ok(details.includes('Source.CACHE') && !details.includes('.limit(15)'));
});
test('only explicit server success can prime the shared freshness marker',()=>{
 const s=read('FirestoreReads');
 assert.ok(s.includes('Source.CACHE') && s.includes('Source.SERVER'));
 assert.ok(s.includes('RESOURCE_EXHAUSTED') && s.includes('isFromCache()'));
});
