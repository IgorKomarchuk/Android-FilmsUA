const admin = require('firebase-admin');
const serviceAccount = require('../Restored_Kino/ma-films-de25c702909a.json');

admin.initializeApp({
  credential: admin.credential.cert(serviceAccount)
});

const db = admin.firestore();

async function fixFieldNames() {
  console.log("Starting field name fix from admin_panel context...");
  const moviesRef = db.collection('movies');
  const snapshot = await moviesRef.get();

  if (snapshot.empty) {
    console.log('No movies found.');
    return;
  }

  let count = 0;
  const batch = db.batch();

  snapshot.forEach(doc => {
    const data = doc.data();
    const update = {};

    if (data.title && !data.video_title) update.video_title = data.title;
    if (data.url && !data.video_url) update.video_url = data.url;
    if (data.thumbnail && !data.video_thumbnail) update.video_thumbnail = data.thumbnail;
    if (data.description && !data.video_description) update.video_description = data.description;
    if (data.date && !data.date_time) update.date_time = data.date;

    if (Object.keys(update).length > 0) {
      batch.update(doc.ref, update);
      count++;
    }
  });

  await batch.commit();
  console.log(`Successfully updated ${count} movies with new field names.`);
}

fixFieldNames().catch(console.error);
