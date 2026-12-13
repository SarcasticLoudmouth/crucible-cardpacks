# Crucible Adventures — Android app

This is a ready-made **Android Studio** project. You do **not** need Node.js, npm or Capacitor.

## Build it (first time, ~10 minutes)
1. Install **Android Studio** (it includes everything else: the Android SDK and Java).
2. Unzip this folder somewhere simple, e.g. `C:\Projects\CrucibleAdventures-Android` (avoid OneDrive / very long paths).
3. In Android Studio choose **File → Open…** and select the **CrucibleAdventures-Android** folder itself
   (the one that contains `settings.gradle.kts`) — *not* a parent folder, and not the `app` folder.
4. Wait for the bottom status bar to finish **"Gradle sync"** (the first sync downloads Gradle and the Android build tools — it needs internet and can take several minutes).
   If it asks to install a missing SDK platform or to "Trust" the project, say yes.
5. To get an installable file: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
   When it finishes, click **locate** — the file is `app/build/outputs/apk/debug/app-debug.apk`.
   Copy it to your phone and open it (allow "install unknown apps" when Android asks).
6. Or run it straight on your phone: enable **Developer options → USB debugging**, plug the phone in,
   pick it in the device list at the top, and press the green **▶ Run** button.

## If something goes wrong
- **No "Run" / "Build APK" options** → the project wasn't opened as a Gradle project. Close it, then
  *File → Open* the folder that contains `settings.gradle.kts` (step 3).
- **"SDK location not found"** → *File → Project Structure → SDK Location* and pick the Android SDK
  (Android Studio's default is fine), or open *Tools → SDK Manager* once.
- **Gradle JDK errors** → *Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK*
  and choose the bundled **jbr-17/jbr-21**.
- **Sync failed: could not resolve com.android.application** → you're offline or behind a proxy; connect and press *Try Again*.

## Updating the game later
Replace `app/src/main/assets/index.html` with a newer build and press ▶ Run / Build APK again.
Your decks, art, settings and saved games stay on the phone.

## What the app adds over the web page
- Master Vault deck links import directly (no browser restrictions).
- Phone back button: closes popups → pause menu in a game → previous screen → exits on the home screen.
- Vibration, and backups saved to **Downloads/Crucible Adventures**.
- The game is saved whenever you leave the app.

## Card packs (card updates without rebuilding)
Card support can be updated without reinstalling the app:
- **Settings → Card support → Load a card pack file…** installs a `cardpack.js` you were sent.
- **Card pack link**: paste a public web address of a `cardpack.js` (for example a file in a public GitHub repository, opened with its "Raw" button). The app checks it each time it starts and installs newer versions automatically.
- **Copy report / Save report file** lists every card in your decks that still needs support; send it to Claude to have them added in the next card pack.

Release builds are signed with the shared key from the repository secrets.
