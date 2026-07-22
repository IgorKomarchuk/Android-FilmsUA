# Android Films UA

Active Android project: `Restored_Kino`.

This repository contains:
- Android app source under `Restored_Kino/`
- Firebase Hosting/Admin panel under `admin_panel/`
- Firebase Functions under `functions/`
- Firebase Hosting and Firestore config files

Private signing files, local SDK paths, service account keys, build outputs, APK/AAB artifacts, and `node_modules` are intentionally ignored.

## Build

Open `Restored_Kino` in Android Studio or run:

```powershell
cd Restored_Kino
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:bundleRelease --offline --no-daemon --max-workers=1 --console=plain
```

For local release signing, create `Restored_Kino/signing.properties` with local keystore values. Do not commit it.