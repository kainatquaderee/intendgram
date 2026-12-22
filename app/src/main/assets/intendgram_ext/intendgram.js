/*
 * intendgram.js — injected into every page at document start.
 *
 * Three jobs, nothing else:
 *   1. Remove Instagram's first-party ads. These are served from instagram.com
 *      like any normal post, so a URL blacklist can never reach them. We drop
 *      them out of the GraphQL/JSON response *before Instagram's React tree sees
 *      them* — an ad that never enters the feed list can never be rendered, and,
 *      unlike hiding a rendered post, this leaves Instagram's virtualised feed
 *      sizing completely untouched (hiding a mounted post poisons its size
 *      estimator and blanks the feed on a hard fling).
 *   2. Hide Instagram's own top header, so the app has one header — ours.
 *   3. Kill the "open in the app" / install nags and their deep links.
 *
 * The host drives it through window.__ig.cmd(...) and reads reports back through
 * Intendgram.post(...). Keep this file boring and defensive: it runs inside a
 * page we do not control and must never throw.
 */
(function () {
  if (window.__ig) return;

  var cfg = {
    hideSponsored: true,   // drop feed `ad` nodes / reels ad units
    hideSuggested: true,   // drop feed "Suggested for you" fillers
    hideChrome: true       // hide Instagram's top bar
  };

  var removed = 0;
  var origParse = JSON.parse;

  function noteFiltered(changed) {
    if (!changed) return;
    removed++;
    report("blocked", { count: removed });
  }

  /* ------------------------------------------------------------ reporting */

  function report(type, extra) {
    try {
      if (!window.Intendgram || !Intendgram.post) return;
      var msg = { type: type, top: window.top === window ? 1 : 0 };
      if (extra) for (var k in extra) msg[k] = extra[k];
      Intendgram.post(JSON.stringify(msg));
    } catch (e) { /* never let reporting break the page */ }
  }

  /* ------------------------------------------------- layer 1: ad data removal */
  //
  // Confirmed on device. Every ad Instagram shows us arrives as data first:
  //
  //   feed   xdt_api__v1__feed__timeline__connection.edges[]
  //            node.ad           -> paid "Ad" / "Sponsored" post
  //            node.explore_story -> "Suggested for you" filler post
  //   reels  xdt_injected_reels_units.ad_media_items[]
  //            { __typename:"XDTAdMediaItem", ad_id, client_gap_rules{...}, items[] }
  //
  // Instagram loads all of this with XMLHttpRequest (not fetch). We rewrite the
  // response in place: filter JSON -> mutated JSON. Nothing else changes.

  function isAdNode(n) {
    if (!n || typeof n !== "object") return false;
    if (n.ad != null) return true;                       // feed ad slot
    if (n.ad_id != null && typeof n.__typename === "string" && /ad/i.test(n.__typename)) {
      return true;                                      // injected ad unit
    }
    return false;
  }

  function isFillerNode(n) {
    if (!cfg.hideSuggested) return false;
    return !!(n && typeof n === "object" && n.explore_story != null);
  }

  // Returns true if the object (recursively) carried any ad that we dropped.
  //
  // Ads only ever live at an edge/unit level, so once a list is handled we do
  // NOT descend into its elements — the walk stays shallow and cheap.
  function filterObj(o) {
    if (!o || typeof o !== "object") return false;
    var changed = false;

    // Feed / clips connections: keep only real posts.
    if (Array.isArray(o.edges)) {
      var kept = [];
      for (var i = 0; i < o.edges.length; i++) {
        var e = o.edges[i];
        var n = e && e.node;
        if (!cfg.hideSponsored || (!isAdNode(n) && !isFillerNode(n))) kept.push(e);
      }
      if (kept.length !== o.edges.length) {
        if (typeof o.count === "number") o.count = kept.length;
        o.edges = kept;
        changed = true;
      }
    }

    for (var k in o) {
      if (k === "edges") continue;
      var v = o[k];
      if (!v || typeof v !== "object") continue;
      if (Array.isArray(v)) {
        // Array of nodes (reels ad units, injected units, …): drop the ad ones.
        var ad = false;
        for (var j = 0; cfg.hideSponsored && j < v.length; j++) if (isAdNode(v[j])) { ad = true; break; }
        if (ad) {
          var slim = [];
          for (j = 0; j < v.length; j++) if (!isAdNode(v[j])) slim.push(v[j]);
          o[k] = slim;
          changed = true;
        } else {
          for (j = 0; j < v.length; j++) if (filterObj(v[j])) changed = true;
        }
      } else if (filterObj(v)) {
        changed = true;
      }
    }
    return changed;
  }

  function hasAdMarker(t) {
    // Cheap gate: only ad-bearing payloads carry these markers.
    return t.indexOf("ad_id") >= 0 || t.indexOf("explore_story") >= 0 ||
      t.indexOf('"ad":') >= 0;
  }

  function filterText(t) {
    if (typeof t !== "string" || !hasAdMarker(t)) return t;
    var j;
    try { j = origParse(t); } catch (e) { return t; }
    var changed;
    try { changed = filterObj(j); } catch (e) { return t; }
    if (!changed) return t;
    noteFiltered(true);
    try { return JSON.stringify(j); } catch (e) { return t; }
  }

  function forgettable(url) {
    return typeof url === "string" && /graphql|api\/v1/.test(url);
  }

  // Patch XMLHttpRequest so any read of the body goes through the filter, no
  // matter *when* Instagram reads it. We can't rely on listener ordering — its
  // own load handler often runs before ours — so we intercept the accessors.
  (function patchXhr() {
    var P = window.XMLHttpRequest && window.XMLHttpRequest.prototype;
    if (!P) return;
    var rt = Object.getOwnPropertyDescriptor(P, "responseText");
    var rp = Object.getOwnPropertyDescriptor(P, "response");
    var oo = P.open, os = P.send;

    P.open = function (m, u) {
      try { this.__igU = typeof u === "string" ? u : String(u); } catch (e) { this.__igU = ""; }
      return oo.apply(this, arguments);
    };

    // Filter once, the first time the body is read after it's complete.
    function filtered(xhr) {
      if (xhr.__igDone) return xhr.__igFT;
      xhr.__igDone = true;
      try {
        var raw = rt.get.call(xhr);
        xhr.__igFT = forgettable(xhr.__igU) ? filterText(raw) : raw;
      } catch (e) { xhr.__igFT = undefined; }
      return xhr.__igFT;
    }

    if (rt && rt.get) {
      Object.defineProperty(P, "responseText", {
        configurable: true, enumerable: true,
        get: function () {
          var t = rt.get.call(this);
          if (this.readyState === 4 && typeof t === "string") {
            var f = filtered(this);
            if (typeof f === "string") return f;
          }
          return t;
        }
      });
    }

    if (rp && rp.get) {
      Object.defineProperty(P, "response", {
        configurable: true, enumerable: true,
        get: function () {
          var t = this.responseType;
          if (this.readyState === 4 && (t === "" || t === "text")) {
            var f = filtered(this);
            if (typeof f === "string") return f;
          }
          if (this.readyState === 4 && t === "json") {
            try {
              var o = rp.get.call(this);
              if (o && typeof o === "object" && forgettable(this.__igU)) {
                if (this.__igFObj === undefined) {
                  var j = origParse(JSON.stringify(o));
                  var ch = filterObj(j);
                  if (ch) noteFiltered(true);
                  this.__igFObj = ch ? j : o;
                }
                return this.__igFObj;
              }
              return o;
            } catch (e) { /* fall through */ }
          }
          return rp.get.call(this);
        }
      });
    }
  })();

  // The desktop build also delivers data outside XHR: inline preloaded JSON
  // (SSR / Relay payloads parsed with JSON.parse or handed to
  // __additionalDataLoaded) and fetch(). Filter all of those at the same
  // object level before React can mount an ad.
  (function patchParse() {
    if (typeof origParse !== "function") return;
    JSON.parse = function (text) {
      var out = origParse.apply(JSON, arguments);
      try {
        if (typeof text === "string" && hasAdMarker(text) &&
            out && typeof out === "object" && filterObj(out)) {
          noteFiltered(true);
        }
      } catch (e) { /* never break parsing */ }
      return out;
    };
  })();

  (function patchFetch() {
    var of = window.fetch;
    if (typeof of !== "function") return;
    window.fetch = function (input) {
      var url = "";
      try {
        url = typeof input === "string" ? input
          : (input && typeof input.url === "string" ? input.url : String(input));
      } catch (e) {}
      var p = of.apply(this, arguments);
      if (!forgettable(url) || !p || typeof p.then !== "function") return p;
      return p.then(function (resp) {
        try {
          if (!resp || typeof resp.clone !== "function") return resp;
          return resp.clone().text().then(function (t) {
            var f = filterText(t);
            if (f === t) return resp;
            var r = new Response(f, {
              status: resp.status, statusText: resp.statusText, headers: resp.headers
            });
            try {
              Object.defineProperty(r, "url", { value: resp.url });
            } catch (e) {}
            return r;
          }).catch(function () { return resp; });
        } catch (e) { return resp; }
      });
    };
  })();

  (function hookPreload() {
    try {
      var cur;
      var d = Object.getOwnPropertyDescriptor(window, "__additionalDataLoaded");
      if (d && !d.configurable) return;
      Object.defineProperty(window, "__additionalDataLoaded", {
        configurable: true,
        get: function () { return cur; },
        set: function (fn) {
          if (typeof fn !== "function") { cur = fn; return; }
          cur = function (path, data) {
            try {
              if (data && typeof data === "object" && filterObj(data)) {
                noteFiltered(true);
              }
            } catch (e) {}
            return fn.apply(this, arguments);
          };
        }
      });
    } catch (e) { /* page may not use preloads */ }
  })();

  /* -------------------------------------------------- layer 2: app-promo removal */
  // Instagram nags web visitors to install/open its app ("Open in app",
  // "Get the app", the Play-Store banner...). The user is already in a client;
  // these links are dead weight and, worse, give the game away that this is a
  // web view. Kill them all.
  var PROMO = {
    "open in app": 1, "open the app": 1, "open app": 1, "get the app": 1,
    "open instagram": 1, "open in instagram": 1, "use the app": 1, "use app": 1,
    "get instagram": 1, "install app": 1, "install the app": 1, "get it on google play": 1,
    "continue in app": 1, "open in the app": 1, "try the app": 1,
    "use instagram lite": 1, "open instagram lite": 1, "get instagram lite": 1
  };

  // Hides without counting as an ad. Idempotent.
  function hideSoft(node) {
    if (!node || node.dataset === undefined || node.dataset.igpromo === "1") return;
    node.dataset.igpromo = "1";
    node.style.display = "none";
  }

  // The clickable box to remove for a promo label: the surrounding link/button,
  // else the label's parent if that parent is itself small (a bar, not the feed).
  function promoBox(el) {
    var a = el.closest("a[href], button, [role='button']");
    if (a && a.closest("article") == null) return a;
    var p = el.parentElement;
    if (p && (p.textContent || "").length < 240) return p;
    return null;
  }

  function hidePromos() {
    // Only scan leaf text nodes under common promo containers, not the whole tree
    var selectors = 'a[href*="instagram.com"], a[href*="play.google.com"], a[href*="apps.apple.com"], [data-testid*="promo"], [data-testid*="nag"], [role="dialog"]';
    var candidates = document.querySelectorAll(selectors);
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (el.children.length) continue;
      var t = (el.textContent || "").trim().toLowerCase();
      if (t && t.length <= 24 && PROMO[t]) hideSoft(promoBox(el));
    }
    // Also check leaf text elements for exact promo matches
    var texts = document.querySelectorAll("span:not(:has(*)), h2:not(:has(*)), h3:not(:has(*)), button:not(:has(*)), div:not(:has(*))");
    for (var j = 0; j < texts.length; j++) {
      var tx = texts[j];
      var t2 = (tx.textContent || "").trim().toLowerCase();
      if (t2 && t2.length <= 24 && PROMO[t2]) hideSoft(promoBox(tx));
    }
  }

  // Neutralise deep links that would hand off to the Instagram (or Play Store)
  // app. Capturing the event before Instagram's own handlers run is the point.
  function blockAppHandoff(e) {
    var a = e.target && e.target.closest ? e.target.closest("a[href]") : null;
    if (!a) return;
    var h = (a.getAttribute("href") || "").toLowerCase();
    var dead = h.indexOf("instagram://") === 0 ||
      h.indexOf("intent://") === 0 ||
      h.indexOf("market://") === 0 ||
      (h.indexOf("play.google.com") >= 0 && h.indexOf("com.instagram") >= 0) ||
      (h.indexOf("apps.apple.com") >= 0 && h.indexOf("instagram") >= 0);
    if (dead) {
      e.preventDefault();
      e.stopPropagation();
      hideSoft(promoBox(a));
    }
  }

  /* ------------------------------------------- layer 2b: creator grid taps */
  // Profile grid tiles are plain links: /p/<code>/ for posts, /reel/<code>/ for
  // reels. Mobile web renders both as a cramped "post page" — for a reel that
  // is a small <video> box with likes underneath, not the player the Reels tab
  // gives you. A tap in the grid is corrected here, before Instagram's router
  // sees it:
  //   * reels open at /reels/<code>/, the real viewer: fullscreen, autoplay,
  //     vertical swipe to the next reel (same page the Reels tab opens);
  //   * posts keep their page, but the grid order is remembered so a
  //     horizontal swipe on the post shows the neighbouring post, like the
  //     app's swipeable post viewer.
  var GRID_KEY = "intendgram.grid";

  // Normalised viewer URL for a grid link, or "" when it is not a grid tile.
  function viewerPath(href) {
    var path = String(href || "").split("?")[0].split("#")[0];
    var reel = path.match(/^\/(?:[^\/]+\/)?reels?\/([A-Za-z0-9_-]+)\/?$/);
    if (reel) return "/reels/" + reel[1] + "/";
    var post = path.match(/^\/(?:[^\/]+\/)?p\/([A-Za-z0-9_-]+)\/?$/);
    if (post) return "/p/" + post[1] + "/";
    return "";
  }

  // Grid tiles in document order. Feed posts live inside <article> and are
  // never part of this list.
  function gridList() {
    var out = [];
    var seen = {};
    var links = document.querySelectorAll('a[href*="/p/"], a[href*="/reel"]');
    for (var i = 0; i < links.length; i++) {
      if (links[i].closest("article")) continue;
      var v = viewerPath(links[i].getAttribute("href"));
      if (!v || seen[v]) continue;
      seen[v] = 1;
      out.push(v);
    }
    return out;
  }

  function rememberGrid(anchor) {
    try {
      var items = gridList();
      if (items.length < 2) return;
      var at = items.indexOf(viewerPath(anchor.getAttribute("href")));
      sessionStorage.setItem(
        GRID_KEY,
        JSON.stringify({ items: items, index: at < 0 ? 0 : at })
      );
    } catch (e) { /* storage can be denied; swipe just won't have neighbours */ }
  }

  function routeGridTap(e) {
    if (e.defaultPrevented || e.button > 0 || e.metaKey || e.ctrlKey) return;
    var a = e.target && e.target.closest ? e.target.closest("a[href]") : null;
    if (!a || a.closest("article")) return;
    var path = String(a.getAttribute("href") || "").split("?")[0].split("#")[0];
    if (path.indexOf("/p/") < 0 && path.indexOf("/reel") < 0) return;
    rememberGrid(a);
    // Only the singular /reel/ link needs redirecting; /reels/ is already the
    // viewer, and /p/ posts keep their own page (swipe handles neighbours).
    if (!/^\/(?:[^\/]+\/)?reel\//.test(path)) return;
    var target = viewerPath(path);
    if (!target) return;
    e.preventDefault();
    e.stopPropagation();
    location.assign(target);
  }

  var swipeStart = null;
  var lastTap = null;

  // The post page's own carousel uses horizontal swipes too; when one is
  // present, the carousel wins and the grid does not steal the gesture.
  function carouselPresent() {
    return !!document.querySelector(
      'button[aria-label*="next" i], button[aria-label*="go back" i],' +
      'button[aria-label*="previous" i]'
    );
  }

  function onSwipeStart(e) {
    lastTap = null;
    if (!e.touches || e.touches.length !== 1) { swipeStart = null; return; }
    var top = (window.scrollY || document.documentElement.scrollTop || 0) <= 0;
    swipeStart = {
      x: e.touches[0].clientX,
      y: e.touches[0].clientY,
      atTop: top
    };
  }

  function onSwipeEnd(e) {
    var start = swipeStart;
    swipeStart = null;
    if (!start || !e.changedTouches || !e.changedTouches.length) return;
    var t = e.changedTouches[0];
    var dx = t.clientX - start.x;
    var dy = t.clientY - start.y;

    // ---- double tap = like (Instagram's signature feed gesture) ----------
    if (Math.abs(dx) < 30 && Math.abs(dy) < 30) {
      var now = Date.now();
      if (lastTap && now - lastTap.t < 320 &&
          Math.abs(t.clientX - lastTap.x) < 40 && Math.abs(t.clientY - lastTap.y) < 40) {
        lastTap = null;
        onDoubleTap(t.clientX, t.clientY);
        return;
      }
      lastTap = { t: now, x: t.clientX, y: t.clientY };
      return;
    }

    // ---- horizontal swipe between grid neighbours (post pages) -----------
    if (Math.abs(dx) >= 64 && Math.abs(dx) >= Math.abs(dy) * 1.6) {
      if (!/^\/p\/[^\/]+\/?$/.test(location.pathname || "")) return;
      if (carouselPresent()) return;
      var saved = null;
      try { saved = JSON.parse(sessionStorage.getItem(GRID_KEY) || "null"); } catch (err) { return; }
      if (!saved || !saved.items || saved.items.length < 2) return;
      var at = saved.items.indexOf(viewerPath(location.pathname));
      if (at < 0) return;
      var next = at + (dx < 0 ? 1 : -1);
      if (next < 0 || next >= saved.items.length) return;
      location.assign(saved.items[next]);
      return;
    }

    // ---- swipe down to dismiss a reel or story viewer ---------------------
    if (dy > 130 && Math.abs(dy) > Math.abs(dx) * 1.6) {
      var vp = location.pathname || "";
      if (/^\/(?:[^\/]+\/)?reels?\/[A-Za-z0-9_-]+\/?$/.test(vp) ||
          /^\/stories\/[^\/]+\/[^\/]+/.test(vp)) {
        history.back();
        return;
      }
    }

    // ---- pull down from the top = refresh (feed/profile/explore) ----------
    if (start.atTop && dy > 110 && Math.abs(dx) < Math.abs(dy) * 0.6) {
      var p = location.pathname || "";
      if (/^\/(reels?|stories|direct|accounts|p)\b/.test(p)) return;
      var el = e.target;
      if (el && el.closest && el.closest("input, textarea, [contenteditable='true']")) return;
      report("haptic", { kind: "refresh" });
      location.reload();
    }
  }

  // ---------- double-tap like + heart burst + haptics ---------------------
  function ensureNativeStyle() {
    if (document.getElementById("ig-native-style")) return;
    var st = document.createElement("style");
    st.id = "ig-native-style";
    st.textContent =
      "@keyframes igHeartPop{0%{transform:scale(.2);opacity:0}" +
      "20%{transform:scale(1.15);opacity:1}60%{transform:scale(1);opacity:1}" +
      "100%{transform:scale(1.3);opacity:0}}" +
      ".ig-heart-pop{position:fixed;width:96px;height:96px;margin:-48px 0 0 -48px;" +
      "pointer-events:none;z-index:2147483647;animation:igHeartPop .85s ease-out forwards}";
    (document.head || document.documentElement).appendChild(st);
  }

  function heartPop(x, y) {
    try {
      ensureNativeStyle();
      var el = document.createElement("div");
      el.className = "ig-heart-pop";
      el.style.left = x + "px";
      el.style.top = y + "px";
      el.innerHTML =
        '<svg viewBox="0 0 24 24" width="96" height="96" fill="#fff">' +
        '<path d="M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 ' +
        '7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 ' +
        '5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"/></svg>';
      document.documentElement.appendChild(el);
      setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 900);
    } catch (err) { /* the like still happened */ }
  }

  // The largest media element under the tap, searched inside the post scope.
  function mediaAt(x, y, scope) {
    var els = scope.getElementsByTagName("video");
    var i, r;
    for (i = 0; i < els.length; i++) {
      r = els[i].getBoundingClientRect();
      if (r.width >= 120 && r.height >= 120 && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
        return els[i];
      }
    }
    els = scope.getElementsByTagName("img");
    for (i = 0; i < els.length; i++) {
      r = els[i].getBoundingClientRect();
      if (r.width >= 120 && r.height >= 120 && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
        return els[i];
      }
    }
    return null;
  }

  // ---------- best-quality photo resolution for download -----------------
  // Walks up from a hit element to find the best image source: currentSrc,
  // srcset (widest), <picture> sources, data-* attributes, CSS backgrounds,
  // and blob:/data: URLs. Returns {url, type} where type is "http"|"blob"|"data".
  function absUrl(u) {
    try { return new URL(u, location.href).href; } catch (e) { return u; }
  }

  function stripQueryParam(u, key) {
    var qi = u.indexOf("?");
    if (qi < 0) return u;
    var hi = u.indexOf("#", qi);
    var base = u.substring(0, qi);
    var q = u.substring(qi + 1, hi < 0 ? u.length : hi);
    var hash = hi < 0 ? "" : u.substring(hi);
    var parts = q.split("&"), kept = [];
    for (var i = 0; i < parts.length; i++) {
      if (!parts[i]) continue;
      if (parts[i].split("=")[0] !== key) kept.push(parts[i]);
    }
    return base + (kept.length ? "?" + kept.join("&") : "") + hash;
  }

  function resolvePhotoUrl(el) {
    if (!el) return null;
    var candidates = [];
    function add(url, w) {
      if (!url || typeof url !== "string") return;
      candidates.push({ url: absUrl(url.trim()), w: w || 0 });
    }
    function addSrcset(srcset, w) {
      if (!srcset) return;
      var parts = srcset.split(",");
      for (var p = 0; p < parts.length; p++) {
        var seg = parts[p].trim().split(/\s+/);
        if (!seg[0]) continue;
        var px = parseFloat(seg[1]) || 0;
        add(seg[0], px || w);
      }
    }
    // Prefer the hit image itself over any neighbour in the same post.
    if (el.tagName === "IMG") {
      var nw = el.naturalWidth || 0;
      var rw = el.getBoundingClientRect().width || 0;
      var base = Math.max(nw, rw);
      add(el.currentSrc || el.src || "", base + 100000);
      addSrcset(el.getAttribute("srcset") || el.srcset || "", base + 100000);
    }
    var node = el;
    // Climb up to article or 8 levels
    for (var depth = 0; depth < 8 && node; depth++, node = node.parentElement) {
      // <img> elements
      var imgs = node.tagName === "IMG" ? [node] : node.querySelectorAll("img");
      for (var i = 0; i < imgs.length; i++) {
        var img = imgs[i];
        var r = img.getBoundingClientRect();
        var width = Math.max(img.naturalWidth || 0, r.width || 0);
        // Prefer an image that actually covers screen space (skip hidden/offscreen clones)
        if (r.width < 40 || r.height < 40) {
          if (img.naturalWidth > 0 && img.currentSrc) candidates.push({ url: absUrl(img.currentSrc), w: 1 });
          continue;
        }
        add(img.currentSrc || img.src || "", width);
        addSrcset(img.getAttribute("srcset") || img.srcset || "", width);
      }
      // <picture> <source> elements
      var sources = node.querySelectorAll("picture source[srcset]");
      for (var s = 0; s < sources.length; s++) {
        addSrcset(sources[s].getAttribute("srcset") || "", 0);
      }
      // data-* attributes that might hold image URLs
      if (node.dataset) {
        for (var dk in node.dataset) {
          var dv = node.dataset[dk];
          if (typeof dv === "string" && /^(https?:\/\/|data:image\/|blob:)/i.test(dv)) {
            add(dv, depth === 0 ? 500 : 0);
          }
        }
      }
      // CSS background-image
      try {
        var bg = getComputedStyle(node).backgroundImage;
        if (bg && bg !== "none") {
          var m = bg.match(/url\(["']?(.*?)["']?\)/);
          if (m && m[1]) add(m[1], depth === 0 ? 500 : 0);
        }
      } catch (e) {}
      // Stop at article boundary
      if (node.tagName === "ARTICLE") break;
    }
    if (!candidates.length) return null;
    // Sort by width descending, pick best
    candidates.sort(function (a, b) { return b.w - a.w; });
    var best = candidates[0].url;
    if (/^https?:/i.test(best)) {
      // Strip Instagram quality suffixes to get original resolution
      // e.g., ?stp=dst-jpg_e35_s640x640_... → remove only the stp param
      best = stripQueryParam(best, "stp");
      // Remove path size constraints like /s640x640/ or _s640x640 before extension
      best = best.replace(/\/s\d+x\d+(?=\/)/, "");
      best = best.replace(/_s\d+x\d+(?=\.\w{3,4}(?:[?#]|$))/, "");
    }
    var type = "http";
    if (/^blob:/i.test(best)) type = "blob";
    else if (/^data:/i.test(best)) type = "data";
    return { url: best, type: type };
  }

  // Largest reasonably-sized image currently visible in the viewport.
  function visiblePhoto() {
    var vw = window.innerWidth || document.documentElement.clientWidth || 0;
    var vh = window.innerHeight || document.documentElement.clientHeight || 0;
    var imgs = document.querySelectorAll("img");
    var best = null, bestArea = 0;
    for (var i = 0; i < imgs.length; i++) {
      var img = imgs[i];
      var r = img.getBoundingClientRect();
      if (r.width < 60 || r.height < 60) continue;
      if (r.bottom <= 0 || r.right <= 0 || r.top >= vh || r.left >= vw) continue;
      var area = r.width * r.height;
      if (area > bestArea) { best = img; bestArea = area; }
    }
    return best;
  }

  function photoTargetAt(x, y) {
    var el = document.elementFromPoint(x, y);
    if (!el) return null;
    var node = el;
    for (var d = 0; d < 8 && node; d++, node = node.parentElement) {
      if (node.tagName === "IMG") {
        var nr = node.getBoundingClientRect();
        if (nr.width >= 60 && nr.height >= 60) return node;
      }
      var imgs = node.querySelectorAll ? node.querySelectorAll("img") : [];
      for (var i = 0; i < imgs.length; i++) {
        var r = imgs[i].getBoundingClientRect();
        if (r.width >= 60 && r.height >= 60 &&
            x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
          return imgs[i];
        }
      }
      if (node.tagName === "ARTICLE") break;
    }
    return el;
  }

  // Convert blob: URL to base64 data URL via fetch + FileReader
  function blobToDataUrl(blobUrl, cb) {
    try {
      fetch(blobUrl).then(function (r) { return r.blob(); }).then(function (blob) {
        var reader = new FileReader();
        reader.onloadend = function () { cb(reader.result); };
        reader.onerror = function () { cb(null); };
        reader.readAsDataURL(blob);
      }).catch(function () { cb(null); });
    } catch (e) { cb(null); }
  }

  function sendPhotoResult(result) {
    if (!result || !result.url) { report("photo", { url: "" }); return; }
    if (result.type === "blob") {
      blobToDataUrl(result.url, function (dataUrl) {
        report("photo", { url: dataUrl || "", type: "data" });
      });
    } else {
      report("photo", { url: result.url, type: result.type });
    }
  }

  // Resolve the best photo at coordinates (or the largest visible one) and
  // report it back to the host for saving.
  function resolvePhoto(arg) {
    arg = arg || {};
    var hasPoint = typeof arg.x === "number" && typeof arg.y === "number";
    try {
      var target = hasPoint ? photoTargetAt(arg.x, arg.y) : null;
      var result = target ? resolvePhotoUrl(target) : null;
      if (!result || !result.url) {
        result = resolvePhotoUrl(visiblePhoto());
      }
      sendPhotoResult(result);
    } catch (e) { report("photo", { url: "" }); }
  }

  // ---------- per-post download pill under every photo post ---------------
  // The largest photo in a feed <article>, ignoring avatars and video posts.
  function postPhoto(article) {
    if (!article) return null;
    var vs = article.querySelectorAll("video");
    for (var v = 0; v < vs.length; v++) {
      var vr = vs[v].getBoundingClientRect();
      if (vr.width >= 120 && vr.height >= 120) return null;
    }
    var imgs = article.querySelectorAll("img");
    var best = null, bestArea = 0;
    for (var i = 0; i < imgs.length; i++) {
      var img = imgs[i];
      if (img.closest("header")) continue;
      var r = img.getBoundingClientRect();
      var w = Math.max(r.width || 0, img.naturalWidth || 0);
      var h = Math.max(r.height || 0, img.naturalHeight || 0);
      if (w < 120 || h < 120) continue;
      var area = w * h;
      if (area > bestArea) { best = img; bestArea = area; }
    }
    return best;
  }

  function addPostPill(article) {
    try {
      var wrap = document.createElement("div");
      wrap.className = "ig-dl-wrap";
      wrap.style.cssText =
        "display:flex;justify-content:center;padding:4px 0 14px;width:100%;box-sizing:border-box;";
      var btn = document.createElement("button");
      btn.type = "button";
      btn.className = "ig-dl-pill";
      btn.setAttribute("aria-label", "Download photo");
      btn.innerHTML =
        '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor"' +
        ' stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" style="display:block">' +
        '<path d="M12 3v12"/><path d="M7 11l5 5 5-5"/><path d="M5 20h14"/></svg>' +
        "<span>Download photo</span>";
      btn.style.cssText =
        "appearance:none;-webkit-tap-highlight-color:transparent;border:0;border-radius:999px;" +
        "background:#E1306C;color:#fff;font:600 13px/1 -apple-system,BlinkMacSystemFont," +
        "'Segoe UI',Roboto,Helvetica,Arial,sans-serif;padding:10px 18px;display:inline-flex;" +
        "align-items:center;gap:7px;cursor:pointer;box-shadow:0 2px 10px rgba(0,0,0,.35);";
      function onTap(ev) {
        try { ev.preventDefault(); ev.stopPropagation(); } catch (e) {}
        try { report("haptic", { kind: "click" }); } catch (e) {}
        var img = postPhoto(article);
        var result = img ? resolvePhotoUrl(img) : null;
        if (!result || !result.url) result = resolvePhotoUrl(article);
        sendPhotoResult(result);
      }
      btn.addEventListener("click", onTap);
      btn.addEventListener("mousedown", function (e) { e.stopPropagation(); });
      btn.addEventListener("touchstart", function (e) { e.stopPropagation(); }, { passive: true });
      wrap.appendChild(btn);
      article.appendChild(wrap);
    } catch (e) { /* never break the feed */ }
  }

  // Idempotent: adds one pill per photo post and re-adds it if React drops it.
  function installPostPills() {
    try {
      var arts = document.querySelectorAll("article");
      for (var i = 0; i < arts.length; i++) {
        var art = arts[i];
        var existing = art.querySelector(".ig-dl-pill");
        if (existing) {
          if (postPhoto(art)) continue;
          var wrap = existing.parentElement;
          if (wrap && wrap.className === "ig-dl-wrap") wrap.remove();
          else existing.remove();
          continue;
        }
        if (!postPhoto(art)) continue;
        addPostPill(art);
      }
    } catch (e) { /* best-effort */ }
  }

  function likeButton(scope) {
    var unlike = scope.querySelector('[aria-label="Unlike"]');
    if (unlike) return null; // already liked; native double-tap never unlikes
    var like = scope.querySelector('[aria-label="Like"]');
    if (!like) return null;
    if (like.tagName === "BUTTON" || like.getAttribute("role") === "button") return like;
    return like.closest("button, [role='button']") || like;
  }

  function onDoubleTap(x, y) {
    try {
      var target = document.elementFromPoint(x, y);
      if (!target || target.closest("a, button, input, textarea, [contenteditable='true']")) return;
      var scope = (target.closest("article") || target.closest("main") || document);
      if (!mediaAt(x, y, scope)) return;
      var btn = likeButton(scope);
      if (btn) { try { btn.click(); } catch (err) {} }
      heartPop(x, y);
      report("haptic", { kind: "like" });
    } catch (err) { /* never break the page */ }
  }

  // ---------- report video playback so the host can hold the screen on ---
  var wasPlaying = false;
  function reportPlaying() {
    try {
      var now = false;
      var vs = document.getElementsByTagName("video");
      for (var i = 0; i < vs.length; i++) {
        if (!vs[i].paused && !vs[i].ended && vs[i].readyState >= 2) { now = true; break; }
      }
      if (now !== wasPlaying) {
        wasPlaying = now;
        report("playing", { value: now });
      }
    } catch (err) { /* ignore */ }
  }

  /* ------------------------------------------------------ layer 3: branding */

  // Instagram's global top bar is a <header> (or role=banner) that is not part
  // of a feed post. Post headers live inside <article>, so skipping those is
  // enough to tell the two apart without depending on hashed class names.
  function isGlobalHeader(el) {
    if (el.closest("article")) return false;
    var r = el.getBoundingClientRect();
    if (r.height <= 0 || r.top >= 150) return false;
    // The profile page's identity block (avatar, counts, bio, follow/edit
    // buttons) is also a <header> pinned at the top. It is much taller than
    // the app's 52px nav bar and always carries the followers/following links,
    // so neither test may hide it.
    if (el.querySelector('a[href*="/followers"], a[href*="/following"]')) return false;
    return r.height < 110;
  }

  function hideTopBar() {
    if (!cfg.hideChrome) {
      var shown = document.querySelectorAll("[data-igbar]");
      for (var s = 0; s < shown.length; s++) {
        shown[s].style.display = "";
        delete shown[s].dataset.igbar;
      }
      return;
    }
    var bars = document.querySelectorAll("header, [role='banner']");
    for (var i = 0; i < bars.length; i++) {
      var el = bars[i];
      if (el.dataset.igbar === "1" || !isGlobalHeader(el)) continue;
      el.dataset.igbar = "1";
      el.style.display = "none";
    }
  }

  // Instagram's mobile web layout pins its own five-icon bottom bar to the
  // viewport. The native shell now draws that bar, so the web one is redundant
  // (and would stack above ours). It is found by its fixed ancestor of the
  // /reels/ and /explore/ links that sits flush with the bottom, never by
  // hashed class names.
  function hideBottomNav() {
    if (!cfg.hideChrome) {
      var shown = document.querySelectorAll("[data-igbar='bottom']");
      for (var s = 0; s < shown.length; s++) {
        shown[s].style.display = "";
        delete shown[s].dataset.igbar;
      }
      return;
    }
    var vh = window.innerHeight || document.documentElement.clientHeight || 0;
    if (!vh) return;
    var links = document.querySelectorAll('a[href="/reels/"], a[href="/explore/"]');
    for (var i = 0; i < links.length; i++) {
      var r = links[i].getBoundingClientRect();
      if (r.bottom < vh - 160) continue;
      var p = links[i];
      for (var k = 0; k < 24 && p; k++) {
        if (p.dataset && p.dataset.igbar === "bottom") break;
        var cs = getComputedStyle(p);
        if (cs.position === "fixed") {
          var pr = p.getBoundingClientRect();
          if (pr.height > 20 && pr.height < 120 && pr.bottom > vh - 12) {
            p.dataset.igbar = "bottom";
            p.style.display = "none";
          }
          break;
        }
        p = p.parentElement;
      }
    }
  }

  // Unread counts for the native header's notification/message icons. Instagram
  // renders them in both its hidden bottom bar and desktop sidebar; scan the
  // links' own labels and leaf text, never the feed.
  var lastBadgeKey = "";
  function badgeCount(link) {
    try {
      var label = (link.getAttribute("aria-label") || "") + " " + (link.getAttribute("title") || "");
      var m = label.match(/(\d{1,3})\+?/);
      if (m && /(unread|new|notification|message|badge|count)/i.test(label)) {
        return parseInt(m[1], 10) || 1;
      }
      if (/unread|new notification|new message/i.test(label)) return 1;
      var kids = link.querySelectorAll("span, div, [aria-label]");
      for (var i = 0; i < kids.length; i++) {
        var el = kids[i];
        var t = (el.textContent || "").trim();
        if (el.children.length === 0) {
          if (/^\d{1,3}\+?$/.test(t)) return parseInt(t, 10) || 1;
        }
        var al = (el.getAttribute("aria-label") || "").trim();
        if (/^\d{1,3}\+?$/.test(al)) return parseInt(al, 10) || 1;
        var am = al.match(/(\d{1,3})\+?\s*(unread|new|messages?|notifications?)/i);
        if (am) return parseInt(am[1], 10) || 1;
        var tm = t.match(/(\d{1,3})\+?\s*(unread|new)/i);
        if (tm) return parseInt(tm[1], 10) || 1;
      }
    } catch (e) {}
    return 0;
  }

  function reportBadges() {
    try {
      var acts = 0, msgs = 0;
      var links = document.querySelectorAll(
        'a[href*="/accounts/activity"], a[href*="/notifications"], a[href*="/direct/inbox"]'
      );
      for (var i = 0; i < links.length; i++) {
        var href = links[i].getAttribute("href") || "";
        var c = badgeCount(links[i]);
        if (!c) continue;
        if (href.indexOf("/direct/") >= 0) msgs = Math.max(msgs, c);
        else acts = Math.max(acts, c);
      }
      var key = acts + "|" + msgs;
      if (key === lastBadgeKey) return;
      lastBadgeKey = key;
      report("badges", { activity: acts, messages: msgs });
    } catch (e) { /* badges are best-effort */ }
  }

  // Coalesce bursts of mutations into one pass.
  var scheduled = false;
  var pageVisible = !document.hidden;
  function schedule() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(function () {
      scheduled = false;
      // Skip heavy work when page is hidden
      if (!pageVisible) return;
      hideTopBar();
      hideBottomNav();
      hidePromos();
      installPostPills();
      reportAccount();
      reportBadges();
    }, 200);
  }

  /* ------------------------------------------------------- account & clicks */

  var lastAccountKey = "";

  // Tells the host which profile this session is signed in as. Instagram's
  // avatar in the nav carries alt="<username>'s profile picture".
  function reportAccount() {
    try {
      var path = location.pathname || "";
      var loggedOut = path.indexOf("/accounts/login") === 0 ||
        path.indexOf("/accounts/emailsignup") === 0 ||
        path.indexOf("/accounts/signup") === 0;
      if (!loggedOut && document.querySelector('input[name="username"]') &&
          document.querySelector('input[name="password"]') &&
          !document.querySelector('img[alt$="profile picture"]')) {
        loggedOut = true;
      }
      var username = "";
      var avatar = "";
      if (!loggedOut) {
        var imgs = document.querySelectorAll('img[alt$="profile picture"], img[alt$="\'s profile picture"]');
        for (var i = 0; i < imgs.length; i++) {
          var alt = imgs[i].getAttribute("alt") || "";
          var m = alt.match(/^(.+?)'s profile picture$/i);
          if (m && m[1]) {
            username = m[1];
            avatar = imgs[i].currentSrc || imgs[i].src || "";
            if (avatar) break;
          }
        }
        if (!username) {
          var links = document.querySelectorAll('a[href^="/"][href$="/"]');
          for (var j = 0; j < links.length; j++) {
            var href = links[j].getAttribute("href") || "";
            if (href.length < 3 || links[j].closest("article")) continue;
            var seg = href.slice(1, -1).split("/")[0];
            if (seg && seg !== "explore" && seg !== "reels" && seg !== "direct" &&
                seg !== "accounts" && seg !== "stories" && seg !== "search" &&
                seg !== "notifications" && seg !== "your_activity") {
              username = seg;
              break;
            }
          }
        }
      }
      var key = loggedOut ? "out" : (username + "|" + avatar);
      if (key === lastAccountKey) return;
      lastAccountKey = key;
      report("account", { username: username, avatar: avatar, loggedOut: loggedOut });
    } catch (e) { /* never let account detection break the page */ }
  }

  // Clicks the live settings row whose label matches, so the host's native
  // settings hub opens Instagram's real subpage. Reports whether it matched.
  function clickLabel(label) {
    var want = String(label || "").trim().toLowerCase();
    if (!want) return false;
    var els = document.querySelectorAll("a, button, [role='button'], span, div");
    var best = null;
    var i, el, t;
    for (i = 0; i < els.length; i++) {
      el = els[i];
      if (el.children.length) continue;
      t = (el.textContent || "").trim().toLowerCase();
      if (t === want && !el.closest("article")) { best = el; break; }
    }
    if (!best) {
      for (i = 0; i < els.length; i++) {
        el = els[i];
        if (el.children.length > 2) continue;
        t = (el.textContent || "").trim().toLowerCase();
        if (t === want && !el.closest("article")) { best = el; break; }
      }
    }
    if (!best) return false;
    try { best.scrollIntoView({ block: "center" }); } catch (e) {}
    var target = best.closest("a, button, [role='button']") || best;
    try { target.click(); } catch (e) {
      try { best.click(); } catch (e2) { return false; }
    }
    return true;
  }

  // The desktop create composer has no URL of its own: it opens from the left
  // sidebar "+" (Create). The host asks for this after loading home with a
  // desktop UA in the in-app overlay.
  function openCreate() {
    if (window.top !== window) return;
    var tries = 0;
    var lastClick = 0;
    var clicks = 0;
    function findTrigger() {
      var sel = [
        'a[href*="/create"]',
        'a[aria-label*="Create" i]',
        'a[aria-label*="New post" i]',
        'button[aria-label*="Create" i]',
        '[role="button"][aria-label*="Create" i]'
      ];
      for (var s = 0; s < sel.length; s++) {
        var el = document.querySelector(sel[s]);
        if (el) return el.closest("a, button, [role='button']") || el;
      }
      // The desktop sidebar entry is `<a href="#">New postCreate</a>`.
      var all = document.querySelectorAll("a, button, [role='button']");
      for (var i = 0; i < all.length; i++) {
        if (all[i].closest("article")) continue;
        var t = (all[i].textContent || "").trim().toLowerCase();
        if (t.indexOf("create") >= 0 && t.length <= 24) return all[i];
      }
      return null;
    }
    function modalOpen() {
      if (document.querySelector('input[type="file"]')) return true;
      if (document.querySelector('[role="dialog"]')) return true;
      return (document.body && (document.body.innerText || "").indexOf("Create new post") >= 0);
    }
    function attempt() {
      if (modalOpen()) return;
      var now = Date.now();
      var el = findTrigger();
      if (el && now - lastClick > 1200) {
        lastClick = now;
        clicks++;
        try {
          el.dispatchEvent(new MouseEvent("mousedown", { bubbles: true, cancelable: true }));
          el.dispatchEvent(new MouseEvent("mouseup", { bubbles: true, cancelable: true }));
          el.click();
        } catch (e) {}
      }
      tries++;
      if (tries < 80) setTimeout(attempt, 250);
    }
    attempt();
  }

  // Inbound share: open the create modal, then click its "Select from device"
  // control so the page asks for a file and the host can satisfy that prompt
  // with the shared files it staged.
  function openShare(arg) {
    if (window.top !== window) return;
    var files = arg && arg.files ? arg.files : [];
    openCreate();
    var tries = 0;
    var done = false;
    function buildFiles() {
      var dt = new DataTransfer();
      for (var i = 0; i < files.length; i++) {
        var f = files[i];
        var bin = atob(f.data);
        var arr = new Uint8Array(bin.length);
        for (var j = 0; j < bin.length; j++) arr[j] = bin.charCodeAt(j);
        dt.items.add(new File([arr], f.name || ("share_" + i + ".jpg"), {
          type: f.mime || "application/octet-stream"
        }));
      }
      return dt;
    }
    function attempt() {
      if (done) return;
      var input = document.querySelector('input[type="file"]');
      if (input && files.length) {
        done = true;
        try {
          var dt = buildFiles();
          input.files = dt.files;
          input.dispatchEvent(new Event("input", { bubbles: true }));
          input.dispatchEvent(new Event("change", { bubbles: true }));
          report("shared", { ok: true });
        } catch (e) { /* ignore */ }
        return;
      }
      if (input && !files.length) {
        done = true;
        try { input.click(); } catch (e) {}
        return;
      }
      tries++;
      if (tries < 120) setTimeout(attempt, 250);
    }
    attempt();
  }

  // Native search button: open Explore's search box and focus it. Instagram's
  // mobile Explore header renders a search input; on other layouts a Search
  // control is clicked instead.
  function focusSearch() {
    if (window.top !== window) return;
    var tries = 0;
    function attempt() {
      var input = document.querySelector(
        'input[placeholder*="Search" i], input[aria-label*="Search" i], input[type="search"]'
      );
      if (input) {
        try { input.focus(); input.click(); } catch (e) {}
        return;
      }
      var all = document.querySelectorAll('a, button, [role="button"], [aria-label*="Search" i]');
      for (var i = 0; i < all.length; i++) {
        if (all[i].closest("article")) continue;
        var t = (all[i].textContent || "").trim().toLowerCase();
        var a = (all[i].getAttribute("aria-label") || "").trim().toLowerCase();
        if (t === "search" || a === "search" || a.indexOf("search") >= 0) {
          try { all[i].click(); } catch (e) {}
          return;
        }
      }
      tries++;
      if (tries < 40) setTimeout(attempt, 250);
    }
    attempt();
  }

  // GeckoView has no Web Share API or reliable async clipboard; bridge both to
  // the host so Instagram's own Share / Copy link buttons work.
  function installWebBridges() {
    try {
      var navProto = window.Navigator && window.Navigator.prototype;
      if (navProto) {
        try {
          Object.defineProperty(navProto, "canShare", {
            configurable: true,
            writable: true,
            value: function (data) {
              return !!(data && (data.text || data.url || data.title || data.files));
            }
          });
        } catch (e) {}
        try {
          Object.defineProperty(navProto, "share", {
            configurable: true,
            writable: true,
            value: function (data) {
              data = data || {};
              report("share", {
                title: String(data.title || ""),
                text: String(data.text || ""),
                url: String(data.url || "")
              });
              return Promise.resolve();
            }
          });
        } catch (e) {}
      }
      var clipProto = window.Clipboard && window.Clipboard.prototype;
      if (clipProto) {
        try {
          Object.defineProperty(clipProto, "writeText", {
            configurable: true,
            writable: true,
            value: function (text) {
              report("copy", { text: String(text == null ? "" : text) });
              return Promise.resolve();
            }
          });
        } catch (e) {}
      }
    } catch (e) { /* native API still works if present */ }
  }

  function openSetting(arg) {
    var labels = (arg && arg.labels) || [];
    var fallback = (arg && arg.fallback) || "";
    var tries = 0;
    function attempt() {
      for (var i = 0; i < labels.length; i++) {
        if (clickLabel(labels[i])) {
          report("click", { ok: true, fallback: "" });
          return;
        }
      }
      tries++;
      // The settings screen renders after document start; keep looking for
      // the row for a few seconds before falling back to a direct route.
      if (tries < 24) setTimeout(attempt, 250);
      else report("click", { ok: false, fallback: fallback });
    }
    attempt();
  }

  /* ------------------------------------------------------------- host bus */

  function applySettings(next) {
    if (next && typeof next === "object") {
      if (typeof next.hideSponsored === "boolean") cfg.hideSponsored = next.hideSponsored;
      if (typeof next.hideSuggested === "boolean") cfg.hideSuggested = next.hideSuggested;
      if (typeof next.hideChrome === "boolean") cfg.hideChrome = next.hideChrome;
    }
    schedule();
  }

  window.__ig = {
    cmd: function (payload) {
      var o = payload;
      if (typeof o === "string") {
        try { o = JSON.parse(o); } catch (e) { return; }
      }
      if (!o || !o.cmd) return;
      if (o.cmd === "settings") applySettings(o.arg);
      else if (o.cmd === "sweep") schedule();
      else if (o.cmd === "openSetting") openSetting(o.arg);
      else if (o.cmd === "create") openCreate();
      else if (o.cmd === "share") openShare(o.arg);
      else if (o.cmd === "focusSearch") focusSearch();
      else if (o.cmd === "tabTap") {
        var y = window.scrollY || document.documentElement.scrollTop || 0;
        if (y > 40) {
          try { window.scrollTo({ top: 0, behavior: "smooth" }); } catch (e) { window.scrollTo(0, 0); }
        } else if ((location.pathname || "/") === "/") {
          report("haptic", { kind: "refresh" });
          location.reload();
        }
      }
      else if (o.cmd === "resolvePhoto") resolvePhoto(o.arg);
    },
    settings: applySettings,
    count: function () { return removed; }
  };

  /* -------------------------------------------------------------- lifecycle */

  function boot() {
    installWebBridges();
    try {
      var s = window.Intendgram && Intendgram.getSettings ? Intendgram.getSettings() : null;
      if (s) applySettings(JSON.parse(s));
    } catch (e) { /* defaults are fine */ }

    report("ready");
    reportAccount();

    document.addEventListener("click", blockAppHandoff, true);
    document.addEventListener("click", routeGridTap, true);
    document.addEventListener("touchstart", onSwipeStart, { passive: true, capture: true });
    document.addEventListener("touchend", onSwipeEnd, { passive: true, capture: true });
    document.addEventListener("play", reportPlaying, true);
    document.addEventListener("pause", reportPlaying, true);
    document.addEventListener("ended", reportPlaying, true);

    // Track visibility to skip work when page is hidden
    document.addEventListener("visibilitychange", function () {
      pageVisible = !document.hidden;
      if (pageVisible) schedule();
    });

    var observer = new MutationObserver(function () { schedule(); });
    var start = function () {
      var root = document.body || document.documentElement;
      if (root) observer.observe(root, { childList: true, subtree: true });
      schedule();
    };
    if (document.body) start();
    else document.addEventListener("DOMContentLoaded", start, { once: true });

    // The top bar and promo nags can be re-rendered at any time; a slower full
    // pass keeps them gone without touching the feed.
    setInterval(schedule, 5000);
  }

  boot();
})();
