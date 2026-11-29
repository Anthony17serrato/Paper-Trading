package com.papertrading.data.remote

import io.ktor.client.request.patch
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Firebase Realtime Database over its REST API. [stream] uses the REST streaming protocol
 * (server-sent events) so updates arrive in real time without the native SDKs, and billing is by
 * bandwidth rather than per-document reads – ideal for the free Spark plan.
 */
class RealtimeDatabase(
    private val client: HttpClient,
    databaseUrl: String,
    private val idToken: suspend (forceRefresh: Boolean) -> String,
    /** Emulator namespace (`ns` query parameter); null for production. */
    private val namespace: String? = null,
) {
    private val baseUrl = databaseUrl.trimEnd('/')

    suspend fun put(path: String, value: JsonElement) {
        val response = client.put("$baseUrl/$path.json") {
            parameter("auth", idToken(false))
            namespace?.let { parameter("ns", it) }
            contentType(ContentType.Application.Json)
            setBody(value.toString())
        }
        if (!response.status.isSuccess()) throw FirebaseException(describe(response.status.value, response.bodyAsText()))
    }

    /**
     * Multi-location update: writes every `path -> value` in [values] atomically (a null value
     * deletes that path). Each location is checked against the security rules.
     */
    suspend fun patch(values: Map<String, JsonElement>) {
        val response = client.patch("$baseUrl/.json") {
            parameter("auth", idToken(false))
            namespace?.let { parameter("ns", it) }
            contentType(ContentType.Application.Json)
            setBody(JsonObject(values).toString())
        }
        if (!response.status.isSuccess()) throw FirebaseException(describe(response.status.value, response.bodyAsText()))
    }

    /** One-off read of [path] with optional REST query [params]. */
    suspend fun get(path: String, params: List<Pair<String, String>> = emptyList()): JsonElement {
        val response = client.get("$baseUrl/$path.json") {
            parameter("auth", idToken(false))
            namespace?.let { parameter("ns", it) }
            params.forEach { (k, v) -> parameter(k, v) }
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw FirebaseException(describe(response.status.value, body))
        return json.parseToJsonElement(body)
    }

    suspend fun delete(path: String) {
        val response = client.delete("$baseUrl/$path.json") {
            parameter("auth", idToken(false))
            namespace?.let { parameter("ns", it) }
        }
        if (!response.status.isSuccess()) throw FirebaseException(describe(response.status.value, response.bodyAsText()))
    }

    /**
     * Streams [path] (with optional REST query [params] such as orderBy/limitToLast), emitting the
     * full current value after every change. Reconnects with backoff and refreshes auth when the
     * server revokes it. Errors are reported through [onError] and never end the flow.
     */
    fun stream(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        onError: (String) -> Unit = {},
    ): Flow<JsonElement> = flow {
        var tree: JsonElement = JsonNull
        var backoff = 1_000L
        var forceRefresh = false
        while (true) {
            try {
                val token = idToken(forceRefresh)
                forceRefresh = false
                client.prepareGet("$baseUrl/$path.json") {
                    header("Accept", "text/event-stream")
                    parameter("auth", token)
                    namespace?.let { parameter("ns", it) }
                    params.forEach { (k, v) -> parameter(k, v) }
                }.execute { response ->
                    if (!response.status.isSuccess()) {
                        throw FirebaseException(describe(response.status.value, response.bodyAsText()))
                    }
                    val channel = response.bodyAsChannel()
                    var event: String? = null
                    while (true) {
                        val line = channel.readLine() ?: break
                        when {
                            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                val data = line.removePrefix("data:").trim()
                                when (event) {
                                    "put", "patch" -> {
                                        val message = json.parseToJsonElement(data).jsonObject
                                        val at = message["path"]?.jsonPrimitive?.content ?: "/"
                                        val value = message["data"] ?: JsonNull
                                        tree = if (event == "put") JsonTree.put(tree, at, value) else JsonTree.patch(tree, at, value)
                                        backoff = 1_000L
                                        emit(tree)
                                    }
                                    "auth_revoked" -> {
                                        forceRefresh = true
                                        return@execute
                                    }
                                    "cancel" -> throw FirebaseException("Read access denied. Check the database rules.")
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.message ?: "Connection lost")
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(60_000L)
        }
    }

    private fun describe(status: Int, body: String): String = when (status) {
        401 -> "Permission denied. Publish the database rules from firebase/database.rules.json."
        404 -> "Database not found. Check FIREBASE_DATABASE_URL."
        else -> "Database error $status: ${body.take(120)}"
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

/** Applies Realtime Database put/patch events to a local JSON tree. */
object JsonTree {
    private fun segments(path: String) = path.split('/').filter { it.isNotEmpty() }

    fun put(root: JsonElement, path: String, value: JsonElement): JsonElement = setAt(root, segments(path), value)

    fun patch(root: JsonElement, path: String, value: JsonElement): JsonElement {
        val updates = value as? JsonObject ?: return put(root, path, value)
        var result = root
        val base = segments(path)
        // Each key of a patch is itself a (possibly multi-segment) relative path.
        updates.forEach { (key, child) -> result = setAt(result, base + segments(key), child) }
        return result
    }

    private fun setAt(node: JsonElement, path: List<String>, value: JsonElement): JsonElement {
        if (path.isEmpty()) return value
        val current = node as? JsonObject ?: JsonObject(emptyMap())
        val key = path.first()
        val updated = setAt(current[key] ?: JsonNull, path.drop(1), value)
        val map = current.toMutableMap()
        if (updated is JsonNull) map.remove(key) else map[key] = updated
        return if (map.isEmpty()) JsonNull else JsonObject(map)
    }
}
