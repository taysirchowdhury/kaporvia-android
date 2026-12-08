package com.kaporvia.android.auth

import com.kaporvia.android.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

// No credentials are logged, and privileged keys are rejected by the build and client.
internal class ApiFailure(val status: Int, val code: String) : IOException("Request failed")
internal class ConfigurationFailure : IllegalStateException("Backend unavailable")
internal class ConfirmationRequired : IllegalStateException("Confirmation required")
internal class ProfileConflict : IllegalStateException("Profile conflict")
internal class ProfileMissing : IllegalStateException("Profile unavailable")
internal class SessionStorageFailure : IllegalStateException("Session storage unavailable")
internal class SessionExpired : IllegalStateException("Session expired")

// Not data classes: their default toString would print tokens.
internal class Session(val access: String, val refresh: String, val userId: String,
                       val email: String, val expiresAt: Long,
                       val cachedProfile: CachedProfile? = null) {
    fun withCache(cache: CachedProfile?) = Session(access, refresh, userId, email, expiresAt, cache)
    fun encode() = JSONObject().put("access", access).put("refresh", refresh)
        .put("userId", userId).put("email", email).put("expiresAt", expiresAt).apply {
            cachedProfile?.let {
                put("cachedProfile", JSONObject().put("name", it.profile.name)
                    .put("revision", it.profile.revision).put("verifiedAt", it.verifiedAt))
            }
        }
    companion object {
        fun decode(j: JSONObject): Session {
            val id = UUID.fromString(j.getString("userId")).toString()
            val cache = j.optJSONObject("cachedProfile")?.let {
                val revision = it.getInt("revision")
                val name = it.getString("name")
                val verifiedAt = it.getLong("verifiedAt")
                require(revision > 0 && name.length <= AuthRules.MAX_NAME_LENGTH && verifiedAt > 0)
                CachedProfile(Profile(name, revision), verifiedAt)
            }
            return Session(j.getString("access"), j.getString("refresh"), id,
                j.getString("email"), j.getLong("expiresAt"), cache).also {
                require(it.access.isNotBlank() && it.refresh.isNotBlank())
            }
        }
        fun fromResponse(j: JSONObject): Session {
            val access = if (j.isNull("access_token")) "" else j.optString("access_token")
            val refresh = if (j.isNull("refresh_token")) "" else j.optString("refresh_token")
            if (access.isBlank() || refresh.isBlank()) throw ConfirmationRequired()
            val user = j.getJSONObject("user")
            val id = UUID.fromString(user.getString("id")).toString()
            val expires = j.optLong("expires_at", 0).takeIf { it > 0 }
                ?: (System.currentTimeMillis() / 1000 + j.getLong("expires_in"))
            return Session(access, refresh, id, user.getString("email"), expires)
        }
    }
}
internal data class Profile(val name: String, val revision: Int)
internal class AuthApi(private val base: String = BuildConfig.SUPABASE_URL,
                       private val key: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY) {
    val configured: Boolean get() = AuthRules.validBackend(base, key)
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .apply {
            if (BuildConfig.DEBUG) {
                eventListener(object : okhttp3.EventListener() {
                    override fun callStart(call: okhttp3.Call) {
                        android.util.Log.i(
                            "KaporviaNet",
                            "Request started: " +
                                call.request().url.encodedPath
                        )
                    }

                    override fun responseHeadersEnd(
                        call: okhttp3.Call,
                        response: okhttp3.Response
                    ) {
                        android.util.Log.i(
                            "KaporviaNet",
                            "HTTP ${response.code}; " +
                                "protocol=${response.protocol}; " +
                                "path=${call.request().url.encodedPath}"
                        )
                    }

                    override fun callFailed(
                        call: okhttp3.Call,
                        ioe: IOException
                    ) {
                        val types = generateSequence<Throwable>(ioe) {
                            it.cause
                        }.take(5).joinToString(" -> ") {
                            it.javaClass.name
                        }

                        android.util.Log.e(
                            "KaporviaNet",
                            "Network failure: $types; " +
                                "path=${call.request().url.encodedPath}"
                        )
                    }
                })
            }
        }
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()
    private fun request(method: String, path: String, access: String? = null,
                        body: JSONObject? = null, prefer: String? = null): String {
        if (!configured) throw ConfigurationFailure()
        val builder = Request.Builder().url(base + path)
            .header("apikey", key).header("Accept", "application/json")
            .header("Cache-Control", "no-store")
        if (access != null) builder.header("Authorization", "Bearer $access")
        if (prefer != null) builder.header("Prefer", prefer)
        val payload = when {
            body != null -> body.toString().toRequestBody(json)
            method == "POST" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val request = builder.method(method, payload).build()
        return client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val code = runCatching { JSONObject(text) }.getOrNull()?.let { error ->
                    error.optString("error_code").ifBlank { error.optString("code").ifBlank { error.optString("error") } }
                }.orEmpty()
                throw ApiFailure(response.code, code)
            }
            text
        }
    }
    fun signIn(email: String, password: String) = Session.fromResponse(JSONObject(request(
        "POST", "/auth/v1/token?grant_type=password", body = JSONObject()
            .put("email", email).put("password", password))))
    fun signUp(name: String, email: String, password: String) = Session.fromResponse(JSONObject(request(
        "POST", "/auth/v1/signup", body = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("full_name", name)))))
    fun refresh(session: Session): Session {
        val updated = Session.fromResponse(JSONObject(request("POST", "/auth/v1/token?grant_type=refresh_token",
            body = JSONObject().put("refresh_token", session.refresh))))
        if (updated.userId != session.userId) throw SessionExpired()
        return updated
    }
    fun profile(session: Session): Profile {
        val rows = JSONArray(request("GET", "/rest/v1/profiles?select=user_id,display_name,revision&user_id=eq.${session.userId}", session.access))
        if (rows.length() != 1) throw ProfileMissing()
        return parseProfile(rows.getJSONObject(0), session)
    }
    fun updateProfile(session: Session, name: String, revision: Int): Profile {
        val rows = JSONArray(request("PATCH", "/rest/v1/profiles?user_id=eq.${session.userId}&revision=eq.$revision",
            session.access, JSONObject().put("display_name", name), "return=representation"))
        if (rows.length() == 0) throw ProfileConflict()
        if (rows.length() != 1) throw ProfileMissing()
        return parseProfile(rows.getJSONObject(0), session)
    }
    private fun parseProfile(row: JSONObject, session: Session): Profile {
        if (row.getString("user_id") != session.userId) throw ProfileMissing()
        return Profile(if (row.isNull("display_name")) "" else row.getString("display_name"), row.getInt("revision"))
    }
    // Only explicitly supported wardrobe tables may be accessed through this boundary.
    fun wardrobe(session: Session, method: String, table: String, query: String, body: JSONObject?): JSONArray {
        require(table in setOf("clothing_categories", "clothing_items", "seasonal_collections", "collection_items", "outfits", "outfit_items", "calendar_plans", "packing_lists", "packing_items"))
        require(method in setOf("GET", "POST", "PATCH"))
        return JSONArray(request(method, "/rest/v1/$table?$query", session.access, body,
            if (method == "GET") null else "return=representation"))
    }
    // Only immutable private objects; no public URLs or upsert permission.
    fun photo(session: Session, path: String, bytes: ByteArray? = null): ByteArray {
        if (!configured) throw ConfigurationFailure()
        com.kaporvia.android.data.photo.PhotoPolicy.validateOwner(session.userId,path)
        val route = if (bytes == null) "/storage/v1/object/authenticated/wardrobe-photos/$path"
            else "/storage/v1/object/wardrobe-photos/$path"
        val builder = Request.Builder().url(base + route).header("apikey",key)
            .header("Authorization","Bearer ${session.access}").header("Cache-Control","no-store")
        if (bytes != null) {
            require(path.endsWith(".jpg") && com.kaporvia.android.data.photo.PhotoPolicy.jpeg(bytes))
            builder.header("x-upsert","false").post(bytes.toRequestBody("image/jpeg".toMediaType()))
        } else builder.get()
        return client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val code = runCatching {
                    response.body?.byteStream()?.use { org.json.JSONObject(String(com.kaporvia.android.data.photo.bounded(it,16384),Charsets.UTF_8)).optString("error") }
                }.getOrNull().orEmpty()
                throw ApiFailure(response.code,code)
            }
            if (bytes != null) ByteArray(0) else response.body?.byteStream()?.use {
                com.kaporvia.android.data.photo.bounded(it,com.kaporvia.android.data.photo.PhotoPolicy.MAX_BYTES)
            } ?: throw IOException("Missing photo response")
        }
    }
    fun signOut(session: Session) { request("POST", "/auth/v1/logout?scope=local", session.access) }
}
