package app.gamenative.ui.screen.wow

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlin.math.roundToLong

/** How much room the game takes and frees, for the launcher's Storage panel. */
internal object GameStorage {
    /** Folders in the flavor folder that WoW refills by itself, so the player can clear them. */
    val CLEARABLE = listOf("Cache", "Errors", "Logs")

    /** Below this much free space the panel warns: the game streams its data in as it's played. */
    const val LOW_SPACE_BYTES = 5_000_000_000L

    /**
     * The total size of the files under [dir], or 0 if it doesn't exist. Links aren't followed, so a link can't make it
     * count a folder twice or loop. [onFile] runs for each file and may throw to stop early, e.g. when cancelled:
     * Data/ can hold 50 GB in thousands of files.
     */
    fun folderSize(dir: File, onFile: () -> Unit = {}): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        Files.walkFileTree(
            dir.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    onFile()
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                // An unreadable file or folder is left out of the total rather than failing it.
                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            },
        )
        return total
    }

    /** Deletes everything inside [dir], keeping the folder itself. */
    fun clearFolder(dir: File) {
        val failed = dir.listFiles().orEmpty().filterNot { it.deleteRecursively() }
        if (failed.isNotEmpty()) throw IOException("Couldn't delete ${failed.joinToString { it.name }}")
    }

    /** "48.2 GB", "310 MB", "12 KB" or "Empty". */
    fun formatSize(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1e9)
        bytes >= 1_000_000L -> "${(bytes / 1e6).roundToLong()} MB"
        bytes > 0L -> "${maxOf(1L, (bytes / 1e3).roundToLong())} KB"
        else -> "Empty"
    }
}
