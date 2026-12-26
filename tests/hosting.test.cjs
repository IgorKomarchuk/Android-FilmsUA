// Run with: node --test tests/hosting.test.cjs
// Uses the static server bundled with the Firebase CLI (npm install -g firebase-tools).
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { once } = require('node:events');
const { readFileSync } = require('node:fs');
const { join, resolve } = require('node:path');
const { createRequire } = require('node:module');

const project = resolve(__dirname, '..');
const publicDir = join(project, 'admin_panel', 'public');
const website = 'https://ma-films.web.app';
const play = 'https://play.google.com/store/apps/details?id=com.film.tube';

function loadHostingServer() {
    const search = [project, resolve(process.execPath, '../../lib')];
    if (process.env.APPDATA) search.push(join(process.env.APPDATA, 'npm'));
    const cli = require.resolve('firebase-tools/package.json', { paths: search });
    return createRequire(cli)('superstatic').server;
}

for (const directory of ['.', 'admin_panel']) {
    test(directory + '/firebase.json', async t => {
        const cwd = resolve(project, directory);
        const config = JSON.parse(readFileSync(join(cwd, 'firebase.json'))).hosting;
        assert.equal(resolve(cwd, config.public), publicDir);
        const host = loadHostingServer()({
            config, cwd, stack: 'strict', hostname: '127.0.0.1', port: 0
        }).listen();
        t.after(() => host.close());
        await once(host, 'listening');
        const origin = 'http://127.0.0.1:' + host.address().port;
        async function get(path, status = 200, mime = 'text/html') {
            let url = new URL(path, origin);
            for (let i = 0; i < 4; i++) {
                assert.equal(url.origin, origin, path + ' leaves the local server');
                const response = await fetch(url, { redirect: 'manual' });
                const body = await response.text();
                if ([301, 302, 307, 308].includes(response.status)) {
                    url = new URL(response.headers.get('location'), url);
                    continue;
                }
                assert.equal(response.status, status, path);
                assert.equal(response.headers.get('content-type')?.split(';')[0], mime, path);
                return body;
            }
            assert.fail(path + ' exceeded the redirect limit');
        }

        const pages = { en: '/app/', uk: '/app/uk/', ru: '/app/ru/' };
        const alternatives = Object.entries({ ...pages, 'x-default': pages.en })
            .map(([lang, path]) => [lang, website + path]).sort();
        const routes = [
            ['/app', 'en'], ['/app/', 'en'], ['/app.html', 'en'],
            ['/app/uk', 'uk'], ['/app/uk/', 'uk'], ['/app/ru', 'ru'], ['/app/ru/', 'ru']
        ];
        const titles = new Set();
        const descriptions = new Set();
        for (const [path, lang] of routes) {
            await t.test(path + ' advertises only Film Tube with crawlable language links', async () => {
                const html = await get(path);
                const canonical = website + pages[lang];
                assert.ok(html.includes('<html lang="' + lang + '">'));
                assert.equal((html.match(/<h1\b/g) || []).length, 1);
                assert.ok(!html.includes('noindex'));
                assert.ok(!html.includes('/js/app.js'));
                assert.ok(!html.includes('firebaseConfig'));
                const links = [...html.matchAll(/<a\b[^>]*href="(https:\/\/play\.google\.com\/[^"]+)"/g)];
                assert.deepEqual([...new Set(links.map(link => link[1]))], [play]);
                for (const target of ['/privacy_policy.html', '/support.html', '/legal.html', '/app-ads.txt']) {
                    assert.ok(html.includes('href="' + target + '"'), target);
                }
                assert.deepEqual([...html.matchAll(/<link rel="canonical" href="([^"]+)"/g)].map(m => m[1]), [canonical]);
                const alternates = [...html.matchAll(/<link rel="alternate" hreflang="([^"]+)" href="([^"]+)"/g)];
                assert.deepEqual(alternates.map(m => m.slice(1, 3)).sort(), alternatives);
                const navigation = [...html.matchAll(/<a\b[^>]*hreflang="([^"]+)"[^>]*href="([^"]+)"[^>]*>/g)];
                assert.deepEqual(navigation.map(m => m.slice(1, 3)).sort(), Object.entries(pages).sort());
                assert.deepEqual(navigation.filter(m => m[0].includes('aria-current="page"')).map(m => m[1]), [lang]);

                const title = html.match(/<title>([^<]+)<\/title>/)?.[1];
                const description = html.match(/<meta name="description" content="([^"]+)"/)?.[1];
                assert.ok(title && description);
                titles.add(title);
                descriptions.add(description);
                const meta = Object.fromEntries([...html.matchAll(/<meta (?:property|name)="([^"]+)" content="([^"]+)"/g)]
                    .map(m => m.slice(1, 3)));
                assert.equal(meta['og:title'], title);
                assert.equal(meta['og:description'], description);
                assert.equal(meta['og:url'], canonical);
                assert.equal(meta['og:locale'].split('_')[0], lang);
                assert.equal(meta['twitter:card'], 'summary_large_image');
                assert.equal(meta['twitter:image'], meta['og:image']);
                const picture = lang === 'en' ? 'film-social.png' : 'film-social-' + lang + '.png';
                assert.equal(meta['og:image'], website + '/assets/' + picture);

                const metadata = JSON.parse(html.match(/<script type="application\/ld\+json">([\s\S]+?)<\/script>/)[1]);
                assert.equal(metadata['@type'], 'SoftwareApplication');
                assert.equal(metadata.operatingSystem, 'Android');
                assert.equal(metadata.downloadUrl, play);
                assert.equal(metadata.url, canonical);
                assert.equal(metadata.name, 'Film Tube');
                assert.equal(metadata.description, description);
                assert.ok(!metadata.aggregateRating && !metadata.review && !metadata.offers);

                const stylesheet = html.match(/<link rel="stylesheet" href="([^"]+)"/)[1];
                await get(stylesheet, 200, 'text/css');
                const script = html.match(/<script defer src="([^"]+)"/)[1];
                await get(script, 200, 'application/javascript');
                const images = [...html.matchAll(/<img\b[^>]*src="([^"]+)"[^>]*>/g)];
                assert.ok(images.length >= 2, 'App icon and illustrated app preview');
                const demo = lang === 'ru' ? 'ru' : 'uk';
                assert.ok(images.some(([tag,src]) => src === '/app/'+demo+'/demo-home.jpg' &&
                    tag.includes('width="1080"') && tag.includes('height="1920"')), 'localized Android home screenshot');
                for (const [tag, src] of images) {
                    assert.match(tag, /width="\d+"/);
                    assert.match(tag, /height="\d+"/);
                    await get(src, 200, src.endsWith('.jpg') ? 'image/jpeg' : 'image/png');
                }
                const preview = new URL(meta['og:image']);
                assert.equal(preview.origin, website);
                await get(preview.pathname, 200, 'image/png');
            });
        }

        await t.test('localized titles and descriptions are distinct', () => {
            assert.equal(titles.size, 3);
            assert.equal(descriptions.size, 3);
        });

        await t.test('public links and old policy URL lead to real pages', async () => {
            const html = await get('/app/');
            const privacy = await get('/privacy_policy.html');
            assert.ok(privacy.includes('com.film.tube'));
            for (const alias of ['/app/privacy.html', '/privacy_policy']) {
                assert.ok((await get(alias)) === privacy, alias);
            }
            assert.ok((await get('/app/terms.html')) === await get('/legal.html'));
            assert.ok((await get('/app/support.html')) === await get('/support.html'));
            for (const page of ['privacy_policy', 'support', 'legal']) {
                const href = '/' + page + '.html';
                assert.ok(html.includes('href="' + href + '"'), href);
                const content = await get(href);
                assert.ok(content.includes('com.film.tube'), href);
                assert.ok(!content.includes('/js/app.js'));
            }
            assert.ok((await get('/support.html')).includes('href="' + play + '"'));
            assert.ok((await get('/legal.html')).includes('href="https://www.youtube.com/t/terms"'));
            assert.ok(html.includes('href="/app-ads.txt"'));
        });

        await t.test('crawl files cover canonical pages only', async () => {
            const robots = await get('/robots.txt', 200, 'text/plain');
            assert.ok(robots.includes('Sitemap: ' + website + '/sitemap.xml'));
            assert.ok(robots.includes('Disallow: /admin'));
            assert.ok(!robots.includes('Disallow: /css/'), 'public support styles must be crawlable');
            const sitemap = await get('/sitemap.xml', 200, 'application/xml');
            const pages = [...sitemap.matchAll(/<loc>([^<]+)<\/loc>/g)].map(match => match[1]);
            assert.deepEqual(pages.sort(), ['/app/', '/app/ru/', '/app/uk/', '/legal.html', '/privacy_policy.html', '/support.html'].map(path => website + path));
        });

        await t.test('missing pages and assets return 404', async () => {
            for (const path of ['/absent', '/app/missing.html', '/assets/missing.png']) {
                const body = await get(path, 404);
                assert.ok(!body.includes('js/app.js'), path);
            }
        });

        await t.test('admin is addressable and marked noindex', async () => {
            for (const path of ['/admin', '/admin/']) {
                const html = await get(path);
                assert.ok(html.includes('name="robots" content="noindex'));
                const script = new URL(html.match(/src="(\/js\/app\.js[^"]*)"/)[1], origin);
                // v4 could still contain the destructive movie cleaner.
                assert.ok(script.searchParams.has('v') && script.searchParams.get('v') !== '4');
                assert.ok(html.includes('href="/css/style.css'));
            }
        });

        await t.test('ad seller lists remain plain text at both paths', async () => {
            for (const path of ['/app-ads.txt', '/app/app-ads.txt']) {
                const body = await get(path, 200, 'text/plain');
                assert.ok(body.length && body === readFileSync(join(publicDir, path), 'utf8'));
            }
        });
    });
}
