/*
 * relay.js — the isolated-world half of the page bridge.
 *
 * Runs in every frame as an ordinary content script, so it has the extension
 * APIs but not the page's window. The MAIN-world half (bridge.js) has the
 * window but no extension APIs. This file moves messages between the two and
 * the app's native port.
 *
 *   page  -> host : window.postMessage({__igToHost:true, payload:"<json>"})
 *   host  -> page : window.postMessage({__igFromHost:true, msg:{cmd,arg}})
 *
 * The page's own script (intendgram.js) and the app both speak the same
 * {cmd,arg}/{type,top} JSON as before; only the transport changed.
 */
(function () {
  var APP = "intendgram";
  var port = null;

  // The port can go away (extension reload, app restart, first launch before
  // the host registered its delegate), so always be ready to re-open it.
  function connect() {
    try {
      port = browser.runtime.connectNative(APP);
    } catch (e) {
      port = null;
      setTimeout(connect, 1000);
      return;
    }
    port.onMessage.addListener(function (msg) {
      try {
        window.postMessage({ __igFromHost: true, msg: msg }, "*");
      } catch (e) { /* the page may be navigating */ }
    });
    port.onDisconnect.addListener(function () {
      port = null;
      setTimeout(connect, 1000);
    });
  }

  window.addEventListener(
    "message",
    function (e) {
      if (e.source !== window || !e.data || e.data.__igToHost !== true) return;
      try {
        if (port) port.postMessage({ payload: e.data.payload });
      } catch (err) { /* dropped report is better than a broken page */ }
    },
    false
  );

  connect();
})();
