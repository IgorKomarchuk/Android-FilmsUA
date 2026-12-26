const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const source = name => fs.readFileSync(path.join(__dirname,
  '../Restored_Kino/app/src/main/java/com/film/tube/', name + '.java'), 'utf8');

test('prefer the shared snapshot before Firestore, without delaying consent', () => {
  const main = source('MainActivity');
  assert.match(main, /loadCatalog\(false\);\s+loadAppConfig\(\);/);
  assert.ok(main.includes('CatalogStore.get(this).load(force,'));
  assert.match(main, /if \(snapshot != null\)[\s\S]*?showSnapshot\(snapshot\);[\s\S]*?return;[\s\S]*?loadCategories\(\);/);
  assert.ok(main.includes('6 * ReadPolicy.HOUR'));
  assert.ok(main.includes('requestConsentAndInitialize();'));
  assert.ok(main.includes('request != catalogRequest'));
  assert.ok(main.includes('catalog != null || !task.isSuccessful()'));
});

test('snapshot pages stay local and manual seed retries retain a working catalogue', () => {
  const main = source('MainActivity');
  assert.ok(main.includes('catalog.genre(genre)'));
  assert.ok(main.includes('snapshot.isSeed()') && main.includes('snapshot.isFresh()'));
  assert.match(main, /showSnapshot\(CatalogSnapshot snapshot\)[\s\S]*?loadGeneration\+\+[\s\S]*?homePage = genrePage = null/);
  assert.ok(main.includes('openShelf') && main.includes('restoreShelf = openShelf'));
  assert.ok(main.includes('searchPanel.setLocalOnly(true)'));
  assert.ok(!main.includes('page.supplement'));
  assert.ok(!main.includes('force && snapshot.isSeed()'));
  const accept = main.slice(main.indexOf('if (snapshot != null)'), main.indexOf('searchPanel.setLocalOnly(false)'));
  assert.doesNotMatch(accept, /loadVideos\(|loadCategories\(/);
});

test('complete local search discards stale results and never schedules remote lookups', () => {
  const panel = source('SearchPanel');
  assert.match(panel, /void setLocalOnly\(boolean [a-zA-Z]+\)[\s\S]*?session.next\(\)[\s\S]*?cached.clear\(\)[\s\S]*?remote = Collections.emptyList\(\)/);
  assert.match(panel, /if \(localOnly\)[\s\S]*?return;[\s\S]*?plan.initial\(submitted\)/);
  assert.ok(panel.includes('if (localOnly || cacheRead != null'));
  assert.ok(panel.includes('boolean preview = !localOnly'));
});

test('detail uses a complete snapshot for library links and related titles, including removals', () => {
  const detail = source('ActivityVideoDetail');
  assert.ok(detail.includes('snapshot.find(video.vid)'));
  assert.ok(detail.includes('SavedSource.choose(video, updated, true)'));
  assert.ok(!detail.includes('snapshot.isSeed()'), 'any active snapshot decides availability, including the APK seed');
  assert.ok(detail.includes('snapshot.genre(video.getCat_id())'));
  assert.match(detail, /private void startVideoPlayer\(\) \{\s*refreshSnapshot\(\);/);
  assert.ok(detail.includes('snapshot != null || isFinishing()'));
});

test('resume picks up snapshots published by another screen without stealing manual reloads', () => {
  const main = source('MainActivity');
  assert.ok(main.includes('if (manualRefresh) return;'));
  assert.ok(main.includes('CatalogSnapshot latest = CatalogStore.get(this).current()'));
  assert.ok(main.includes('latest != null && latest != catalog'));
  const detail = source('ActivityVideoDetail');
  assert.ok(detail.includes('state != null && CatalogStore.get(this).current() == null'));
  assert.match(detail, /boolean restore = SavedSource.needsRefresh\(\s*recovering \|\|/);
});
