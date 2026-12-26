const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const read=f=>fs.readFileSync(path.join(__dirname,'../Restored_Kino/app/src/main/',f),'utf8');
const java=n=>read('java/com/film/tube/'+n+'.java');
test('play opens internal activity, not a browser, and decodes descriptions',()=>{
 const detail=java('ActivityVideoDetail');
 assert.ok(detail.includes('YoutubePlayerActivity.class'));
 assert.ok(!detail.includes('Intent.ACTION_VIEW') && !detail.includes('R.string.open_youtube'));
 assert.ok(detail.includes('Html.fromHtml'));
 assert.match(read('AndroidManifest.xml'),/\.YoutubePlayerActivity"\s+android:exported="false"/);
 const host=java('YoutubePlayerActivity');
 assert.ok(host.includes('loadDataWithBaseURL') && host.includes('getPackageName()'));
 assert.ok(host.includes('createWebMessageChannel') && !host.includes('addJavascriptInterface'));
 assert.ok(host.includes('onRenderProcessGone') && host.includes('onPause()'));
 assert.ok(!host.includes('addBanner') && !host.includes('showInterstitial'));
});
function runPlayer(){
 const html=read('res/raw/film_youtube.html');
 assert.ok(html.includes("https://www.youtube.com/iframe_api"));
 const seen=[],events={};let options;
 const c={window:{addEventListener:(key,fn)=>events[key]=fn},location:{origin:'https://com.film.tube'},
 YT:{Player:function(_,opts){options=opts},PlayerState:{ENDED:0,PLAYING:1}},document:{getElementById:()=>({})}};
 vm.runInNewContext([...html.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(m=>m[1]).join('\n'),c);
 c.onYouTubeIframeAPIReady();
 events.message({data:'film-port',ports:[{postMessage:m=>seen.push(m)}],source:null});
 return {seen,options};
}
test('player signals readiness, actual start, and a single return on end',()=>{
 const {seen,options}=runPlayer();const e=options.events;
 assert.equal(options.playerVars.origin,'https://com.film.tube');
 e.onReady({});e.onStateChange({data:1});e.onStateChange({data:2});e.onStateChange({data:1});e.onStateChange({data:0});e.onStateChange({data:0});
 assert.deepEqual(seen,['ready','playing','ended']);
});
test('embed denial and blocked autoplay never masquerade as completion',()=>{
 const {seen,options}=runPlayer();options.events.onAutoplayBlocked({});options.events.onError({data:150});options.events.onStateChange({data:0});
 assert.deepEqual(seen,['manual','error:150']);
});
test('banner retry is scoped to the visible host and rejects stale callbacks',()=>{
 const ads=java('Yodo1Ads');
 assert.ok(ads.includes('BannerRetry') && ads.includes('bannerRetry') && ads.includes('eligibleHost(activity)'));
 assert.match(ads,/onBannerAdFailedToLoad[\s\S]{0,400}bannerFailed/);
 assert.ok(ads.includes('view.getParent() != container') && ads.includes('onBannerAdOpened'));
 assert.ok(java('ActivityPrivacyPolicy').includes('AdDiagnostics'));
});