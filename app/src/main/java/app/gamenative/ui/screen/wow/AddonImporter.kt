package app.gamenative.ui.screen.wow

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Installs add-ons from a downloaded .zip into the game's Interface/AddOns folder, so players don't need a PC to add
 * them. There's no catalog or update checking; players download add-ons themselves.
 */
internal object AddonImporter {
    // Flavor suffixes on .toc names, e.g. "Details_Mainline.toc" belongs to the "Details" folder.
    // WoW Forever reads "_Forever" (and "_Camelot", its internal name) before "_Mainline".
    private val FLAVOR_SUFFIX = Regex(
        "[_-](Forever|Camelot|Mainline|Classic|Vanilla|TBC|BCC|Wrath|WOTLKC|Cata|Mists|Standard)$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Extracts every add-on in [zip] into [addonsDir], replacing an existing copy of each, and returns their folder
     * names. An add-on is the shallowest folder holding a .toc file; .toc files deeper inside it (bundled libraries)
     * stay part of it. Zips that wrap the add-on in an extra folder, like GitHub downloads, or have its .toc at the
     * root, are installed under the name of the .toc.
     */
    fun install(zip: File, addonsDir: File, expectedFolders: Set<String> = emptySet()): List<String> = ZipFile(zip).use { archive ->
        // Zips made on a Mac also carry "__MACOSX/" folders of "._" metadata files.
        val files = archive.entries().toList().filterNot {
            it.isDirectory || it.name.startsWith("__MACOSX/") || it.name.substringAfterLast('/').startsWith("._")
        }
        val tocs = files.map { it.name }.filter { it.endsWith(".toc", ignoreCase = true) }
        val dirs = tocs.map { it.substringBeforeLast('/', "") }.toSet()
        fun isInside(dir: String, parent: String) = dir != parent && (parent.isEmpty() || dir.startsWith("$parent/"))
        val roots = tocs.associate { toc -> toc.substringBeforeLast('/', "") to addonName(toc) }
            .filterKeys { dir -> dirs.none { isInside(dir, it) } }
        if (roots.isEmpty()) throw IOException("No add-ons found in this file. Add-ons have a .toc file inside.")
        // Checked before anything on disk changes, so a release missing part of an add-on replaces nothing.
        val missing = expectedFolders - roots.values.toSet()
        if (missing.isNotEmpty()) throw IOException("Missing add-on folders: ${missing.sorted().joinToString()}")

        addonsDir.mkdirs()
        val base = addonsDir.canonicalFile
        val staged = roots.entries.associate { (dir, name) ->
            val target = File(base, name).canonicalFile
            if (target.parentFile != base) throw IOException("Invalid add-on name: $name")
            name to (dir to target)
        }
        try {
            // 1. Unpack every add-on beside its folder, so a bad entry or a full disk leaves all installed copies as
            // they were. WoW ignores these folders: their names don't match any .toc in them.
            staged.forEach { (name, entry) ->
                val (dir, _) = entry
                val staging = stagingDir(base, name)
                staging.deleteRecursively()
                val prefix = if (dir.isEmpty()) "" else "$dir/"
                files.filter { it.name.startsWith(prefix) }.forEach { zipEntry ->
                    val dest = File(staging, zipEntry.name.removePrefix(prefix)).canonicalFile
                    // Rejects entries like "../../x" that would write outside the add-on folder.
                    if (!dest.path.startsWith(staging.canonicalPath + File.separator)) throw IOException("Invalid path in zip: ${zipEntry.name}")
                    dest.parentFile?.mkdirs()
                    archive.getInputStream(zipEntry).use { input -> dest.outputStream().use { input.copyTo(it) } }
                }
            }
            // 2. Swap each one in, keeping the old copy until the new one is in place.
            staged.forEach { (name, entry) -> publish(base, name, entry.second) }
        } finally {
            staged.keys.forEach { stagingDir(base, it).deleteRecursively() }
        }
        roots.values.sorted()
    }

    private fun stagingDir(base: File, name: String) = File(base, ".$name.installing")

    private fun publish(base: File, name: String, target: File) {
        val staging = stagingDir(base, name)
        val backup = File(base, ".$name.backup")
        // Left by an install that stopped mid-swap: restore it if the add-on is gone, else it's stale.
        if (backup.exists()) {
            if (!target.exists() && !backup.renameTo(target)) throw IOException("Couldn't restore $name from ${backup.path}")
            backup.deleteRecursively()
        }
        val hadTarget = target.exists()
        if (hadTarget && !target.renameTo(backup)) throw IOException("Couldn't move the installed $name aside")
        if (!staging.renameTo(target)) {
            if (hadTarget && !backup.renameTo(target)) throw IOException("Couldn't restore $name from ${backup.path}")
            throw IOException("Couldn't install $name")
        }
        if (hadTarget) backup.deleteRecursively()
    }

    // WoW only loads an add-on whose folder matches its .toc, so a folder that matches is kept as is.
    private fun addonName(toc: String): String {
        val tocName = toc.substringAfterLast('/').substringBeforeLast('.')
        val folder = toc.substringBeforeLast('/', "").substringAfterLast('/')
        return if (folder.isNotEmpty() && tocName.startsWith(folder, ignoreCase = true)) folder else tocName.replace(FLAVOR_SUFFIX, "")
    }
}
