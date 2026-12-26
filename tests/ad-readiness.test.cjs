const test = require('node:test');
const assert = require('node:assert/strict');
const fs=require('node:fs'), path=require('node:path');
const root=path.join(__dirname,'../Restored_Kino/app/src/main/java/com/film/tube');
const ads=fs.readFileSync(path.join(root,'Yodo1Ads.java'),'utf8');
test('measure readiness without delaying navigation or playing ads in the video player',()=>{
  for (const stage of ['eligible','not_ready','show_attempt','open_failed','open_timeout']) {
    assert.ok(ads.includes('"'+stage+'"'),stage);
  }
  for(const format of ['INTERSTITIAL','APP_OPEN']){
    assert.ok(ads.includes('session.beginReadyShow('+format+', ad.isLoaded())'));
  }
  assert.ok(ads.includes('if (!showing) continueNavigation();'));
  assert.ok(!fs.readFileSync(path.join(root,'DirectPlayerActivity.java'),'utf8').includes('Yodo1Ads.'));
  assert.ok(ads.includes('mas.setPersonalizedState(false)'));
});
test('a delayed initialization retry checks host and consent, with no second ad load loop',()=>{
  assert.match(ads,/canRetryInitialization\(\)[\s\S]*?refreshHost\(\)/);
  assert.ok(ads.includes('eligibleHost(activity)'));
  assert.equal((ads.match(/autoDelayIfLoadFail = true/g)||[]).length,2);
  assert.ok(ads.includes('session.pending(attempt)'));
});
