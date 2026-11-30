package com.example.data.network

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/**
 * Classifies network/TLS exceptions and maps them into clear, user-friendly Persian messages
 * without exposing raw technical Java exception strings to the UI.
 */
object NetworkErrorMapper {

    const val SSL_HANDSHAKE_USER_MESSAGE =
        "برقراری اتصال امن (SSL) با سرور دانشگاه ناموفق بود و گواهی امنیتی تأیید نشد. می‌توانید از بخش «تنظیمات ← وضعیت سامانه و اتصال شبکه» وضعیت را بررسی یا در صورت نیاز موقتاً حالت سازگاری غیرامن را دستی فعال کنید."

    fun isSslHandshakeFailure(throwable: Throwable?): Boolean {
        var current = throwable
        while (current != null) {
            if (current is SSLException ||
                current is CertPathValidatorException ||
                current is CertificateException
            ) {
                return true
            }
            val msg = current.message?.lowercase().orEmpty()
            if (msg.contains("trust anchor") ||
                msg.contains("sslhandshake") ||
                msg.contains("certpathvalidator") ||
                (msg.contains("hostname") && msg.contains("not verified")) ||
                msg.contains("pkix path")
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    fun toUserFriendlyMessage(throwable: Throwable?, defaultMessage: String): String {
        if (throwable == null) return defaultMessage
        if (isSslHandshakeFailure(throwable)) {
            return SSL_HANDSHAKE_USER_MESSAGE
        }

        var current: Throwable? = throwable
        while (current != null) {
            when (current) {
                is UnknownHostException -> {
                    return "اتصال به اینترنت برقرار نیست یا نشانی سرور قابل دسترسی نمی‌باشد."
                }
                is SocketTimeoutException -> {
                    return "زمان انتظار برای پاسخ سرور دانشگاه به پایان رسید. لطفاً دوباره تلاش کنید."
                }
                is ConnectException -> {
                    return "امکان برقراری اتصال با سرور سامانه تغذیه وجود ندارد."
                }
            }
            current = current.cause
        }

        val rawMessage = throwable.message?.trim().orEmpty()
        if (throwable is IOException) {
            return if (containsPersianText(rawMessage)) {
                rawMessage
            } else {
                "خطای شبکه در ارتباط با سرور دانشگاه رخ داد. لطفاً اتصال اینترنت را بررسی کنید."
            }
        }

        return rawMessage.ifBlank { defaultMessage }
    }

    private fun containsPersianText(text: String): Boolean {
        return text.any { ch -> ch in '\u0600'..'\u06FF' }
    }
}
