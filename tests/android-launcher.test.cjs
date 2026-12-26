const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const main = path.join(__dirname, '../Restored_Kino/app/src/main');
const resource = name => path.join(main, 'res', name);

test('launcher retains a legacy icon at each density without redundant round copies', () => {
  const manifest = fs.readFileSync(path.join(main, 'AndroidManifest.xml'), 'utf8');
  assert.match(manifest, /android:icon="@mipmap\/ic_launcher"/);
  assert.doesNotMatch(manifest, /android:roundIcon="@mipmap\/ic_launcher_round"/);
  for (const density of ['mdpi', 'hdpi', 'xhdpi', 'xxhdpi', 'xxxhdpi']) {
    const icon = fs.readFileSync(resource('mipmap-' + density + '/ic_launcher.png'));
    assert.equal(icon.toString('hex', 0, 8), '89504e470d0a1a0a');
    const round = resource('mipmap-' + density + '/ic_launcher_round.png');
    if (fs.existsSync(round)) assert.ok(!icon.equals(fs.readFileSync(round)), density);
  }
});

test('each adaptive launcher icon supplies its play symbol as the themed mask', () => {
  const directory = resource('mipmap-anydpi-v26');
  const icons = fs.readdirSync(directory).filter(file => /^ic_launcher(_round)?\.xml$/.test(file));
  assert.ok(icons.includes('ic_launcher.xml'));
  for (const file of icons) {
    const xml = fs.readFileSync(path.join(directory, file), 'utf8');
    assert.match(xml, /<background\s+android:drawable="@drawable\/ic_launcher_background"/);
    assert.match(xml, /<foreground\s+android:drawable="@drawable\/ic_launcher_foreground"/);
    assert.match(xml, /<monochrome\s+android:drawable="@drawable\/ic_launcher_foreground"/);
  }
});
