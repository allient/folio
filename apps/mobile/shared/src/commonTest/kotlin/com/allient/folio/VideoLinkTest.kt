package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideoLinkTest {
    @Test fun everyKindOfLinkNamesItsVideo() {
        for (link in listOf("https://www.youtube.com/watch?v=aBcDeFgH-_1", "youtube.com/watch?app=desktop&v=aBcDeFgH-_1&list=x", "https://youtu.be/aBcDeFgH-_1?si=who", "https://m.youtube.com/shorts/aBcDeFgH-_1",
            "https://www.youtube.com/live/aBcDeFgH-_1?feature=share", "https://www.youtube-nocookie.com/embed/aBcDeFgH-_1", " https://music.youtube.com/watch?v=aBcDeFgH-_1#x ")) assertEquals(VideoLink("aBcDeFgH-_1"), VideoLink.of(link), link)
        assertEquals("https://www.youtube.com/watch?v=aBcDeFgH-_1", VideoLink.of("https://youtu.be/aBcDeFgH-_1?si=who")!!.address)
    }

    @Test fun whereItStarts() {
        for ((time, start) in listOf("90" to 90, "90s" to 90, "1m30s" to 90, "1h2m3s" to 3723, "x" to 0, "" to 0)) assertEquals(start, VideoLink.of("https://youtu.be/aBcDeFgH-_1?t=$time")!!.start, time)
        assertEquals(VideoLink("aBcDeFgH-_1", 90), VideoLink.of(VideoLink("aBcDeFgH-_1", 90).address))
    }

    @Test fun otherAddressesAreNone() {
        for (link in listOf("", "hello", "https://example.com/watch?v=aBcDeFgH-_1", "https://youtube.com.evil.com/watch?v=aBcDeFgH-_1", "https://www.youtube.com/@someone", "https://www.youtube.com/watch?v=short", "https://youtu.be/", "https://www.youtube.com/watch?v=aBcDeFgH-_1\"><x",
            "https://youtu.be/aBcDeFgH-_1%22", "javascript:alert(1)")) assertNull(VideoLink.of(link), link)
    }
}
