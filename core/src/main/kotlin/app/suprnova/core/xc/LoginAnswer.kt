package app.suprnova.core.xc

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.ServerNumber
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the HTTP [code] and the [body] of a login check mean, by the tables of xc-requests.md.
 *
 * @param server the place of the asked address in the account's list, null for a typed address
 * @param now in UTC seconds, to tell whether the account has ended
 */
internal fun readLoginAnswer(code: Int, body: String, server: ServerNumber?, now: Long): LoginCheck = when (code) {
    200 -> readUserInfo(body, server, now)
    401, 403 -> LoginCheck.WrongLogin
    429 -> LoginCheck.TooManyRequests
    else -> LoginCheck.OtherCode(code)
}

private fun readUserInfo(body: String, server: ServerNumber?, now: Long): LoginCheck {
    val root = try {
        Json.parseToJsonElement(body)
    } catch (_: SerializationException) {
        return LoginCheck.NoAnswer
    }
    val info = (root as? JsonObject)?.get("user_info") as? JsonObject ?: return LoginCheck.NoAnswer

    val auth = info["auth"].number()
    if (auth == 0L) return LoginCheck.WrongLogin
    val expiresAt = info["exp_date"].number()
    when (info["status"].text()?.lowercase()) {
        "expired" -> return LoginCheck.Expired(expiresAt)
        "banned", "disabled" -> return LoginCheck.WrongLogin
        "active", "trial" -> Unit
        // Without a status that can be read, only auth 1 says that the login is right.
        else -> if (auth != 1L) return LoginCheck.NoAnswer
    }
    if (expiresAt != null && expiresAt < now) return LoginCheck.Expired(expiresAt)

    val formats = (info["allowed_output_formats"] as? JsonArray)?.map { it.text()?.lowercase() }
    return LoginCheck.Right(
        server,
        AccountFacts(
            expiresAt = expiresAt,
            maxConnections = info["max_connections"].number()?.toInt() ?: 1,
            activeConnections = info["active_cons"].number()?.toInt() ?: 0,
            allowsTs = formats == null || "ts" in formats,
            allowsHls = formats == null || "m3u8" in formats,
        ),
    )
}

/** Providers send numbers as text and texts as numbers, so both are read from either. */
private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

private fun JsonElement?.number(): Long? = text()?.trim()?.toLongOrNull()
