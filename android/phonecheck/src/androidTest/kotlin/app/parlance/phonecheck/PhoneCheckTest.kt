package app.parlance.phonecheck

import android.app.UiAutomation
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Point
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.concurrent.thread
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

    /** What ChatGPT knows about him, brought over by hand. It comes first, so every later request takes it along. */
    @Test
    fun a_aboutYouTakesTheAnswer() {
        openParlance()
        tapText("About you")
        see(By.pkg(APP).textStartsWith("Bring over what ChatGPT knows"), 20_000)
        shot("about-empty")
        // ChatGPT isn't on this phone, so its website opens in the browser.
        tapText("Ask ChatGPT")
        Thread.sleep(5_000)
        shot("about-asked")
        shell("am start -W -n $APP/app.parlance.MainActivity")
        Thread.sleep(1_000)
        // He comes back without the answer: what's copied is still the question.
        tapText("Paste the answer")
        see(By.pkg(APP).textContains("still the question"))
        shot("about-question")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            instrumentation.context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TEST", ANSWER))
        }
        tapText("Paste the answer")
        see(By.pkg(APP).textContains("4 notes came over"))
        Thread.sleep(500)
        shot("about-notes")
        checkNotNull(find("Laughs at his own puns")) { "A note is missing." }
        shot("about-list")
        // Encrypted, and there again after Parlance was closed.
        shell("am force-stop $APP")
        serviceOn()
        openParlance()
        tapText("About you")
        checkNotNull(find("Laughs at his own puns")) { "The notes are gone after closing Parlance." }
    }

    /**
     * Sign in with ChatGPT, with a stand-in for OpenAI's page: it opens over Parlance in the browser, he takes
     * longer than Android lets an app out of sight stay awake, he taps Allow, and Parlance comes back by itself.
     */
    @Test
    fun a_chatGptSignsInAndComesBack() {
        openParlance()
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        checkNotNull(find("Sign in with ChatGPT")) { "No way to sign in with ChatGPT." }
        shot("chatgpt-before")
        tapText("Sign in with ChatGPT")
        see(By.pkg(BROWSER).text("Allow"), 60_000)
        shot("chatgpt-page")
        // He looks for his password. After about a minute Android puts what's behind the browser to sleep.
        Thread.sleep(85_000)
        see(By.pkg(BROWSER).text("Allow")).click()
        checkNotNull(device.wait(Until.findObject(By.pkg(APP).textStartsWith("Signed in to ChatGPT")), 45_000) ?: find("Signed in to ChatGPT")) {
            "Parlance didn't come back signed in."
        }
        check(!device.hasObject(By.pkg(BROWSER))) { "The browser is still in front." }
        shot("chatgpt-connected")
        // Encrypted, and there again after Parlance was closed.
        shell("am force-stop $APP")
        serviceOn()
        openParlance()
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        checkNotNull(find("Signed in to ChatGPT as test@example.com")) { "The sign-in is gone after closing Parlance." }
        // The other steps expect Gemini, and d_chatGptWrites switches in Reply ideas.
        tapExact("Gemini")
        shot("chatgpt-gemini-again")
        device.pressBack()
    }

    /** Settings opens, and takes a key that Gemini's stand-in accepts. */
    @Test
    fun a_takesAKey() {
        openParlance()
        shot("home-cover")
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        shot("settings")
        if (device.findObject(By.textStartsWith("Saved key ending")) == null) {
            see(By.clazz("android.widget.EditText")).text = "PHONE-CHECK-NOT-A-REAL-KEY-0001"
            device.waitForIdle()
            tapText("Save key")
        }
        tapText("Test the key")
        see(By.textStartsWith("The key works"), 20_000)
        shot("key-works")
        find("Parlance bubble")
        shot("bubble-settings")
        device.pressBack()
    }

    /** Folding and unfolding while Parlance is open: every screen still answers a tap. */
    @Test
    fun a_worksAfterFolding() {
        openParlance()
        size("751", "475")
        shot("home-sideways")
        size("739", "979")
        shot("home-inner")
        size("475", "751")
        // The emulator's own tip about its window handle takes the first tap.
        device.click(device.displayWidth / 2, 30)
        Thread.sleep(1_500)
        shot("home-cover-again")
        check(!device.hasObject(By.descStartsWith("Parlance bubble"))) { "The bubble is in front of Parlance itself." }
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        device.pressBack()
        tapText("People")
        see(By.pkg(APP).text("Add person"), 20_000)
        shot("people")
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
        done()
        see(By.pkg(APP).textContains("pictures ticked"), 90_000)
        shot("profile-pictures")
        tapText("Write first messages")
        see(By.textContains("harshest scorecard"), 60_000)
        Thread.sleep(1_000)
        shot("profile-ideas")

        // His own idea, worked into messages built on that profile.
        checkNotNull(find("Say it in your words")) { "There's nowhere to say it himself." }
        // Its title can be at the very bottom, with the box still below the screen.
        for (attempt in 1..3) {
            if (device.hasObject(By.pkg(APP).clazz("android.widget.EditText"))) break
            device.swipe(device.displayWidth / 2, device.displayHeight * 6 / 10, device.displayWidth / 2, device.displayHeight * 4 / 10, 25)
            Thread.sleep(700)
        }
        tap(see(By.pkg(APP).clazz("android.widget.EditText")))
        Thread.sleep(2_000)
        see(By.pkg(APP).clazz("android.widget.EditText")).text = "something about her bread, then ask her out"
        Thread.sleep(1_000)
        shot("own-words-typed")
        val rewrite = By.pkg(APP).text("Rewrite with Gemini")
        // Above the keyboard, where a drag moves the page and types nothing.
        for (attempt in 1..5) {
            if (device.hasObject(rewrite)) break
            device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 10, device.displayWidth / 2, device.displayHeight * 2 / 10, 25)
            Thread.sleep(700)
        }
        tap(see(rewrite))
        see(By.pkg(APP).text("Made for them"), 30_000)
        Thread.sleep(1_500)
        shot("own-words-rewritten")
        check("mInputShown=true" !in shell("dumpsys input_method")) { "The keyboard still covers the rewrites." }
        tapText("Shorter")
        Thread.sleep(2_500)
        shot("own-words-shorter")
        tapText("Copy and go back")
        // Back where he left the profile: at its end, with the name far above.
        see(By.textContains("My perfect weekend").pkg(BROWSER), 20_000)
        shot("own-words-back")
    }

    @Test
    fun c_bubbleReadsAChat() {
        openSite("chat.html")
        shot("chat-before")
        bubble().click()
        Thread.sleep(1_500)
        scrollThrough(4)
        shot("chat-end")
        done()
        see(By.pkg(APP).textContains("pictures ticked"), 90_000)
        shot("chat-pictures")
        tapText("Read the chat")
        see(By.textContains("harshest scorecard"), 60_000)
        Thread.sleep(1_000)
        shot("chat-ideas")
        see(By.pkg(APP).textContains("CanyonSage42"))
        tapText("Copy and go back")
        see(By.textContains("CanyonSage42").pkg(BROWSER), 20_000)
        Thread.sleep(1_500)
        shot("chat-back")
        // Android shows what was copied for a few seconds, in front of the message box.
        Thread.sleep(8_000)
        // He pastes it himself: a long press on the message box, then Paste.
        messageBox().longClick()
        Thread.sleep(2_000)
        shot("chat-paste")
        see(By.text("Paste")).click()
        Thread.sleep(1_500)
        shot("chat-pasted")
        seeInTheBox("harshest scorecard")
    }

    /** The switch above the ideas: ChatGPT writes new ones at once, and Gemini again. */
    @Test
    fun d_chatGptWrites() {
        openSite("chat.html")
        bubble().click()
        Thread.sleep(1_500)
        scrollThrough(3)
        done()
        see(By.pkg(APP).textContains("pictures ticked"), 90_000)
        tapText("Read the chat")
        see(By.textContains("harshest scorecard"), 60_000)
        see(By.pkg(APP).text("Written by Gemini"))
        tapText("Gemini ▾")
        tapExact("ChatGPT")
        see(By.textContains("Biscuit gets the final vote"), 60_000)
        see(By.pkg(APP).text("Written by ChatGPT"))
        Thread.sleep(1_000)
        shot("chatgpt-ideas")
        tapText("ChatGPT ▾")
        tapExact("Gemini")
        see(By.textContains("harshest scorecard"), 60_000)
        shot("gemini-ideas-again")
    }

    /** Ideas come by themselves with Go straight to ideas on: the bubble, scrolling, Done, nothing else. */
    @Test
    fun d_goesStraightToIdeas() {
        openParlance()
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        tapText("Go straight to ideas")
        shot("straight-on")
        openSite("chat.html")
        bubble().click()
        Thread.sleep(1_500)
        scrollThrough(3)
        done()
        see(By.pkg(APP).textContains("harshest scorecard"), 90_000)
        Thread.sleep(1_000)
        shot("straight-ideas")
    }

    /** The ideas wait in Parlance Keyboard too: Next idea, then Insert reply. */
    @Test
    fun e_keyboardPutsAnIdeaIn() {
        // Android leaves out the part of a name that repeats the app's own.
        val keyboard = "$APP/.feature.keyboard.ParlanceKeyboardService"
        val usual = shell("settings get secure default_input_method").trim()
        try {
            openSite("chat.html")
            // Android sometimes goes back to the usual keyboard right after it's changed.
            for (attempt in 1..4) {
                shell("ime enable $keyboard")
                shell("ime set $keyboard")
                Thread.sleep(1_500)
                messageBox().click()
                if (device.wait(Until.hasObject(By.pkg(APP).text("Insert reply")), 8_000)) break
                say("Not the Parlance Keyboard yet, attempt $attempt: ${shell("settings get secure default_input_method").trim()}")
            }
            val insert = see(By.pkg(APP).text("Insert reply"), 20_000)
            see(By.pkg(APP).textContains("harshest scorecard"))
            shot("keyboard-first")
            see(By.pkg(APP).textStartsWith("Next idea")).click()
            see(By.pkg(APP).textContains("before the fame"))
            shot("keyboard-next")
            insert.click()
            // Without a main keyboard chosen in Settings, Android's own list comes up in front of the page.
            val list = By.pkg(Pattern.compile("android|com\\.android\\.systemui")).text("Parlance Keyboard")
            if (device.wait(Until.hasObject(list), 6_000)) {
                shot("keyboard-list")
                device.pressBack()
            }
            seeInTheBox("before the fame")
            Thread.sleep(1_500)
            shot("keyboard-inserted")
        } finally {
            if (usual.contains('/')) shell("ime set $usual")
        }
    }

    /** The bubble's switch in Quick Settings puts it away and brings it back. */
    @Test
    fun f_quickSettingsSwitch() {
        val tile = "$APP/app.parlance.feature.assist.BubbleTileService"
        openSite("chat.html")
        bubble()
        shell("cmd statusbar add-tile $tile")
        Thread.sleep(2_000)
        shell("cmd statusbar expand-settings")
        Thread.sleep(2_500)
        shot("tile")
        shell("cmd statusbar click-tile $tile")
        Thread.sleep(2_000)
        shell("cmd statusbar collapse")
        check(device.wait(Until.gone(By.descStartsWith("Parlance bubble")), 10_000)) { "The bubble is still there after its switch was turned off." }
        shot("tile-off")
        shell("cmd statusbar click-tile $tile")
        bubble()
        shot("tile-on")
        shell("cmd statusbar remove-tile $tile")
    }

    /** Someone saved in People is still there after Parlance is closed: the encrypted X Vault works. */
    @Test
    fun a_keepsAPerson() {
        openParlance()
        tapText("People")
        tapText("Add person")
        val name = see(By.clazz("android.widget.EditText").pkg(APP), 20_000)
        name.text = "TEST Sage"
        device.waitForIdle()
        shot("person-new")
        tapText("SDC")
        tapExact("Add")
        see(By.pkg(APP).textContains("TEST Sage"), 20_000)
        Thread.sleep(1_000)
        shot("person-saved")
        shell("am force-stop $APP")
        serviceOn()
        openParlance()
        tapText("People")
        see(By.pkg(APP).textContains("TEST Sage"), 20_000)
        shot("person-kept")
    }

    /** Every tile on the home screen opens its screen, and Back comes home again. */
    @Test
    fun g_everyScreenOpens() {
        openParlance()
        for (tile in TILES) {
            tapText(tile)
            check(device.wait(Until.gone(By.pkg(APP).desc("Settings")), 5_000)) { "“$tile” didn't open anything." }
            Thread.sleep(1_500)
            check(device.hasObject(By.pkg(APP))) { "“$tile” closed Parlance." }
            shot("screen-" + tile.lowercase().replace(' ', '-'))
            device.pressBack()
            if (!device.wait(Until.hasObject(By.pkg(APP).desc("Settings")), 5_000)) {
                // Some screens ask something first; the second Back leaves them.
                device.pressBack()
                see(By.pkg(APP).desc("Settings"), 10_000)
            }
            Thread.sleep(700)
        }
    }

    /** With pictures off, the bubble reads the words on the screen, and then a screenshot, both on the phone itself. */
    @Test
    fun h_readsTheWordsAndAScreenshot() {
        openParlance()
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        tapText("Take pictures while you scroll")
        shot("words-only")
        openSite("chat.html")
        bubble().click()
        // The first time in an app or on a website, it asks where the messages are.
        see(By.pkg(APP).textStartsWith("Drag the frame"), 40_000)
        shot("words-frame")
        see(By.pkg(APP).text("Done")).click()
        see(By.pkg(APP).textStartsWith("Read from your screen"), 40_000)
        checkNotNull(find("Okay your profile says")) { "The first message wasn't read." }
        check(!device.hasObject(By.pkg(APP).textContains("test site"))) { "The page's title came in as a message." }
        shot("words")
        repeat(3) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 10, device.displayWidth / 2, device.displayHeight * 9 / 10, 15) }
        // A tap while the page still moves only stops it.
        device.waitForIdle()
        Thread.sleep(2_000)
        tapText("Wrong or missing?")
        // Android asks first whether Parlance may see the screen.
        val yes = By.pkg("com.android.systemui").clazz("android.widget.Button").text(Pattern.compile("(?i)(share|start|next).*"))
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)(share )?(one app|a single app)"))), 15_000)?.let { choice ->
            tap(choice)
            Thread.sleep(1_500)
            device.findObject(By.text(Pattern.compile("(?i)(share )?(your )?entire screen")))?.let(::tap)
            Thread.sleep(1_500)
        }
        shot("words-android-asks")
        device.wait(Until.findObject(yes), 10_000)?.let(::tap)
        see(By.pkg(APP).textStartsWith("Read from a screenshot"), 60_000)
        checkNotNull(find("Self-awarded ribbons")) { "The words in the screenshot weren't read." }
        shot("words-from-a-screenshot")
    }

    /** His own screen recording of a chat, chosen in Android's picker: Parlance takes the clear pictures from it. */
    @Test
    fun i_readsARecording() {
        openSite("chat.html")
        val film = thread { shell("screenrecord --time-limit 14 --bit-rate 6000000 /sdcard/Movies/parlance-check.mp4") }
        Thread.sleep(1_500)
        scrollThrough(4)
        film.join()
        shell("content call --uri content://media --method scan_volume --arg external_primary")
        Thread.sleep(2_000)
        openParlance()
        tapText("Screen recording")
        tapText("Choose a recording")
        // The only video there is: the first square of the picker's grid.
        see(By.pkg(PICKER), 30_000)
        Thread.sleep(3_000)
        shot("recording-picker")
        val third = device.displayWidth / 3
        val video = device.findObjects(By.pkg(PICKER).clickable(true)).map { it.visibleBounds }
            .firstOrNull { it.left < third / 2 && it.width() in third * 3 / 4..third * 5 / 4 && it.height() in third * 3 / 4..third * 3 / 2 }
        checkNotNull(video) { "No video in Android's picker." }
        device.click(video.centerX(), video.centerY())
        // Some versions of the picker ask once more.
        device.wait(Until.findObject(By.pkg(PICKER).text(Pattern.compile("(?i)(add|done|select).*"))), 5_000)?.let(::tap)
        see(By.pkg(APP).textContains("pictures ticked"), 180_000)
        shot("recording-pictures")
    }

    /** The camera shows a picture, takes one with the timer, and forgets it again. */
    @Test
    fun j_takesAPhoto() {
        openParlance()
        tapText("Camera")
        val take = By.pkg(APP).text("Take photo").enabled(true)
        see(take, 30_000)
        Thread.sleep(2_000)
        shot("camera")
        tap(see(take))
        see(By.pkg(APP).text("Delete"), 40_000)
        shot("camera-photo")
        tapExact("Delete")
    }

    /** Unfolded, the ideas open beside the chat, so both are on the screen, and the bubble stays for the chat. */
    @Test
    fun k_unfoldedBesideTheChat() {
        openParlance()
        tap(see(By.pkg(APP).desc("Settings")))
        see(By.text("Gemini API key"), 20_000)
        // Off since the words were read.
        tapText("Take pictures while you scroll")
        size("739", "979")
        try {
            openSite("chat.html")
            bubble().click()
            Thread.sleep(1_500)
            scrollThrough(3)
            done()
            see(By.pkg(APP).textContains("harshest scorecard"), 120_000)
            Thread.sleep(2_000)
            shot("unfolded-ideas")
            say("The chat is beside it: ${device.hasObject(By.pkg(BROWSER).textContains("CanyonSage42"))}")
            tap(see(By.pkg(APP).text(Pattern.compile("Copy|Copy and go back"))))
            Thread.sleep(2_000)
            shot("unfolded-copied")
        } finally {
            size("475", "751")
        }
    }

    /** The owner's way to a new build: this copy is older than the published one, so Parlance offers that. */
    @Test
    fun z_updatesItself() {
        val before = installedVersion()
        openParlance()
        // The notes are at the top.
        repeat(4) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 10, device.displayWidth / 2, device.displayHeight * 9 / 10, 15) }
        see(By.pkg(APP).text("New Parlance ready"), 60_000)
        shot("update-offered")
        tapExact("Update")
        // Android first wants him to allow installs from Parlance. After that it goes on by itself.
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)allow from this source|always allow"))), 15_000)?.let { allow ->
            shot("update-allow")
            tap(allow)
            Thread.sleep(1_500)
            device.pressBack()
        }
        val yes = see(By.pkg(Pattern.compile(".*packageinstaller")).text(Pattern.compile("(?i)update|install")), 240_000)
        shot("update-question")
        tap(yes)
        repeat(90) {
            if (installedVersion() != before) return@repeat
            Thread.sleep(1_000)
        }
        val after = installedVersion()
        say("Updated from $before to $after")
        shot("update-done")
        // The published app is for the phone's own processor, which not every emulator has.
        if ("arm64-v8a" !in shell("getprop ro.product.cpu.abilist")) return
        check(after != before) { "It's still $before." }
        // It opens again by itself.
        see(By.pkg(APP), 30_000)
        Thread.sleep(3_000)
        shot("updated-by-itself")
        openParlance()
        shot("updated-home")
        tapText("Have a look")
        see(By.pkg(APP).text("What's new"), 20_000)
        Thread.sleep(1_000)
        shot("updated-news")
    }

    private fun installedVersion(): String =
        shell("dumpsys package $APP").lineSequence().firstOrNull { "versionName=" in it }?.trim().orEmpty()

    private fun messageBox(): UiObject2 = see(By.clazz("android.widget.EditText").pkg(BROWSER).hint("Write a message"), 20_000)

    /** What the page's message box holds. The browser tells Android about it a little late, so it's asked again. */
    private fun seeInTheBox(text: String) {
        repeat(20) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).clearCache()
            }
            if (device.hasObject(By.clazz("android.widget.EditText").pkg(BROWSER).textContains(text))) return
            Thread.sleep(1_000)
        }
        error("“$text” isn't in the message box.")
    }

    private fun openParlance() {
        shell("am start -W -n $APP/app.parlance.MainActivity")
        // Back to its first screen, wherever the last check left it.
        repeat(4) {
            if (device.wait(Until.hasObject(By.pkg(APP).textStartsWith("Version ")), 4_000) || device.hasObject(By.pkg(APP).text("Get reply ideas"))) return@repeat
            device.pressBack()
            shell("am start -W -n $APP/app.parlance.MainActivity")
        }
        see(By.pkg(APP).desc("Settings"), 30_000)
        Thread.sleep(1_000)
    }

    private fun openSite(page: String) {
        shell("am start -W -a android.intent.action.VIEW -d http://10.0.2.2:8080/$page $BROWSER")
        Thread.sleep(6_000)
        // Chrome's own first-time question, when it asks.
        device.findObject(By.text("No thanks"))?.click()
        see(By.textContains("CanyonSage42"), 60_000)
        // Chrome's own first-time tips, if any, are left alone: the page is behind them.
        Thread.sleep(3_000)
    }

    private fun bubble(): UiObject2 = see(By.descStartsWith("Parlance bubble"), 20_000)

    /** The bubble while it takes pictures: a count, and Done. */
    private fun done() = see(By.pkg(APP).textContains("Done"), 20_000).click()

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

    private fun tap(what: UiObject2) {
        val at = what.visibleCenter
        say("Tapping ${what.text ?: what.contentDescription} at $at of ${device.displayWidth}x${device.displayHeight}")
        device.click(at.x, at.y)
    }

    private fun say(what: String) =
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("said", what) })

    private fun tapText(text: String) {
        tap(checkNotNull(find(text)) { "Couldn't find “$text” to tap." })
        device.waitForIdle()
        Thread.sleep(700)
    }

    private fun tapExact(text: String) {
        repeat(6) {
            device.findObject(By.pkg(APP).text(text))?.let { found ->
                tap(found)
                device.waitForIdle()
                Thread.sleep(700)
                return
            }
            val x = device.displayWidth / 2
            device.swipe(x, device.displayHeight * 7 / 10, x, device.displayHeight * 4 / 10, 25)
            Thread.sleep(500)
        }
        error("Couldn't find “$text” to tap.")
    }

    private fun shot(name: String) {
        count++
        shell("screencap -p /data/local/tmp/check/%02d-%s.png".format(count, name))
    }

    private fun shell(command: String): String = device.executeShellCommand(command)

    private companion object {
        const val APP = "app.parlance"
        const val BROWSER = "com.android.chrome"
        val PICKER: Pattern = Pattern.compile(".*photopicker.*|.*providers\\.media.*")

        /** TEST DATA: an invented man, the way ChatGPT's copy button gives an answer. */
        const val ANSWER = """Here's what I know about you:

## Personality and humor
- **Laughs at his own puns**, never at people
- Says "no doubt" a lot

## Food and going out
- Makes a chili he awarded himself a ribbon for
- Knows every taco truck in town

Let me know if you want anything changed!"""
        val TILES = listOf(
            "Screen recording", "People", "Chat check", "About you", "Your style", "Things to talk about", "Keep in touch",
            "Dashboard", "Date ideas", "Plan finder", "Safe date", "Photos", "Photo editor", "Camera",
            "Photo face-off", "Profile makeover", "What works", "Setup", "Keyboard rules", "Backup", "Help",
        )
        var count = 0
    }
}
