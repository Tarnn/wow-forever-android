package app.gamenative.ui.screen.wow

import android.content.Context
import java.io.File
import timber.log.Timber

/**
 * Add-ons shipped inside the APK. At build time each folder under the repo's `addons/` becomes
 * `assets/bundled_addons/<Folder>.zip` (see app/build.gradle.kts), and at launch each one is installed into the game's
 * Interface/AddOns with [AddonImporter], like a hand-picked .zip. A build with no `addons/` folders has none.
 *
 * A bundle is installed when its add-on isn't there yet, and again when the app has been updated since the copy it put
 * there. A copy the player has put there themselves since, by updating the add-on, is theirs and stays.
 */
internal object BundledAddons {
    private const val ASSET_DIR = "bundled_addons"

    // Written into each folder a bundle installs, holding the bundle it came from. WoW ignores files it doesn't know.
    private const val MARKER = ".bundled"

    /** Installs every bundle that's due into [addonsDir]. A bundle that fails is logged and skipped: the game still starts. */
    fun installAll(context: Context, addonsDir: File, onStatus: (String) -> Unit) {
        val zips = runCatching { context.assets.list(ASSET_DIR) }.getOrNull()
            ?.filter { it.endsWith(".zip", ignoreCase = true) }.orEmpty()
        if (zips.isEmpty()) return
        val bundle = bundleId(context)
        zips.forEach { asset ->
            val name = asset.dropLast(".zip".length)
            val folder = File(addonsDir, name)
            val marker = File(folder, MARKER).takeIf { it.isFile }?.runCatching { readText() }?.getOrNull()
            if (!isDue(installed = folder.isDirectory, marker = marker, bundle = bundle)) return@forEach
            onStatus("Installing the $name add-on...")
            // ZipFile needs a file, and an asset is only a stream.
            val temp = File(context.cacheDir, "bundled-addon.zip")
            try {
                context.assets.open("$ASSET_DIR/$asset").use { input -> temp.outputStream().use { input.copyTo(it) } }
                AddonImporter.install(temp, addonsDir).forEach { File(addonsDir, "$it/$MARKER").writeText(bundle) }
            } catch (e: Exception) {
                Timber.w(e, "Couldn't install the bundled add-on $name")
            } finally {
                temp.delete()
            }
        }
    }

    /**
     * Whether a bundle should be installed: its add-on isn't [installed], or the copy that is carries the [marker] of
     * another [bundle], so an earlier version of the app put it there. No marker means the player's own copy.
     */
    internal fun isDue(installed: Boolean, marker: String?, bundle: String): Boolean = when {
        !installed -> true
        marker == null -> false
        else -> marker != bundle
    }

    // Changes with every install or update of the app, which is when the bundles inside it can have changed.
    private fun bundleId(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
}
