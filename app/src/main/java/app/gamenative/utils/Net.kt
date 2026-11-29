package app.gamenative.utils

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import timber.log.Timber

object Net {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .pingInterval(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * For Blizzard CDN files, which include the 100 MB-plus client binaries: no limit on the whole call, which on a slow
     * connection can take far longer than [http]'s 5 minutes, while a connection that stalls for a minute still fails.
     */
    val cdnHttp: OkHttpClient by lazy {
        http.newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    /** For checks that decide whether to start the game (update checks): fail fast rather than hold up the boot. */
    val quickHttp: OkHttpClient by lazy {
        http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val downloadHttp: OkHttpClient by lazy {
        http.newBuilder()
            .readTimeout(5, TimeUnit.MINUTES)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    /**
     * Downloads [url] to [dest] through a temporary file. With [expectedSha256], the temporary file is checked before
     * it becomes [dest], so a killed or failed check never leaves an unverified file where callers reuse it.
     */
    suspend fun fetchFile(
        url: String,
        dest: File,
        onProgress: (Float) -> Unit,
        expectedSha256: String? = null,
    ) = withContext(Dispatchers.IO) {
        val tmp = File(dest.absolutePath + ".part")
        try {
            downloadHttp.newCall(Request.Builder().url(url).build()).execute().use { rsp ->
                check(rsp.isSuccessful) { "HTTP ${rsp.code}" }
                val body = rsp.body ?: error("empty body")
                val total = body.contentLength()
                tmp.outputStream().use { out ->
                    val input = body.byteStream()
                    val buf = ByteArray(8 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress(read.toFloat() / total)
                    }
                }
                if (total > 0 && tmp.length() != total) {
                    tmp.delete()
                    error("incomplete download")
                }
                if (expectedSha256 != null && sha256(tmp) != expectedSha256) {
                    tmp.delete()
                    throw IntegrityException(
                        "${dest.name} from the download server doesn't match this build's pinned SHA-256, so it wasn't installed",
                    )
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** Lowercase hex SHA-256 of [file]. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * SHA-256 of the runtime files this app fetches from GameNative's servers, as they were when this build was made.
     * The Linux root filesystem and container files run as this app, so a changed or tampered copy is refused rather
     * than installed. A file GameNative replaces later fails here until its new hash is added.
     */
    internal val PINNED_SHA256 = mapOf(
        "imagefs_bionic.txz" to "368db62bfc58b72c97e5169bda9aa64d4246f07964c447e27c79a065e7e9c48b",
        "container_files/extras.tzst" to "d47d2c0e12f4f59beb3e4a80ed9e7373a15fc7cc796d406fd6f18d0f58249184",
        "container_files/container_pattern_common_20260821.tzst" to "c62311ac7a10a149f33cd1b2fcdf9f79c8a6b35d8b46066b33108c003b7e85c6",
        "container_files/container_pattern_gamenative.tzst" to "f19a9e7280df753c0ea197ca8aaee46aa31de9ee2d7e59de3a5870132d0001fd",
        "container_files/proton-9.0-x86_64_container_pattern.tzst" to "fa25987a3ba4f1b951bd1161f9a65a9450f0b72b87583fd3d9971d92c63a9608",
        "container_files/proton-9.0-arm64ec_container_pattern.tzst" to "9826ac61405f641ca8326335208c3e1ed5cec107f4b0354f813825ec398b841b",
    )

    private suspend fun fetchVerified(url: String, fileName: String, dest: File, onProgress: (Float) -> Unit) {
        val expected = PINNED_SHA256[fileName]
        if (expected == null) Timber.w("No pinned SHA-256 for $fileName; installing it unverified")
        fetchFile(url, dest, onProgress, expected)
        if (expected != null) markVerified(dest, expected)
    }

    /**
     * Whether a cached [file] downloaded as [fileName] may be used: true if no hash is pinned for it, else whether it
     * matches the pin. Files cached before pinning (or changed since) are hashed once; the result is remembered in a
     * marker next to the file, tied to its size and modification time, so normal launches don't re-hash 180 MB.
     */
    @JvmStatic
    fun isCachedFileTrusted(fileName: String, file: File): Boolean {
        val expected = PINNED_SHA256[fileName] ?: return true
        if (!file.isFile) return false
        val marker = verifiedMarker(file)
        if (marker.isFile && marker.readText() == markerText(file, expected)) return true
        if (sha256(file) != expected) {
            Timber.w("Cached $fileName doesn't match its pinned SHA-256")
            return false
        }
        markVerified(file, expected)
        return true
    }

    private fun verifiedMarker(file: File) = File(file.parentFile, ".${file.name}.verified")

    private fun markerText(file: File, sha256: String) = "$sha256 ${file.length()} ${file.lastModified()}"

    internal fun markVerified(file: File, sha256: String) {
        runCatching { verifiedMarker(file).writeText(markerText(file, sha256)) }
            .onFailure { Timber.w(it, "Couldn't record that ${file.name} was verified") }
    }

    suspend fun fetchFileWithFallback(
        fileName: String,
        dest: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        try {
            fetchVerified("https://downloads.gamenative.app/$fileName", fileName, dest, onProgress)
        } catch (e: Exception) {
            Timber.w(e, "Primary download failed; retrying with fallback URL")
            try {
                fetchVerified("https://pub-9fcd5294bd0d4b85a9d73615bf98f3b5.r2.dev/$fileName", fileName, dest, onProgress)
            } catch (e2: Exception) {
                dest.delete()
                if (e2 is IntegrityException) throw e2
                throw IOException(
                    "Failed to download $fileName. Please check your network connection or try a VPN.",
                    e2,
                )
            }
        }
    }
}

/** A download whose content isn't what this build expects. */
class IntegrityException(message: String) : IOException(message)
