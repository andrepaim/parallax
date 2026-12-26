package dev.parallax.desk

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class LinksTest {
    @Test fun `addresses of one post give one link`() {
        for (url in listOf("https://www.reddit.com/r/canada/comments/1YOZRLD/some_title/?utm_source=share", "https://old.reddit.com/r/canada/comments/1yozrld", "reddit.com/r/canada/comments/1yozrld/some_title/abc123/"))
            assertEquals(Link(Site.REDDIT, "https://www.reddit.com/r/canada/comments/1yozrld/", "1yozrld"), parseLink(url))
        assertEquals(parseLink("https://x.com/tobi/status/21330").key, parseLink("https://x.com/i/web/status/21330").key)
        val short = parseLink("https://redd.it/1yozrld")
        assertEquals("a stored link can be opened again", short, parseLink(short.url))
        assertEquals(parseLink("https://www.reddit.com/r/canada/comments/1yozrld/").key, short.key)
        for (url in listOf("https://x.com/tobi/status/21330?s=20", "https://twitter.com/tobi/status/21330/photo/1"))
            assertEquals(Link(Site.X, "https://x.com/tobi/status/21330", "21330"), parseLink(url))
        assertEquals(Link(Site.HACKER_NEWS, "https://news.ycombinator.com/item?id=509", "509"), parseLink("https://news.ycombinator.com/item?id=509#510"))
        assertEquals("https://example.com/a", parseLink("http://example.com/a?utm_medium=x&fbclid=1#top").url)
    }
    @Test fun `links that name no single post are refused`() {
        for (url in listOf("https://x.com/tobi", "https://www.reddit.com/r/canada/", "http://127.0.0.1/a", "https://localhost/a", "http://192.168.1.1/x"))
            assertThrows(url, IOException::class.java) { parseLink(url) }
    }
    @Test fun `input is links only when every part is one`() {
        assertEquals(2, splitInput(" https://a.com/1\nhttps://b.com/2 ")!!.size)
        assertEquals(listOf("example.com/story"), splitInput("example.com/story"))
        assertNull(splitInput("Read this https://a.com/1"))
        assertNull(splitInput("One sentence. And/or another."))
    }
    @Test fun `search results exclude home pages, videos and social networks`() {
        assertNull(readableResult("https://www.reuters.com/"))
        assertNull(readableResult("https://m.youtube.com/watch?v=1"))
        assertNull(readableResult("http://10.0.0.1/news"))
        assertEquals("https://cbc.ca/news/1", readableResult("https://cbc.ca/news/1?utm_source=x"))
        assertEquals(pageKey("https://www.cbc.ca/news/1/"), pageKey("https://cbc.ca/news/1"))
    }
    @Test fun `dates are complete or absent`() {
        val now = java.time.Instant.parse("2026-12-26T12:00:00Z").toEpochMilli()
        assertEquals("2026-12-22", readDate("há 4 dias", now))
        assertEquals("2026-12-26", readDate("11 hours ago", now))
        assertEquals("2026-12-16", readDate("Dec 16, 2026", now))
        for (day in listOf("25 de dez. de 2026", "25 de dez de 2026", "25 de dezembro de 2026", "25 de diciembre de 2026")) assertEquals(day, "2026-12-25", readDate(day, now))
        assertEquals("", readDate("30 de fevereiro de 2026", now))
        assertEquals("2026-12-16T19:41Z", readDate("2026-12-16T19:41:06Z", now))
        for (bad in listOf("", "soon", "2027-05-01", "2026-13-01", "Dec 16", "Feb 30, 2026")) assertEquals(bad, "", readDate(bad, now))
        assertEquals("2026-12", validEventDate("2026-12"))
        assertNull(validEventDate("2026-02-30")); assertNull(validEventDate("December"))
    }
}
