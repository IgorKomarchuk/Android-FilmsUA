const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

// Run the actual editor/scan handlers with local DOM fields and an in-memory
// Firestore boundary. Leave all imports and Firebase configuration unexecuted.
const source = readFileSync(join(__dirname, '../admin_panel/public/js/app.js'), 'utf8');
const body = source.slice(source.indexOf('// --- STATE MANAGEMENT ---'));

function panel({ existing = {}, docs = [], writeBarrier, readMovie, categories = [], beforeRead } = {}) {
    const writes = [];
    const alerts = [];
    const elements = {};
    const rows = [];
    const reads = [];
    let authChange, now = 1;
    const track = key => { reads.push(key); return beforeRead?.(key); };
    const field = id => elements[id] ??= {
        classList: { add() { this.active = true; }, remove() { this.active = false; } },
        addEventListener(key, fn) { this[key] = fn; }, getContext() {}, appendChild: row => rows.push(row),
        value: '',
    };
    const context = {
        document: { getElementById: field, querySelectorAll: () => [], createElement: () => ({}) },
        onAuthStateChanged(auth, listener) { authChange = listener; }, auth: {}, db: {}, URL, console,
        Chart: class {}, Date: class extends Date { static now() { return now; } },
        getCountFromServer: async name => {
            await track('count:' + name);
            return { data: () => ({ count: name === 'movies' ? docs.length : categories.length }) };
        },
        confirm: () => true, alert: message => alerts.push(message),
        collection: (db, path) => path, doc: (db, path, id) => id,
        getDoc: readMovie ?? (async id => {
            if (id === 'config') await track('settings');
            return { exists: () => true, data: () => existing };
        }),
        setDoc: async (id, data) => writes.push({ op: 'set', id, data }),
        addDoc: async (path, data) => { writes.push({ op: 'add', path, data }); await writeBarrier; },
        updateDoc: async (id, data) => { writes.push({ op: 'update', id, data }); await writeBarrier; },
        deleteDoc: async id => writes.push({ op: 'delete', id }),
        Image: class { set src(url) { this.onerror(); } },
        limit: count => ({ count }), orderBy: () => ({}), documentId: () => 'id',
        startAfter: doc => ({ after: docs.indexOf(doc) + 1 }),
        query: (path, ...constraints) => Object.assign({}, ...constraints),
        getDocs: async query => {
            if (query === 'categories') {
                await track(query);
                return { docs: categories, forEach: fn => categories.forEach(fn) };
            }
            const { count, after = 0 } = query;
            await track('movies:' + after + ':' + count);
            return { docs: docs.slice(after, count ? after + count : undefined) };
        },
    };
    vm.runInNewContext(body + '\nthis.handlers = { state, openMovieEditor, handleSaveMovie, runCleanerLocal, renderMoviesList, closeModal, refreshCategories, navigateTo, handleDeleteMovie };', context);
    const { state, openMovieEditor, handleSaveMovie, runCleanerLocal } = context.handlers;
    state.user = { email: 'admin@example.invalid' };
    state.categories = [{ id: '42', name: 'Кино' }];
    async function save(url, title = '  Ёлки    ЁЛКИ  Е\u0308жик   И\u0306  ') {
        field('edit-title').value = title;
        field('edit-url').value = url;
        field('edit-cat').value ||= '42';
        field('edit-desc').value = 'Описание';
        await handleSaveMovie({ preventDefault() {} });
    }
    return {
        state, reads, authChange, navigate: context.handlers.navigateTo, remove: context.handlers.handleDeleteMovie,
        advance: ms => { now += ms; },
        writes, field, alerts, openMovieEditor, save, runCleanerLocal, rows, renderList: context.handlers.renderMoviesList, close: context.handlers.closeModal, refresh: context.handlers.refreshCategories };
}

test('create writes consistent aliases, searchable Unicode words and a YouTube source', async () => {
    const ui = panel();
    await ui.save('  https://www.youtube.com/watch?list=1&v=aB9-_123456&t=10  ');
    assert.equal(ui.writes.length, 1);
    const { path, data } = ui.writes[0];
    assert.equal(path, 'movies');
    assert.equal(data.video_title, 'Ёлки    ЁЛКИ  Е\u0308жик   И\u0306');
    assert.equal(data.title, data.video_title);
    assert.equal(data.search_title, 'елки елки ежик й');
    assert.deepEqual([...data.search_terms], ['елки', 'ежик', 'й']);
    assert.equal(data.url, 'https://www.youtube.com/watch?list=1&v=aB9-_123456&t=10');
    assert.equal(data.video_url, data.url);
    assert.equal(data.video_id, 'aB9-_123456');
    assert.equal(data.type, 'youtube');
    assert.equal(data.video_type, 'youtube');
    assert.equal(data.cat_id, '42');
    assert.equal(data.category_name, 'Кино');
    assert.equal(data.video_description, 'Описание');
    assert.ok(Number.isFinite(Date.parse(data.date_time)));
});

