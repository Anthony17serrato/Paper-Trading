package com.papertrading

import com.papertrading.domain.Handles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandlesTest {
    @Test
    fun suggestsTheNameWhenFree() {
        assertEquals("alexkim", Handles.nextAvailable(Handles.fromName("Alex Kim"), emptySet()))
    }

    @Test
    fun suggestsTheClosestFreeVariant() {
        assertEquals("alex2", Handles.nextAvailable("alex", setOf("alex")))
        assertEquals("alex4", Handles.nextAvailable("alex", setOf("alex", "alex2", "alex3")))
        // A gap is reused before going higher.
        assertEquals("alex2", Handles.nextAvailable("alex", setOf("alex", "alex3")))
    }

    @Test
    fun staysWithinTheLengthLimit() {
        val long = "a".repeat(20)
        val next = Handles.nextAvailable(long, setOf(long))
        assertEquals(20, next.length)
        assertEquals("a".repeat(19) + "2", next)
        assertTrue(Handles.isValid(next))
    }

    @Test
    fun padsHandlesThatAreTooShort() {
        assertEquals("al2", Handles.nextAvailable("al", emptySet()))
        assertEquals("a10", Handles.nextAvailable("a", emptySet()))
        assertEquals("", Handles.nextAvailable("", emptySet()))
    }

    @Test
    fun stemDropsTrailingDigits() {
        assertEquals("alex", Handles.stem("alex12"))
        assertEquals("007", Handles.stem("007"))
    }
}
