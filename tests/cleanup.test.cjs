const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../functions/index.js'), 'utf8');

function scheduler(records, { imageStatus = 200, failPage, pivot = "A" } = {}) {
    let projection;
    const docs = records.map((data, index) => ({
        id: 'film-' + index, ref: 'film-' + index, data: () => projection
            ? Object.fromEntries(projection.filter(key => key in data).map(key => [key, data[key]]))
            : data,
    })).sort((a, b) => a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
    const requests = [], writes = [], reads = [], reports = [];
    const db = {
        collection(path) {
            assert.equal(path, 'movies');
            const split = value => docs.filter(d => d.id < value).length;
            function range(after = 0, before = docs.length, count) {
                return {
                    doc: () => ({ id: pivot }),
                    orderBy() { return this; },
                    select(...fields) { projection = fields; return this; },
                    limit: n => range(after, before, n),
                    startAfter: cursor => range(docs.indexOf(cursor) + 1, before, count),
                    startAt: id => range(split(id), before, count),
                    endBefore: id => range(after, split(id), count),
                    async get() {
                        const page = docs.slice(after, Math.min(before, after + count));
                        reads.push({ after, count, ids: page.map(doc => doc.id) });
                        if (reads.length === failPage) throw new Error('offline');
                        if (reads.length > 100) throw new Error('unbounded scan');
                        return { docs: page };
                    },
                };
            }
            return range();
        },
        batch: () => ({
            delete: ref => writes.push(ref),
            commit: async () => {},
        }),
    };
    const functions = {
        pubsub: { schedule: () => ({ timeZone: () => ({ onRun: handler => handler }) }) },
        https: { onRequest: handler => handler },
    };
    const admin = {
        initializeApp() {},
        firestore: Object.assign(() => db, { FieldPath: { documentId: () => 'id' } }),
    };
    const https = {
        get(url, callback) {
            requests.push(url);
            if (imageStatus) callback({ statusCode: imageStatus });
            return { on: (event, handler) => { if (!imageStatus) handler(new Error('timeout')); } };
        },
    };
    const modules = { 'firebase-functions': functions, 'firebase-admin': admin, https };
    const context = {
        exports: {}, URL, require: id => modules[id],
        console: { log: (...args) => reports.push(args), error() {} },
    };
    vm.runInNewContext(source, context);
    return { run: context.exports.cleanupDeadMovies, requests, writes, reads, reports };
}

test('thumbnail status, timeouts and bad sources cannot delete any movies', async () => {
    for (const imageStatus of [0, 404, 429, 500, 200]) {
        const scan = scheduler([
            { video_url: 'https://youtu.be/aB9-_123456' },
            { url: 'invalid' }, {}, { video_url: 3 },
        ], { imageStatus });
        await scan.run();
        assert.equal(scan.writes.length, 0);
        assert.deepEqual(scan.requests, []);
        const report = scan.reports.at(-1).at(-1);
        assert.equal(report.scanned, 4);
        assert.equal(report.needsReview, 3);
        assert.deepEqual([...report.sampleIds], ['film-1', 'film-2', 'film-3']);
        assert.equal(report.truncated, false);
    }
});

test('monthly report wraps at the end, handles legacy URLs and never logs titles or stream tokens', async () => {
    const records = Array.from({ length: 65 }, () => ({
        title: 'Private title', video_url: '  ', url: 'https://media.example/video.mp4?token=private',
    }));
    records[25] = { video_url: 'javascript:invalid' };
    const scan = scheduler(records, { pivot: 'film-60' });
    await scan.run();
    assert.equal(scan.reads.length, 2);
    assert.equal(scan.reads[0].ids[0], "film-60");
    assert.equal(new Set(scan.reads.flatMap(r => r.ids)).size, 65);
    assert.ok(scan.reads.every(page => page.count > 0 && page.count <= 250));
    const report = scan.reports.at(-1).at(-1);
    assert.equal(report.scanned, 65);
    assert.equal(report.needsReview, 1);
    assert.deepEqual([...report.sampleIds], ['film-25']);
    assert.doesNotMatch(JSON.stringify(scan.reports), /private/i);
});

test('an interrupted page propagates failure without reporting success or writing', async () => {
    const scan = scheduler(Array(300).fill({}), { failPage: 2, pivot: 'film-99' });
    await assert.rejects(scan.run(), /offline/);
    assert.equal(scan.writes.length, 0);
    assert.equal(scan.reports.length, 0);
});

test('monthly audit samples at most 101 documents from a changing ID pivot without offset reads', async () => {
    for (const pivot of ['A', 'film-250', 'film-9999', 'z']) {
        const scan = scheduler(Array(10001).fill({}), { pivot });
        await scan.run();
        const ids = scan.reads.flatMap(r => r.ids);
        assert.equal(ids.length, 101);
        assert.equal(new Set(ids).size, 101);
        assert.equal(ids[0], pivot.startsWith('film') ? pivot : 'film-0');
        assert.equal(scan.writes.length, 0);
        const report = scan.reports.at(-1).at(-1);
        assert.equal(report.scanned, 100);
        assert.equal(report.needsReview, 100);
        assert.equal(report.sampleIds.length, 20);
        assert.equal(report.truncated, true);
        assert.match(scan.reports.at(-1)[0], /sample/i);
    }
});

test('monthly audit reports precise coverage when the final page is exactly full', async () => {
    const scan = scheduler(Array(100).fill({ url: 'https://cdn.example/show.m3u8' }));
    await scan.run();
    const report = scan.reports.at(-1).at(-1);
    assert.equal(report.scanned, 100);
    assert.equal(report.truncated, false);
    assert.equal(report.needsReview, 0);
});

test('monthly scan recognizes legacy YouTube IDs and flags ambiguous or unsupported sources', async () => {
    const scan = scheduler([
        { video_id: 'aB9-_123456', type: 'youtube' },
        { video_id: 'aB9-_123456', video_url: 'null' },
        { video_url: 'aB9-_123456', video_type: 'YouTube' },
        { video_id: 'aB9-_123456', type: 'direct' },
        { video_id: 'aB9-_123456', video_type: 'direct' },
        { video_id: 'wrong-id', type: 'youtube' },
        { url: 'https://youtube.com/watch?v=01234567890&v=12345678901' },
        { url: 'https://youtube.com/watch?v=aB9-_123456' },
    ]);
    await scan.run();
    assert.equal(scan.writes.length, 0);
    const report = scan.reports.at(-1).at(-1);
    assert.equal(report.needsReview, 4);
    assert.deepEqual([...report.sampleIds], ['film-3', 'film-4', 'film-5', 'film-6']);
});
