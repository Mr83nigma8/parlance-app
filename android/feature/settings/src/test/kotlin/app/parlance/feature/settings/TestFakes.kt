package app.parlance.feature.settings

import android.os.Bundle
import android.os.Parcel
import android.util.SparseArray
import app.parlance.core.common.AppLock
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.Usernames
import app.parlance.core.gateway.CapRecord
import app.parlance.core.gateway.CapStorage
import app.parlance.core.gateway.GeminiApiKey
import app.parlance.core.gateway.GeminiKeyTester
import app.parlance.core.gateway.KeyTestResult
import app.parlance.core.gateway.StoredKey
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.keyboard.KeyboardChoice
import app.parlance.feature.keyboard.KeyboardSetup

/** TEST ONLY: an obviously fake key. No real key is ever used in tests. */
const val TEST_KEY_TEXT = "TEST-ONLY-not-a-real-key-1234"

/** TEST FAKE: keeps the key in memory instead of encrypting it under the Android Keystore. */
class FakeGeminiKeyStore(var stored: StoredKey = StoredKey.Missing) : GeminiKeyStore {
    var saveWorks = true
    var removed = false

    override suspend fun storedKey(): StoredKey = stored

    override suspend fun save(key: GeminiApiKey): Boolean {
        if (!saveWorks) return false
        stored = StoredKey.Present(key)
        return true
    }

    override suspend fun remove() {
        stored = StoredKey.Missing
        removed = true
    }
}

/** TEST FAKE: keeps the owner's usernames in memory instead of encrypting them. [stored] null: saved but unreadable. */
class FakeMyUsernames(var stored: List<OwnUsername>? = emptyList()) : MyUsernames {
    var saveWorks = true

    override suspend fun load(): List<OwnUsername>? = stored

    override suspend fun save(usernames: List<OwnUsername>): Boolean {
        if (!saveWorks) return false
        stored = Usernames.clean(usernames)
        return true
    }
}

/** TEST FAKE: answers every key test with [result], without calling Gemini. */
class FakeKeyTester(var result: KeyTestResult = KeyTestResult.Works) : GeminiKeyTester {
    var tests = 0

    override suspend fun testKey(): KeyTestResult {
        tests++
        return result
    }
}

/** TEST FAKE: keeps the daily cap's record in memory instead of a preferences file. */
class InMemoryCapStorage(var record: CapRecord? = null) : CapStorage {
    override fun read(): CapRecord? = record

    override fun write(record: CapRecord) {
        this.record = record
    }
}

/** TEST ONLY: made-up keyboards, as the phone's keyboard list would name them. */
val TEST_SAMSUNG_KEYBOARD = KeyboardChoice("com.example.samsung/.TestKeyboard", "Samsung Keyboard")
val TEST_GBOARD = KeyboardChoice("com.example.gboard/.TestKeyboard", "Gboard")

/** TEST FAKE: the phone's keyboards and the main keyboard, kept in memory instead of asking Android. */
class FakeKeyboardSetup(
    var parlanceOn: Boolean = true,
    var choices: List<KeyboardChoice> = listOf(TEST_SAMSUNG_KEYBOARD, TEST_GBOARD),
    var main: String? = null,
) : KeyboardSetup {
    override fun isParlanceKeyboardOn(): Boolean = parlanceOn

    override fun switchBackChoices(): List<KeyboardChoice> = choices

    override fun mainKeyboardId(): String? = main

    override fun chooseMainKeyboard(id: String) {
        main = id
    }
}

/**
 * TEST FAKE: screen reading, "Appear on top" and the bubble, kept in memory instead of asking Android.
 * By default nothing is allowed yet and the bubble is wanted, as on a fresh install.
 */
class FakeAssistSetup(
    var screenReadingOn: Boolean = false,
    var canAppearOnTop: Boolean = false,
    var wantsBubble: Boolean = true,
) : AssistSetup {
    var showing = false
    var showRequests = 0

    override fun isScreenReadingOn(): Boolean = screenReadingOn

    override fun canAppearOnTop(): Boolean = canAppearOnTop

    override fun isBubbleOn(): Boolean = wantsBubble

    override fun isBubbleShowing(): Boolean = showing

    override fun setBubbleOn(on: Boolean) {
        wantsBubble = on
        showing = on && canAppearOnTop
    }

    var beside = true

    override fun opensBesideChat(): Boolean = beside

    override fun setOpensBesideChat(beside: Boolean) {
        this.beside = beside
    }

    var pictures = true

    override fun takesPictures(): Boolean = pictures

    override fun setTakesPictures(pictures: Boolean) {
        this.pictures = pictures
    }

    var straight = false

    override fun goesStraightToIdeas(): Boolean = straight

    override fun setGoesStraightToIdeas(straight: Boolean) {
        this.straight = straight
    }

    override fun showBubbleIfWanted() {
        showRequests++
        if (wantsBubble && canAppearOnTop) showing = true
    }
}

/** TEST FAKE of the lock on the whole app. */
class FakeAppLock(override var canTurnOn: Boolean = true) : AppLock {
    override var isOn = false
        private set

    override fun setOn(on: Boolean) {
        isOn = on
    }
}

/**
 * True when [text] appears anywhere in this saved state: in a key, in a value, or in anything
 * nested in one, including parcelables as Android would write them to disk.
 */
internal fun Bundle.mentions(text: String): Boolean = valueMentions(this, text) || writtenFormMentions(text)

@Suppress("DEPRECATION") // Bundle.get reads every kind of value, which is what this search needs.
private fun valueMentions(value: Any?, text: String): Boolean = when (value) {
    null -> false
    is CharSequence -> value.contains(text)
    is Bundle -> value.keySet().any { key -> key.contains(text) || valueMentions(value.get(key), text) }
    is Map<*, *> -> value.entries.any { (key, item) -> valueMentions(key, text) || valueMentions(item, text) }
    is Iterable<*> -> value.any { valueMentions(it, text) }
    is Array<*> -> value.any { valueMentions(it, text) }
    is CharArray -> String(value).contains(text)
    is SparseArray<*> -> (0 until value.size()).any { valueMentions(value.valueAt(it), text) }
    else -> value.toString().contains(text)
}

private fun Bundle.writtenFormMentions(text: String): Boolean {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(this)
        val bytes = parcel.marshall()
        bytes.containsSequence(text.toByteArray(Charsets.UTF_16LE)) || bytes.containsSequence(text.toByteArray(Charsets.UTF_8))
    } finally {
        parcel.recycle()
    }
}

internal fun ByteArray.containsSequence(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }
