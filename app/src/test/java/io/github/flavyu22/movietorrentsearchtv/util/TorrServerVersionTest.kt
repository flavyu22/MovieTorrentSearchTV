package io.github.flavyu22.movietorrentsearchtv.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parse/compare semantics for the TorrServer version grammar. Both the server `/echo` probe
 * and the upstream release feed produce these shapes; everything else must stay unparseable
 * so the update notice never renders an unsupported ordering claim.
 */
class TorrServerVersionTest {

    @Test
    fun parsesMatrixPrefixedAndBareTags() {
        assertEquals(listOf(150), TorrServerVersion.parse("MatriX.150"))
        assertEquals(listOf(150), TorrServerVersion.parse("matrix.150"))
        assertEquals(listOf(142, 2), TorrServerVersion.parse("MatriX.142.2"))
        assertEquals(listOf(150), TorrServerVersion.parse("150"))
        assertEquals(listOf(1, 2, 3), TorrServerVersion.parse("1.2.3"))
        assertEquals(listOf(150), TorrServerVersion.parse("  MatriX.150  "))
    }

    @Test
    fun rejectsUnparseableVersions() {
        assertNull(TorrServerVersion.parse(null))
        assertNull(TorrServerVersion.parse(""))
        assertNull(TorrServerVersion.parse("MatriX-150"))
        assertNull(TorrServerVersion.parse("MatriX"))
        assertNull(TorrServerVersion.parse("v1.2"))
        assertNull(TorrServerVersion.parse("1.2.3.4"))
        assertNull(TorrServerVersion.parse("1.2.x"))
        assertNull(TorrServerVersion.parse("MatriX.1000000"))
        assertNull(TorrServerVersion.parse("MatriX.-1"))
    }

    @Test
    fun comparesComponentWiseWithZeroPadding() {
        assertTrue(TorrServerVersion.compare("MatriX.142", "MatriX.150")!! < 0)
        assertTrue(TorrServerVersion.compare("MatriX.150", "MatriX.142")!! > 0)
        assertEquals(0, TorrServerVersion.compare("MatriX.150", "MatriX.150"))
        assertEquals(0, TorrServerVersion.compare("150", "MatriX.150"))
        assertEquals(0, TorrServerVersion.compare("matrix.150", "MatriX.150"))
        assertEquals(0, TorrServerVersion.compare("MatriX.142", "MatriX.142.0"))
        assertTrue(TorrServerVersion.compare("MatriX.142", "MatriX.142.2")!! < 0)
        assertTrue(TorrServerVersion.compare("MatriX.142.2", "MatriX.142")!! > 0)
    }

    @Test
    fun comparisonIsNullWhenEitherSideIsUnparseable() {
        assertNull(TorrServerVersion.compare("MatriX.150", "garbage"))
        assertNull(TorrServerVersion.compare(null, "MatriX.150"))
        assertNull(TorrServerVersion.compare("MatriX.150", null))
    }
}