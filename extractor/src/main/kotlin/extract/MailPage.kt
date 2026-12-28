package extract

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import java.time.OffsetDateTime

/**
 * A mail as a page to look at. A sender decides what is in it, so whatever could run, submit or
 * report back is taken out here rather than left to the settings of whatever shows it, and a
 * remote address stays in the page only once pictures are asked for.
 */
class MailPage(val subject: String?, val sender: String?, val sentAt: OffsetDateTime?, private val body: String) {

    /** False when the mail has no picture of its own to load; a tracking pixel is not one. */
    val hasPictures: Boolean by lazy { html(pictures = true).contains(REMOTE_IN_PAGE) }

    fun html(pictures: Boolean): String {
        val page = Jsoup.parse(body)
        page.outputSettings().prettyPrint(false)
        page.select(ACTIVE).remove()
        page.select("form").unwrap()
        page.select("img").filter(::isTracker).forEach(Element::remove)
        page.allElements.forEach { clean(it, pictures) }
        if (!pictures) page.select("img:not([src])").forEach(::holdPlace)
        page.select("style").forEach { sheet ->
            val text = safeCss(sheet.data(), pictures)
            sheet.empty()
            sheet.appendChild(org.jsoup.nodes.DataNode(text))
        }
        page.head().prepend(HEAD)
        return page.outerHtml()
    }

    private fun clean(element: Element, pictures: Boolean) {
        val isLink = element.normalName() in LINKS
        for (attribute in element.attributes().toList()) {
            val name = attribute.key.lowercase()
            val value = attribute.value.trim()
            when {
                name.startsWith("on") || name in DROPPED -> element.removeAttr(attribute.key)
                name == "href" || name == "xlink:href" ->
                    if (!isLink || !FOLLOWED.containsMatchIn(value)) element.removeAttr(attribute.key)
                name in FETCHED -> if (!isShown(value, pictures)) element.removeAttr(attribute.key)
                name == "style" -> element.attr("style", fitCss(safeCss(value, pictures)))
                name == "width" -> if ((value.removeSuffix("px").toIntOrNull() ?: 0) > PHONE_WIDTH) element.attr("width", "100%")
            }
        }
    }

    private fun isShown(address: String, pictures: Boolean) =
        address.startsWith("data:image/", ignoreCase = true) || pictures && REMOTE.containsMatchIn(address)

    private fun isTracker(image: Element) = listOf("width", "height").any { side ->
        val declared = image.attr(side).ifBlank { Regex("""(?:^|[;\s])$side\s*:\s*(\d+)""").find(image.attr("style"))?.groupValues?.get(1).orEmpty() }
        (declared.removeSuffix("px").trim().toIntOrNull() ?: Int.MAX_VALUE) <= TRACKER_SIDE
    }

    /** Keeps the room a picture asked for, with its description, so loading it moves nothing. */
    private fun holdPlace(image: Element) {
        val width = image.attr("width").removeSuffix("px").toIntOrNull()
        val height = image.attr("height").removeSuffix("px").toIntOrNull()
        val words = image.attr("alt").trim()
        if (words.isEmpty() && (width == null || height == null)) return image.remove()
        val size = listOfNotNull(width?.let { "width:${it}px" }, height?.let { "min-height:${it}px" }).joinToString(";")
        image.replaceWith(Element("span").addClass("held-picture").attr("style", size).text(words))
    }

    private fun safeCss(css: String, pictures: Boolean) = css
        .replace(IMPORT, "")
        .replace(CSS_ADDRESS) { if (isShown(it.groupValues[1].trim('\'', '"', ' '), pictures)) it.value else "none" }

    private fun fitCss(css: String) = css.replace(CSS_WIDTH) { found ->
        if (found.groupValues[2].toDouble() <= PHONE_WIDTH) found.value
        else if (found.groupValues[1].startsWith("min", ignoreCase = true)) "min-width:0" else "width:100%"
    }

    companion object {
        fun parse(raw: ByteArray): MailPage {
            val messages = MimeDocument.parse(raw).messages()
            val shown = messages.firstOrNull { mail -> mail.htmlParts.any(String::isNotBlank) } ?: messages.first()
            val html = shown.htmlParts.filter(String::isNotBlank)
            return MailPage(
                subject = shown.subject,
                sender = shown.senderDomain,
                sentAt = shown.sentAt,
                body = if (html.isNotEmpty()) html.joinToString("<hr>") else textBody(shown.plainText()),
            )
        }

        private fun textBody(text: String): String {
            val escaped = Entities.escape(text, Document.OutputSettings())
            val linked = WEB_ADDRESS.replace(escaped) { """<a href="${it.value}">${it.value}</a>""" }
            return """<div style="white-space:pre-wrap;overflow-wrap:anywhere">$linked</div>"""
        }

        private const val ACTIVE =
            "script, iframe, frame, frameset, object, embed, applet, link, base, meta, input, button, select, textarea, video, audio, source, template"
        private val LINKS = setOf("a", "area")
        private val DROPPED = setOf("srcset", "poster", "ping", "target", "action", "formaction", "longdesc", "data", "srcdoc")
        private val FETCHED = setOf("src", "background")
        private val REMOTE = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val FOLLOWED = Regex("^(https?|mailto|tel):", RegexOption.IGNORE_CASE)
        private val REMOTE_IN_PAGE = Regex("""(?:\ssrc=|\sbackground=|url\()\s*["']?https?://""", RegexOption.IGNORE_CASE)
        private val IMPORT = Regex("""@import[^;]*;?""", RegexOption.IGNORE_CASE)
        private val CSS_ADDRESS = Regex("""url\(([^)]*)\)""", RegexOption.IGNORE_CASE)
        private val CSS_WIDTH = Regex("""(?<![-\w])(min-width|width)\s*:\s*(\d+(?:\.\d+)?)px""", RegexOption.IGNORE_CASE)
        private val WEB_ADDRESS = Regex("""https?://[^\s<>"]+[^\s<>".,;:)]""")
        private const val PHONE_WIDTH = 360
        private const val TRACKER_SIDE = 2

        /** Mail is written for a window 600 wide and up; this lets one reflow to a phone. */
        private const val HEAD = """<meta name="viewport" content="width=device-width"><style>
body{margin:0;padding:10px 14px;font:14px/1.45 sans-serif;overflow-wrap:break-word}
img{max-width:100%!important;height:auto!important}
table,tbody,td,th,div,p{max-width:100%!important;box-sizing:border-box}
.held-picture{display:inline-block;max-width:100%;box-sizing:border-box;border:1px dashed #8a97a3;border-radius:6px;padding:4px 8px;font:12px/1.4 sans-serif;color:#66727d;vertical-align:middle}
</style>"""
    }
}
