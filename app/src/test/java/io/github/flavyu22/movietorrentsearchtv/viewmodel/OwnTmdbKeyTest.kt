package io.github.flavyu22.movietorrentsearchtv.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Test

class OwnTmdbKeyTest {
    @Test
    fun theBuiltInKeyIsNeverReturned() {
        assertEquals("", ownTmdbKey(null, "built-in"))
        assertEquals("", ownTmdbKey("  ", "built-in"))
        assertEquals("", ownTmdbKey(" built-in ", "built-in"))
    }

    @Test
    fun anOwnKeyIsKept() {
        assertEquals("mine", ownTmdbKey(" mine ", "built-in"))
        assertEquals("mine", ownTmdbKey("mine", ""))
    }
}
