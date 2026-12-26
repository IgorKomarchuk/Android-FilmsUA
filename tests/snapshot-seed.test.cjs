const test=require('node:test'),assert=require('node:assert/strict');
const crypto=require('node:crypto'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {stageBackup}=require('../catalog-sync/prepare-assets.cjs');
const {exportCatalog}=require('../catalog-sync/export.cjs');
test('no seed from missing live report or an archive cross-linked into a live record',async t=>{
  const state=fs.mkdtempSync(path.join(os.tmpdir(),'filmtube-seed-'));
  t.after(()=>fs.rmSync(state,{recursive:true,force:true}));
  const expected='https://film-tube-123456789abcde.pages.dev/catalog/v1/';
  const verify=()=>true;
  assert.throws(()=>stageBackup(state,expected,verify));
  const id=crypto.randomUUID(),src=path.join(state,'publish','runs',id);
  const live=await exportCatalog({out:src,input:{categories:[{cid:'g',category_name:'Drama'}],
    movies:Array.from({length:101},(_,i)=>({vid:'archive-'+i,title:'Sample '+i,url:'https://example.com/public.mp4',cat_id:'g'}))}});
  const bytes=fs.readFileSync(path.join(src,'catalog','v1','manifest.json'));
  const report={run:id,project:'film-tube-123456789abcde',digest:crypto.createHash('sha256').update(bytes).digest('hex'),version:live.version,movieCount:101};
  const file=path.join(state,'publish','last-good.json');
  fs.writeFileSync(file,JSON.stringify(report));
  assert.throws(()=>stageBackup(state,expected,verify),/archive/i);
  fs.writeFileSync(file,JSON.stringify({...report,project:'unrelated'}));
  assert.throws(()=>stageBackup(state,expected,verify),/project/i);
  fs.writeFileSync(file,JSON.stringify({...report,digest:'f'.repeat(64)}));
  assert.throws(()=>stageBackup(state,expected,verify),/digest/i);
  assert.ok(!fs.existsSync(path.join(state,'live-assets')));
});
test('only verified and published files are staged for Android; exact content reused',async t=>{
  const state=fs.mkdtempSync(path.join(os.tmpdir(),'filmtube-seed-'));
  t.after(()=>fs.rmSync(state,{recursive:true,force:true}));
  const project='film-tube-123456789abcde', expected='https://'+project+'.pages.dev/catalog/v1/';
  const run=crypto.randomUUID(),src=path.join(state,'publish','runs',run);
  const live=await exportCatalog({out:src,input:{categories:[{cid:'g',category_name:'Drama'}],
    movies:Array.from({length:102},(_,i)=>({vid:'m'+i,title:'Sample '+i,url:'https://example.com/public.mp4',cat_id:'g'}))}});
  const data=path.join(src,'catalog','v1'), raw=fs.readFileSync(path.join(data,'manifest.json'));
  const digest=crypto.createHash('sha256').update(raw).digest('hex');
  fs.writeFileSync(path.join(data,digest+'.sig'),'test-stub');
  fs.writeFileSync(path.join(state,'publish','last-good.json'),JSON.stringify({run,project,digest,version:live.version,movieCount:102}));
  assert.throws(()=>stageBackup(state,expected,()=>false),/signature/i);
  const out=stageBackup(state,expected,()=>true);
  assert.ok(fs.readFileSync(path.join(out,'catalog','v1','manifest.json')).equals(raw));
  assert.deepEqual(fs.readdirSync(out),['catalog']);
  assert.deepEqual(fs.readdirSync(path.join(out,'catalog','v1')),fs.readdirSync(data));
  assert.equal(stageBackup(state,expected,()=>true),out);
});