test('YouTube forms yield the exact video ID and a matching thumbnail', async () => {
    for (const address of [
        'youtu.be/aB9-_123456?t=50', 'youtube.com/shorts/aB9-_123456/',
        'm.youtube.com/watch?v=aB9-_123456', 'youtube.com/live/aB9-_123456',
        'music.youtube.com/watch?v=aB9-_123456', 'www.youtube.com/v/aB9-_123456',
        'www.youtube-nocookie.com/embed/aB9-_123456?start=20',
    ]) {
        const ui = panel();
        await ui.save('https://' + address);
        const data = ui.writes[0].data;
        assert.equal(data.video_id, 'aB9-_123456', address);
        assert.equal(data.video_thumbnail, 'https://img.youtube.com/vi/aB9-_123456/hqdefault.jpg');
    }
});

test('blank titles and malformed or ambiguous sources never reach a write', async () => {
    for (const url of [
        '', 'javascript:alert(1)', 'ftp://example.org/a', 'https:///bad', 'https://',
        'https://name:pass@example.org/movie', 'https://youtube.com/playlist?list=1',
        'https://youtu.be/aB9-_12345', 'https://www.youtube.com/watch?v=123456789012',
        'https://www.youtube.com/watch?v=12345.78901', 'https://youtube.com/watch?v=12345678901&v=23456789012',
        'https://www.youtube.com/shorts/aB9-_123456/trailer', 'https://youtube.com.evil.test/watch?v=12345678901',
    ]) {
        const ui = panel();
        await ui.save(url);
        assert.equal(ui.writes.length, 0, url);
        assert.ok(ui.alerts.length > 0);
        assert.equal(ui.field('save-modal').disabled, false);
    }
    const blank = panel();
    await blank.save('https://media.example/test.mp4', '   ');
    assert.equal(blank.writes.length, 0);
});

test('legacy form values are preserved literally, including quotes and HTML-like text', async () => {
    const ui = panel({ existing: {
        title: 'А "Б" <в>', video_title: '  ', url: 'https://media.example/f.mp4?x=1&y=2',
        thumbnail: 'https://cdn.example/art.jpg', description: '</textarea> текст', cat_id: 42,
    } });
    await ui.openMovieEditor('film1');
    assert.equal(ui.field('edit-title').value, 'А "Б" <в>');
    assert.equal(ui.field('edit-url').value, 'https://media.example/f.mp4?x=1&y=2');
    assert.equal(ui.field('edit-desc').value, '</textarea> текст');
    assert.equal(ui.field('edit-thumb').value, 'https://cdn.example/art.jpg');
    assert.equal(ui.field('edit-cat').value, '42');
    const idOnly = panel({ existing: { video_id: 'aB9-_123456', type: 'youtube' } });
    await idOnly.openMovieEditor('film2');
    assert.equal(idOnly.field('edit-url').value, 'https://www.youtube.com/watch?v=aB9-_123456');
});

test('changing YouTube to direct patches only editable fields and clears stale ID and automatic cover', async () => {
    for (const url of ['https://stream.example/watch?sig=a%2Bb', 'http://cdn.example/show.m3u8']) {
        const existing = {
            video_id: 'aB9-_123456', video_type: 'youtube', date_time: '2021-01-01',
            video_url: 'https://youtu.be/aB9-_123456', views: 100,
            video_thumbnail: 'https://img.youtube.com/vi/aB9-_123456/hqdefault.jpg',
        };
        const ui = panel({ existing });
        await ui.openMovieEditor('film1');
        await ui.save(url, 'Новый фильм');
        assert.equal(ui.writes.length, 1);
        const { op, id, data } = ui.writes[0];
        assert.equal(op, 'update');
        assert.equal(id, 'film1');
        assert.equal(data.url, url);
        assert.equal(data.video_url, url);
        assert.equal(data.type, 'direct');
        assert.equal(data.video_type, 'direct');
        assert.equal(data.video_id, '');
        assert.equal(data.video_thumbnail, '');
        assert.equal(data.thumbnail, '');
        assert.equal(data.search_title, 'новый фильм');
        assert.equal('date_time' in data, false);
        assert.equal('views' in data, false);
    }
});

