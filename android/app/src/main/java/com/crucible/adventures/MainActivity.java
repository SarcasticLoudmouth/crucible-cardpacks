package com.crucible.adventures;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;
import android.content.SharedPreferences;

/**
 * A full-screen WebView that runs the game.
 *
 * Live updates: the game itself (one index.html) is downloaded from the update channel on GitHub and kept in the
 * app's private files. On every start the app loads the newest good copy (downloaded or built in), then checks the
 * channel in the background. A new version is downloaded, checked (size + SHA-256) and offered to the player with a
 * "Restart now" button. If a downloaded version ever fails to start, the app falls back to the built-in copy.
 * Decks, settings and saves are untouched: every copy is loaded from a file:// address, so they share storage.
 */
public class MainActivity extends Activity {
    /** Version of this native shell. Bump when MainActivity changes; the channel can require a minimum. */
    static final int SHELL_VERSION = 5;
    static final String CHANNEL = "https://raw.githubusercontent.com/SarcasticLoudmouth/crucible-cardpacks/main/app/";
    // GitHub's API serves the newest file straight away (raw.githubusercontent.com can lag up to 5 minutes)
    static final String API = "https://api.github.com/repos/SarcasticLoudmouth/crucible-cardpacks/contents/app/";
    static final String MIRROR = "https://cdn.jsdelivr.net/gh/SarcasticLoudmouth/crucible-cardpacks@main/app/";
    private static final int FILE_REQUEST = 1001;
    private SharedPreferences prefs;
    private int loadedVersion = 0;
    private String loadedFrom = "built-in";
    private volatile boolean checking = false;
    private WebView web;
    private ValueCallback<Uri[]> filePicker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage: decks, settings, saved games
        s.setDatabaseEnabled(true);            // IndexedDB: imported card art
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);

        web.setBackgroundColor(0xFF0B0D1A);
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("file:")) return false;
                // open external links (Master Vault etc.) in the browser
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePicker != null) filePicker.onReceiveValue(null);
                filePicker = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(Intent.createChooser(i, "Choose files"), FILE_REQUEST); }
                catch (Exception e) { filePicker = null; return false; }
                return true;
            }
        });

        prefs = getSharedPreferences("updates", MODE_PRIVATE);
        if (savedInstanceState != null) { web.restoreState(savedInstanceState); loadedVersion = prefs.getInt("loaded", 0); }
        else loadGame();
        web.postDelayed(() -> checkForUpdate(false), 4000);
    }

    private long lastCheck = 0;
    @Override protected void onResume() {
        super.onResume();
        if (web != null && prefs != null && System.currentTimeMillis() - lastCheck > 10 * 60 * 1000) web.postDelayed(() -> checkForUpdate(false), 3000);
    }

    // ---------- live updates ----------
    private File liveDir() { File d = new File(getFilesDir(), "live"); d.mkdirs(); return d; }

    private int bundledVersion() {
        try (InputStream in = getAssets().open("version.json")) { return new JSONObject(readAll(in)).optInt("version", 0); }
        catch (Exception e) { return 0; }
    }

    /** Load the newest good copy of the game: downloaded (if newer than the built-in one and not known bad) or built-in. */
    private void loadGame() {
        int bundled = bundledVersion();
        int live = prefs.getInt("liveVersion", 0);
        File liveFile = new File(liveDir(), "index.html");
        int pending = prefs.getInt("pendingBoot", 0);
        if (pending != 0 && pending == live) {
            // the downloaded version was started last time but never reported that it booted: don't trust it
            prefs.edit().putInt("badVersion", live).remove("pendingBoot").apply();
            liveFile.delete();
            live = 0;
        }
        if (live > bundled && liveFile.exists() && live != prefs.getInt("badVersion", -1)) {
            prefs.edit().putInt("pendingBoot", live).putInt("loaded", live).apply();
            loadedVersion = live; loadedFrom = "downloaded";
            web.loadUrl("file://" + liveFile.getAbsolutePath());
        } else {
            prefs.edit().remove("pendingBoot").putInt("loaded", bundled).apply();
            loadedVersion = bundled; loadedFrom = "built-in";
            web.loadUrl("file:///android_asset/index.html");
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(); byte[] b = new byte[16384]; int r;
        while ((r = in.read(b)) > 0) buf.write(b, 0, r);
        return buf.toString("UTF-8");
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "CrucibleAdventures/" + SHELL_VERSION);
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setConnectTimeout(15000); c.setReadTimeout(60000);
        return c;
    }

    private JSONObject fetchManifest() throws Exception {
        Exception last = null;
        for (String base : new String[]{API, CHANNEL, MIRROR}) {
            try {
                HttpURLConnection c = open(base + "version.json?t=" + System.currentTimeMillis());
                if (base.equals(API)) c.setRequestProperty("Accept", "application/vnd.github.raw");
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                JSONObject j = new JSONObject(readAll(c.getInputStream()));
                j.put("_base", base);
                return j;
            } catch (Exception e) { last = e; }
        }
        throw last;
    }

    private void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }

    /** Check the channel; download and verify a newer game; tell the page. manual = the player pressed "Check now". */
    private void checkForUpdate(boolean manual) {
        if (checking) return; checking = true; lastCheck = System.currentTimeMillis();
        new Thread(() -> {
            try {
                JSONObject m = fetchManifest();
                int v = m.optInt("version", 0);
                JSONObject shell = m.optJSONObject("android");
                if (shell != null && shell.optInt("shell", 0) > SHELL_VERSION)
                    js("window.__appShellUpdate&&window.__appShellUpdate(" + shell.toString() + ")");
                int have = Math.max(loadedVersion, prefs.getInt("liveVersion", 0));
                if (v <= have || v == prefs.getInt("badVersion", -1)) {
                    if (manual) js("window.__appUpdateStatus&&window.__appUpdateStatus(" + JSONObject.quote("You have the latest version (" + m.optString("build", "v" + v) + ").") + ")");
                    return;
                }
                if (m.optInt("minShell", 0) > SHELL_VERSION) {
                    js("window.__appUpdateStatus&&window.__appUpdateStatus(" + JSONObject.quote("Version " + m.optString("build") + " needs a newer app install. Download the new app to get it.") + ")");
                    return;
                }
                if (manual) js("window.__appUpdateStatus&&window.__appUpdateStatus(" + JSONObject.quote("Downloading " + m.optString("build", "v" + v) + "…") + ")");
                File tmp = new File(liveDir(), "index.tmp");
                String base = m.getString("_base");
                HttpURLConnection c = open(base + m.optString("file", "index.html") + "?v=" + v);
                if (base.equals(API)) c.setRequestProperty("Accept", "application/vnd.github.raw");
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long size = 0;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] b = new byte[65536]; int r;
                    while ((r = in.read(b)) > 0) { out.write(b, 0, r); md.update(b, 0, r); size += r; }
                }
                StringBuilder hex = new StringBuilder(); for (byte x : md.digest()) hex.append(String.format("%02x", x));
                String want = m.optString("sha256", "");
                if ((m.has("size") && m.optLong("size") != size) || (!want.isEmpty() && !want.equalsIgnoreCase(hex.toString()))) {
                    tmp.delete(); throw new Exception("download check failed");
                }
                File dst = new File(liveDir(), "index.html");
                dst.delete();
                if (!tmp.renameTo(dst)) throw new Exception("could not save the update");
                prefs.edit().putInt("liveVersion", v).apply();
                JSONObject info = new JSONObject();
                info.put("version", v); info.put("build", m.optString("build", "v" + v)); info.put("notes", m.optString("notes", ""));
                js("window.__appUpdateReady&&window.__appUpdateReady(" + info.toString() + ")");
            } catch (Exception e) {
                if (manual) js("window.__appUpdateStatus&&window.__appUpdateStatus(" + JSONObject.quote("Couldn't check for updates: " + e.getMessage()) + ")");
            } finally { checking = false; }
        }).start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_REQUEST || filePicker == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                result = new Uri[n];
                for (int k = 0; k < n; k++) result[k] = data.getClipData().getItemAt(k).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        filePicker.onReceiveValue(result);
        filePicker = null;
    }

    @Override
    public void onBackPressed() {
        // the game decides: close a popup, open the pause menu, go back a screen, or exit
        web.evaluateJavascript("window.__nativeBack ? window.__nativeBack() : null", null);
    }

    @Override
    protected void onPause() {
        web.evaluateJavascript("window.__nativePause && window.__nativePause()", null);
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    /** Functions the game can call as window.AndroidBridge.* */
    private class Bridge {
        @JavascriptInterface
        public void exit() { runOnUiThread(() -> finish()); }

        /** The game calls this once it has started properly, so a downloaded version is trusted from now on. */
        @JavascriptInterface
        public void bootOk() { prefs.edit().remove("pendingBoot").apply(); }

        /** Check the update channel now. */
        @JavascriptInterface
        public void checkUpdate() { checkForUpdate(true); }

        /** Reload into the newest downloaded version. */
        @JavascriptInterface
        public void restartApp() { runOnUiThread(() -> loadGame()); }

        /** Which version is running and where it came from. */
        @JavascriptInterface
        public String appInfo() {
            try {
                JSONObject j = new JSONObject();
                j.put("shell", SHELL_VERSION); j.put("platform", "android");
                j.put("version", loadedVersion); j.put("from", loadedFrom); j.put("bundled", bundledVersion());
                return j.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void vibrate(int ms) {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || ms <= 0) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(Math.min(ms, 600), VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(Math.min(ms, 600));
        }

        /** Fetches a URL natively (no browser CORS limits) — used for Master Vault deck import. */
        @JavascriptInterface
        public void httpGet(final String url, final String id) {
            new Thread(() -> {
                boolean ok = false; String body;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setRequestProperty("Accept", "application/json");
                    c.setRequestProperty("User-Agent", "CrucibleAdventures/1.0");
                    c.setConnectTimeout(15000); c.setReadTimeout(20000);
                    int code = c.getResponseCode();
                    InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] b = new byte[8192]; int r;
                    while (in != null && (r = in.read(b)) > 0) buf.write(b, 0, r);
                    body = buf.toString("UTF-8");
                    ok = code < 400;
                    if (!ok) body = "HTTP " + code;
                } catch (Exception e) { body = e.toString(); }
                final String js = "window.__nativeHttp(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(body) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            }).start();
        }

        /** Fetches a URL natively with extra request headers (e.g. a Decks of KeyForge API key). */
        @JavascriptInterface
        public void httpGetH(final String url, final String headersJson, final String id) {
            new Thread(() -> {
                boolean ok = false; String body;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setRequestProperty("User-Agent", "CrucibleAdventures/1.0");
                    JSONObject h = new JSONObject(headersJson == null ? "{}" : headersJson);
                    java.util.Iterator<String> keys = h.keys();
                    while (keys.hasNext()) { String k = keys.next(); c.setRequestProperty(k, h.getString(k)); }
                    c.setConnectTimeout(15000); c.setReadTimeout(20000);
                    int code = c.getResponseCode();
                    InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] b = new byte[8192]; int r;
                    while (in != null && (r = in.read(b)) > 0) buf.write(b, 0, r);
                    body = buf.toString("UTF-8");
                    ok = code < 400;
                    if (!ok) body = "HTTP " + code + (body.length() > 0 ? ": " + body.substring(0, Math.min(200, body.length())) : "");
                } catch (Exception e) { body = e.toString(); }
                final String js = "window.__nativeHttpHDone&&window.__nativeHttpHDone(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(body) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            }).start();
        }

        /** Downloads a file (card art) and hands it to the page as base64. */
        @JavascriptInterface
        public void httpGetB64(final String url, final String id) {
            new Thread(() -> {
                boolean ok = false; String body = "";
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setRequestProperty("User-Agent", "CrucibleAdventures/1.0");
                    c.setConnectTimeout(15000); c.setReadTimeout(30000);
                    if (c.getResponseCode() < 400) {
                        InputStream in = c.getInputStream(); ByteArrayOutputStream buf = new ByteArrayOutputStream();
                        byte[] b = new byte[16384]; int r; while ((r = in.read(b)) > 0) buf.write(b, 0, r);
                        body = Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP); ok = true;
                    }
                } catch (Exception e) { body = ""; }
                final String js = "window.__nativeB64Done&&window.__nativeB64Done(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(body) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            }).start();
        }

        /** Saves a backup file into Downloads. Returns a readable location, or "" on failure. */
        @JavascriptInterface
        public String saveFile(String name, String base64, String mime) {
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, mime);
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Crucible Adventures");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    try (OutputStream o = getContentResolver().openOutputStream(uri)) { o.write(data); }
                    return "Downloads/Crucible Adventures/" + name;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Crucible Adventures");
                    dir.mkdirs();
                    File f = new File(dir, name);
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                    return f.getAbsolutePath();
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                return "";
            }
        }
    }
}
