package extract

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MailPageTest {

    private fun page(html: String) = MailPage("Your booking", "stays.example", null, html)

    @Test
    fun `nothing that runs, submits or navigates by itself is left`() {
        val html = page(
            """<html><head><script>x()</script><meta http-equiv="refresh" content="0;url=https://a.example"><link rel="stylesheet" href="https://a.example/s.css"></head>
            <body onload="x()"><iframe src="https://a.example"></iframe><form action="https://a.example"><input name="q"><p onclick="x()">Room 4</p></form>
            <a href="javascript:x()">no</a><a href="intent://x#Intent;end">no</a><a href="https://stays.example/b">Manage</a></body></html>""",
        ).html(pictures = true)
        for (gone in listOf("<script", "refresh", "<link", "<iframe", "<form", "<input", "onload", "onclick", "javascript:", "intent:")) {
            assertFalse(html.contains(gone, ignoreCase = true), gone)
        }
        assertContains(html, "Room 4")
        assertContains(html, """href="https://stays.example/b"""")
    }

    @Test
    fun `no remote address but a link's is left until pictures are asked for`() {
        val page = page(
            """<style>@import url(https://a.example/f.css); .h{background:url('https://a.example/h.png')}</style>
            <table background="https://a.example/t.png"><tr><td style="background-image:url(https://a.example/c.png)">Hi</td></tr></table>
            <img src="https://a.example/room.jpg" srcset="https://a.example/room2.jpg 2x" alt="The room" width="92" height="64">""",
        )
        val held = page.html(pictures = false)
        assertFalse(held.contains("a.example"))
        assertContains(held, "The room")
        assertTrue(page.hasPictures)
        val shown = page.html(pictures = true)
        for (kept in listOf("t.png", "c.png", "h.png", "room.jpg")) assertContains(shown, kept)
        assertFalse(shown.contains("f.css"))
    }

    @Test
    fun `a tracking pixel is never loaded and is not a picture`() {
        for (pixel in listOf("""width="1" height="1"""", """style="height:1px;width:1px"""")) {
            val page = page("""<p>Hi</p><img src="https://t.example/open.gif" $pixel>""")
            assertFalse(page.html(pictures = true).contains("t.example"))
            assertFalse(page.hasPictures)
        }
    }

    @Test
    fun `a layout wider than a phone is let go and a narrow one kept`() {
        val html = page("""<table width="600"><tr><td style="width:640px;min-width:600px" width="120">Hi</td></tr></table>""").html(pictures = false)
        assertContains(html, """<table width="100%">""")
        assertContains(html, """style="width:100%;min-width:0" width="120"""")
    }

    @Test
    fun `a mail with no html is its text, with its links to tap`() {
        val raw = "From: a@stays.example\r\nSubject: Room\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nCheck-in <Friday>\r\nhttps://stays.example/b?x=1&y=2.\r\n"
        val page = MailPage.parse(raw.toByteArray())
        assertEquals("Room" to "stays.example", page.subject to page.sender)
        val html = page.html(pictures = false)
        assertContains(html, "Check-in &lt;Friday&gt;")
        assertContains(html, """<a href="https://stays.example/b?x=1&amp;y=2">""")
        assertFalse(page.hasPictures)
    }
}
