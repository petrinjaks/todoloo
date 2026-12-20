package app.todoloo

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Proves the Android test stack works, and pins two promises the manifest makes. */
@RunWith(RobolectricTestRunner::class)
class RobolectricSmokeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the app starts and is called Todoloo`() {
        assertEquals("Todoloo", context.getString(R.string.app_name))
        assertTrue(context is TodolooApp)
    }

    @Test
    fun `the app asks for no network permission`() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions.orEmpty().toList()
        assertFalse(requested.contains("android.permission.INTERNET"))
        assertFalse(requested.contains("android.permission.ACCESS_NETWORK_STATE"))
    }
}
