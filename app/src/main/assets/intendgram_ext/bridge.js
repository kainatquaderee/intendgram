/*
 * bridge.js — the MAIN-world half of the page bridge.
 *
 * Runs before intendgram.js in the page's own world, where it can define the
 * `window.Intendgram` handle the page expects. There are no extension APIs
 * here, so everything is tunnelled through window.postMessage to relay.js.
 *
 * Unlike the old WebView build, `getSettings()` cannot be a synchronous call
 * into the host. It returns the last settings the host pushed, or null on the
 * very first pass (the host pushes the real values as soon as the port opens,
 * which is why intendgram.js reports "ready" and then applies them).
 */
(function () {
  if (window.Intendgram) return;

  var lastSettings = null;

  window.addEventListener(
    "message",
    function (e) {
      if (e.source !== window || !e.data || e.data.__igFromHost !== true) return;
      var m = e.data.msg;
      if (!m || !m.cmd) return;
      if (m.cmd === "settings") lastSettings = m.arg;
      try {
        if (window.__ig && typeof window.__ig.cmd === "function") {
          window.__ig.cmd({ cmd: m.cmd, arg: m.arg });
        }
      } catch (err) { /* never let a host message break the page */ }
    },
    false
  );

  window.Intendgram = {
    post: function (json) {
      try {
        window.postMessage({ __igToHost: true, payload: json }, "*");
      } catch (e) { /* never let reporting break the page */ }
    },
    getSettings: function () {
      try {
        return lastSettings ? JSON.stringify(lastSettings) : null;
      } catch (e) {
        return null;
      }
    },
    bridgeVersion: function () {
      return 1;
    }
  };
})();
