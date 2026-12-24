package app.parlance.feature.makeover

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileWriter
import app.parlance.core.gateway.ProfileWritingOutcome
import app.parlance.core.gateway.ProfileWritingRequest
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.feature.makeover.di.MakeoverClock
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.Optional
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
 * X Makeover screen tests at the Galaxy Z Fold8's cover, cover sideways, and inner sizes on
 * Android 17 (Robolectric). TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MakeoverScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var keystoreKey: SecretKey? = null
    private lateinit var store: EncryptedMakeoverStore
    private lateinit var viewModel: MakeoverViewModel

    private val clock = object : MakeoverClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 24)
    }
    private val idleWriter = object : ProfileWriter {
        override suspend fun suggestProfileWording(request: ProfileWritingRequest): ProfileWritingOutcome =
            ProfileWritingOutcome.Failed(GeminiProblem.NoKey)
    }

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("makeover-screen-test").toFile()
        store = EncryptedMakeoverStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = MAKEOVER_KEY_PURPOSE,
                keyForWrapping = {
                    keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                        .also { keystoreKey = it }
                },
                keyForUnwrapping = { keystoreKey },
            ),
            deleteKey = { keystoreKey = null },
            io = Dispatchers.Unconfined,
        )
        viewModel = MakeoverViewModel(store, clock, idleWriter, Optional.empty())
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun show(vm: MakeoverViewModel = viewModel) {
        composeRule.setContent {
            ParlanceTheme {
                MakeoverContent(onBack = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()
    }

    private fun runLiveCheckReportAndDisclaimerFlow() {
        show()

        composeRule.onNodeWithTag(MakeoverTags.EMPTY_STATE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(MakeoverTags.LIMITS_NOTE).performScrollTo()
            .assertTextContains("approximate", substring = true)

        // Type bio with a cliché and contact detail -> live highlighted tips + writing readiness
        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo()
            .performTextInput("Looking for my partner in crime. Email test@example.com")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MakeoverTags.BIO_HIGHLIGHT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(MakeoverTags.BIO_TIPS).performScrollTo()
            .assertTextContains("contact details", substring = true)

        // Photos omitted -> photos and overall honestly say Not enough data
        composeRule.onNodeWithTag(MakeoverTags.SCORE_PHOTOS).performScrollTo()
            .assertTextContains("Not enough data", substring = true)
        composeRule.onNodeWithTag(MakeoverTags.SCORE_WRITING).performScrollTo()
            .assertTextContains("/ 100", substring = true)
        composeRule.onNodeWithTag(MakeoverTags.SCORE_OVERALL).performScrollTo()
            .assertTextContains("Not enough data", substring = true)
        composeRule.onNodeWithTag(MakeoverTags.DISCLAIMER).performScrollTo()
            .assertTextContains("isn't attractiveness", substring = true)
            .assertTextContains("doesn't predict matches", substring = true)
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenLiveTipsAndReadinessReport() = runLiveCheckReportAndDisclaimerFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysLiveTipsAndReadinessReport() = runLiveCheckReportAndDisclaimerFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenLiveTipsAndReadinessReport() = runLiveCheckReportAndDisclaimerFlow()

    @Test
    @Config(qualifiers = INNER)
    fun saveCompareAndDeleteAllFlowWorks() {
        show()

        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo()
            .performTextInput("Looking for my partner in crime. No drama.")
        composeRule.onNodeWithTag(MakeoverTags.ADD_PHOTO).performScrollTo().performClick()
        composeRule.onNodeWithTag(MakeoverTags.ADD_PHOTO).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MakeoverTags.SCORE_OVERALL).performScrollTo()
            .assertTextContains("/ 100", substring = true)

        composeRule.onNodeWithTag(MakeoverTags.SNAPSHOT_LABEL_INPUT).performScrollTo()
            .performTextInput("Draft 1 (TEST DATA)")
        composeRule.onNodeWithTag(MakeoverTags.SAVE_REPORT).performScrollTo().performClick()
        composeRule.waitForIdle()

        // Edit bio to fix cliché and negativity -> Diff card shows Fixed
        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo()
            .performTextReplacement("Trail hikes, baking sourdough, and jazz concerts. Favorite brunch spot?")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MakeoverTags.DIFF_CARD).performScrollTo()
            .assertTextContains("Fixed", substring = true)

        // Delete all confirms and deletes file + Keystore key
        composeRule.onNodeWithTag(MakeoverTags.DELETE_ALL).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MakeoverTags.CONFIRM_DELETE).performClick()
        composeRule.waitForIdle()

        assertTrue(viewModel.snapshots.isEmpty())
        assertFalse(File(folder, MAKEOVER_FILE_NAME).exists())
        assertNull(keystoreKey)
    }

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsTypedBioAndPhotoSummary() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo()
            .performTextInput("Sunday market espresso and coastal runs (TEST DATA).")
        composeRule.onNodeWithTag(MakeoverTags.ADD_PHOTO).performScrollTo().performClick()
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals("Sunday market espresso and coastal runs (TEST DATA).", viewModel.draft.bioText)
        assertEquals(1, viewModel.draft.photoSlots.size)
        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Sunday market espresso and coastal runs (TEST DATA).", substring = true)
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
