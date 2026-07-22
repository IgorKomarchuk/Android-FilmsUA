const admin = require('firebase-admin');
const path = require('path');

// Initialize with service account
const serviceAccount = require('../Restored_Kino/ma-films-de25c702909a.json');

admin.initializeApp({
    credential: admin.credential.cert(serviceAccount)
});

const db = admin.firestore();

async function migrate() {
    console.log("Fetching categories...");
    const catSnap = await db.collection('categories').get();
    const categories = {};
    catSnap.forEach(doc => {
        const data = doc.data();
        categories[String(doc.id)] = data.category_name || data.name;
    });

    console.log("Found categories:", categories);

    console.log("Fetching movies...");
    const moviesSnap = await db.collection('movies').get();
    let updatedCount = 0;

    const batch = db.batch();
    let batchSize = 0;

    for (const movieDoc of moviesSnap.docs) {
        const movie = movieDoc.data();
        const catId = String(movie.cat_id);
        const currentName = movie.category_name;
        const correctName = categories[catId];

        if (correctName && (!currentName || currentName !== correctName)) {
            console.log(`Updating Movie [${movie.video_title}] -> ${correctName}`);
            batch.update(movieDoc.ref, { category_name: correctName });
            updatedCount++;
            batchSize++;

            if (batchSize === 500) {
                await batch.commit();
                batchSize = 0;
                // Re-initialize batch
                batch = db.batch();
            }
        }
    }

    if (batchSize > 0) {
        await batch.commit();
    }

    console.log(`Migration complete. Updated ${updatedCount} movies.`);
    process.exit(0);
}

migrate().catch(err => {
    console.error(err);
    process.exit(1);
});
