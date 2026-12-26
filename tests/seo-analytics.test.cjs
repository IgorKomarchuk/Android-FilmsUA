// Exercise the real analytics queue without loading a remote Google tag.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { runInNewContext } = require('node:vm');

const script = join(__dirname, '../admin_panel/public/js/landing.js');
function observe(hostname) {
    const requests = [];
    const handlers = {};
    const window = { location: { hostname } };
    const document = {
        createElement(tagName) { return { tagName }; },
        head: { append(element) { requests.push(element.src); } },
        addEventListener(name, handler) { handlers[name] = handler; }
    };
    runInNewContext(readFileSync(script, 'utf8'), { window, document });
    return {
        requests,
        events: () => JSON.parse(JSON.stringify((window.dataLayer || []).map(args => Array.from(args)))),
        click(link) { handlers.click({ target: { closest: () => link } }); }
    };
}

test('local previews never initialize remote measurement', () => {
    for (const hostname of ['localhost', '127.0.0.1', '::1']) {
        const preview = observe(hostname);
        assert.deepEqual(preview.requests, []);
        assert.deepEqual(preview.events(), []);
    }
});

test('hosted pages queue one Google configuration and the original language and store events', () => {
    const page = observe('ma-films.web.app');
    assert.equal(page.requests.length, 1);
    const tag = new URL(page.requests[0]);
    assert.equal(tag.origin, 'https://www.googletagmanager.com');
    assert.ok(tag.searchParams.get('id')?.startsWith('G-'));
    assert.deepEqual(page.events().filter(e => e[0] === 'config'), [['config', tag.searchParams.get('id')]]);
    page.click(null);
    page.click({ hreflang: 'uk', dataset: {} });
    page.click({ hreflang: '', dataset: { store: 'landing_hero' } });
    assert.deepEqual(page.events().filter(e => e[0] === 'event'), [
        ['event', 'change_language', { language: 'uk' }],
        ['event', 'download_app_click', { platform: 'android', source: 'landing_hero' }]
    ]);
});
