const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const src = n => fs.readFileSync(path.join(__dirname,'../Restored_Kino/app/src/main/java/com/film/tube', n + '.java'),'utf8');

test('paid callbacks record the real mediation network and placement separately', () => {
    const source = src('Yodo1Ads');
    const analytics = src('AnalyticsUtil');
    assert.match(source,/adValue\.getNetworkName\(\)/);
    assert.doesNotMatch(source,/logAdRevenue\("Yodo1",\s*safePlacement/);
    assert.match(analytics,/Param\.AD_SOURCE,\s*network/);
    assert.match(analytics,/"ad_placement",\s*placement/);
    assert.equal((analytics.match(/Event\.AD_IMPRESSION/g)||[]).length,1);
    assert.ok(!source.includes('Ad revenue logged:'));
    assert.ok(source.includes('"detail_banner"') && source.includes('"catalog_banner"'));
});
test('delivery diagnostics stay distinct from paid events and never log URLs or freeform error text', () => {
    const source=src('Yodo1Ads'), analytics=src('AnalyticsUtil');
    assert.ok(analytics.includes('"mas_delivery"'));
    for (const stage of ['request','loaded','load_failed','opened','open_failed']) {
        assert.ok(source.includes('"'+stage+'"'),stage);
    }
    assert.ok(analytics.includes('Double.isFinite(revenue)'));
    assert.ok(!/logDelivery\([^\n]*(?:getMessage|getDisplayUrl|\.url|UserId)/.test(source));
    assert.ok(!src('DirectPlayerActivity').includes('showInterstitialThen('));
    assert.ok(source.includes('mas.setPersonalizedState(false)'));
});
test('missing config revalidates on resume or manual refresh while preserving quota protection', () => {
    const main=src('MainActivity');
    assert.ok(main.includes('configRefresh.canRetry(android.os.SystemClock.elapsedRealtime(), reads.paused())'));
    assert.match(main,/configRefresh\.canRetry[\s\S]{0,150}loadAppConfig\(true\)/);
    assert.ok(main.includes('retry ? 0 : 6 * ReadPolicy.HOUR'));
    assert.ok(main.includes('if (!acceptPolicy(catalog)) loadAppConfig(false);'));
    assert.ok(main.includes('generation != configGeneration'));
    assert.ok(main.includes('snapshot.isSeed()'));
    assert.ok(main.includes('age > 24L * ReadPolicy.HOUR'));
    assert.equal(main.match(/requestConsentAndInitialize\(\);/g).length, 2);
    assert.equal(main.match(/^        loadAppConfig\(\);$/gm).length, 1);
    assert.ok(main.includes('appConfig != null && appConfig.ads != null'));
    assert.ok(main.includes('configRefresh.beginForm(resumed && hasWindowFocus())'));
    assert.ok(main.includes('configRefresh.claimInitialization(appConfig.ads.adsEnabled(), consentInformation.canRequestAds())'));
    assert.ok(!main.includes('loadAndShowConsentFormIfRequired'));
    assert.ok(main.includes('disabled.ads_enabled = false;'));
});
test('delayed callbacks retain placement and cannot mark stale attempts as open failures', () => {
    const ads=src('Yodo1Ads');
    assert.ok(!ads.includes('currentInterstitialPlacement'));
    assert.match(ads,/setupInterstitialListener\(AdSession.Show attempt, String placement\)/);
    assert.match(ads,/if \(!session\.pending\(attempt\)\) return;[\s\S]{0,140}"open_failed"/);
});