test('manual scan is report-only even on unavailable images and malformed records', async () => {
    const ui = panel({ docs: [
        { id: 'ok', data: () => ({ url: 'https://youtu.be/aB9-_123456' }) },
        { id: 'bad', data: () => ({ video_url: 'invalid' }) },
    ] });
    await ui.runCleanerLocal();
    assert.deepEqual(ui.writes, []);
    assert.match(ui.alerts[0], /2.*1/s);
    assert.ok(ui.alerts[0].includes('bad'));
    assert.ok(!ui.alerts[0].includes('ok'));
});

test('legacy YouTube raw IDs and null placeholders render as usable sources', async () => {
    for (const existing of [
        { video_url: 'aB9-_123456', type: 'youtube' },
        { video_url: 'null', type: 'YouTube', video_id: 'aB9-_123456' },
        { video_url: 'null', url: 'https://www.youtube.com/watch?v=aB9-_123456' },
    ]) {
        const ui = panel({ existing });
        await ui.openMovieEditor('film1');
        assert.equal(ui.field('edit-url').value, 'https://www.youtube.com/watch?v=aB9-_123456');
    }
    for (const type of ['direct', 'DIRECT', 'other']) {
        const ui = panel({ existing: { type, video_id: 'aB9-_123456' } });
        await ui.openMovieEditor('film1');
        assert.equal(ui.field('edit-url').value, '');
    }
});

test('rejects URLs the Android URI parser cannot resolve as the same movie', async () => {
    for (const url of [
        'https://youtube.com/watch?v=%61B9-_123456',
        'https://youtube.com/watch/?v=aB9-_123456',
        'https://youtube.com./watch?v=aB9-_123456',
        'https://youtube.com/blog/../watch?v=aB9-_123456',
        'https://stream.bad_host.example/a.mp4', 'https://cdn.example/video.mp4?s=%aa%z',
        'https://@youtu.be/aB9-_123456',
    ]) {
        const ui = panel();
        await ui.save(url);
        assert.equal(ui.writes.length, 0, url);
    }
});

test('manual scan reads one confirmed page, resumes without rereading the lookahead and flags partial coverage', async () => {
    for (const count of [100, 101, 2001]) {
        const docs = Array.from({ length: count }, (_, index) => ({
            id: 'item-' + index,
            data: () => ({ url: index >= 99 ? 'invalid' : 'https://media.example/film.mp4' }),
        }));
        const ui = panel({ docs });
        await ui.runCleanerLocal();
        assert.deepEqual(ui.reads, ['movies:0:101']);
        assert.ok(ui.alerts[0].includes('item-99'));
        assert.equal(ui.alerts[0].includes('часть'), count > 100);
        if (count > 100) {
            await ui.runCleanerLocal();
            assert.equal(ui.reads[1], 'movies:101:100');
            assert.ok(ui.alerts[1].includes('item-100'));
            assert.ok(!ui.alerts[1].includes('item-99'));
            assert.equal(ui.alerts[1].includes('часть'), count === 2001);
        }
        assert.equal(ui.writes.length, 0);
    }
});

test('manual checks coalesce rapid clicks and ignore results arriving after logout', async () => {
    const gate = deferred();
    const ui = panel({ docs: [{ id: 'private-record', data: () => ({}) }], beforeRead: () => gate.promise });
    const first = ui.runCleanerLocal();
    const second = ui.runCleanerLocal();
    await ui.authChange(null);
    gate.resolve();
    await Promise.all([first, second]);
    assert.equal(ui.reads.length, 1);
    assert.deepEqual(ui.alerts, []);
});

test('repeated navigation shares inflight loads, categories supply their own count and search stays local', async () => {
    const ui = panel({
        categories: [{ id: '42', data: () => ({ name: 'Кино' }) }],
        docs: Array.from({ length: 60 }, (_, i) => ({ id: String(i), data: () => ({ title: 'Ёжик ' + i }) })),
    });
    await ui.authChange({ email: 'test@example.invalid' });
    await ui.navigate('dashboard');
    assert.match(ui.field('content-loader').innerHTML, /<h3>1<\/h3>/);
    await ui.navigate('categories');
    await Promise.all([ui.navigate('movies'), ui.navigate('movies')]);
    await ui.navigate('movies');
    assert.equal(ui.state.movies.length, 50);
    ui.field('movie-search').input({ target: { value: 'ежик 43' } });
    assert.match(ui.rows.at(-1).innerHTML, /Ёжик 43/);
    assert.deepEqual(ui.reads.sort(), ['categories', 'count:movies', 'movies:0:50']);
    await ui.field('refresh-page').click();
    assert.equal(ui.reads.filter(value => value.startsWith('movies:')).length, 2);
    ui.advance(61000);
    await ui.navigate('movies');
    assert.equal(ui.reads.filter(value => value.startsWith('movies:')).length, 3);
});

