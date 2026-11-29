package com.winlator.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TarPathTraversalTest {

    @Test
    fun parentSegments_escapeTheDestination() {
        assertTrue(TarCompressorUtils.escapesDestination("../evil.so"))
        assertTrue(TarCompressorUtils.escapesDestination("usr/../../evil.so"))
        assertTrue(TarCompressorUtils.escapesDestination("usr\\..\\..\\evil.so"))
        assertTrue(TarCompressorUtils.escapesDestination(".."))
    }

    @Test
    fun ordinaryEntries_stayInside() {
        assertFalse(TarCompressorUtils.escapesDestination("usr/lib/libc.so"))
        assertFalse(TarCompressorUtils.escapesDestination("./usr/bin/wine"))
        assertFalse(TarCompressorUtils.escapesDestination("home/xuser/.wine/drive_c/"))
        assertFalse(TarCompressorUtils.escapesDestination("lib/..hidden"))
    }
}
