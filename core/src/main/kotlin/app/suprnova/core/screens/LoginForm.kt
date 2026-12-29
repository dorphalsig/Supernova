package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.xc.LoginCheck
import java.time.Instant
import java.time.ZoneId

/*
 * The fields of the login, what typing into them does and how a failed login check shows in them, shared by the setup and
 * Settings. Each of the two has its own state class and takes these fields from it. The functions change nothing but the
 * fields and their message.
 */

private val SERVER_FAULTS = setOf(500, 502, 503, 504)

/** The addresses, the username and the password of a form, with the message above its button. */
internal data class LoginFields(val addresses: List<Field>, val username: Field, val password: Field, val message: Message?) {
    fun setAddress(index: Int, text: String): LoginFields {
        val old = addresses.getOrNull(index) ?: return this
        if (old.text == text) return this
        val cleared = changed(old)
        return cleared.copy(addresses = cleared.addresses.mapIndexed { i, field -> if (i == index) addressField(text) else field })
    }

    fun addAddress() = copy(addresses = addresses + emptyField())

    /** The last address stays. */
    fun removeAddress(index: Int) =
        if (addresses.size < 2 || index !in addresses.indices) this
        else copy(addresses = addresses.filterIndexed { i, _ -> i != index })

    fun setUsername(text: String) = if (username.text == text) this else changed(username).copy(username = username.typed(text))

    fun setPassword(text: String) = if (password.text == text) this else changed(password).copy(password = password.typed(text))

    /** The fields after the login check gave [result]. */
    fun failed(result: LoginCheck, hasNetwork: Boolean, zone: ZoneId): LoginFields = when (result) {
        is LoginCheck.Right -> this
        LoginCheck.WrongLogin -> copy(
            username = username.copy(marked = true),
            password = password.copy(marked = true, error = Message(R.string.common_login_wrong)),
        )
        LoginCheck.NoAnswer -> if (hasNetwork) unanswered() else message(R.string.common_login_no_network)
        is LoginCheck.OtherCode -> copy(message = otherCode(result.code))
        is LoginCheck.Expired -> copy(message = expired(result.expiresAt, zone))
        LoginCheck.TooManyRequests, LoginCheck.NotNow -> message(R.string.common_login_too_many_requests)
        LoginCheck.LoginUnreadable -> message(R.string.common_login_not_stored)
    }

    private fun message(text: Int) = copy(message = Message(text))

    /** All addresses are marked, and the message stands below the last one. */
    private fun unanswered() = copy(
        addresses = addresses.mapIndexed { i, field ->
            field.copy(marked = true, error = if (i == addresses.lastIndex) Message(R.string.common_login_no_answer) else null)
        },
    )

    /** The first change in a marked field removes the message. The field loses its mark by [typed]. */
    private fun changed(field: Field): LoginFields = if (!field.marked) this else copy(
        addresses = addresses.map { it.copy(error = null) },
        username = username.copy(error = null),
        password = password.copy(error = null),
        message = null,
    )
}

internal fun emptyField() = Field("", error = null, marked = false)

/** An address field with [text], with the note about encryption if the address needs it. */
internal fun addressField(text: String) = Field(text, error = null, marked = false, note = encryptionNote(text))

/** The field after the user typed [text]: without error and without mark. */
internal fun Field.typed(text: String) = Field(text, error = null, marked = false, note = note)

/** Codes of a fault in the server. Other codes above 500 are no such sign: a provider answers a wrong password with 513. */
private fun otherCode(code: Int): Message {
    val text = if (code in SERVER_FAULTS) R.string.common_login_server_problem else R.string.common_login_other_code
    return Message(text, listOf(code))
}

private fun expired(at: Long?, zone: ZoneId): Message = if (at == null) {
    Message(R.string.common_login_expired)
} else {
    Message(R.string.common_login_expired_on, listOf(Instant.ofEpochSecond(at).atZone(zone).toLocalDate()))
}

/** For `http://` with text behind it, and for an address without a scheme. It does not stop the login. */
private fun encryptionNote(address: String): Message? {
    val typed = address.trim()
    val plain = when {
        typed.startsWith("https://", ignoreCase = true) -> false
        typed.startsWith("http://", ignoreCase = true) -> typed.length > "http://".length
        else -> typed.isNotEmpty()
    }
    return if (plain) Message(R.string.common_address_not_encrypted) else null
}
