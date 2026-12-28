package app.parlance.phonecheck

import android.app.UiAutomation
import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Uses Parlance on a real Android system the way the owner does: the bubble on a chat or a profile in
 * the browser, scrolling, Done, ideas. The dating site and Gemini's answers are invented TEST DATA
 * from .github/scripts/phone-check. Every step leaves a picture.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PhoneCheckTest {
    private val device: UiDevice by lazy {
        // Without this, Android turns every other accessibility service off, the bubble's too.
        Configurator.getInstance().uiAutomationFlags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    }

    @get:Rule
    val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            shot("failed-${description.methodName}")
            runCatching { shell("sh -c 'dumpsys window displays | grep -E \"mCurrentFocus|mFocusedApp\"'").let { println(it) } }
            runCatching {
                val seen = device.findObjects(By.text(Pattern.compile(".+"))).take(80).joinToString(" | ") { it.text.take(50) }
                println("On the screen: $seen")
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("stream", "\nOn the screen: $seen\n") })
            }
        }
    }

    @Before
    fun serviceOn() {
        shell("settings put secure enabled_accessibility_services $APP/app.parlance.feature.assist.AssistAccessibilityService")
        shell("settings put secure accessibility_enabled 1")
    }

    @Test
    fun a_opensAndTakesAKey() {
        openParlance()
        shot("home-cover")
        size("751", "475")
        shot("home-sideways")
        size("739", "979")
        shot("home-inner")
        size("475", "751")
        see(By.pkg(APP).desc("Settings")).click()
        Thread.sleep(2_000)
        shot("settings")
        see(By.text("Gemini API key"), 20_000)
        see(By.clazz("android.widget.EditText")).text = "PHONE-CHECK-NOT-A-REAL-KEY-0001"
        device.waitForIdle()
        tapText("Save key")
        tapText("Test the key")
        see(By.textStartsWith("The key works"), 20_000)
        shot("key-works")
        val off = find("The bubble is off")
        if (off != null) tapText("Show the bubble")
        shot("bubble-settings")
        device.pressBack()
    }

    @Test
    fun b_bubbleReadsAProfile() {
        openSite("profile.html")
        shot("profile-before")
        bubble().click()
        Thread.sleep(1_500)
        shot("profile-taking")
        scrollThrough(9)
        shot("profile-end")
        bubble().click()
        see(By.pkg(APP).textContains("pictures ticked"), 90_000)
        shot("profile-pictures")
        tapText("Write first messages")
        see(By.textContains("harshest scorecard"), 60_000)
        shot("profile-ideas")
    }

    @Test
    fun c_bubbleReadsAChat() {
        openSite("chat.html")
        shot("chat-before")
        bubble().click()
        Thread.sleep(1_500)
        scrollThrough(4)
        shot("chat-end")
        bubble().click()
        see(By.pkg(APP).textContains("pictures ticked"), 90_000)
        shot("chat-pictures")
        tapText("Read the chat")
        see(By.pkg(APP).text(Pattern.compile("(Get reply ideas|Get different ideas).*")), 60_000)
        shot("chat-read")
    }

    private fun openParlance() {
        shell("am start -W -n $APP/app.parlance.MainActivity")
        see(By.pkg(APP).desc("Settings"), 30_000)
        Thread.sleep(1_000)
    }

    private fun openSite(page: String) {
        shell("am start -W -a android.intent.action.VIEW -d http://10.0.2.2:8080/$page com.android.chrome")
        Thread.sleep(8_000)
        shot("browser")
        see(By.textContains("CanyonSage42"), 60_000)
        // Chrome's own first-time tips, if any, are left alone: the page is behind them.
        Thread.sleep(3_000)
    }

    private fun bubble(): UiObject2 = see(By.descStartsWith("Parlance bubble"), 20_000)

    /** Drags the page up about half a screen at a time, as slowly as a person reading. */
    private fun scrollThrough(times: Int) {
        val size = Point(device.displayWidth, device.displayHeight)
        repeat(times) {
            device.swipe(size.x / 3, size.y * 7 / 10, size.x / 3, size.y * 3 / 10, 90)
            Thread.sleep(1_100)
        }
    }

    private fun size(width: String, height: String) {
        shell("wm size ${width.toInt() * 420 / 160}x${height.toInt() * 420 / 160}")
        shell("wm density 420")
        Thread.sleep(2_500)
    }

    private fun see(what: BySelector, timeout: Long = 10_000): UiObject2 =
        checkNotNull(device.wait(Until.findObject(what), timeout)) { "Not on the screen after ${timeout / 1000} s: $what" }

    /** The text, scrolling Parlance's screen down to it when needed. */
    private fun find(text: String): UiObject2? {
        repeat(9) { round ->
            device.findObject(By.pkg(APP).textStartsWith(text))?.let { return it }
            val x = device.displayWidth / 2
            if (round < 8) device.swipe(x, device.displayHeight * 7 / 10, x, device.displayHeight * 3 / 10, 25)
            Thread.sleep(500)
        }
        return null
    }

    private fun tapText(text: String) {
        val found = checkNotNull(find(text)) { "Couldn't find “$text” to tap." }
        found.click()
        device.waitForIdle()
        Thread.sleep(700)
    }

    private fun shot(name: String) {
        count++
        shell("screencap -p /data/local/tmp/check/%02d-%s.png".format(count, name))
    }

    private fun shell(command: String): String = device.executeShellCommand(command)

    private companion object {
        const val APP = "app.parlance.debug"
        var count = 0
    }
}
