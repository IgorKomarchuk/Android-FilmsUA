const functions = require("firebase-functions");
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

// This is a syntax audit only. No link or thumbnail requests, and no writes.
function hasWebSource(movie) {
    const source = [movie.video_url, movie.url].find(value =>
        typeof value === 'string' && value.trim() && value.trim().toLowerCase() !== 'null'
    )?.trim() || '';
    const type = [movie.video_type, movie.type].find(value =>
        typeof value === 'string' && value.trim()
    )?.trim().toLowerCase() || '';
    const validId = id => typeof id === 'string' && /^[\w-]{11}$/.test(id);
    if (!source) return (!type || type === 'youtube') && validId(movie.video_id);
    if (type === 'youtube' && validId(source)) return true;
    const parts = /^https?:\/\/([^/?#]+)([^?#]*)/i.exec(source);
    if (!parts || !/^[a-z0-9.\-:\[\]]+$/i.test(parts[1])) return false;
    if (/[\s\\<>"{}|^\x60]|%(?![0-9a-f]{2})/i.test(source)) return false;
    let url;
    try {
        url = new URL(source);
    } catch {
        return false;
    }
    const host = url.hostname;
    if (!host || host.endsWith('.') || url.username || url.password) return false;
    const path = parts[2];
    if (host === 'youtu.be' || host === 'www.youtu.be') {
        return validId(path.slice(1).replace(/\/$/, ''));
    }
    if (/^(?:(?:www|m|music)\.)?youtube\.com$/.test(host)) {
        if (path === '/watch') {
            const ids = url.search.slice(1).split('&').filter(param => param.startsWith('v='));
            return ids.length === 1 && validId(ids[0].slice(2));
        }
        return /^\/(?:shorts|embed|live|v)\/[\w-]{11}\/?$/.test(path);
    }
    if (/^(?:www\.)?youtube-nocookie\.com$/.test(host)) {
        return /^\/embed\/[\w-]{11}\/?$/.test(path);
    }
    return !/(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com)(\.|$)/.test(host);
}

// Keep the existing function name and schedule so a future update replaces
// the old destructive handler. A failed read must fail the run visibly.
exports.cleanupDeadMovies = functions.pubsub.schedule('0 0 1 * *')
    .timeZone('Europe/Kiev')
    .onRun(async () => {
        const sampleSize = 100;
        const movies = db.collection('movies');
        // Generate an ID locally without writing a cursor. Starting at a different
        // point each month avoids rechecking the same prefix. Clustered IDs can
        // bias this sample, so it is not a catalogue-wide error rate.
        const pivot = movies.doc().id;
        const ordered = movies.orderBy(admin.firestore.FieldPath.documentId())
            .select('video_url', 'url', 'video_id', 'video_type', 'type');
        const budget = sampleSize + 1; // One lookahead distinguishes an exact fit.
        const docs = [...(await ordered.startAt(pivot).limit(budget).get()).docs];
        if (docs.length < budget) {
            const head = await ordered.endBefore(pivot).limit(budget - docs.length).get();
            docs.push(...head.docs);
        }

        const report = { scanned: 0, needsReview: 0, sampleIds: [], truncated: docs.length > sampleSize };
        for (const doc of docs.slice(0, sampleSize)) {
            report.scanned++;
            if (!hasWebSource(doc.data())) {
                report.needsReview++;
                if (report.sampleIds.length < 20) report.sampleIds.push(doc.id);
            }
        }
        console.log('Monthly movie source audit. ID sample, not representative. Playback unverified.', report);
        return null;
    });

// Direct requests to this endpoint can bypass Hosting's static app-ads.txt.
// A warm instance shares just the public response, never the settings snapshot.
let adsResponse;
let adsExpires = 0;

async function loadAppAds() {
    try {
        const snapshot = await db.collection("settings").doc("config").get();
        if (!snapshot.exists) return { status: 404, body: "File not found" };
        const text = snapshot.data().app_ads_txt;
        return { status: 200, body: typeof text === 'string' && text ? text : "google.com, pub-9472686432724699, DIRECT, f08c47fec0942fa0" };
    } catch (error) {
        console.error("Error serving app-ads.txt:", error.code);
        return { status: 500, body: "Internal Server Error" };
    }
}

exports.appAdsTxt = functions.https.onRequest(async (req, res) => {
    if (!adsResponse || Date.now() >= adsExpires) {
        adsExpires = Infinity;
        adsResponse = loadAppAds().then(response => {
            adsExpires = Date.now() + (response.status === 500 ? 15_000 : 60_000);
            return response;
        });
    }
    const { status, body } = await adsResponse;
    res.set("Content-Type", "text/plain");
    res.status(status).send(body);
});
