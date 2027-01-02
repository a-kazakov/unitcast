package net.akazakov.unitcast

import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.PackageInfoFlags
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** What the libraries add to the manifest. The privacy policy depends on it. */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun info(flags: Int) =
        app.packageManager.getPackageInfo(app.packageName, PackageInfoFlags.of(flags.toLong()))

    @Test
    fun `a new permission is a decision`() {
        val permissions = info(PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        assertEquals(
            setOf(
                "android.permission.INTERNET",
                // For the daily download of the rates.
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.WAKE_LOCK",
                "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                // For the model of the phone.
                "com.google.android.apps.aicore.service.BIND_SERVICE",
            ),
            permissions,
        )
    }

    /** They would send reports about the use of the model to Google. */
    @Test
    fun `no library has a way to send reports`() {
        val info = info(
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
                PackageManager.GET_META_DATA,
        )
        val parts = listOf<Array<out ComponentInfo>?>(info.services, info.receivers, info.providers).flatMap {
            it.orEmpty().asList()
        }
        assertEquals(
            emptyList<String>(),
            parts.map { it.name }.filter { "datatransport" in it || "InitProvider" in it },
        )
        val keys = parts.flatMap { it.metaData?.keySet().orEmpty() }
        assertEquals(emptyList<String>(), keys.filter { it.startsWith("backend:") })
    }
}
