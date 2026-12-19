package dev.intendgram.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlsTest {

    @Test
    fun hostIsReadBeforePathQueryAndPort() {
        assertEquals("www.instagram.com", Urls.host("https://www.instagram.com/p/abc/?hl=en"))
        assertEquals("example.com", Urls.host("http://example.com:8080/x"))
        assertEquals("", Urls.host("not a url"))
    }

    @Test
    fun instagramAndMetaHostsAreInternal() {
        assertTrue(Urls.isInternal("https://www.instagram.com/"))
        assertTrue(Urls.isInternal("https://instagram.com/reel/x"))
        assertTrue(Urls.isInternal("https://m.instagram.com/"))
        assertTrue(Urls.isInternal("https://scontent.cdninstagram.com/a.jpg"))
        assertTrue(Urls.isInternal("https://accountscenter.instagram.com/x"))
        // Login-with-Facebook must stay in-app, not bounce to a browser.
        assertTrue(Urls.isInternal("https://www.facebook.com/login"))
        assertTrue(Urls.isInternal("https://connect.facebook.net/x.js"))
    }

    @Test
    fun unrelatedHostsAreExternal() {
        assertTrue(Urls.isExternal("https://example.com/"))
        assertTrue(Urls.isExternal("http://linktr.ee/someone"))
        assertFalse(Urls.isExternal("https://www.instagram.com/"))
    }

    @Test
    fun captchaProvidersAreDetected() {
        assertTrue(Urls.isCaptcha("https://www.google.com/recaptcha/api2/anchor?k=x"))
        assertTrue(Urls.isCaptcha("https://www.google.com/recaptcha/enterprise/bframe?k=x"))
        assertTrue(Urls.isCaptcha("https://www.recaptcha.net/recaptcha/api2/anchor"))
        assertTrue(Urls.isCaptcha("https://hcaptcha.com/checkcaptcha/abc"))
        assertFalse(Urls.isCaptcha("https://www.google.com/search?q=x"))
        assertFalse(Urls.isCaptcha("https://www.instagram.com/"))
        assertFalse(Urls.isCaptcha("about:blank"))
    }

    @Test
    fun nonWebSchemesAreNotExternal() {
        // Left to the engine view, not sent to a browser here (WebEngine decides).
        assertTrue(Urls.isInternal("about:blank"))
        assertTrue(Urls.isInternal("javascript:void(0)"))
        assertTrue(Urls.isInternal("data:text/html,hello"))
        assertFalse(Urls.isExternal("blob:https://instagram.com/abc"))
    }

    @Test
    fun firstLinkPullsUrlOutOfText() {
        assertEquals(
            "https://www.instagram.com/p/abc/",
            Urls.firstLink("Have a look https://www.instagram.com/p/abc/ pretty cool"),
        )
        assertEquals(
            "https://example.com/x",
            Urls.firstLink("(https://example.com/x)."),
        )
        assertNull(Urls.firstLink("no link at all"))
    }

    @Test
    fun mediaViewersAreImmersive() {
        assertTrue(Urls.isImmersive("https://www.instagram.com/p/abc/"))
        assertTrue(Urls.isImmersive("https://www.instagram.com/reel/DhGXQ-kS4iV/"))
        assertTrue(Urls.isImmersive("https://www.instagram.com/reels/DhGXQ-kS4iV/"))
        assertTrue(Urls.isImmersive("https://www.instagram.com/natgeotravel/p/abc/"))
        assertTrue(Urls.isImmersive("https://www.instagram.com/natgeotravel/reel/DhGXQ-kS4iV/"))
        assertTrue(Urls.isImmersive("https://www.instagram.com/stories/natgeo/12345/"))
        assertFalse(Urls.isImmersive("https://www.instagram.com/"))
        assertFalse(Urls.isImmersive("https://www.instagram.com/natgeotravel/"))
        assertFalse(Urls.isImmersive("https://www.instagram.com/reels/"))
        assertFalse(Urls.isImmersive("https://www.instagram.com/explore/"))
        assertFalse(Urls.isImmersive("not a url"))
    }

    @Test
    fun linkShimIsUnwrapped() {
        assertEquals(
            "http://visitstore.bio/natgeo?utm_source=ig",
            Urls.unwrapLink(
                "https://l.instagram.com/?u=http%3A%2F%2Fvisitstore.bio%2Fnatgeo%3Futm_source%3Dig&e=abc",
            ),
        )
        assertNull(Urls.unwrapLink("https://www.instagram.com/"))
        assertNull(Urls.unwrapLink("https://l.instagram.com/?e=abc"))
    }

    @Test
    fun rootIsFeedOnly() {
        assertTrue(Urls.isRoot("https://www.instagram.com/"))
        assertTrue(Urls.isRoot("https://www.instagram.com"))
        assertTrue(Urls.isRoot("https://www.instagram.com/?hl=en"))
        assertFalse(Urls.isRoot("https://www.instagram.com/p/abc/"))
        assertFalse(Urls.isRoot("https://www.instagram.com/direct/inbox/"))
        assertFalse(Urls.isRoot("not a url"))
    }
}
