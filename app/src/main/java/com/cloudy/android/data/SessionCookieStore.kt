package com.cloudy.android.data

import android.content.Context
import android.content.SharedPreferences
import com.cloudy.android.model.UserProfile
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

class SessionCookieStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("netease_session", Context.MODE_PRIVATE),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private data class StoredCookie(val value: String, val expiresAt: Long = Long.MAX_VALUE)
    internal data class Snapshot(val generation: Long, val cookies: Map<String, String>) {
        val header: String get() = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private val cookies = linkedMapOf<String, StoredCookie>()
    private var generation = 0L
    private val mutableUserProfile = MutableStateFlow(UserProfile())
    val userProfile: StateFlow<UserProfile> = mutableUserProfile.asStateFlow()

    init {
        val stored = runCatching {
            json.parseToJsonElement(preferences.getString("cookies", "{}") ?: "{}") as? JsonObject
        }.getOrNull()
        stored?.forEach { (name, element) ->
            val entry = element as? JsonObject
            val value = (entry?.get("value") as? JsonPrimitive)?.contentOrNull
            val expiry = (entry?.get("expiresAt") as? JsonPrimitive)?.longOrNull ?: Long.MAX_VALUE
            if (value != null && validCookie(name, value) && expiry > System.currentTimeMillis()) {
                cookies[name] = StoredCookie(value, expiry)
            }
        }
        if (!cookies["MUSIC_U"]?.value.isNullOrEmpty()) {
            mutableUserProfile.value = runCatching {
                json.decodeFromString<UserProfile>(preferences.getString("profile", "{}") ?: "{}")
            }.getOrDefault(UserProfile())
        }
    }

    @Synchronized
    fun getCookieHeader(): String = snapshot().header

    /** Mirrors the authoritative Go session without publishing a transient logged-out profile. */
    @Synchronized
    internal fun syncFromCore(header: String, profile: UserProfile? = null) {
        val previousMusic = cookies["MUSIC_U"]?.value
        val parsed = linkedMapOf<String, StoredCookie>()
        header.split(';').forEach { part ->
            if ('=' in part) {
                val name = part.substringBefore('=').trim()
                val value = part.substringAfter('=').trim()
                if (value.isNotEmpty() && validCookie(name, value)) parsed[name] = StoredCookie(value)
            }
        }
        val nextProfile = profile ?: if (previousMusic == parsed["MUSIC_U"]?.value) {
            mutableUserProfile.value
        } else UserProfile()
        if (cookies == parsed && mutableUserProfile.value == nextProfile) return
        if (previousMusic != parsed["MUSIC_U"]?.value) generation++
        cookies.clear()
        cookies.putAll(parsed)
        mutableUserProfile.value = nextProfile
        persist()
    }

    @Synchronized
    fun getCsrf(): String = snapshot().cookies["__csrf"].orEmpty()

    @Synchronized
    internal fun snapshot(): Snapshot {
        if (cookies.entries.removeAll { it.value.expiresAt <= System.currentTimeMillis() }) {
            if (cookies["MUSIC_U"] == null) mutableUserProfile.value = UserProfile()
            persist()
        }
        return Snapshot(generation, cookies.mapValues { it.value.value })
    }

    @Synchronized
    internal fun deviceId(): String {
        preferences.getString("device_id", null)?.takeIf { it.length == 52 }?.let { return it }
        val random = SecureRandom()
        val value = buildString(52) { repeat(52) { append("0123456789ABCDEF"[random.nextInt(16)]) } }
        preferences.edit().putString("device_id", value).apply()
        return value
    }

    @Synchronized
    fun updateCookiesFromHeaders(headers: Headers) = updateCookiesFromHeaders(headers, generation)

    @Synchronized
    internal fun updateCookiesFromHeaders(headers: Headers, expectedGeneration: Long, sourceUrl: HttpUrl = SITE) {
        if (generation != expectedGeneration) return
        val previousMusic = cookies["MUSIC_U"]?.value
        var changed = false
        for (header in headers.values("Set-Cookie")) {
            // EAPI cookies are shared with the website even when scoped to the desktop host.
            val cookie = Cookie.parse(sourceUrl, header) ?: Cookie.parse(DESKTOP_SITE, header) ?: continue
            if (!validCookie(cookie.name, cookie.value)) continue
            if (cookie.expiresAt <= System.currentTimeMillis() || cookie.value.isEmpty()) {
                changed = cookies.remove(cookie.name) != null || changed
            } else {
                cookies[cookie.name] = StoredCookie(cookie.value, cookie.expiresAt)
                changed = true
            }
        }
        if (previousMusic != cookies["MUSIC_U"]?.value) mutableUserProfile.value = UserProfile()
        if (changed) persist()
    }

    /** Accepts a Cookie header (optionally quoted/prefixed), or MUSIC_U's value alone. */
    @Synchronized
    fun setRawCookieString(raw: String) {
        var text = raw.trim()
        if (text.substringBefore(':').equals("cookie", ignoreCase = true)) text = text.substringAfter(':').trim()
        text = text.trim('"', '\'')
        val parsed = linkedMapOf<String, StoredCookie>()
        if ('=' !in text && text.isNotBlank() && text.none { it.isWhitespace() || it == ';' }) {
            if (validCookie("MUSIC_U", text)) parsed["MUSIC_U"] = StoredCookie(text)
        } else {
            text.split(';', '\n', '\r').forEach { part ->
                if ('=' !in part) return@forEach
                val name = part.substringBefore('=').trim()
                val value = part.substringAfter('=').trim().trim('"')
                if (name.lowercase() !in COOKIE_ATTRIBUTES && value.isNotEmpty() && validCookie(name, value)) {
                    parsed[name] = StoredCookie(value)
                }
            }
        }
        generation++
        cookies.clear()
        cookies.putAll(parsed)
        mutableUserProfile.value = UserProfile()
        persist()
    }

    @Synchronized
    fun setUserProfile(profile: UserProfile) {
        mutableUserProfile.value = if (snapshot().cookies["MUSIC_U"].isNullOrBlank()) UserProfile() else profile
        persist()
    }

    @Synchronized
    internal fun setUserProfile(profile: UserProfile, expectedGeneration: Long) {
        if (generation == expectedGeneration) setUserProfile(profile)
    }

    @Synchronized
    fun clearSession() {
        generation++
        cookies.clear()
        mutableUserProfile.value = UserProfile()
        // Device identity survives sign-out, as in the reference implementation.
        preferences.edit().remove("cookies").remove("profile").apply()
    }

    private fun persist() {
        val serialized = buildJsonObject {
            cookies.forEach { (name, cookie) ->
                put(name, buildJsonObject { put("value", cookie.value); put("expiresAt", cookie.expiresAt) })
            }
        }
        preferences.edit().putString("cookies", serialized.toString())
            .putString("profile", json.encodeToString(mutableUserProfile.value)).apply()
    }

    private fun validCookie(name: String, value: String): Boolean =
        name.isNotEmpty() && name.all { it.isLetterOrDigit() && it.code < 128 || it in "_-." } &&
            value.all { it.code in 0x21..0x7e && it != ';' && it != ',' }

    private companion object {
        val SITE = "https://music.163.com/".toHttpUrl()
        val DESKTOP_SITE = "https://interfacepc.music.163.com/".toHttpUrl()
        val COOKIE_ATTRIBUTES = setOf("path", "domain", "expires", "max-age", "samesite", "secure", "httponly")
    }
}
