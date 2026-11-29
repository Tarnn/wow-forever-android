package app.gamenative.utils

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetIntegrityTest {

    @Test
    fun sha256_matchesKnownDigest() {
        val file = File.createTempFile("net-integrity", ".bin")
        try {
            file.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Net.sha256(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun pinnedHashes_areLowercaseSha256() {
        assertTrue(Net.PINNED_SHA256.isNotEmpty())
        Net.PINNED_SHA256.forEach { (name, hash) ->
            assertTrue("$name: $hash", hash.matches(Regex("[0-9a-f]{64}")))
        }
    }

    @Test
    fun pinnedHashes_coverTheRootFilesystem() {
        assertTrue("imagefs_bionic.txz" in Net.PINNED_SHA256)
    }

    @Test
    fun cachedFile_unpinnedIsTrusted_pinnedMismatchIsNot() {
        val dir = createTempDir("net-cache")
        try {
            val file = File(dir, "x.tzst").apply { writeText("not the real file") }
            assertTrue(Net.isCachedFileTrusted("container_files/not-pinned.tzst", file))
            assertFalse(Net.isCachedFileTrusted("imagefs_bionic.txz", file))
            assertFalse(File(dir, ".x.tzst.verified").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
