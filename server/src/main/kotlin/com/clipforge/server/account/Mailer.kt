package com.clipforge.server.account

import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.util.Properties

/**
 * Sends emails: codes (forgot password, confirm your email) and notifications ("your edit is
 * ready"). [body] is plain text; [html], when given, is the nicer version mail apps show instead.
 */
interface Mailer {
    suspend fun send(to: String, subject: String, body: String, html: String? = null)
}

/** SMTP settings, from SMTP_HOST, SMTP_PORT, SMTP_USER, SMTP_PASSWORD and MAIL_FROM. */
data class SmtpConfig(val host: String, val port: Int, val user: String?, val password: String?, val from: String)

/** Sends through any SMTP server (Gmail, Brevo, Mailgun, Amazon SES...), with STARTTLS. */
class SmtpMailer(private val config: SmtpConfig) : Mailer {
    override suspend fun send(to: String, subject: String, body: String, html: String?) = withContext(Dispatchers.IO) {
        val props = Properties().apply {
            put("mail.smtp.host", config.host)
            put("mail.smtp.port", config.port.toString())
            put("mail.smtp.starttls.enable", "true")
            put("mail.smtp.auth", (config.user != null).toString())
            put("mail.smtp.connectiontimeout", "10000")
            put("mail.smtp.timeout", "10000")
        }
        val session = if (config.user != null) {
            Session.getInstance(props, object : jakarta.mail.Authenticator() {
                override fun getPasswordAuthentication() = PasswordAuthentication(config.user, config.password.orEmpty())
            })
        } else {
            Session.getInstance(props)
        }
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(config.from))
            setRecipients(Message.RecipientType.TO, InternetAddress.parse(to))
            setSubject(subject, "UTF-8")
            if (html == null) {
                setText(body, "UTF-8")
            } else {
                // Both versions: mail apps show the HTML one, and fall back to the text one.
                val text = MimeBodyPart().apply { setText(body, "UTF-8") }
                val rich = MimeBodyPart().apply { setContent(html, "text/html; charset=UTF-8") }
                setContent(MimeMultipart("alternative", text, rich))
            }
        }
        Transport.send(message)
    }
}

/**
 * When no SMTP server is set up (on your own computer): the email is written to the server log
 * instead, so you can still try the flow by reading the code there.
 */
class LogMailer : Mailer {
    private val log = LoggerFactory.getLogger(LogMailer::class.java)
    override suspend fun send(to: String, subject: String, body: String, html: String?) {
        log.warn("No SMTP_HOST set, so this email is only logged.\nTo: {}\nSubject: {}\n{}", to, subject, body)
    }
}
