package app.gamenative.ui.screen.wow

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The game's settings folder, WTF, in the flavor folder: Config.wtf, and per account, realm and character the
 * keybindings, macros and SavedVariables where add-ons keep their settings. This backs it up to a zip and restores it,
 * so settings survive a reinstall or a move to another phone, and resets the UI the way Blizzard's support does.
 */
internal object SettingsBackup {
    private const val WTF = "WTF"
    private const val STAGING = "WTF.restoring"
    private const val BEFORE_RESTORE = "WTF.before-restore"

    // The saved Battle.net password. It lives in the flavor folder, never in WTF, but a backup travels further than the
    // phone does, so the name is filtered both ways anyway.
    private const val LOGIN_FILE = "login.txt"

    // A settings folder is a few MB, or a few hundred with big add-on databases. Much more than that isn't a settings
    // backup, and unpacking it could fill the disk the game streams into.
    private const val MAX_RESTORE_BYTES = 1L shl 30

    /** The folders Blizzard's UI reset renames to "<name>Old" (support article 7549). */
    val RESET_FOLDERS = listOf("Cache", "Interface", "WTF")

    /** "WoW-Forever-settings-20261129.zip". */
    fun defaultFileName(date: LocalDate): String = "WoW-Forever-settings-${date.format(DateTimeFormatter.BASIC_ISO_DATE)}.zip"

