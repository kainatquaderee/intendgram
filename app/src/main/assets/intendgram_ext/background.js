/*
 * background.js — the extension's privileged half.
 *
 * Two jobs:
 *   1. cancel requests to third-party ad, tracker and analytics hosts, and to
 *      Instagram's own pure-telemetry beacons, before they leave the device;
 *   2. tell the app how many it cancelled, and take the "block ads" switch from
 *      it, over one long-lived native port.
 *
 * First-party "Sponsored" feed posts are NOT here. They are served from
 * instagram.com like any other post and are dropped from the data by
 * intendgram.js in the page — see that file for why hiding them would blank
 * the feed.
 *
 * DO NOT add instagram.com / cdninstagram.com / facebook.com / fbcdn.net /
 * fb.com / messenger.com to the list: Instagram web is built on that
 * infrastructure and blocking it breaks the feed, the images and login.
 */
"use strict";

var BLOCKED_HOSTS = [
  /* --- Google ad stack --- */
  "doubleclick.net",
  "googleadservices.com",
  "googlesyndication.com",
  "googletagservices.com",
  "googletagmanager.com",
  "google-analytics.com",
  "analytics.google.com",
  "adservice.google.com",
  "pagead2.googlesyndication.com",
  "imasdk.googleapis.com",
  "2mdn.net",
  "admob.com",
  "app-measurement.com",
  "firebaseinstallations.googleapis.com",
  "firebaselogging-pa.googleapis.com",

  /* --- Meta audience / pixel (off-Instagram endpoints only) --- */
  /* connect.facebook.net and graph.facebook.com stay allowed: Meta's login
     and captcha flows use them, and blocking facebook.* hosts breaks auth. */
  "pixel.facebook.com",
  "an.facebook.com",
  "atlassolutions.com",

  /* --- Independent ad exchanges / networks --- */
  "adnxs.com",
  "adsrvr.org",
  "adsafeprotected.com",
  "advertising.com",
  "adcolony.com",
  "adform.net",
  "adition.com",
  "adjust.com",
  "adsystem.com",
  "amazon-adsystem.com",
  "applovin.com",
  "appsflyer.com",
  "bidswitch.net",
  "bluekai.com",
  "casalemedia.com",
  "chartboost.com",
  "criteo.com",
  "criteo.net",
  "crwdcntrl.net",
  "demdex.net",
  "dotomi.com",
  "exelator.com",
  "flashtalking.com",
  "inmobi.com",
  "ironsrc.com",
  "liveramp.com",
  "mathtag.com",
  "media.net",
  "mixrank.com",
  "moatads.com",
  "mopub.com",
  "mookie1.com",
  "mtrcs.samba.tv",
  "netmng.com",
  "nr-data.net",
  "omtrdc.net",
  "openx.net",
  "outbrain.com",
  "pubmatic.com",
  "quantserve.com",
  "revsci.net",
  "rlcdn.com",
  "rubiconproject.com",
  "scorecardresearch.com",
  "serving-sys.com",
  "sharethrough.com",
  "smaato.com",
  "smartadserver.com",
  "sitescout.com",
  "spotxchange.com",
  "taboola.com",
  "tapjoy.com",
  "teads.tv",
  "tremorhub.com",
  "turn.com",
  "unityads.unity3d.com",
  "vungle.com",
  "yieldmo.com",
  "zedo.com",
  "zqtk.net",

  /* --- Analytics / session replay / attribution --- */
  "amplitude.com",
  "branch.io",
  "bugsnag.com",
  "crazyegg.com",
  "fullstory.com",
  "heap.io",
  "hotjar.com",
  "kissmetrics.com",
  "kochava.com",
  "localytics.com",
  "mixpanel.com",
  "newrelic.com",
  "optimizely.com",
  "quantummetric.com",
  "segment.com",
  "segment.io",
  "sentry.io",
  "singular.net",
  "smartlook.com",
  "statsig.com",
  "tune.com",
  "userpilot.com",
  "walkme.com",
  "woopra.com",

  /* --- Misc trackers seen in the wild --- */
  "adroll.com",
  "agkn.com",
  "bidr.io",
  "blueconic.net",
  "bttrack.com",
  "cootlogix.com",
  "everesttech.net",
  "eyeota.net",
  "gemius.pl",
  "id5-sync.com",
  "improvedigital.com",
  "indexww.com",
  "ipredictive.com",
  "liadm.com",
  "lijit.com",
  "loopme.me",
  "mediamath.com",
  "mgid.com",
  "nexac.com",
  "owneriq.net",
  "simpli.fi",
  "sizmek.com",
  "sojern.com",
  "sovrn.com",
  "stickyadstv.com",
  "tapad.com",
  "thetradedesk.com",
  "tidaltv.com",
  "triplelift.com",
  "yieldoptimizer.com"
];

/* Instagram paths that carry only telemetry, never content. */
var TELEMETRY_PATHS = ["/ajax/bz", "/logging_client_events", "/api/v1/logging"];
var INSTAGRAM_HOSTS = ["instagram.com", "cdninstagram.com"];

var hosts = new Set(
  BLOCKED_HOSTS.map(function (h) {
    return h.toLowerCase();
  })
);

var enabled = true;
var blocked = 0;
var port = null;

function send(msg) {
  try {
    if (port) port.postMessage(msg);
  } catch (e) { /* the app may not have registered its delegate yet */ }
}

function connect() {
  try {
    port = browser.runtime.connectNative("intendgram");
  } catch (e) {
    port = null;
    setTimeout(connect, 1000);
    return;
  }
  port.onMessage.addListener(function (msg) {
    if (msg && msg.cmd === "blocking") enabled = !!(msg.arg && msg.arg.enabled);
  });
  port.onDisconnect.addListener(function () {
    port = null;
    setTimeout(connect, 1000);
  });
}

/* True when [host] is listed outright or is a subdomain of a listed domain. */
function blockedHost(host) {
  if (hosts.has(host)) return true;
  var rest = host;
  for (;;) {
    var dot = rest.indexOf(".");
    if (dot < 0) return false;
    rest = rest.slice(dot + 1);
    if (hosts.has(rest)) return true;
    if (rest.indexOf(".") < 0) return false;
  }
}

function isTelemetryPath(u) {
  var host = u.hostname.toLowerCase();
  var onInstagram = INSTAGRAM_HOSTS.some(function (h) {
    return host === h || host.slice(-(h.length + 1)) === "." + h;
  });
  if (!onInstagram) return false;
  return TELEMETRY_PATHS.some(function (p) {
    return u.pathname.indexOf(p) === 0;
  });
}

function shouldBlock(url) {
  var u;
  try {
    u = new URL(url);
  } catch (e) {
    return false;
  }
  if (u.protocol !== "https:" && u.protocol !== "http:") return false;
  return blockedHost(u.hostname.toLowerCase()) || isTelemetryPath(u);
}

browser.webRequest.onBeforeRequest.addListener(
  function (d) {
    if (enabled && shouldBlock(d.url)) {
      blocked++;
      send({ type: "blocked", count: blocked });
      return { cancel: true };
    }
    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

connect();
