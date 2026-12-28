package com.ezhou.travelagent

import android.content.Context
import extract.MailPage
import google.GmailApiSource
import google.GoogleApis
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ledger.MessageGone
import ledger.MessageOrigin
import ledger.MessageRef
import ledger.ReAuthRequired
import scan.RawCorpus

/** The mail a booking was read from, or why it cannot be shown. */
sealed interface MailReading {
    data class Read(val page: MailPage) : MailReading
    data class Unread(val why: Why, val message: String) : MailReading

    enum class Why { OFFLINE, NOT_CONNECTED, ACCESS_EXPIRED, OTHER_ACCOUNT, GONE, OTHER }
}

/** Fetches a mail the first time it is opened and keeps it on the phone, outside the backup like all raw mail. */
class ConfirmationMail(private val context: Context) {

    private val kept = RawCorpus(File(context.filesDir, "mail").toPath())

    /** Mail a scan already kept because you labelled it. */
    private val flagged = RawCorpus(File(context.filesDir, "flagged").toPath())

    suspend fun read(origin: MessageOrigin): MailReading = withContext(Dispatchers.IO) {
        try {
            val account = origin.accountEmail
            val raw = kept.load(account, origin.messageId) ?: flagged.load(account, origin.messageId) ?: fetch(origin)
            MailReading.Read(MailPage.parse(raw))
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            MailReading.Unread(failure.why, failure.message ?: failure.javaClass.simpleName)
        }
    }

    private suspend fun fetch(origin: MessageOrigin): ByteArray {
        val account = TokenStore(context).load() ?: throw NotConnected()
        if (!account.email.equals(origin.accountEmail, ignoreCase = true)) throw OtherAccount(origin.accountEmail)
        val gmail = GmailApiSource(GoogleApis(RefreshingTokens(BuildConfig.GOOGLE_CLIENT_ID, account.refreshToken)).gmail)
        return gmail.fetchRaw(MessageRef(origin.accountEmail, origin.messageId))
            .also { kept.save(origin.accountEmail, origin.messageId, it) }
    }

    private class NotConnected : Exception("no account is connected")
    private class OtherAccount(email: String) : Exception("it is in $email")

    private val Exception.why: MailReading.Why
        get() = when {
            this is NotConnected -> MailReading.Why.NOT_CONNECTED
            this is OtherAccount -> MailReading.Why.OTHER_ACCOUNT
            this is ReAuthRequired -> MailReading.Why.ACCESS_EXPIRED
            this is MessageGone -> MailReading.Why.GONE
            isLostNetwork -> MailReading.Why.OFFLINE
            else -> MailReading.Why.OTHER
        }
}

internal val Throwable.isLostNetwork: Boolean
    get() = generateSequence(this) { it.cause }.take(5).any {
        it is UnknownHostException || it is ConnectException || it is SocketTimeoutException
    }
