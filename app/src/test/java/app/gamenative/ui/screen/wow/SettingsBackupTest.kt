package app.gamenative.ui.screen.wow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class SettingsBackupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val flavorDir by lazy { tempFolder.newFolder(WowClientDownloader.FLAVOR_DIR) }

    private fun write(path: String, text: String = path) = File(flavorDir, path).apply {
        parentFile?.mkdirs()
        writeText(text)
    }

    private fun zip(vararg entries: Pair<String, String>): File {
        val file = tempFolder.newFile("settings${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, text) ->
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun backupAndRestore_roundTrip() {
        write("WTF/Config.wtf", "SET uiScale \"0.8\"")
        write("WTF/Account/ACCOUNT/bindings-cache.wtf", "bind")
        write("WTF/Account/ACCOUNT/Realm/Hero/SavedVariables/Questie.lua", "questie")
        write("login.txt", "secret")
        val backup = tempFolder.newFile("backup.zip")

        assertEquals(3, backup.outputStream().use { SettingsBackup.backup(flavorDir, it) })
        assertEquals(
            listOf("WTF/Account/ACCOUNT/Realm/Hero/SavedVariables/Questie.lua", "WTF/Account/ACCOUNT/bindings-cache.wtf", "WTF/Config.wtf"),
            ZipFile(backup).use { zip -> zip.entries().toList().map { it.name }.sorted() },
        )

        File(flavorDir, "WTF").deleteRecursively()
        write("WTF/Config.wtf", "SET uiScale \"1\"")
        assertEquals(3, SettingsBackup.restore(backup, flavorDir))

        assertEquals("SET uiScale \"0.8\"", File(flavorDir, "WTF/Config.wtf").readText())
        assertEquals("questie", File(flavorDir, "WTF/Account/ACCOUNT/Realm/Hero/SavedVariables/Questie.lua").readText())
        assertEquals(listOf("WTF", "login.txt"), flavorDir.list()!!.sorted())
    }

    @Test
    fun backup_neverIncludesTheLoginFile() {
        write("WTF/Config.wtf")
        write("WTF/login.txt", "secret")
        val backup = tempFolder.newFile("backup.zip")
        backup.outputStream().use { SettingsBackup.backup(flavorDir, it) }
        assertEquals(listOf("WTF/Config.wtf"), ZipFile(backup).use { zip -> zip.entries().toList().map { it.name } })
    }

    @Test
    fun backup_refusesWhenThereAreNoSettings() {
        assertThrows(IOException::class.java) { tempFolder.newFile("empty.zip").outputStream().use { SettingsBackup.backup(flavorDir, it) } }
    }

    @Test
    fun restore_takesAZipOfTheFoldersContents() {
        SettingsBackup.restore(zip("Config.wtf" to "config", "Account/A/macros-cache.txt" to "macros", "login.txt" to "x"), flavorDir)
        assertEquals("config", File(flavorDir, "WTF/Config.wtf").readText())
        assertEquals("macros", File(flavorDir, "WTF/Account/A/macros-cache.txt").readText())
        assertFalse(File(flavorDir, "WTF/login.txt").exists())
    }

    @Test
    fun restore_rejectsPathsThatLeaveTheFolder() {
        write("WTF/Config.wtf", "mine")
        listOf("WTF/../../escaped.txt", "/etc/escaped.txt", "C:/escaped.txt", "WTF\\..\\..\\escaped.txt").forEach { bad ->
            assertThrows(IOException::class.java) { SettingsBackup.restore(zip("WTF/Config.wtf" to "theirs", bad to "x"), flavorDir) }
        }
        assertFalse(File(tempFolder.root, "escaped.txt").exists())
        assertEquals("mine", File(flavorDir, "WTF/Config.wtf").readText())
    }

    @Test
    fun restore_refusesZipsThatArentSettings() {
        write("WTF/Config.wtf", "mine")
        // An add-on zip, and a WTF folder mixed with other files.
        assertThrows(IOException::class.java) { SettingsBackup.restore(zip("Questie/Questie.toc" to "toc"), flavorDir) }
        assertThrows(IOException::class.java) { SettingsBackup.restore(zip("WTF/Config.wtf" to "x", "readme.txt" to "x"), flavorDir) }
        assertEquals("mine", File(flavorDir, "WTF/Config.wtf").readText())
    }

    @Test
    fun restore_keepsTheOldSettingsWhenTheZipIsBad() {
        write("WTF/Config.wtf", "mine")
        val corrupt = tempFolder.newFile("corrupt.zip").apply { writeText("not a zip") }
        assertThrows(IOException::class.java) { SettingsBackup.restore(corrupt, flavorDir) }
        assertEquals("mine", File(flavorDir, "WTF/Config.wtf").readText())
        assertEquals(listOf("WTF"), flavorDir.list()!!.sorted())
    }

    @Test
    fun restore_putsBackSettingsLeftByAnInterruptedSwap() {
        // A restore stopped after moving WTF aside but before the new folder was in place.
        write("WTF.before-restore/Config.wtf", "mine")
        SettingsBackup.restore(zip("WTF/Config.wtf" to "theirs"), flavorDir)
        assertEquals("theirs", File(flavorDir, "WTF/Config.wtf").readText())
        assertEquals(listOf("WTF"), flavorDir.list()!!.sorted())
    }

    @Test
    fun resetUi_renamesTheThreeFoldersAndReplacesOldOnes() {
        write("Cache/WDB/enUS/creaturecache.wdb")
        write("Interface/AddOns/Questie/Questie.toc")
        write("WTF/Config.wtf", "new")
        write("WTFOld/Config.wtf", "from an earlier reset")
        write("Screenshots/shot.jpg")

        assertEquals(listOf("Cache", "Interface", "WTF"), SettingsBackup.resetUi(flavorDir))

        assertEquals(listOf("CacheOld", "InterfaceOld", "Screenshots", "WTFOld"), flavorDir.list()!!.sorted())
        assertEquals("new", File(flavorDir, "WTFOld/Config.wtf").readText())
        assertTrue(File(flavorDir, "InterfaceOld/AddOns/Questie/Questie.toc").isFile)
    }

    @Test
    fun resetUi_skipsFoldersThatArentThere() {
        write("WTF/Config.wtf")
        assertEquals(listOf("WTF"), SettingsBackup.resetUi(flavorDir))
        assertEquals(emptyList<String>(), SettingsBackup.resetUi(flavorDir))
        assertTrue(File(flavorDir, "WTFOld/Config.wtf").isFile)
    }

    @Test
    fun defaultFileName_carriesTheDate() {
        assertEquals("WoW-Forever-settings-20261129.zip", SettingsBackup.defaultFileName(LocalDate.of(2026, 11, 29)))
    }
}
