// Obert (Android) — runs the Chrome-extension paywall engine inside WebView.
// Everything is wrapped in one function so `chrome` and `Readability` stay private to the engine
// (pages that sniff window.chrome are not affected). Native side: addWebMessageListener("obertBridge").
(function () {
  if (window.__obertLoaded) return;
  window.__obertLoaded = true;
  var bridge = window.obertBridge;
  var pending = new Map(), seq = 0, listeners = [];
  if (bridge) {
    bridge.onmessage = function (e) {
      try {
        var r = JSON.parse(e.data);
        var p = pending.get(r.id);
        if (p) { pending.delete(r.id); p(r.result === undefined ? null : r.result); }
      } catch (_) {}
    };
  }
  var chrome = {
    runtime: {
      sendMessage: function (msg) {
        return new Promise(function (resolve) {
          if (!bridge) return resolve(null);
          var id = ++seq;
          pending.set(id, resolve);
          bridge.postMessage(JSON.stringify({ id: id, msg: msg }));
          setTimeout(function () { if (pending.has(id)) { pending.delete(id); resolve(null); } }, 30000);
        });
      },
      onMessage: { addListener: function (fn) { listeners.push(fn); } }
    }
  };
  window.__obertDispatch = function (msg) {
    return new Promise(function (resolve) {
      var done = false;
      var reply = function (v) { if (!done) { done = true; resolve(v === undefined ? null : v); } };
      listeners.forEach(function (fn) { try { fn(msg, {}, reply); } catch (_) {} });
      setTimeout(function () { reply(null); }, 2500);
    });
  };
  window.__obertSaveFile = function (name, html) { return chrome.runtime.sendMessage({ type: 'SAVE_FILE', name: name, html: html }); };
/*ENGINE*/
})();
