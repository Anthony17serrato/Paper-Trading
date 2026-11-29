package com.papertrading

import com.papertrading.data.remote.JsonTree
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonTreeTest {
    private fun j(s: String) = Json.parseToJsonElement(s)

    @Test
    fun appliesStreamingPutsAndPatches() {
        var tree = JsonTree.put(JsonNull, "/", j("""{"a":{"rating":1},"b":{"rating":2}}"""))
        tree = JsonTree.put(tree, "/a/rating", j("5"))
        assertEquals(j("""{"a":{"rating":5},"b":{"rating":2}}"""), tree)
        tree = JsonTree.patch(tree, "/", j("""{"c":{"rating":3},"b/rating":4}"""))
        assertEquals(j("""{"a":{"rating":5},"b":{"rating":4},"c":{"rating":3}}"""), tree)
        tree = JsonTree.put(tree, "/a", JsonNull)
        assertEquals(j("""{"b":{"rating":4},"c":{"rating":3}}"""), tree)
    }
}
