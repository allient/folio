package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebSearchTest {
    @Test fun theEncyclopediasAreAskedInTheLanguageOfThePerson() {
        assertEquals("https://es.wiktionary.org/w/index.php?search=mad", searchUrl("mad", SearchEngine.Wiktionary, "es"))
        assertEquals("https://en.wikipedia.org/w/index.php?search=mad", searchUrl("mad", SearchEngine.Wikipedia, "evil.test/"))
    }

    @Test fun aPassageOpensInTheOnlineTranslator() {
        assertEquals("https://translate.google.com/?sl=en&tl=es&op=translate&text=Many%20make%20the%20mistake", translateUrl(" Many make the mistake ", "en", "es"))
        assertEquals("https://translate.google.com/?sl=auto&tl=zh-CN&op=translate&text=a%26tl%3Dfr%23", translateUrl("a&tl=fr#", null, "zh"))
        listOf("word ".repeat(900), "😀".repeat(900), "नमस्ते दुनिया ".repeat(200)).forEach { long ->
            val url = translateUrl(long, null, "es")
            assertTrue(url.length <= 2000 && url.length > 1500, "${url.length}")
            assertEquals(url, keptAddress(url))
        }
        assertTrue(translateUrl("word ".repeat(900), null, "es").endsWith("%20word"))
    }

    private fun open(typed: String) = webTarget(typed, SearchEngine.DuckDuckGo)

    @Test fun anAddressOpensAndIsAlwaysHttps() {
        assertEquals("https://example.com", open(" example.com "))
        assertEquals("https://example.com/a?b=c", open("http://example.com/a?b=c"))
        assertEquals("https://example.com/a", open("HTTP://example.com/a"))
        assertEquals("https://es.wikipedia.org/wiki/Folio", open("https://es.wikipedia.org/wiki/Folio"))
        assertEquals("https://192.168.1.5/x", open("192.168.1.5/x"))
    }

    @Test fun anythingElseIsSearched() {
        assertEquals("https://duckduckgo.com/?q=photosynthesis", open("photosynthesis"))
        assertEquals("https://duckduckgo.com/?q=what%20is%20a%2Bb%20%26%20c%3F", open("what is a+b & c?"))
        assertEquals("https://duckduckgo.com/?q=ni%C3%B1o", open("niño"))
        assertEquals("https://duckduckgo.com/?q=%E0%A4%A8%E0%A4%AE", open("नम"))
        // Numbers and abbreviations written with dots are words, not sites.
        assertEquals("https://duckduckgo.com/?q=3.14", open("3.14"))
        assertEquals("https://duckduckgo.com/?q=e.g.", open("e.g."))
        assertEquals("https://duckduckgo.com/?q=name%40example.com", open("name@example.com"))
        assertNull(open("  "))
    }

    @Test fun otherSchemesAreNeverOpenedFromTheField() {
        for (typed in listOf("javascript:alert(1)", "file:///sdcard/a", "content://x/y", "data:text/html,a", "intent://a#Intent;end"))
            assertTrue(open(typed)!!.startsWith("https://duckduckgo.com/?q="), typed)
    }

    @Test fun linesOfALongSelectionBecomeOneShortQuestion() {
        assertEquals("https://duckduckgo.com/?q=one%20two", open("one\n  two\n"))
        val url = searchUrl("word ".repeat(400), SearchEngine.Google)
        assertTrue(url.length < 1000, "${url.length}")
        assertTrue(url.startsWith("https://www.google.com/search?q=word%20word"))
        // Never cut inside a character made of two.
        assertFalse("%3F" in searchUrl("😀".repeat(400), SearchEngine.Google))
    }

    @Test fun everyEngineTakesTheQuestionAndHasAStableName() {
        assertEquals(listOf("duckduckgo", "google", "bing", "startpage", "wikipedia", "wiktionary"), SearchEngine.entries.map { it.id })
        SearchEngine.entries.forEach { assertTrue(searchUrl("a b", it).let { url -> url.startsWith("https://") && url.endsWith("=a%20b") }) }
        assertEquals(SearchEngine.DuckDuckGo, SearchEngine.of(null))
        assertEquals(SearchEngine.DuckDuckGo, SearchEngine.of("nothing"))
        assertEquals(SearchEngine.Bing, SearchEngine.of("bing"))
    }

    @Test fun whereALinkMayGo() {
        assertEquals(WebLink.Open, webLink("https://example.com/a"))
        assertEquals(WebLink.Upgrade("https://example.com:8080/a"), webLink("http://example.com:8080/a"))
        for (outside in listOf("mailto:a@b.co", "tel:123", "sms:123", "geo:1,2")) assertEquals(WebLink.Outside, webLink(outside), outside)
        for (refused in listOf("javascript:alert(1)", "file:///a", "content://a/b", "intent://x#Intent;end", "market://details", "data:text/html,a", "blob:https://a/b", "whatsapp://x", "", "nothing"))
            assertEquals(WebLink.Refused, webLink(refused), refused)
        assertEquals(WebLink.Open, webLink("HTTPS://EXAMPLE.com"))
    }

    @Test fun theFieldShowsTheSiteItIsReallyOn() {
        assertEquals("example.com", siteName("https://www.example.com/a/b?c"))
        assertEquals("evil.test", siteName("https://google.com@evil.test/login"))
        assertEquals("a.test:8443", siteName("https://a.test:8443/"))
        assertEquals("", siteName("about:blank"))
        for (none in listOf("about:blank?https://bank.com/", "about:blank#https://bank.com/", "data:text/html,https://bank.com/", "blob:https://bank.com/x", "http://bank.com/", "https:bank.com", "javascript:'https://bank.com/'"))
            assertEquals("", siteName(none), none)
        assertEquals("evil.test", siteName("https://evil.test\\@bank.com/"))
    }

    @Test fun theEndOfALongSiteIsWhatStays() {
        val site = "bank.com.account.login.evil.test"
        assertEquals(site, shownSite(site) { true })
        assertEquals("…evil.test", shownSite(site) { it.length <= 10 })
        assertEquals("…login.evil.test", shownSite(site) { it.length <= 16 })
        assertEquals("…t", shownSite(site) { false })
        assertEquals("", shownSite("") { true })
    }

    @Test fun aHugeAddressIsKeptAsItsSite() {
        assertEquals("https://a.test/b?c", keptAddress("https://a.test/b?c"))
        assertEquals("https://a.test/", keptAddress("https://a.test/" + "b".repeat(100_000)))
        assertEquals("", keptAddress("https://" + "b".repeat(100_000)))
        assertEquals("", keptAddress("data:text/html," + "b".repeat(100_000)))
    }

    @Test fun aPageThatWantsPicturesCanGetThePageOfTheNote() {
        assertTrue(takesPictures(emptyList()))
        assertTrue(takesPictures(listOf("")))
        assertTrue(takesPictures(listOf("*/*")))
        assertTrue(takesPictures(listOf("application/pdf", "image/*")))
        assertTrue(takesPictures(listOf("image/png, image/jpeg")))
        assertTrue(takesPictures(listOf(".pdf,.PNG")))
        assertFalse(takesPictures(listOf("application/pdf")))
        assertFalse(takesPictures(listOf("image/svg+xml")))
        assertFalse(takesPictures(listOf(".docx")))
    }
}
