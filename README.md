# Crucible Adventures — apps and update channel

**Download the apps:** [latest release](https://github.com/SarcasticLoudmouth/crucible-cardpacks/releases/latest)
- **Android:** `CrucibleAdventures.apk` — open it on your phone (allow "install unknown apps").
- **Windows:** `CrucibleAdventures-Setup.exe` (installs) or `CrucibleAdventures-Portable.exe` (no install).

After installing, the apps keep themselves up to date: each time they start they check `app/version.json`,
download the new game in the background, and offer **Restart now**. Decks, settings and saves are kept.
Only changes to the native apps themselves need a new download, and the apps will say when that happens.

## What's in here
| Path | What it is |
|---|---|
| `app/index.html` | The whole game (one file). This is what the apps download. |
| `app/version.json` | Update manifest: version, notes, size and SHA-256 of `index.html`, the newest app shells. |
| `android/` | The Android app (a WebView shell). |
| `windows/` | The Windows app (an Electron shell). |
| `.github/workflows/build-apps.yml` | Builds the APK and the Windows .exe files and publishes a release. |
| `tools/publish.py` | Writes a new `app/index.html` + `app/version.json`. |

## Publishing
- **Game update / hotfix:** `python3 tools/publish.py ../path/to/index.html "What changed"`, then commit and push.
  Every installed app picks it up the next time it starts (or from Settings → App updates → Check now).
- **New app build:** change something in `android/` or `windows/` and push (or run the workflow by hand). A new
  release appears with the APK and .exe files. To tell installed apps to download it, raise `android.shell` /
  `windows.shell` in `app/version.json` above the shell version in the apps.

## Signing
Android builds are signed with a key stored in the repository secrets `ANDROID_KEYSTORE_B64` (the keystore file,
base64) and `ANDROID_KEYSTORE_PASSWORD` (Settings → Secrets and variables → Actions). Every build signed with the
same key installs over the previous one. Without the secrets, builds get a throwaway key.

## Linux and browser
- **Linux:** download `CrucibleAdventures-Linux.AppImage` (any distro — mark it executable and run it) or the `.deb` (Debian/Ubuntu) from the latest release.
- **Browser:** https://sarcasticloudmouth.github.io/crucible-cardpacks/ — nothing to install.

Android, Windows, Linux and browser versions all play online with each other.