test('successful movie changes invalidate the list, counts and any manual continuation', async () => {
    const docs = Array.from({ length: 120 }, (_, i) => ({ id: String(i), data: () => ({ title: 'Before' }) }));
    const ui = panel({ docs, categories: [{ id: '42', data: () => ({ name: 'Кино' }) }] });
    await ui.authChange({ email: 'test@example.invalid' });
    await ui.runCleanerLocal();
    await ui.navigate('movies');
    await ui.openMovieEditor();
    await ui.save('https://media.example/film.mp4');
    await ui.navigate('dashboard');
    await ui.runCleanerLocal();
    await ui.navigate('movies');
    await ui.remove('42');
    await ui.navigate('dashboard');
    assert.equal(ui.reads.filter(value => value === 'movies:0:101').length, 2);
    assert.equal(ui.reads.filter(value => value === 'movies:0:50').length, 3);
    assert.equal(ui.reads.filter(value => value === 'count:movies').length, 3);
});

test('a late movie list cannot repopulate state after logout and a different login', async () => {
    const gate = deferred();
    const ui = panel({
        docs: [{ id: 'private', data: () => ({ title: 'Old' }) }],
        beforeRead: key => key.startsWith('movies:') ? gate.promise : undefined,
    });
    await ui.authChange({ email: 'one@example.invalid' });
    const previous = ui.navigate('movies');
    await new Promise(resolve => setImmediate(resolve));
    await ui.authChange(null);
    const afterLogout = ui.field('content-loader').innerHTML;
    await ui.authChange({ email: 'two@example.invalid' });
    gate.resolve();
    await previous;
    assert.equal(afterLogout, '');
    assert.equal(ui.state.movies.length, 0);
    assert.equal(ui.reads.filter(key => key === 'categories').length, 2);
    assert.equal(ui.reads.filter(key => key === 'count:movies').length, 2);
});

test('quota errors stay visible, stop repeated reads, and allow a later recovery', async () => {
    let blocked = true;
    const ui = panel({ beforeRead(key) {
        if (blocked && key.startsWith('movies:')) throw Object.assign(new Error('Quota exceeded'), { code: 'resource-exhausted' });
    } });
    await ui.navigate('movies');
    await ui.navigate('movies');
    assert.equal(ui.reads.filter(key => key.startsWith('movies:')).length, 1);
    assert.match(ui.field('content-loader').innerHTML, /квот/i);
    blocked = false;
    ui.advance(61000);
    await ui.navigate('movies');
    assert.equal(ui.reads.filter(key => key.startsWith('movies:')).length, 2);
    assert.match(ui.field('content-loader').innerHTML, /movies-tbody/);
});

test('settings cache clears after save, and late settings cannot replace another account’s dashboard', async () => {
    const gate = deferred();
    let pending = false;
    const ui = panel({ beforeRead: key => key === 'settings' && pending ? gate.promise : undefined });
    await ui.navigate('settings');
    await ui.navigate('settings');
    assert.equal(ui.reads.filter(value => value === 'settings').length, 1);
    await ui.field('settings-form').onsubmit({ preventDefault() {} });
    await ui.navigate('settings');
    assert.equal(ui.reads.filter(value => value === 'settings').length, 2);
    assert.equal(ui.writes[0].id, 'config');
    pending = true;
    ui.advance(61000);
    const prev = ui.navigate('settings');
    await new Promise(resolve => setImmediate(resolve));
    await ui.authChange({ email: 'second@example.invalid' });
    gate.resolve();
    await prev;
    assert.doesNotMatch(ui.field('content-loader').innerHTML, /settings-form/);
    await ui.navigate('settings');
    assert.equal(ui.reads.filter(value => value === 'settings').length, 4);
});

test('movie rows load the cover placeholder under /admin/ and keep the real document id', async () => {
    const ui = panel({ docs: [{
        id: 'real-id',
        data: () => ({ id: 'stale-id', title: '<b>Title</b>', url: 'https://media.example/film.mp4' }),
    }] });
    await ui.renderList();
    const row = ui.rows[0].innerHTML;
    const image = row.match(/<img src="([^"]*)"/)[1];
    assert.equal(new URL(image, 'https://example.test/admin/').pathname, '/assets/placeholder.png');
    assert.ok(row.includes('data-id="real-id"'));
    assert.ok(row.includes('&lt;b&gt;Title&lt;/b&gt;'));
});

function deferred() {
    let resolve;
    const promise = new Promise(done => { resolve = done; });
    return { promise, resolve };
}

