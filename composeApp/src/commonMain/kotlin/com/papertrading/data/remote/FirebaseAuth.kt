package com.papertrading.data.remote

import com.papertrading.util.nowMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Firebase web config. Not secret: access is governed by the database security rules.
 * Set [emulatorHost] (e.g. "10.0.2.2" or "127.0.0.1") to use the local Firebase emulators.
 */
data class FirebaseConfig(
    val apiKey: String,
    val databaseUrl: String,
    val emulatorHost: String? = null,
    /** Database namespace when using the emulator (the project id). */
    val emulatorNamespace: String = "demo-paper-league-default-rtdb",
) {
    val isComplete: Boolean get() = apiKey.isNotBlank() && (emulatorHost != null || databaseUrl.startsWith("https://"))

    val authBaseUrl: String get() = emulatorHost?.let { "http://$it:9099/identitytoolkit.googleapis.com" } ?: "https://identitytoolkit.googleapis.com"
    val tokenBaseUrl: String get() = emulatorHost?.let { "http://$it:9099/securetoken.googleapis.com" } ?: "https://securetoken.googleapis.com"
    val databaseBaseUrl: String get() = emulatorHost?.let { "http://$it:9000" } ?: databaseUrl
    val databaseNamespace: String? get() = emulatorHost?.let { emulatorNamespace }
}

/** A signed-in anonymous Firebase user, persisted so the device keeps its identity. */
@Serializable
data class FirebaseSession(val uid: String, val refreshToken: String)

class FirebaseException(message: String) : Exception(message)

@Serializable
private data class SignUpResponse(val idToken: String, val refreshToken: String, val localId: String, val expiresIn: String)

@Serializable
private data class RefreshResponse(
    @SerialName("id_token") val idToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("user_id") val userId: String,
    @SerialName("expires_in") val expiresIn: String,
)

/**
 * Firebase Authentication over REST (works on every KMP target without native SDKs): anonymous
 * sign-up on first use, then ID-token refresh from the stored refresh token.
 */
class FirebaseAuth(
    private val client: HttpClient,
    private val apiKey: String,
    /** Reads the persisted session lazily (app state loads asynchronously). */
    private val storedSession: () -> FirebaseSession?,
    private val onSession: (FirebaseSession) -> Unit,
    private val clock: () -> Long = ::nowMillis,
    private val authBaseUrl: String = "https://identitytoolkit.googleapis.com",
    private val tokenBaseUrl: String = "https://securetoken.googleapis.com",
) {
    private val mutex = Mutex()
    private var session: FirebaseSession? = null
    private var restored = false
    private var idToken: String? = null
    private var expiresAt = 0L

    val uid: String? get() = session?.uid ?: storedSession()?.uid

    /** A valid ID token, signing up or refreshing as needed. */
    suspend fun idToken(forceRefresh: Boolean = false): String = mutex.withLock {
        val cached = idToken
        if (!forceRefresh && cached != null && clock() < expiresAt - 60_000) return cached
        if (!restored) {
            restored = true
            session = session ?: storedSession()
        }
        val current = session
        if (current == null) signUp() else refresh(current)
        idToken!!
    }

    private suspend fun signUp() {
        val response = client.post("$authBaseUrl/v1/accounts:signUp") {
            parameter("key", apiKey)
            contentType(ContentType.Application.Json)
            setBody("""{"returnSecureToken":true}""")
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw FirebaseException(describeError(body, "Couldn't sign in to the online league."))
        val parsed = json.decodeFromString(SignUpResponse.serializer(), body)
        update(FirebaseSession(parsed.localId, parsed.refreshToken), parsed.idToken, parsed.expiresIn)
    }

    private suspend fun refresh(current: FirebaseSession) {
        val response = client.post("$tokenBaseUrl/v1/token") {
            parameter("key", apiKey)
            contentType(ContentType.Application.FormUrlEncoded)
            setBody("grant_type=refresh_token&refresh_token=${current.refreshToken.encodeURLParameter()}")
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            // A revoked/invalid refresh token: start over with a fresh anonymous account.
            if (response.status.value == 400) {
                session = null
                return signUp()
            }
            throw FirebaseException(describeError(body, "Couldn't refresh the online session."))
        }
        val parsed = json.decodeFromString(RefreshResponse.serializer(), body)
        update(FirebaseSession(parsed.userId, parsed.refreshToken), parsed.idToken, parsed.expiresIn)
    }

    private fun update(newSession: FirebaseSession, token: String, expiresIn: String) {
        idToken = token
        expiresAt = clock() + (expiresIn.toLongOrNull() ?: 3600) * 1000
        if (newSession != session) {
            session = newSession
            onSession(newSession)
        }
    }

    private fun describeError(body: String, fallback: String): String {
        val code = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
        }.getOrNull()
        return when {
            code == null -> fallback
            code.startsWith("ADMIN_ONLY_OPERATION") || code.startsWith("OPERATION_NOT_ALLOWED") ->
                "Enable Anonymous sign-in in Firebase Authentication."
            code.startsWith("API_KEY_INVALID") || code.contains("API key not valid") -> "The Firebase API key is invalid."
            else -> "$fallback ($code)"
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
