const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../functions/index.js'), 'utf8');

function appAdsService(config) {
    let now = 0;
    const reads = [];
    const db = {
        collection(path) {
            assert.equal(path, 'settings');
            return { doc: id => ({ async get() {
                assert.equal(id, 'config');
                reads.push(id);
                const value = config();
                return { exists: !!value, data: () => value };
            } }) };
        },
    };
    const modules = {
        'firebase-admin': { initializeApp() {}, firestore: () => db },
        'firebase-functions': {
            pubsub: { schedule: () => ({ timeZone: () => ({ onRun() {} }) }) },
            https: { onRequest: handler => handler },
        },
    };
    const context = {
        exports: {}, URL, require: id => modules[id], console: { error() {} },
        Date: class extends Date { static now() { return now; } },
    };
    vm.runInNewContext(source, context);
    async function request() {
        const res = {
            set() {},
            status(code) { this.statusCode = code; return this; },
            send(body) { this.body = body; },
        };
        await context.exports.appAdsTxt({ method: 'GET' }, res);
        return res;
    }
    return { request, reads, advance: ms => { now += ms; } };
}

test('direct app-ads requests share one settings read and refresh public text after expiry', async () => {
    let content = 'example.com, id-a, DIRECT';
    const service = appAdsService(() => ({ app_ads_txt: content, privateSetting: 'private' }));
    const replies = await Promise.all([service.request(), service.request(), service.request()]);
    for (const reply of replies) {
        assert.equal(reply.statusCode, 200);
        assert.equal(reply.body, content);
    }
    assert.equal(service.reads.length, 1);
    content = 'example.com, id-b, DIRECT';
    assert.equal((await service.request()).body, 'example.com, id-a, DIRECT');
    service.advance(61000);
    assert.equal((await service.request()).body, content);
    assert.equal(service.reads.length, 2);
});

test('direct app-ads errors and missing config are bounded, distinguishable and recover without polling', async () => {
    let offline = true;
    const service = appAdsService(() => {
        if (offline) throw new Error('offline');
        return null;
    });
    assert.equal((await service.request()).statusCode, 500);
    assert.equal((await service.request()).statusCode, 500);
    assert.equal(service.reads.length, 1);
    offline = false;
    service.advance(61000);
    assert.equal((await service.request()).statusCode, 404);
    assert.equal((await service.request()).statusCode, 404);
    assert.equal(service.reads.length, 2);
});
