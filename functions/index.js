const functions = require("firebase-functions");
const admin = require("firebase-admin");
const https = require("https");

admin.initializeApp();
const db = admin.firestore();

const getYoutubeId = (url) => {
    if (!url) return null;
    const regExp = /^.*(youtu.be\/|v\/|u\/\w\/|embed\/|watch\?v=|&v=)([^#&?]*).*/;
    const match = url.match(regExp);
    return (match && match[2].length === 11) ? match[2] : null;
};

// Check if Youtube video is still alive
const checkVideoAlive = (id) => {
    return new Promise((resolve) => {
        const url = `https://img.youtube.com/vi/${id}/mqdefault.jpg`;
        https.get(url, (res) => {
            if (res.statusCode === 200) resolve(true);
            else resolve(false);
        }).on('error', () => resolve(false));
    });
};

exports.cleanupDeadMovies = functions.pubsub.schedule('0 0 1 * *') // Run at 00:00 on the 1st of every month
    .timeZone('Europe/Kiev') // Set to Ukrainian timezone
    .onRun(async (context) => {
        console.log("Starting monthly cleanup of dead YouTube links...");
        
        try {
            const snap = await db.collection("movies").get();
            let deadCount = 0;
            const batch = db.batch();
            
            // We use classic loop with await to avoid hammering Youtube endpoint too fast
            for (const doc of snap.docs) {
                const data = doc.data();
                const url = data.video_url || data.url || '';
                const ytId = getYoutubeId(url);
                
                let isDead = false;
                if (ytId) {
                    const alive = await checkVideoAlive(ytId);
                    if (!alive) isDead = true;
                } else if (!url.startsWith("http")) {
                    isDead = true;
                }
                
                if (isDead) {
                    console.log(`[Auto-Clean] Deleting Dead Movie: ${doc.id}`);
                    batch.delete(doc.ref);
                    deadCount++;
                }
            }
            
            if (deadCount > 0) {
                await batch.commit();
                console.log(`Monthly cleanup finished. Removed ${deadCount} dead movies.`);
            } else {
                console.log("Monthly cleanup finished. No dead movies found.");
            }
            
            return null;
        } catch (error) {
            console.error("Error during scheduled cleanup:", error);
            return null;
        }
});

exports.appAdsTxt = functions.https.onRequest(async (req, res) => {
    try {
        const docSnap = await db.collection("settings").doc("config").get();
        if (docSnap.exists) {
            const data = docSnap.data();
            const content = data.app_ads_txt || "google.com, pub-9472686432724699, DIRECT, f08c47fec0942fa0";
            res.set('Content-Type', 'text/plain');
            res.status(200).send(content);
        } else {
            res.status(404).send("File not found");
        }
    } catch (error) {
        console.error("Error serving app-ads.txt:", error);
        res.status(500).send("Internal Server Error");
    }
});
