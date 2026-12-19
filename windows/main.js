// Crucible Adventures — desktop shell (Windows and Linux).
// Runs the game (one index.html) in a window. Live updates work like the Android app: the newest game is downloaded
// from the update channel on GitHub into the user's app data, checked (size + SHA-256), and offered with a
// "Restart now" button. If a downloaded version fails to start, the built-in copy is used instead.
const { app, BrowserWindow, ipcMain, shell, dialog, session, powerMonitor, screen, globalShortcut } = require('electron');
const path = require('path'), fs = require('fs'), https = require('https'), crypto = require('crypto');

const SHELL_VERSION = 7;
const PLATFORM = process.platform === 'win32' ? 'windows' : process.platform === 'darwin' ? 'mac' : 'linux';
const API = 'https://api.github.com/repos/SarcasticLoudmouth/crucible-cardpacks/contents/app/'; // no CDN delay
const CHANNEL = 'https://raw.githubusercontent.com/SarcasticLoudmouth/crucible-cardpacks/main/app/';
const MIRROR = 'https://cdn.jsdelivr.net/gh/SarcasticLoudmouth/crucible-cardpacks@main/app/';
let win, loadedVersion = 0, loadedFrom = 'built-in', checking = false;

const liveDir = () => { const d = path.join(app.getPath('userData'), 'live'); fs.mkdirSync(d, { recursive: true }); return d; };
const prefsFile = () => path.join(app.getPath('userData'), 'updates.json');
const prefs = () => { try { return JSON.parse(fs.readFileSync(prefsFile(), 'utf8')); } catch (e) { return {}; } };
const setPrefs = o => fs.writeFileSync(prefsFile(), JSON.stringify(Object.assign(prefs(), o)));
const bundledVersion = () => { try { return JSON.parse(fs.readFileSync(path.join(__dirname, 'game', 'version.json'), 'utf8')).version || 0; } catch (e) { return 0; } };

function loadGame() {
  const p = prefs(), bundled = bundledVersion(), liveFile = path.join(liveDir(), 'index.html');
  let live = p.liveVersion || 0;
  if (p.pendingBoot && p.pendingBoot === live) { setPrefs({ badVersion: live, pendingBoot: 0 }); try { fs.unlinkSync(liveFile); } catch (e) {} live = 0; }
  if (live > bundled && fs.existsSync(liveFile) && live !== prefs().badVersion) {
    setPrefs({ pendingBoot: live }); loadedVersion = live; loadedFrom = 'downloaded'; win.loadFile(liveFile);
  } else { setPrefs({ pendingBoot: 0 }); loadedVersion = bundled; loadedFrom = 'built-in'; win.loadFile(path.join(__dirname, 'game', 'index.html')); }
}

function get(url, toFile) {
  return new Promise((res, rej) => {
    const headers = { 'User-Agent': 'CrucibleAdventures-' + PLATFORM + '/' + SHELL_VERSION, 'Cache-Control': 'no-cache' };
    if (url.startsWith(API)) headers.Accept = 'application/vnd.github.raw';
    const req = https.get(url, { headers }, r => {
      if (r.statusCode >= 300 && r.statusCode < 400 && r.headers.location) { r.resume(); return get(new URL(r.headers.location, url).toString(), toFile).then(res, rej); }
      if (r.statusCode !== 200) { r.resume(); return rej(new Error('HTTP ' + r.statusCode)); }
      if (!toFile) { let b = ''; r.setEncoding('utf8'); r.on('data', d => b += d); r.on('end', () => res(b)); return; }
      const h = crypto.createHash('sha256'); let size = 0; const out = fs.createWriteStream(toFile);
      r.on('data', d => { h.update(d); size += d.length; }); r.pipe(out);
      out.on('finish', () => res({ size, sha256: h.digest('hex') })); out.on('error', rej);
    });
    req.setTimeout(60000, () => req.destroy(new Error('timeout'))); req.on('error', rej);
  });
}
const js = code => { if (win && !win.isDestroyed()) win.webContents.executeJavaScript(code).catch(() => {}); };
const q = s => JSON.stringify(String(s));

