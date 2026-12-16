/*
 * intendgram.js — injected into every page at document start.
 *
 * Two jobs, nothing else:
 *   1. Hide Instagram's first-party ads (the "Ad" / "Sponsored" / "Suggested for
 *      you" feed posts) that a URL blacklist can never catch, because they come
 *      from instagram.com like any normal post.
 *   2. Hide Instagram's own top header, so the app has one header — our native
 *      one — instead of two.
 *
 * The host drives it through window.__ig.cmd(...) and reads reports back through
 * Intendgram.post(...). Keep this file boring and defensive: it runs inside a
 * page we do not control and must never throw.
 */
(function () {
  if (window.__ig) return;

  var cfg = {
    hideSponsored: true,
    hideSuggested: true,
    hideChrome: true
  };

  var removed = 0;
  var scheduled = false;
  /* ------------------------------------------------------------ reporting */

  function report(type, extra) {
    try {
      if (!window.Intendgram || !Intendgram.post) return;
      var msg = { type: type, top: window.top === window ? 1 : 0 };
      if (extra) for (var k in extra) msg[k] = extra[k];
      Intendgram.post(JSON.stringify(msg));
    } catch (e) { /* never let reporting break the page */ }
  }

  /* --------------------------------------------------- ad / filler removal */

  // Exact, lowercased leaf labels that mark a feed post as paid or filler. Exact
  // matching (not "contains") is the whole trick: it will not fire on a caption
  // that merely mentions the word "sponsored".
  //
  // Instagram no longer prints "Sponsored" on every ad — most now carry a bare
  // "Ad" in the post header. "ad" is short enough to collide with a username or
  // a one-word caption, so it only counts when it really sits in the header
  // (see isHeaderLabel).
  var PAID = { "sponsored": 1, "ad": 1, "paid partnership": 1, "paid partnership with": 1 };
  var FILLER = { "suggested for you": 1 };
  var GENERIC = { "ad": 1 };

  // Is this leaf the post header's paid marker, and not, say, a user who happens
  // to be called "Ad" or a caption that just says "ad"?
  //
  // Two things rule out the false positives:
  //   * A username is a link. The marker is not — Instagram prints it as plain
  //     text (and on some ads it even drops the profile link entirely), so a
  //     leaf with no `a[href]` around it cannot be a username. If it *is* inside
  //     a link, only a link whose text is longer than the label (username +
  //     label glued together) counts as the marker.
  //   * A caption/comment lives far below the media. The marker sits in the
  //     header strip, within the first ~60px of the article. Measuring the
  //     vertical gap to the article top separates the two without relying on
  //     Instagram's ever-changing class names.
  function isHeaderLabel(el, label) {
    var a = el.closest("a[href]");
    if (a) return (a.textContent || "").trim().length > label.length + 1;
    var art = el.closest("article");
    if (!art) return false;
    var dy = el.getBoundingClientRect().top - art.getBoundingClientRect().top;
    return dy >= -4 && dy <= 96;
  }

  function labelOf(article) {
    var els = article.querySelectorAll("span, div, a, h2, h3");
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.children.length) continue;            // leaves only
      var t = (el.textContent || "").trim().toLowerCase();
      if (!t || t.length > 32) continue;
      if (PAID[t]) {
        if (GENERIC[t] && !isHeaderLabel(el, t)) continue;
        return { kind: "paid", label: t };
      }
      if (FILLER[t]) return { kind: "filler", label: t };
    }
    return null;
  }

  function hide(node) {
    if (!node || node.dataset.ighidden === "1") return false;
    node.dataset.ighidden = "1";
    node.style.display = "none";
    removed++;
    return true;
  }

  // Hides without counting as an ad — used for Instagram's "open in the app"
  // nagging, which is not an ad but must go.
  function hideSoft(node) {
    if (!node || node.dataset.igpromo === "1") return;
    node.dataset.igpromo = "1";
    node.style.display = "none";
  }

  /* -------------------------------------------------- app-promo removal */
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
    var els = document.querySelectorAll("span, div, a, button, h2, h3");
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.children.length) continue;
      var t = (el.textContent || "").trim().toLowerCase();
      if (t && t.length <= 24 && PROMO[t]) hideSoft(promoBox(el));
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

  function sweep() {
    scheduled = false;
    if (!document.body) return;
    var changed = false;

    var articles = document.querySelectorAll("article");
    for (var i = 0; i < articles.length; i++) {
      var a = articles[i];
      if (a.dataset.ighidden === "1") continue;
      var hit = labelOf(a);
      if (!hit) continue;
      if (hit.kind === "paid" && cfg.hideSponsored) changed = hide(a) || changed;
      else if (hit.kind === "filler" && cfg.hideSuggested) changed = hide(a) || changed;
    }

    hideTopBar();
    hidePromos();
    if (changed) report("blocked", { count: removed });
  }

  function schedule() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(sweep, 120);
  }

  /* ------------------------------------------------------- branding removal */

  // Instagram's global top bar is a <header> (or role=banner) that is not part of
  // a feed post. Post headers live inside <article>, so skipping those is enough
  // to tell the two apart without depending on hashed class names.
  function isGlobalHeader(el) {
    if (el.closest("article")) return false;
    var r = el.getBoundingClientRect();
    return r.height > 0 && r.top < 150;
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
    },
    settings: applySettings,
    count: function () { return removed; }
  };

  /* -------------------------------------------------------------- lifecycle */

  function boot() {
    try {
      var s = window.Intendgram && Intendgram.getSettings ? Intendgram.getSettings() : null;
      if (s) applySettings(JSON.parse(s));
    } catch (e) { /* defaults are fine */ }

    report("ready");

    document.addEventListener("click", blockAppHandoff, true);

    var observer = new MutationObserver(schedule);
    var start = function () {
      var root = document.body || document.documentElement;
      // characterData matters: Instagram often mounts the post first and pours
      // the "Ad" / "Sponsored" label in as text afterwards, which a childList-only
      // observer would never see.
      if (root) observer.observe(root, { childList: true, subtree: true, characterData: true });
      schedule();
    };
    if (document.body) start();
    else document.addEventListener("DOMContentLoaded", start, { once: true });

    // Instagram swaps the top bar in and out during client-side navigation, and
    // lazily fills in post labels; a lazy poll re-runs the full sweep so a late
    // "Ad" is caught even if no mutation announced it.
    setInterval(schedule, 2000);
  }

  boot();
})();
