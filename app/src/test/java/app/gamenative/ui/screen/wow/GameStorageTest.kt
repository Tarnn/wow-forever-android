package app.gamenative.ui.screen.wow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class GameStorageTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun file(path: String, bytes: Int) = File(tempFolder.root, path).apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(bytes))
    }

    @Test
    fun folderSize_addsUpEveryFile() {
        file("Data/data/data.000", 1000)
        file("Data/indices/a.index", 200)
        file("Data/config/ab/cd/config", 34)
        assertEquals(1234L, GameStorage.folderSize(File(tempFolder.root, "Data")))
        assertEquals(0L, GameStorage.folderSize(File(tempFolder.root, "Missing")))
    }

    @Test
    fun folderSize_stopsWhenCancelled() {
        repeat(5) { file("Data/$it.data", 10) }
        var seen = 0
        assertThrows(CancellationException::class.java) {
            GameStorage.folderSize(File(tempFolder.root, "Data")) { if (++seen == 2) throw CancellationException("closed") }
        }
        assertEquals(2, seen)
    }

    @Test
    fun clearFolder_keepsTheFolder() {
        file("Cache/WDB/enUS/itemcache.wdb", 10)
        file("Cache/ADB/enUS/DBCache.bin", 10)
        GameStorage.clearFolder(File(tempFolder.root, "Cache"))
        assertTrue(File(tempFolder.root, "Cache").isDirectory)
        assertEquals(0, File(tempFolder.root, "Cache").list()!!.size)
    }

    @Test
    fun formatSize_readsNaturally() {
        assertEquals("%.1f GB".format(48.2), GameStorage.formatSize(48_200_000_000L))
        assertEquals("310 MB", GameStorage.formatSize(310_000_000L))
        assertEquals("12 KB", GameStorage.formatSize(12_000L))
        assertEquals("1 KB", GameStorage.formatSize(10L))
        assertEquals("Empty", GameStorage.formatSize(0L))
    }
}
