const test=require('node:test');
const assert=require('node:assert/strict');
const {readFileSync}=require('node:fs');
const {build,versionOf}=require('../catalog-sync/public.cjs');
const java=n=>readFileSync(__dirname+'/../Restored_Kino/app/src/main/java/com/film/tube/'+n+'.java','utf8');
test('only explicit public ad switches are exported and disabled remains disabled',async()=>{
    const {readAds,validateAds}=require('../catalog-sync/public-ads.cjs');
    const raw={ads_enabled:{booleanValue:false},banner_enabled:{booleanValue:true},
      interstitial_every_clicks:{integerValue:'5'},private_value:{stringValue:'hidden'}};
    let calls=0;
    const ads=await readAds(async(url,options)=>{
        calls++;
        assert.ok(String(url).startsWith('https://firestore.googleapis.com/v1/projects/ma-films/databases/(default)/documents/settings/config?'));
        assert.ok(String(url).includes('mask.fieldPaths=ads.ads_enabled'));
        assert.equal(options.redirect,'error');
        return {ok:true,json:async()=>({fields:{secret:{},ads:{mapValue:{fields:raw}}}})};
    });
    assert.equal(calls,1);assert.equal(ads.ads_enabled,false);
    assert.equal(ads.interstitial_every_clicks,5);
    assert.ok(!JSON.stringify(ads).includes('hidden'));
    assert.throws(()=>validateAds({...ads,extra:1}));
    assert.throws(()=>validateAds({...ads,ads_enabled:'false'}));
    assert.throws(()=>validateAds({}));
    await assert.rejects(readAds(async()=>({ok:false,status:429})));
    const base={movieCount:1,categories:[],shards:[]};
    assert.notEqual(versionOf({...base,ads}),versionOf({...base,ads:{...ads,ads_enabled:true}}));
});
test('slow embedded seed cannot fan out into Firestore during startup',()=>{
    const store=java('CatalogStore');
    assert.doesNotMatch(store,/postDelayed\(impatient/);
    assert.doesNotMatch(java('SearchPanel'),/final CollectionReference movies = FirebaseFirestore/);
    assert.doesNotMatch(java('MainActivity'),/AnalyticsUtil.init\(this\)/);
});
test('signed settings and quota-aware retry are separate',()=>{
    assert.match(java('MainActivity'),/snapshot\.ads/);
    assert.match(java('CatalogFiles'),/m\.ads/);
    assert.match(java('CatalogSnapshot'),/AdSettings/);
});
test('an ad policy is within the signed projection and cannot import arbitrary settings',async t=>{
    const os=require('node:os'),path=require('node:path'),fs=require('node:fs');
    const {exportCatalog,readPrevious}=require('../catalog-sync/export.cjs');
    const {validateRoot}=require('../catalog-sync/sign.cjs');
    const state=fs.mkdtempSync(path.join(os.tmpdir(),'film-policy-test-'));
    t.after(()=>fs.rmSync(state,{force:true,recursive:true}));
    const out=path.join(state,'publish','runs',require('node:crypto').randomUUID());
    const input={categories:[{cid:'genre',category_name:'Драма'}],
        movies:[{vid:'id1',cat_id:'genre',title:'Тест',url:'https://media.invalid/t.mp4'}]};
    const ads={ads_enabled:false,interstitial_every_clicks:5};
    const manifest=await exportCatalog({out,input,publicAds:ads});
    assert.equal(readPrevious(out).version,manifest.version);
    const file=path.join(out,'catalog','v1','manifest.json');
    assert.deepEqual(validateRoot(state,out).bytes,fs.readFileSync(file));
    manifest.ads.unknown='forbidden';
    fs.writeFileSync(file,JSON.stringify(manifest));
    assert.throws(()=>validateRoot(state,out));
});
