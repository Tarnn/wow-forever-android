package app.gamenative.utils

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SelfInstallerTest {
    private lateinit var app: Application
    private lateinit var apk: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        apk = File(app.cacheDir, "update.apk").apply { writeBytes(ByteArray(300_000) { it.toByte() }) }
    }

    private fun sha256(file: File) =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun install(expectedSha256: String): SelfInstaller.Result {
        val done = CountDownLatch(1)
        var result: SelfInstaller.Result? = null
        SelfInstaller.installAsync(app, apk, expectedSha256) {
            result = it
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return result!!
    }

    @Test
    fun `commits a session when the copied bytes match the verified hash`() {
        assertEquals(SelfInstaller.Result.COMMITTED, install(sha256(apk)))
    }

    @Test
    fun `refuses and abandons the session when the file changed after it was verified`() {
        val verified = sha256(apk)
        apk.appendBytes(byteArrayOf(1))

        assertEquals(SelfInstaller.Result.REFUSED, install(verified))
        assertTrue(app.packageManager.packageInstaller.mySessions.isEmpty())
    }

    @Test
    fun `install refuses a file the updater didn't download and verify`() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)

        AppUpdater.install(app, apk)

        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(app.packageManager.packageInstaller.mySessions.isEmpty())
    }

    @Test
    fun `a session that needs the player shows Android's confirmation`() {
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        InstallResultReceiver().onReceive(
            app,
            Intent()
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirm),
        )

        val started = shadowOf(app).nextStartedActivity
        assertEquals(confirm.action, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `a failed session doesn't fall back to installing an unverified file`() {
        InstallResultReceiver().onReceive(
            app,
            Intent()
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                .putExtra("app.wowforever.extra.UPDATE_APK_PATH", apk.path),
        )

        assertNull(shadowOf(app).nextStartedActivity)
    }
}
