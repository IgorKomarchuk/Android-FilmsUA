const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const read = file => fs.readFileSync(path.join(__dirname, '../Restored_Kino/app/src/main', file), 'utf8');
const java = file => read('java/com/film/tube/' + file + '.java');

test('video actions do not show a simultaneous ad or claim a completed watch', () => {
  const detail = java('ActivityVideoDetail');
  assert.ok(!detail.includes('"video_play"') && !java('AnalyticsUtil').includes('"watch_movie"'));
  assert.ok(detail.includes('ActivityNotFoundException') && detail.includes('SecurityException'));
  assert.ok(detail.includes('DirectPlayerActivity.class') && detail.includes('YoutubePlayerActivity.class') && !detail.includes('Intent.ACTION_VIEW'));
  assert.ok(!detail.includes('playback_started'));
});

test('internal direct player registers an unexported screen with proper release and first frame events', () => {
  assert.ok(/\.DirectPlayerActivity"\s+android:exported="false"/.test(read('AndroidManifest.xml')));
  const player = java('DirectPlayerActivity');
  assert.ok(player.includes('onStop()') && player.includes('.release()'));
  assert.ok(player.includes('onRenderedFirstFrame()') && player.includes('playback_started'));
  assert.ok(player.includes('onPlayerError('));
  assert.ok(/try\s*\{[^}]*player\.setMediaItem[\s\S]*?catch\s*\(IllegalStateException\s*\|\s*IllegalArgumentException/.test(player),
    'missing optional stream modules may fail synchronously');
});

test('search previews are cache-only and explicit lookups share the read budget', () => {
  const panel = java('SearchPanel');
  const plan = java('SearchPlan');
  assert.ok(panel.includes('.get(Source.CACHE)'));
  assert.doesNotMatch(panel, /\.get\(\s*(?:Source\.(?:SERVER|DEFAULT))?\s*\)/);
  assert.ok(panel.includes('FirestoreReads.get(activity).query('));
  assert.ok(panel.includes('query.limit(SearchPlan.LIMIT)'));
  assert.ok(panel.includes('pending.add(cacheRead)') && panel.includes('Tasks.whenAllComplete(pending)'),
    'a fast in-memory answer must wait for the initial cache preview before issuing legacy lookups');
  assert.ok(panel.includes('session.current('));
  assert.ok(panel.includes('onQueryTextSubmit(') && panel.includes('R.id.search_catalog_button'));
  assert.ok(read('res/layout/panel_search.xml').includes('@string/search_all_catalog'));
  for (const key of ['"video_title"', '"title"', '"search_title"', '"search_terms"', '"search:"']) {
    assert.ok(plan.includes(key), key);
  }
  assert.ok(!java('AnalyticsUtil').includes('Param.SEARCH_TERM'));
});

test('content does not wait for ads; native slots respect the SDK gate', () => {
  const main=java('MainActivity');
  assert.ok(main.indexOf('loadVideos(null);') < main.indexOf('loadAppConfig();'));
  assert.ok(main.includes('Yodo1Ads.canLoadNative()'));
  assert.ok(main.includes('orderBy("date",') && main.includes('orderBy("date_time",'));
  assert.ok(main.includes('categoryKeys(') && main.includes('document.getId()'));
});

test('privacy settings expose the UMP form only when required and recheck ad eligibility', () => {
  const activity = java('ActivityPrivacyPolicy');
  const layout = read('res/layout/activity_privacy_policy.xml');
  assert.ok(layout.includes('@+id/privacy_choices') && layout.includes('android:visibility="gone"'));
  assert.ok(activity.includes('getPrivacyOptionsRequirementStatus()'));
  assert.match(activity, /PrivacyOptionsRequirementStatus\.REQUIRED\s*\? View\.VISIBLE : View\.GONE/);
  assert.match(activity, /showPrivacyOptionsForm\(this,[\s\S]*?Yodo1Ads\.initialize\(this, consent\.canRequestAds\(\)\)/);
  for (const values of ['values', 'values-uk']) {
    const text = read('res/' + values + '/cinema.xml');
    assert.ok(text.includes('name="film_privacy_choices"'));
    assert.ok(text.includes('name="film_privacy_retry"'));
  }
});

test('package identity belongs to Gradle, advertising ID and brand stay language independent', () => {
  const values = read('res/values/strings.xml');
  const localized = read('res/values-uk/strings.xml');
  assert.ok(read('../../build.gradle').includes('applicationId "com.film.tube"'));
  assert.ok(!values.includes('name="package_name"') && !localized.includes('name="package_name"'));
  for (const key of ['film_brand', 'admob_app_id']) {
    assert.ok(values.includes('<string name="' + key + '" translatable="false">'), key);
    assert.ok(!localized.includes('name="' + key + '"'));
  }
  assert.ok(values.includes('>Film Tube</string>'));
});

test('app layouts inherit window backgrounds and keep a black player window', () => {
  for (const name of ['activity_main', 'activity_video_detail', 'panel_search', 'panel_library', 'activity_direct_player']) {
    const root = read('res/layout/' + name + '.xml').match(/<[A-Za-z][^>]*>/)[0];
    assert.doesNotMatch(root, /android:background=/, name);
  }
  const manifest = read('AndroidManifest.xml');
  const player = manifest.match(/<activity[^>]*android:name="\.DirectPlayerActivity"[^>]*>/)[0];
  assert.match(player, /android:theme="@style\/AppTheme\.Player"/);
  const styles = read('res/values/styles.xml');
  assert.match(styles, /<style name="AppTheme"[^>]*>(?:(?!<\/style>)[\s\S])*name="android:windowBackground">@color\/film_bg</);
  assert.match(styles, /<style name="AppTheme\.Player"[^>]*>(?:(?!<\/style>)[\s\S])*name="android:windowBackground">@android:color\/black</);
});

test('home uses directional spacing and its brand resource', () => {
  const home = read('res/layout/activity_main.xml');
  assert.doesNotMatch(home, /android:(?:padding|layout_margin)(?:Left|Right)=/);
  assert.match(home, /android:paddingStart="@dimen\/film_gutter"\s+android:paddingEnd="@dimen\/film_shelf_gutter"/);
  assert.match(home, /android:paddingStart="@dimen\/film_shelf_gutter"\s+android:paddingEnd="@dimen\/film_gutter"/);
  assert.ok(home.includes('android:text="@string/film_brand"'));
});

test('the app retains backup rules for both legacy and current Android and declares both locales', () => {
  const manifest = read('AndroidManifest.xml');
  assert.ok(manifest.includes('android:fullBackupContent="@xml/film_backup"'));
  assert.ok(manifest.includes('android:dataExtractionRules="@xml/film_extraction"'));
  assert.ok(manifest.includes('android:localeConfig="@xml/film_locales"'));
  const locales = read('res/xml/film_locales.xml');
  for (const lang of ['ru', 'uk']) assert.ok(locales.includes('android:name="' + lang + '"'));
});

test('the app does not use the optional Glide notification target or post notifications', () => {
  const root = path.join(__dirname, '../Restored_Kino/app/src/main/java');
  for (const file of fs.readdirSync(root, {recursive: true}).filter(f => f.endsWith('.java'))) {
    const code = fs.readFileSync(path.join(root, file), 'utf8');
    assert.ok(!/NotificationTarget|NotificationManager|NotificationCompat|startForeground\(/.test(code), file);
  }
  assert.ok(!read('AndroidManifest.xml').includes('POST_NOTIFICATIONS'));
});