    /** Writes [flavorDir]'s WTF folder to [out] as a zip, with every entry under "WTF/". Returns how many files. */
    fun backup(flavorDir: File, out: OutputStream): Int {
        val wtf = File(flavorDir, WTF)
        val files = wtf.walkTopDown().filter { it.isFile && !isLoginFile(it.name) }.toList()
        if (files.isEmpty()) throw IOException("There are no settings to back up yet. Play once first.")
        ZipOutputStream(out.buffered()).use { zip ->
            files.forEach { file ->
                zip.putNextEntry(ZipEntry("$WTF/${file.relativeTo(wtf).invariantSeparatorsPath}").apply { time = file.lastModified() })
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return files.size
    }

    /**
     * Replaces [flavorDir]'s WTF folder with the settings in [zip]: a backup from [backup] (entries under "WTF/"), or
     * a zip of the folder's contents. Every entry is checked and unpacked beside WTF first, and the current folder is
     * kept as WTF.before-restore until the new one is in place, so a bad zip or a full disk leaves the settings as they
     * were. Returns how many files were restored.
     */
    fun restore(zip: File, flavorDir: File): Int = ZipFile(zip).use { archive ->
        // Zips made on a Mac also carry "__MACOSX/" folders of "._" metadata files.
        val entries = archive.entries().toList().filterNot {
            it.isDirectory || it.name.startsWith("__MACOSX/") || it.name.substringAfterLast('/').startsWith("._")
        }
        val paths = settingsPaths(entries.map { it.name })
        val staging = File(flavorDir, STAGING)
        staging.deleteRecursively()
        try {
            staging.mkdirs()
            val base = staging.canonicalPath + File.separator
            var budget = MAX_RESTORE_BYTES
            entries.forEach { entry ->
                val path = paths[entry.name] ?: return@forEach
                val dest = File(staging, path).canonicalFile
                // Already refused by settingsPaths; checked again against the real folder, links and all.
                if (!dest.path.startsWith(base)) throw IOException("Invalid path in zip: ${entry.name}")
                dest.parentFile?.mkdirs()
                archive.getInputStream(entry).use { input ->
                    dest.outputStream().use { output -> budget -= copyAtMost(input, output, budget) }
                }
            }
            swapIn(flavorDir, staging)
        } finally {
            staging.deleteRecursively()
        }
        paths.size
    }

    /**
     * Each entry's path inside WTF, for every entry that's restored (login.txt is skipped). Accepts entries all under a
     * top-level "WTF/" or all relative to the folder, and throws for anything else: absolute paths, "..", a mix of the
     * two layouts, or a zip without the Config.wtf or Account folder every WTF folder has.
     */
    internal fun settingsPaths(names: List<String>): Map<String, String> {
        val parts = names.associateWith { name ->
            val path = name.replace('\\', '/')
            if (path.startsWith("/") || DRIVE.containsMatchIn(path)) throw IOException("Invalid path in zip: $name")
            val segments = path.split('/').filter { it.isNotEmpty() && it != "." }
            if (segments.isEmpty() || ".." in segments) throw IOException("Invalid path in zip: $name")
            segments
        }
        val wrapped = parts.values.count { it.size > 1 && it.first().equals(WTF, ignoreCase = true) }
        if (wrapped in 1 until parts.size) throw IOException("This zip mixes a WTF folder with other files, so it isn't a settings backup.")
        val inside = parts.mapValues { (_, segments) -> if (wrapped > 0) segments.drop(1) else segments }
            .filterValues { !isLoginFile(it.last()) }
        val looksLikeSettings = inside.values.any { segments ->
            (segments.size == 1 && segments[0].equals("Config.wtf", ignoreCase = true)) ||
                (segments.size > 1 && segments[0].equals("Account", ignoreCase = true))
        }
        if (!looksLikeSettings) throw IOException("No WoW settings in this zip. A settings backup has Config.wtf or an Account folder in it.")
        return inside.mapValues { (_, segments) -> segments.joinToString("/") }
    }

    /**
     * Blizzard's fix for UI problems (support article 7549): renames Cache, Interface and WTF in [flavorDir] to
     * CacheOld, InterfaceOld and WTFOld. The game then starts without add-ons and with default settings, while the old
     * ones stay on disk to be moved back. A folder left by an earlier reset is replaced, but only once the new one is
     * in its place. Returns the folders that were renamed.
     */
    fun resetUi(flavorDir: File): List<String> = RESET_FOLDERS.filter { File(flavorDir, it).exists() }.onEach { name ->
        val folder = File(flavorDir, name)
        val old = File(flavorDir, "${name}Old")
        val replaced = File(flavorDir, ".${name}Old.replaced")
        replaced.deleteRecursively()
        if (old.exists() && !old.renameTo(replaced)) throw IOException("Couldn't move the old ${old.name} aside")
        if (!folder.renameTo(old)) {
            replaced.renameTo(old)
            throw IOException("Couldn't rename $name to ${old.name}")
        }
        replaced.deleteRecursively()
    }

    private fun swapIn(flavorDir: File, staging: File) {
        val wtf = File(flavorDir, WTF)
        val backup = File(flavorDir, BEFORE_RESTORE)
        // Left by a restore that stopped mid-swap: put it back if WTF is gone, else it's stale.
        if (backup.exists()) {
            if (!wtf.exists() && !backup.renameTo(wtf)) throw IOException("Couldn't put the settings back from ${backup.path}")
            backup.deleteRecursively()
        }
        val hadWtf = wtf.exists()
        if (hadWtf && !wtf.renameTo(backup)) throw IOException("Couldn't move the current settings aside")
        if (!staging.renameTo(wtf)) {
            if (hadWtf && !backup.renameTo(wtf)) throw IOException("Couldn't put the settings back from ${backup.path}")
            throw IOException("Couldn't restore the settings")
        }
        if (hadWtf) backup.deleteRecursively()
    }

    /** Copies [input] to [output], up to [limit] bytes, and returns how many it copied. */
    /**
     * Copies a picked backup into [dest] before it's opened as a zip, refusing one too large to be a settings backup:
     * the file picker also offers any other file, and a huge one would fill the app's storage before the zip is read.
     */
    fun copyBackup(input: InputStream, dest: File) {
        dest.outputStream().use { output -> copyAtMost(input, output, MAX_RESTORE_BYTES) }
    }

    private fun copyAtMost(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return copied
            copied += read
            if (copied > limit) throw IOException("This file is too large to be a settings backup.")
            output.write(buffer, 0, read)
        }
    }

    private fun isLoginFile(name: String) = name.equals(LOGIN_FILE, ignoreCase = true)

    // "C:/..." in a zip made on Windows.
    private val DRIVE = Regex("^[A-Za-z]:")
}
