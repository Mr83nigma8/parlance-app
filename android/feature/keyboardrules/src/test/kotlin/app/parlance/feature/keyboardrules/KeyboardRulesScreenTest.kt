package app.parlance.feature.keyboardrules

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.feature.keyboardrules.di.KeyboardRulesClock
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Keyboard rules screen tests at Galaxy Z Fold8 cover, cover sideways, and inner sizes on
 * Android 17 (Robolectric). TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class KeyboardRulesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var key: SecretKey? = null
    private lateinit var store: EncryptedKeyboardRulesStore
    private lateinit var viewModel: KeyboardRulesViewModel

    private val clock = object : KeyboardRulesClock {
        override fun nowEpochMillis(): Long = 1_766_534_400_000L
    }

    private val apps = listOf(
        InstalledAppInfo("com.example.chatapp", "Chatbox (TEST DATA)"),
        InstalledAppInfo("com.example.bank.mobile", "Harbor Bank (TEST DATA)"),
    )

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("keyboardrules-screen-test").toFile()
        store = EncryptedKeyboardRulesStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = KEYBOARD_RULES_KEY_PURPOSE,
                keyForWrapping = {
                    key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
                },
                keyForUnwrapping = { key },
            ),
            deleteKey = { key = null },
            io = Dispatchers.Unconfined,
        )
        val lister = object : InstalledAppLister {
            override suspend fun listLauncherApps(): List<InstalledAppInfo> = apps
        }
        viewModel = KeyboardRulesViewModel(KeyboardRulesRepository(store), lister, clock)
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun show(vm: KeyboardRulesViewModel = viewModel) {
        composeRule.setContent {
            ParlanceTheme {
                KeyboardRulesContent(onBack = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()
    }

    private fun runBannersSensitiveReasonAndBlockFlow() {
        show()

        composeRule.onNodeWithTag(KeyboardRulesTags.NOT_CONNECTED_BANNER).performScrollTo()
            .assertTextContains("Not connected to Parlance Keyboard yet", substring = true)
        composeRule.onNodeWithTag(KeyboardRulesTags.SENSITIVE_FIELDS_NOTE).performScrollTo()
            .assertTextContains("always off limits", substring = true)

        // Select banking app -> explains plainly why it starts blocked
        composeRule.onNodeWithTag(KeyboardRulesTags.appRow("com.example.bank.mobile"))
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(KeyboardRulesTags.DETAIL_SENSITIVE_REASON).performScrollTo()
            .assertTextContains("banking or finance", substring = true)

        // Select chat app and pause it for 1 hour
        composeRule.onNodeWithTag(KeyboardRulesTags.appRow("com.example.chatapp"))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(KeyboardRulesTags.pauseButton(PauseDurationOption.ONE_HOUR))
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(KeyboardRulesTags.DETAIL_STATUS).performScrollTo()
            .assertTextContains("Paused until", substring = true)
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenRulesAndSensitiveReason() = runBannersSensitiveReasonAndBlockFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysRulesAndSensitiveReason() = runBannersSensitiveReasonAndBlockFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenRulesAndSensitiveReason() = runBannersSensitiveReasonAndBlockFlow()

    @Test
    @Config(qualifiers = INNER)
    fun searchAndResetWithConfirmationRemovesFileAndKey() {
        show()
        composeRule.onNodeWithTag(KeyboardRulesTags.MODE_BLOCKED).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(File(folder, KEYBOARD_RULES_FILE_NAME).exists())

        composeRule.onNodeWithTag(KeyboardRulesTags.SEARCH_INPUT).performScrollTo().performTextInput("Harbor")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(KeyboardRulesTags.appRow("com.example.chatapp")).assertDoesNotExist()
        composeRule.onNodeWithTag(KeyboardRulesTags.appRow("com.example.bank.mobile")).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(KeyboardRulesTags.RESET_ALL).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(KeyboardRulesTags.CONFIRM_RESET).performClick()
        composeRule.waitForIdle()

        assertTrue(viewModel.rules.isEmpty)
        assertFalse(File(folder, KEYBOARD_RULES_FILE_NAME).exists())
        assertNull(key)
    }

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsSearchQueryAndSelectedApp() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(KeyboardRulesTags.SEARCH_INPUT).performScrollTo().performTextInput("Harbor")
        composeRule.onNodeWithTag(KeyboardRulesTags.appRow("com.example.bank.mobile")).performScrollTo().performClick()
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals("Harbor", viewModel.searchQuery)
        assertEquals("com.example.bank.mobile", viewModel.selectedPackageName)
        composeRule.onNodeWithTag(KeyboardRulesTags.SEARCH_INPUT)
            .performScrollTo()
            .assertTextContains("Harbor", substring = true)
    }

    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
