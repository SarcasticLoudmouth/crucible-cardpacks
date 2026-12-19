// Gives the game the same native bridge it has on Android (deck import without browser limits, backups, updates).
const { ipcRenderer } = require('electron');
window.AndroidBridge = {
  exit: () => ipcRenderer.send('exit'),
  vibrate: () => {},
  httpGet: (url, id) => ipcRenderer.send('httpGet', url, id),
  httpGetH: (url, headersJson, id) => ipcRenderer.send('httpGetH', url, headersJson, id),
  saveFile: (name, b64) => ipcRenderer.sendSync('saveFile', name, b64),
  bootOk: () => ipcRenderer.send('bootOk'),
  checkUpdate: () => ipcRenderer.send('checkUpdate'),
  restartApp: () => ipcRenderer.send('restartApp'),
  appInfo: () => ipcRenderer.sendSync('appInfo'),
  display: json => ipcRenderer.sendSync('display', json || ''),
  relaunch: () => ipcRenderer.send('relaunch'),
};
