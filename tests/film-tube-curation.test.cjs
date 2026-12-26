'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const {build}=require('../catalog-sync/public.cjs');
const {curate}=require('../catalog-sync/film-tube-curation.cjs');
const target='film-tube-c775a03cb9f55c';
const row=(vid,video_id,title='Фільм')=>({vid,video_id,type:'youtube',cat_id:'2',title,thumbnail:'https://img.youtube.com/vi/'+video_id+'/0.jpg'});
const make=movies=>({categories:[{cid:2,category_name:'Драма'}],movies});
const get=movies=>curate(make(movies),target).movies;
test('shared Firestore and other publishers keep the unmodified source',()=>{
 const data=make([row('1515','Y2P0UHAvmJk','Тело'), row('943','ea6VJ7iTM50')]);
 const before=JSON.stringify(data);
 assert.deepEqual(curate(data,'another-app'),data);
 const out=curate(data,target);
 assert.equal(out.movies[0].video_id,'IPSBE9H_LGc');
 assert.equal(out.movies[0].vid,'1515');
 assert.equal(out.movies.length,1);
 assert.ok(!JSON.stringify(out).includes('Y2P0UHAvmJk'));
 assert.equal(JSON.stringify(data),before);
 assert.deepEqual(build(curate(out,target),{now:1}),build(out,{now:1}));
});
test('admin changes override repairs, direct streams are not merged, hidden rows stay hidden',()=>{
 const edited={...row('1515','Y2P0UHAvmJk'),video_url:'https://youtu.be/AAAAAAAAAAA'};
 const direct={...row('943','ea6VJ7iTM50'),video_type:'direct',video_url:'https://films.example.org/a.mp4'};
 const rows=get([edited,direct,{...direct,vid:'111'}, {...row('715','TPR5Jt1cJFU'),hidden:true}]);
 assert.equal(rows.length,3);
 assert.equal(rows.find(r=>r.vid==='1515').video_id,'AAAAAAAAAAA');
 assert.equal(rows.filter(r=>r.type==='direct').length,2);
});
test('fix the shared wrong source before deduplicating, preserve the two distinct titles',()=>{
 const r=get([row('652','TPR5Jt1cJFU','Хакер'),row('715','TPR5Jt1cJFU','Кто Я (2018 , США)')]);
 assert.equal(r.length,2);assert.equal(r.find(x=>x.vid==='715').video_id,'hkL6C86dYVo');
 assert.equal(r.find(x=>x.vid==='652').video_id,'TPR5Jt1cJFU');
});
test('canonical survivor is deterministic, removed primary can fall back to a duplicate',()=>{
 const a=row('512','_O-gMa3n4JQ'), b=row('366','_O-gMa3n4JQ');
 assert.deepEqual(get([a,b]),get([b,a]));
 assert.deepEqual(get([a,b]).map(r=>r.vid),['366']);
 assert.deepEqual(get([a,{...b,hidden:true}]).map(r=>r.vid),['512']);
});
test('a newer URL for a quarantined movie restores the card, working non-embeddable links stay',()=>{
 const good=row('1444','fj5LpCNtcDE');
 assert.equal(get([row('943','ea6VJ7iTM50'),good]).length,1);
 assert.equal(get([row('943','BBBBBBBBBBB'),good]).length,2);
});