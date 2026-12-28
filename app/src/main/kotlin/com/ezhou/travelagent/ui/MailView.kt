package com.ezhou.travelagent.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.ViewGroup.LayoutParams
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ezhou.travelagent.MailReading
import com.ezhou.travelagent.R
import extract.MailPage
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ledger.MessageOrigin
import ledger.clockText
import ledger.spanText

/** The confirmation itself, under one row that says what it is. */
@Composable
fun MailSection(origin: MessageOrigin, phone: Phone) {
    val today = Today
    var attempt by remember(origin) { mutableStateOf(0) }
    var reading by remember(origin) { mutableStateOf<MailReading?>(null) }
    var pictures by remember(origin) { mutableStateOf(false) }
    // Connecting is one of the fixes, so an account that changes is worth another try.
    LaunchedEffect(origin, attempt, phone.account) {
        if (reading !is MailReading.Read) {
            reading = null
            reading = phone.readMail(origin)
        }
    }
    when (val now = reading) {
        null -> {
            MailHead("Confirmation mail", origin.stamp(today), origin, phone)
            LinearProgressIndicator(Modifier.fillMaxWidth().heightIn(max = 2.dp), Colors.link, Colors.control)
        }
        is MailReading.Unread -> UnreadRow(now, origin, phone) { attempt++ }
        is MailReading.Read -> {
            val page = now.page
            MailHead(page.subject?.ifBlank { null } ?: "(no subject)", origin.stamp(today, page.sender), origin, phone) {
                if (page.hasPictures && !pictures) AppButton("Load pictures", height = 32.dp) { pictures = true }
            }
            MailBody(page, pictures, phone.openLink)
        }
    }
}

@Composable
private fun MailHead(title: String, meta: String, origin: MessageOrigin, phone: Phone, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().ruleAbove().heightIn(min = 50.dp).padding(start = Space.side, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(R.drawable.ic_mail, Colors.muted, 17.dp)
        Column(Modifier.weight(1f)) {
            Line(title, Type.rowSmall)
            Meta(meta, maxLines = 2)
        }
        action()
        IconAction(R.drawable.ic_external_link, "Open in Gmail", size = 17.dp) { phone.openLink(origin.link) }
    }
}

@Composable
private fun UnreadRow(reading: MailReading.Unread, origin: MessageOrigin, phone: Phone, onRetry: () -> Unit) {
    val (title, action, onAction) = when (reading.why) {
        MailReading.Why.OFFLINE -> Triple("Mail not loaded, offline", "Retry", onRetry)
        MailReading.Why.NOT_CONNECTED -> Triple("Mail not loaded, Gmail not connected", "Connect", phone.onConnect)
        MailReading.Why.ACCESS_EXPIRED -> Triple("Mail not loaded, Google access expired", "Reconnect", phone.onConnect)
        MailReading.Why.OTHER_ACCOUNT -> Triple("Mail not loaded, ${reading.message}", null, onRetry)
        MailReading.Why.GONE -> Triple("Mail deleted from Gmail", null, onRetry)
        MailReading.Why.OTHER -> Triple("Mail not loaded, ${reading.message}", "Retry", onRetry)
    }
    ListRow(
        title, meta = origin.stamp(Today), titleLines = 3, metaLines = 2,
        icon = R.drawable.ic_mail, iconTint = Colors.muted, minHeight = 50.dp,
    ) { if (action != null) AppButton(action, onClick = onAction) }
    Rule()
}

private fun MessageOrigin.stamp(today: LocalDate, sender: String? = senderDomain): String {
    val received = receivedAt.atZone(ZoneId.systemDefault())
    val day = received.toLocalDate()
    return listOfNotNull(sender ?: senderDomain, spanText(day, day, today, weekdays = false), received.toLocalDateTime().clockText())
        .joinToString(", ")
}

@Composable
private fun MailBody(page: MailPage, pictures: Boolean, onLink: (String) -> Unit) {
    val html by produceState<String?>(null, page, pictures) { value = withContext(Dispatchers.Default) { page.html(pictures) } }
    val dark = isSystemInDarkTheme()
    var crashes by remember(page) { mutableStateOf(0) }
    val shown = html ?: return
    if (crashes > MAX_CRASHES) return Meta("The mail could not be drawn. Open it in Gmail.", Modifier.padding(Space.side), maxLines = 2)
    // The dark setting is read when the view is made, and a view whose process died cannot be used again.
    key(dark, crashes) {
        AndroidView(
            factory = { context -> mailWebView(context, dark, onLink) { crashes++ } },
            modifier = Modifier.fillMaxWidth().clipToBounds(),
            onRelease = WebView::destroy,
        ) { view ->
            if (view.tag != shown) {
                view.tag = shown
                view.settings.blockNetworkLoads = !pictures
                view.loadDataWithBaseURL(null, shown, "text/html", "utf-8", null)
            }
        }
    }
}

/** Shows a page and does nothing else: no script, no files, no cookies, and a link is handed to [onLink]. */
@SuppressLint("ClickableViewAccessibility")
private fun mailWebView(context: Context, dark: Boolean, onLink: (String) -> Unit, onCrash: () -> Unit): WebView {
    val theme = if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar
    return WebView(ContextThemeWrapper(context, theme)).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) isAlgorithmicDarkeningAllowed = dark
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                forceDark = if (dark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
            }
        }
        CookieManager.getInstance().setAcceptCookie(false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.scheme?.lowercase() in FOLLOWED) onLink(request.url.toString())
                return true
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onCrash()
                return true
            }
        }
    }
}

private val FOLLOWED = setOf("https", "http", "mailto", "tel")
private const val MAX_CRASHES = 1
