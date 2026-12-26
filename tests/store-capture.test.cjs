const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

test('the store capture runner only ships in the instrumentation source set', () => {
    const src = path.resolve(__dirname, '../Restored_Kino/app/src');
    const runners = fs.readdirSync(src, { recursive: true })
        .filter(file => path.basename(file) === 'StoreCaptureTest.java');
    assert.deepEqual(runners, [path.join('androidTest', 'java', 'com', 'film', 'tube', 'StoreCaptureTest.java')]);
});

test('the test poster server and example catalogue stay out of the Android app', () => {
    const main = path.resolve(__dirname, '../Restored_Kino/app/src/main');
    for (const file of fs.readdirSync(main, { recursive: true })) {
        if (!/\.(java|kt|xml|json)$/.test(file)) continue;
        const content = fs.readFileSync(path.join(main, file), 'utf8');
        assert.doesNotMatch(content, /127\.0\.0\.1:8765|store-fixture-/, file);
    }
});

test('store images use decoded artwork and the actual app window at Play size', () => {
    const code = fs.readFileSync(path.resolve(__dirname, '../Restored_Kino/app/src/androidTest/java/com/film/tube/StoreCaptureTest.java'),'utf8');
    assert.match(code, /PixelCopy\.request\(activity\.getWindow\(\)/);
    assert.ok(code.includes('loadedPosters(root) >= 2'));
    assert.ok(code.includes('1080') && code.includes('1920'));
    assert.ok(!code.includes('createScaledBitmap'));
});
