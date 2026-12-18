package com.clipforge.server.notifications

import com.clipforge.server.account.Mailer
import com.clipforge.server.account.ProfileRepository
import com.clipforge.server.auth.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Instant

/**
 * Tells a user something happened ("Your edit is ready"): always on the Notifications screen,
 * as a push notification on their phones, and by email; each of the last two unless they turned
 * it off in Profile → Settings.
 *
 * Pushes and emails go out on [scope] in the background, so a slow mail server never holds up an
 * edit; with no scope (tests) they're sent before [notify] returns.
 */
class Notifier(
    private val notifications: NotificationRepository,
    private val users: UserRepository,
    private val profiles: ProfileRepository,
    private val mailer: Mailer,
    private val scope: CoroutineScope? = null,
    /** Null when push notifications aren't set up (no FIREBASE_SERVICE_ACCOUNT). */
    private val push: PushSender? = null,
    private val devices: DeviceTokenRepository? = null,
) {
    private val log = LoggerFactory.getLogger(Notifier::class.java)

    suspend fun notify(userId: String, kind: NotificationKind, title: String, body: String, projectId: String?, now: Instant) {
        notifications.add(userId, kind, title, body, projectId, now)
        if (kind == NotificationKind.Welcome) return
        val settings = profiles.get(userId)?.settings
        if (push != null && devices != null && settings?.pushNotifications != false) {
            val message = PushMessage(title, body, buildMap {
                put("kind", kind.dbValue)
                if (projectId != null) put("projectId", projectId)
            })
            later { sendPush(userId, message) }
        }
        val wantsEmail = settings?.emailNotifications ?: false
        if (!wantsEmail) return
        val user = users.findById(userId) ?: return
        val send: suspend () -> Unit = {
            try {
                val email = NotificationEmail.build(user.name, kind, title, body)
                mailer.send(user.email, email.subject, email.text, email.html)
            } catch (e: Exception) {
                log.warn("Couldn't email {} about {} ({})", userId, kind.dbValue, e.message)
            }
        }
        later(send)
    }

    private suspend fun later(work: suspend () -> Unit) {
        if (scope != null) scope.launch { work() } else work()
    }

    /** To every phone the user is logged in on; tokens Firebase says are gone are forgotten. */
    private suspend fun sendPush(userId: String, message: PushMessage) {
        val sender = push ?: return
        val repository = devices ?: return
        try {
            for (token in repository.tokens(userId)) {
                if (sender.send(token, message) == PushResult.TokenGone) repository.forget(token)
            }
        } catch (e: Exception) {
            log.warn("Couldn't push to {} ({})", userId, e.message)
        }
    }
}

/** The email for one notification: a plain-text and an HTML version saying the same thing. */
data class NotificationEmail(val subject: String, val text: String, val html: String) {
    companion object {
        fun build(name: String, kind: NotificationKind, title: String, body: String): NotificationEmail {
            val first = name.trim().substringBefore(' ').ifEmpty { "there" }
            val action = when (kind) {
                NotificationKind.EditReady -> "Open Clipforge to watch it, tweak it in the Editor, or export it."
                NotificationKind.ExportReady -> "Open Clipforge to save it to your phone and share it."
                NotificationKind.EditFailed -> "Open Clipforge to try again, or reply to this email if it keeps happening."
                NotificationKind.Welcome -> "Open Clipforge to start your first AI edit."
            }
            val footer = "You get these emails because notifications are on. Turn them off in Clipforge: Profile → Email me when edits are ready."
            val text = "Hi $first,\n\n$title\n$body\n\n$action\n\n— Clipforge AI\n\n$footer"
            val accent = if (kind == NotificationKind.EditFailed) "#E5484D" else "#7C5CFF"
            val html = """
                <!doctype html><html><body style="margin:0;background:#0B0B12;font-family:Arial,Helvetica,sans-serif">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#0B0B12;padding:32px 12px"><tr><td align="center">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:520px;background:#171722;border:1px solid #34344A;border-radius:16px">
                <tr><td style="padding:28px 28px 8px;color:#F5F5FA;font-size:14px;font-weight:bold;letter-spacing:.5px">CLIPFORGE AI</td></tr>
                <tr><td style="padding:8px 28px 0;color:#F5F5FA;font-size:22px;font-weight:bold;line-height:1.3">${esc(title)}</td></tr>
                <tr><td style="padding:12px 28px 0;color:#C4C4D6;font-size:15px;line-height:1.5">Hi ${esc(first)}, ${esc(body)}</td></tr>
                <tr><td style="padding:20px 28px 0"><div style="height:4px;width:64px;border-radius:2px;background:$accent"></div></td></tr>
                <tr><td style="padding:16px 28px 28px;color:#F5F5FA;font-size:15px;line-height:1.5">${esc(action)}</td></tr>
                </table>
                <p style="max-width:520px;color:#9E9EB8;font-size:12px;line-height:1.5;margin:16px auto 0">${esc(footer)}</p>
                </td></tr></table></body></html>
            """.trimIndent()
            return NotificationEmail(subject = title.take(150), text = text, html = html)
        }

        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}
