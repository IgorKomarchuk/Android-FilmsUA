const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const java = name => fs.readFileSync(path.join(__dirname, '../Restored_Kino/app/src/main/java/com/film/tube', name + '.java'), 'utf8');

test('catalog adapters publish the new rows before dispatching incremental updates', () => {
  for (const name of ['MainActivity', 'SearchPanel', 'AdapterCategory', 'AdapterMainSection', 'AdapterVideo', 'AdapterRecommended']) {
    assert.doesNotMatch(java(name), /notifyDataSetChanged\s*\(/, name);
  }
  const rows = java('AdapterRows');
  assert.match(rows, /DiffUtil\.calculateDiff[\s\S]*items\.clear\(\)[\s\S]*items\.addAll\(next\)[\s\S]*dispatchUpdatesTo\(adapter\)/);
  for (const name of ['AdapterCategory', 'AdapterMainSection', 'AdapterVideo', 'AdapterRecommended']) {
    assert.ok(java(name).includes('AdapterRows.replace('), name);
  }
});

test('selection, bookmarks and replacement film data survive partial list updates', () => {
  const category = java('AdapterCategory');
  assert.ok(category.includes('previous.equals(id) || selected.equals(id)'));
  assert.ok(category.includes('notifyItemChanged(i)'));
  const home = java('AdapterMainSection');
  assert.ok(home.includes('if (before instanceof Video) return false;'), 'refresh the bookmark on returning from details');
  assert.ok(home.includes('oldSection == previousRecent') && home.includes('newSection == recent'));
  const video = java('AdapterVideo');
  assert.ok(video.includes('new ArrayList<>(items)'), 'retain the previous page while the caller appends or clears');
  assert.ok(video.includes('before == after'), 'a fresh document with the same ID must replace the existing click target');
  assert.ok(java('MainActivity').includes('genreVideos.submit(filtered)'));
  assert.ok(java('SearchPanel').includes('adapter.submit(results)'));
});

test('the home list reuses its shelf holder before restoring horizontal scroll on history changes', () => {
  const activity = java('MainActivity');
  const setup = activity.slice(activity.indexOf('recyclerView = findViewById(R.id.recycler_view)'),
    activity.indexOf('recyclerView.setAdapter('));
  assert.ok(setup.includes('recyclerView.getItemAnimator()'));
  assert.ok(setup.includes('instanceof SimpleItemAnimator'));
  assert.ok(setup.includes('.setSupportsChangeAnimations(false)'));
  assert.equal(activity.match(/setSupportsChangeAnimations/g).length, 1);
  assert.match(java('AdapterMainSection'), /void bind\(Section section\)[\s\S]*?remember\(\);[\s\S]*?list\.setAdapter[\s\S]*?manager\.onRestoreInstanceState/);
});
