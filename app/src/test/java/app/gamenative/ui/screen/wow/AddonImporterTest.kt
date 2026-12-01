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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AddonImporterTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val addonsDir by lazy { File(tempFolder.root, "AddOns") }

    private fun zip(vararg entries: String): File {
        val file = tempFolder.newFile("addon${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { name ->
                out.putNextEntry(ZipEntry(name))
                out.write(name.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun install_extractsEachTopLevelAddonWithItsBundledLibraries() {
        val installed = AddonImporter.install(
            zip(
                "DBM-Core/DBM-Core.toc",
                "DBM-Core/Libs/LibStub/LibStub.toc",
                "DBM-Core/Libs/LibStub/LibStub.lua",
                "DBM-StatusBarTimers/DBM-StatusBarTimers.toc",
            ),
            addonsDir,
        )

        assertEquals(listOf("DBM-Core", "DBM-StatusBarTimers"), installed)
        assertTrue(File(addonsDir, "DBM-Core/Libs/LibStub/LibStub.lua").isFile)
        assertFalse(File(addonsDir, "LibStub").exists())
    }

    @Test
    fun install_namesAWrappedAddonAfterItsToc() {
        val installed = AddonImporter.install(zip("MyAddon-main/MyAddon_Mainline.toc", "MyAddon-main/core.lua"), addonsDir)

        assertEquals(listOf("MyAddon"), installed)
        assertTrue(File(addonsDir, "MyAddon/core.lua").isFile)
    }

    @Test
    fun install_handlesATocAtTheRootAndIgnoresMacMetadata() {
        val installed = AddonImporter.install(
            zip("Bagnon.toc", "main.lua", "libs/AceAddon/AceAddon.toc", "__MACOSX/._Bagnon.toc", "._main.lua"),
            addonsDir,
        )

        assertEquals(listOf("Bagnon"), installed)
        assertTrue(File(addonsDir, "Bagnon/libs/AceAddon/AceAddon.toc").isFile)
        assertFalse(File(addonsDir, "Bagnon/._main.lua").exists())
    }

    @Test
    fun install_replacesAnOlderCopy() {
        File(addonsDir, "Details/old.lua").apply { parentFile?.mkdirs(); writeText("old") }

        AddonImporter.install(zip("Details/Details.toc", "Details/new.lua"), addonsDir)

        assertFalse(File(addonsDir, "Details/old.lua").exists())
        assertTrue(File(addonsDir, "Details/new.lua").isFile)
    }

    @Test
    fun install_rejectsZipsWithoutAddonsOrWithEscapingPaths() {
        assertThrows(IOException::class.java) { AddonImporter.install(zip("readme.txt"), addonsDir) }
        assertThrows(IOException::class.java) { AddonImporter.install(zip("Evil/Evil.toc", "Evil/../../escaped.lua"), addonsDir) }
        assertFalse(File(tempFolder.root, "escaped.lua").exists())
    }

    @Test
    fun install_stripsTheForeverFlavorSuffixFromARootToc() {
        val installed = AddonImporter.install(zip("Foo_Forever.toc", "Foo.lua"), addonsDir)

        assertEquals(listOf("Foo"), installed)
        assertTrue(File(addonsDir, "Foo/Foo.lua").isFile)
    }

    @Test
    fun install_keepsTheInstalledCopyWhenTheZipIsBad() {
        AddonImporter.install(zip("Bar/Bar.toc", "Bar/old.lua"), addonsDir)

        assertThrows(IOException::class.java) {
            AddonImporter.install(zip("Bar/Bar.toc", "Bar/../../escape.lua"), addonsDir)
        }

        assertTrue(File(addonsDir, "Bar/old.lua").isFile)
        assertFalse(File(addonsDir, ".Bar.installing").exists())
    }

    @Test
    fun install_refusesAZipMissingAnExpectedFolderWithoutTouchingAnything() {
        AddonImporter.install(zip("Questie/Questie.toc", "Questie/old.lua", "QuestieDB/QuestieDB.toc"), addonsDir)

        assertThrows(IOException::class.java) {
            AddonImporter.install(zip("Questie/Questie.toc", "Questie/new.lua"), addonsDir, expectedFolders = setOf("Questie", "QuestieDB"))
        }

        assertTrue(File(addonsDir, "Questie/old.lua").isFile)
        assertFalse(File(addonsDir, "Questie/new.lua").exists())
    }

    @Test
    fun install_takesAModularReleaseLayout() {
        // The layout of ConsolePort-3.3.17.zip, as a hand-picked .zip: one folder per module, with bundled libraries
        // inside the main one.
        val modules = listOf("Bar", "Config", "Cursor", "Keyboard", "Menu", "Rings", "Target", "World").map { "ConsolePort_$it" }
        val installed = AddonImporter.install(
            zip(
                *(listOf("ConsolePort/ConsolePort.toc", "ConsolePort/Libs/External/LibStub/LibStub.toc") +
                    modules.map { "$it/$it.toc" }).toTypedArray(),
            ),
            addonsDir,
            expectedFolders = setOf("ConsolePort", "ConsolePort_Bar", "ConsolePort_Config", "ConsolePort_World"),
        )

        assertEquals((listOf("ConsolePort") + modules).sorted(), installed)
        assertFalse(File(addonsDir, "LibStub").exists())
    }

    @Test
    fun install_replacesTheOldCopyAndLeavesNoBackups() {
        AddonImporter.install(zip("Baz/Baz.toc", "Baz/old.lua"), addonsDir)
        AddonImporter.install(zip("Baz/Baz.toc", "Baz/new.lua"), addonsDir)

        assertTrue(File(addonsDir, "Baz/new.lua").isFile)
        assertFalse(File(addonsDir, "Baz/old.lua").exists())
        assertEquals(listOf("Baz"), addonsDir.list()!!.sorted())
    }

    @Test
    fun install_restoresABackupLeftByAnInterruptedSwap() {
        File(addonsDir, ".Qux.backup").mkdirs()
        File(addonsDir, ".Qux.backup/kept.lua").writeText("kept")

        AddonImporter.install(zip("Other/Other.toc"), addonsDir)
        AddonImporter.install(zip("Qux/Qux.toc", "Qux/new.lua"), addonsDir)

        assertTrue(File(addonsDir, "Qux/new.lua").isFile)
        assertFalse(File(addonsDir, ".Qux.backup").exists())
    }
}