async function checkForUpdate(manual) {
  if (checking) return; checking = true;
  try {
    let m = null, base = null, last;
    for (const b of [API, CHANNEL, MIRROR]) { try { m = JSON.parse(await get(b + 'version.json?t=' + Date.now())); base = b; break; } catch (e) { last = e; } }
    if (!m) throw last;
    const v = m.version || 0, p = prefs();
    if (m.windows && m.windows.shell > SHELL_VERSION) js(`window.__appShellUpdate&&window.__appShellUpdate(${JSON.stringify(m.windows)})`);
    if (v <= Math.max(loadedVersion, p.liveVersion || 0) || v === p.badVersion) { if (manual) js(`window.__appUpdateStatus&&window.__appUpdateStatus(${q('You have the latest version (' + (m.build || 'v' + v) + ').')})`); return; }
    if ((m.minShell || 0) > SHELL_VERSION) { js(`window.__appUpdateStatus&&window.__appUpdateStatus(${q('Version ' + m.build + ' needs a newer app install. Download the new app to get it.')})`); return; }
    if (manual) js(`window.__appUpdateStatus&&window.__appUpdateStatus(${q('Downloading ' + (m.build || 'v' + v) + '…')})`);
    const tmp = path.join(liveDir(), 'index.tmp');
    const got = await get(base + (m.file || 'index.html') + '?v=' + v, tmp);
    if ((m.size && m.size !== got.size) || (m.sha256 && m.sha256.toLowerCase() !== got.sha256)) { fs.unlinkSync(tmp); throw new Error('download check failed'); }
    fs.renameSync(tmp, path.join(liveDir(), 'index.html')); setPrefs({ liveVersion: v });
    js(`window.__appUpdateReady&&window.__appUpdateReady(${JSON.stringify({ version: v, build: m.build || 'v' + v, notes: m.notes || '' })})`);
  } catch (e) { if (manual) js(`window.__appUpdateStatus&&window.__appUpdateStatus(${q("Couldn't check for updates: " + e.message)})`); }
  finally { checking = false; }
}

ipcMain.on('exit', () => app.quit());
// ---- display: windowed (with a size), full screen, or borderless window covering the screen; UI scale ----
const displayPrefs = () => Object.assign({ mode: 'windowed', w: 1280, h: 860, zoom: 1 }, prefs().display || {});
function applyDisplay(d) {
  const old = displayPrefs(); d = Object.assign({}, old, d); setPrefs({ display: d });
  if (!win || win.isDestroyed()) return { restart: false };
  try { win.webContents.setZoomFactor(d.zoom || 1); } catch (e) {}
  // a window frame can't be added or removed on the fly: borderless <-> other modes needs a restart
  if ((old.mode === 'borderless') !== (d.mode === 'borderless')) return { restart: true };
  if (d.mode === 'fullscreen') { win.setFullScreen(true); return { restart: false }; }
  if (win.isFullScreen()) win.setFullScreen(false);
  if (d.mode === 'borderless') { win.setBounds(screen.getDisplayMatching(win.getBounds()).bounds); return { restart: false }; }
  setTimeout(() => { try { const wa = screen.getDisplayMatching(win.getBounds()).workAreaSize; win.setContentSize(Math.min(d.w, wa.width), Math.min(d.h, wa.height)); win.center(); } catch (e) {} }, win.isFullScreen() ? 400 : 0);
  return { restart: false };
}
ipcMain.on('display', (e, json) => {
  try {
    if (json) { e.returnValue = JSON.stringify(applyDisplay(JSON.parse(json))); return; }
    const d = displayPrefs(); const sc = win ? screen.getDisplayMatching(win.getBounds()) : screen.getPrimaryDisplay();
    e.returnValue = JSON.stringify(Object.assign({}, d, { screenW: Math.round(sc.size.width * sc.scaleFactor), screenH: Math.round(sc.size.height * sc.scaleFactor), workW: sc.workAreaSize.width, workH: sc.workAreaSize.height, fullscreen: !!(win && win.isFullScreen()) }));
  } catch (err) { e.returnValue = JSON.stringify({ error: String(err) }); }
});
ipcMain.on('relaunch', () => { app.relaunch(); app.exit(0); });
ipcMain.on('bootOk', () => setPrefs({ pendingBoot: 0 }));
ipcMain.on('checkUpdate', () => checkForUpdate(true));
ipcMain.on('restartApp', () => loadGame());
ipcMain.on('appInfo', e => { e.returnValue = JSON.stringify({ shell: SHELL_VERSION, platform: PLATFORM, version: loadedVersion, from: loadedFrom, bundled: bundledVersion() }); });
ipcMain.on('httpGet', async (e, url, id) => {
  let ok = false, body;
  try { body = await get(url); ok = true; } catch (err) { body = String(err.message || err); }
  js(`window.__nativeHttp(${q(id)},${ok},${q(body)})`);
});
// GET with extra headers (Decks of KeyForge API key); returns the body even for error codes so the game can explain them
ipcMain.on('httpGetH', (e, url, headersJson, id) => {
  let h = {}; try { h = JSON.parse(headersJson || '{}'); } catch (x) {}
  const req = https.get(url, { headers: Object.assign({ 'User-Agent': 'CrucibleAdventures-' + PLATFORM + '/' + SHELL_VERSION }, h) }, r => {
    let b = ''; r.setEncoding('utf8'); r.on('data', d => b += d);
    r.on('end', () => { const ok = r.statusCode < 400; js(`window.__nativeHttpHDone&&window.__nativeHttpHDone(${q(id)},${ok},${q(ok ? b : 'HTTP ' + r.statusCode + (b ? ': ' + b.slice(0, 200) : ''))})`); });
  });
  req.setTimeout(30000, () => req.destroy(new Error('timeout')));
  req.on('error', err => js(`window.__nativeHttpHDone&&window.__nativeHttpHDone(${q(id)},false,${q(String(err.message || err))})`));
});
ipcMain.on('saveFile', async (e, name, b64) => {
  try { const dir = path.join(app.getPath('downloads'), 'Crucible Adventures'); fs.mkdirSync(dir, { recursive: true }); const f = path.join(dir, name); fs.writeFileSync(f, Buffer.from(b64, 'base64')); e.returnValue = f; }
  catch (err) { e.returnValue = ''; }
});

