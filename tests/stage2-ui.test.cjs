const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.join(__dirname, '../Restored_Kino/app/src/main');
const read = file => fs.readFileSync(path.join(root,file),'utf8');
const java = file => read('java/com/film/tube/'+file+'.java');
test('one main host, three accessible destinations and independent player', () => {
    const main=read('res/layout/activity_main.xml');
    assert.ok(main.includes('BottomNavigationView'));
    assert.ok(java('MainActivity').includes('FilmUi.applyInsets('));
    assert.ok(main.includes('catalog_refresh') && java('MainActivity').includes('isFromCache()')
        && java('MainActivity').includes('refreshNeeded'), 'cache requires a visible retry even for partial results');
    const menu = read('res/menu/film_navigation.xml');
    for (const key of ['nav_home','nav_search','nav_library']) assert.ok(menu.includes(key));
    assert.equal((menu.match(/<item /g)||[]).length,3);
    assert.ok(!read('AndroidManifest.xml').includes('.ActivitySearch'));
    assert.ok(java('MainActivity').includes('onBackPressedDispatcher') || java('MainActivity').includes('getOnBackPressedDispatcher'));
});
test('library is excluded from Android backups and device transfers', () => {
    const manifest = read('AndroidManifest.xml');
    assert.ok(manifest.includes('dataExtractionRules'));
    assert.equal((read('res/xml/film_extraction.xml').match(/film_tube_library.xml/g)||[]).length,2);
    assert.ok(read('res/xml/film_backup.xml').includes('film_tube_library.xml'));
});
test('compact search can scroll its heading and feedback away to reach results', () => {
    const layout = read('res/layout/panel_search.xml');
    assert.ok(layout.includes('appbar_scrolling_view_behavior'));
    assert.ok(layout.includes('scroll|enterAlways'));
    assert.ok(java('SearchPanel').includes('setExpanded(true'));
});
test('contrast of all three primary text roles on the dark surface', () => {
    const colors = read('res/values/colors.xml');
    function luminance(name) {
        const hex = colors.match(new RegExp('name="'+name+'">#([A-Fa-f0-9]{6})<'));
        assert.ok(hex, name);
        const [r,g,b]=hex[1].match(/../g).map(v=>parseInt(v,16)/255).map(v=>v<.04045?v/12.92:((v+.055)/1.055)**2.4);
        return .2126*r+.7152*g+.0722*b;
    }
    for(const role of ['film_text','film_muted','film_accent']) {
        assert.ok((luminance(role)+.05)/(luminance('film_surface')+.05) >=4.5,role);
    }
});
test('Russian and Ukrainian have the same interface strings and format arguments', () => {
   const keys = input => [...input.matchAll(/<string name="([^"]+)"[^>]*>(.*?)<\/string>/g)].map(m=>[m[1],m[2].match(/%[0-9$ds]+/g)||[]]).sort();
   for (const file of ['cinema','library','detail','search']) {
      assert.deepEqual(keys(read('res/values/'+file+'.xml')),keys(read('res/values-uk/'+file+'.xml')));
   }
});

test('phone has room for the first shelf labels at default font scale', () => {
    const xml = read('res/values/dimens.xml');
    const dp = key => Number(xml.match(new RegExp('name="'+key+'">([0-9]+)dp'))[1]);
    // 812dp portrait minus system bars (48), destinations (81), app bar (164),
    // shelf heading and margins (70) and the title/genre text (52).
    const artwork = dp('film_hero_height') + (dp('film_card_width') - 12) * 1.5;
    assert.ok(artwork <= 812 - 48 - 81 - 164 - 70 - 52, 'poster row pushes its text below the first viewport');
});
