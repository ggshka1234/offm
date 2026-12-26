package app.offm

import android.media.session.MediaSessionManager.RemoteUserInfo
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Test
import androidx.media3.session.legacy.MediaSessionManager.RemoteUserInfo as Controller

@SdkSuppress(minSdkVersion = 28)
class ControllerTest {
    @Test
    fun systemMediaButtonWithoutPackageKeepsCallerIdentity() {
        for (name in listOf("", "app.offm")) {
            val info = Controller(RemoteUserInfo(name, 123, 2000))
            assertEquals(name.ifEmpty { "offm.unknown_controller" }, info.packageName)
            assertEquals(123, info.pid)
            assertEquals(2000, info.uid)
        }
    }
}
