package app.parlance.feature.keyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.inputmethod.InputMethod
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** How Parlance Keyboard is declared to Android, read back through Android's package manager. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class KeyboardDeclarationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theServiceIsAKeyboardThatOnlyAndroidCanBind() {
        val services = context.packageManager.queryIntentServices(
            Intent(InputMethod.SERVICE_INTERFACE).setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )

        val service = services.single().serviceInfo
        assertEquals(ParlanceKeyboardService::class.java.name, service.name)
        assertEquals(Manifest.permission.BIND_INPUT_METHOD, service.permission)
        assertTrue(service.exported)
        assertEquals(R.xml.method, service.metaData.getInt(InputMethod.SERVICE_META_DATA))
        assertEquals("Parlance Keyboard", service.loadLabel(context.packageManager).toString())
    }

    @Test
    fun methodXmlLetsAndroidRebuildThePanelOnFoldAndUnfold() {
        val parser = context.resources.getXml(R.xml.method)
        val subtypeModes = mutableListOf<String?>()
        var sawInputMethod = false

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "input-method" -> {
                    sawInputMethod = true
                    // No configChanges: Android rebuilds the panel for the new screen.
                    assertNull(parser.getAttributeValue(ANDROID, "configChanges"))
                    assertTrue(parser.getAttributeBooleanValue(ANDROID, "supportsSwitchingToNextInputMethod", false))
                }
                "subtype" -> subtypeModes += parser.getAttributeValue(ANDROID, "imeSubtypeMode")
            }
        }

        assertTrue(sawInputMethod)
        assertEquals(listOf("keyboard"), subtypeModes)
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
