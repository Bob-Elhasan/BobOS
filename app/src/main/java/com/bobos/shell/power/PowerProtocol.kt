package com.bobos.shell.power

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * What Bob OS and its helper say to each other, shared by both sides.
 *
 * Handshake (one request per connection, lines of text):
 *
 *     app    -> HELLO <appNonce>
 *     helper -> CHAL <helperNonce> <proof the helper knows the key>
 *     app    -> AUTH <proof the app knows the key>
 *     app    -> PING | EXEC <base64 command> <timeoutMs>
 *     helper -> PONG | OK <base64 output> | DENIED | TIMEOUT
 *
 * The key itself never crosses the socket, so a program that grabs the port
 * first learns nothing it can replay, and the app can tell it is not the helper.
 */
object PowerProtocol {
    const val PORT = 42420

    /** Exactly the commands Bob OS needs, with only numbers and flags as arguments. */
    private val allowed = listOf(
        Regex("""am stack list"""),
        Regex("""am task resize \d{1,9}( -?\d{1,6}){4}"""),
        Regex("""am stack remove \d{1,9}"""),
        Regex("""cmd statusbar send-disable-flag( [a-z][a-z-]{1,30}){1,8}"""),
        Regex("""settings put global (enable_freeform_support|force_resizable_activities) [01]"""),
        Regex("""dumpsys activity recents"""),
        Regex("""id"""),
    )

    fun isAllowed(command: String): Boolean = command.length <= 200 && allowed.any { it.matches(command) }

    fun nonce(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.let(::b64)

    fun newKey(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let(::b64)

    fun helperProof(key: String, appNonce: String): String = mac(key, "helper|$appNonce")

    fun appProof(key: String, helperNonce: String, appNonce: String): String = mac(key, "app|$helperNonce|$appNonce")

    /** Compares proofs without leaking where they differ. */
    fun same(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun mac(key: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
        return b64(mac.doFinal(message.toByteArray()))
    }

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