test('finishing a save behind a reopened editor refreshes search without closing the new editor', async () => {
    const gate = deferred();
    const docs = [{ id: 'existing', data: () => ({ title: 'Original' }) }];
    const ui = panel({ docs, categories: [{ id: '42', data: () => ({ name: 'Кино' }) }], writeBarrier: gate.promise });
    await ui.navigate('movies');
    await ui.openMovieEditor();
    const pending = ui.save('https://media.example/test.mp4');
    ui.close();
    await ui.openMovieEditor();
    docs.push({ id: 'created', data: () => ({ title: 'Новый фильм' }) });
    gate.resolve();
    await pending;
    ui.field('movie-search').input({ target: { value: 'Новый' } });
    assert.match(ui.rows.at(-1).innerHTML, /Новый фильм/);
    assert.equal(ui.field('modal-overlay').classList.active, true);
    assert.equal(ui.field('save-modal').disabled, false);
});

test('a pending create cannot close another new movie form', async () => {
    const write = deferred();
    const ui = panel({ writeBarrier: write.promise });
    await ui.openMovieEditor();
    const previous = ui.save('https://media.example/film.mp4');
    ui.close();
    await ui.openMovieEditor();
    write.resolve();
    await previous;
    assert.equal(ui.field('modal-overlay').classList.active, true);
    assert.equal(ui.field('save-modal').disabled, false);
});

test('a late save cannot enable another editor before its record loads', async () => {
    const write = deferred();
    const read = deferred();
    const ui = panel({ writeBarrier: write.promise, readMovie: () => read.promise });
    await ui.openMovieEditor();
    const previous = ui.save('https://media.example/film.mp4');
    ui.close();
    const loading = ui.openMovieEditor('film2');
    write.resolve();
    await previous;
    assert.equal(ui.field('save-modal').disabled, true);
    read.resolve({ exists: () => true, data: () => ({ title: 'Film 2' }) });
    await loading;
    assert.equal(ui.field('edit-title').value, 'Film 2');
    assert.equal(ui.field('save-modal').disabled, false);
});

test('a stale read cannot overwrite a reopened editor for the same document', async () => {
    const first = deferred();
    const second = deferred();
    const reads = [first, second];
    const ui = panel({ readMovie: () => reads.shift().promise });
    const oldRead = ui.openMovieEditor('film1');
    ui.close();
    const newRead = ui.openMovieEditor('film1');
    second.resolve({ exists: () => true, data: () => ({ title: 'Fresh' }) });
    await newRead;
    first.resolve({ exists: () => true, data: () => ({ title: 'Stale' }) });
    await oldRead;
    assert.equal(ui.field('edit-title').value, 'Fresh');
});

test('manual scan accepts legacy ID-only movies and flags ambiguous watch queries', async () => {
    const ui = panel({ docs: [
        { id: 'legacy', data: () => ({ video_id: 'aB9-_123456', type: 'youtube' }) },
        { id: 'legacy2', data: () => ({ video_id: 'aB9-_123456', video_url: 'null' }) },
        { id: 'ambiguous', data: () => ({ url: 'https://youtube.com/watch?v=01234567890&v=12345678901' }) },
    ] });
    await ui.runCleanerLocal();
    assert.equal(ui.writes.length, 0);
    assert.ok(ui.alerts[0].includes('ambiguous'));
    assert.ok(!ui.alerts[0].includes('legacy'));
});

test('old category document IDs and numeric cid select and save the Android category key', async () => {
    for (const [cid, oldId, expected] of [[7, 'abc', '7'], [7, 7, '7'], [0, 'abc', 'abc'], ['', 'abc', 'abc']]) {
        const existing = { cat_id: oldId, title: 'История', date: '2020-01-02', url: 'https://media.example/film.mp4' };
        const ui = panel({
            existing, docs: [{ id: 'film', data: () => existing }],
            categories: [{ id: 'abc', data: () => ({ cid, id: 'wrong', title: 'Драма' }) }],
        });
        await ui.refresh();
        await ui.renderList();
        assert.ok(ui.rows[0].innerHTML.includes('Драма'));
        await ui.openMovieEditor('film');
        assert.equal(ui.field('edit-cat').value, expected);
        assert.ok(ui.field('modal-form-content').innerHTML.includes('value="' + expected + '"'));
        await ui.save(existing.url, existing.title);
        assert.equal(ui.writes.length, 1);
        const patch = ui.writes[0].data;
        assert.equal(patch.cat_id, expected);
        assert.equal(patch.category_name, 'Драма');
        assert.equal('date' in patch, false);
        assert.equal('date_time' in patch, false);
    }
});