app.whenReady().then(() => {
  // let the game save Master Vault card pictures for offline play (the image server sends no CORS headers)
  session.defaultSession.webRequest.onHeadersReceived({ urls: ['https://*.amazonaws.com/*', 'https://*.keyforgegame.com/*', 'https://*.archonarcana.com/*'] }, (d, cb) => {
    const h = d.responseHeaders || {}; for (const k of Object.keys(h)) if (/^access-control-allow-origin$/i.test(k)) delete h[k];
    h['Access-Control-Allow-Origin'] = ['*']; cb({ responseHeaders: h }); });
  const D = displayPrefs(); const wa = screen.getPrimaryDisplay();
  const startB = D.mode === 'borderless' ? wa.bounds : { width: Math.min(D.w, wa.workAreaSize.width), height: Math.min(D.h, wa.workAreaSize.height) };
  win = new BrowserWindow({ ...startB, frame: D.mode !== 'borderless', fullscreen: D.mode === 'fullscreen', backgroundColor: '#0B0D1A', autoHideMenuBar: true, title: 'Crucible Adventures',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: false, nodeIntegration: false, sandbox: false } });
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/.test(url) || /^steam:\/\/open\/keyboard/.test(url)) shell.openExternal(url).catch(() => {}); return { action: 'deny' }; });
  win.webContents.on('will-navigate', (e, url) => { if (/^https?:/.test(url)) { e.preventDefault(); shell.openExternal(url); } });
  if (D.mode !== 'borderless') win.center();
  win.webContents.on('did-finish-load', () => { try { win.webContents.setZoomFactor(D.zoom || 1); } catch (e) {} });
  // F11 / Alt+Enter toggle full screen
  win.webContents.on('before-input-event', (e, i) => { if (i.type === 'keyDown' && (i.key === 'F11' || (i.alt && i.key === 'Enter'))) { e.preventDefault(); const cur = displayPrefs(); applyDisplay(Object.assign({}, cur, { mode: cur.mode === 'windowed' ? 'fullscreen' : 'windowed' })); } });
  loadGame();
  // ---- recover after sleep (Steam Deck / laptops) and from hangs or crashes ----
  // The game saves after every move, so reloading puts the player straight back into their match.
  let reloading = false;
  const reloadGame = why => { if (!win || win.isDestroyed() || reloading) return; reloading = true; console.log('Reloading game:', why); try { win.webContents.reload(); } catch (e) { loadGame(); } setTimeout(() => { reloading = false; }, 8000); };
  const ping = (ms = 4000) => new Promise(res => { if (!win || win.isDestroyed()) return res(false); const t = setTimeout(() => res(false), ms); win.webContents.executeJavaScript('1').then(() => { clearTimeout(t); res(true); }, () => { clearTimeout(t); res(false); }); });
  const afterWake = () => { if (!win || win.isDestroyed()) return; setTimeout(async () => { try { win.webContents.invalidate(); win.webContents.executeJavaScript('window.__appResumed&&window.__appResumed()').catch(() => {}); } catch (e) {} if (!(await ping())) reloadGame('no response after wake'); }, 1500); };
  powerMonitor.on('resume', afterWake); powerMonitor.on('unlock-screen', afterWake);
  win.webContents.on('unresponsive', () => setTimeout(async () => { if (!(await ping(3000))) reloadGame('unresponsive'); }, 4000));
  win.webContents.on('render-process-gone', (e, d) => { if (d && d.reason !== 'clean-exit') setTimeout(() => reloadGame('renderer ' + d.reason), 500); });
  app.on('child-process-gone', (e, d) => { if (d && d.type === 'GPU' && d.reason !== 'clean-exit') setTimeout(() => { try { win.webContents.invalidate(); } catch (x) {} ping().then(ok => { if (!ok) reloadGame('gpu ' + d.reason); }); }, 1500); });
  win.on('show', () => { try { win.webContents.invalidate(); } catch (e) {} });
  setTimeout(() => checkForUpdate(false), 4000);
  setInterval(() => checkForUpdate(false), 30 * 60 * 1000);
  win.on('focus', () => { if (Date.now() - (global.lastCheck || 0) > 10 * 60 * 1000) { global.lastCheck = Date.now(); checkForUpdate(false); } });
});
app.on('window-all-closed', () => app.quit());
