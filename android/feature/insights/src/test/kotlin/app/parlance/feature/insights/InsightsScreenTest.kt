package app.parlance.feature.insights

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
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.insights.Metric
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.feature.insights.di.InsightsClock
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
 * X Insights screen tests at the Galaxy Z Fold8's cover, cover sideways, and inner sizes on
 * Android 17 (Robolectric). TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class InsightsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var keystoreKey: SecretKey? = null
    private lateinit var store: EncryptedInsightsStore
    private lateinit var viewModel: InsightsViewModel
    private var backCount = 0

    private val fixedClock = object : InsightsClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 20)
    }

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("insights-screen-test").toFile()
        store = EncryptedInsightsStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = INSIGHTS_KEY_PURPOSE,
                keyForWrapping = {
                    keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                        .also { keystoreKey = it }
                },
                keyForUnwrapping = { keystoreKey },
            ),
            deleteKey = { keystoreKey = null },
            io = Dispatchers.Unconfined,
        )
        viewModel = InsightsViewModel(store, fixedClock)
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun show(vm: InsightsViewModel = viewModel) {
        composeRule.setContent {
            ParlanceTheme {
                InsightsContent(onBack = { backCount++ }, viewModel = vm)
            }
        }
        composeRule.waitForIdle()
    }

    private fun runEmptyStateAddVersionAndReportFlow() {
        show()

        // Empty state with two-sentence guidance
        composeRule.onNodeWithTag(InsightsTags.EMPTY_STATE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(InsightsTags.EMPTY_ADD_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()

        // TEST DATA. Confirm the default start and keep the end open.
        composeRule.onNodeWithTag(InsightsTags.VERSION_NAME_INPUT).performScrollTo()
            .performTextInput("Coastal sunset lead (TEST DATA)")
        composeRule.onNodeWithTag(InsightsTags.periodStartInput(0)).performScrollTo().performClick()
        composeRule.onNodeWithTag("picker_ok").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(InsightsTags.periodEndInput(0)).performScrollTo().performClick()
        composeRule.onNodeWithTag("picker_cancel").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(InsightsTags.periodSourceChip(0, StoredProvenance.ACTUAL))
            .performScrollTo().performClick()
        composeRule.onNodeWithTag(InsightsTags.VERSION_SAVE).performScrollTo().performClick()
        composeRule.waitForIdle()

        val versionId = viewModel.versions.single().id
        composeRule.onNodeWithTag(InsightsTags.versionAddResultsButton(versionId))
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        // Add results labeled Reported by you
        composeRule.onNodeWithTag(InsightsTags.resultSourceChip(StoredProvenance.USER_REPORTED))
            .performScrollTo().performClick()
        composeRule.onNodeWithTag(InsightsTags.resultMetricInput(StoredMetric.MATCHES))
            .performScrollTo().performTextInput("15")
        composeRule.onNodeWithTag(InsightsTags.resultMetricInput(StoredMetric.REPLIES))
            .performScrollTo().performTextInput("20")
        composeRule.onNodeWithTag(InsightsTags.resultMetricInput(StoredMetric.MESSAGES_SENT))
            .performScrollTo().performTextInput("40")
        composeRule.onNodeWithTag(InsightsTags.RESULT_SAVE).performScrollTo().performClick()
        composeRule.waitForIdle()

        // Report shows per-day rate, reply rate with 95% Wilson range, and provenance
        composeRule.onNodeWithTag(InsightsTags.REPORT_CARD).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(InsightsTags.REPLY_RATE_TEXT).performScrollTo()
            .assertTextContains("95% range", substring = true)
        composeRule.onNodeWithTag(InsightsTags.metricRow(Metric.MATCHES)).performScrollTo()
            .assertTextContains("Reported by you", substring = true)
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenEmptyAddVersionAndReport() = runEmptyStateAddVersionAndReportFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysEmptyAddVersionAndReport() = runEmptyStateAddVersionAndReportFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenEmptyAddVersionAndReport() = runEmptyStateAddVersionAndReportFlow()

    @Test
    @Config(qualifiers = INNER)
    fun compareTwoVersionsShowsVerdictReasonAdviceSourcesAndCaveat() {
        val state = StoredInsightsState(
            versions = listOf(
                StoredVersion(
                    id = "v-old",
                    kind = StoredAssetKind.PHOTO_SET,
                    label = "Studio portrait set (TEST DATA)",
                    platform = "Hinge",
                    createdDate = "2026-11-01",
                    livePeriods = listOf(StoredLivePeriod("p1", "2026-11-01", "2026-11-10", StoredProvenance.ACTUAL)),
                ),
                StoredVersion(
                    id = "v-new",
                    kind = StoredAssetKind.PHOTO_SET,
                    label = "Trail candid set (TEST DATA)",
                    platform = "Hinge",
                    createdDate = "2026-11-11",
                    livePeriods = listOf(StoredLivePeriod("p2", "2026-11-11", "2026-11-20", StoredProvenance.USER_REPORTED)),
                ),
            ),
            results = listOf(
                StoredResultEntry(
                    id = "r1",
                    versionId = "v-old",
                    fromDate = "2026-11-01",
                    untilDate = "2026-11-10",
                    source = StoredProvenance.USER_REPORTED,
                    counts = mapOf(StoredMetric.MATCHES to 10L),
                ),
                StoredResultEntry(
                    id = "r2",
                    versionId = "v-new",
                    fromDate = "2026-11-11",
                    untilDate = "2026-11-20",
                    source = StoredProvenance.ESTIMATED,
                    counts = mapOf(StoredMetric.MATCHES to 40L),
                ),
            ),
        )
        runBlocking { store.save(state) }
        val loadedVm = InsightsViewModel(store, fixedClock)
        show(loadedVm)

        composeRule.onNodeWithTag(InsightsTags.COMPARE_VERDICT).performScrollTo()
            .assertTextContains("Better")
        composeRule.onNodeWithTag(InsightsTags.COMPARE_REASON).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(InsightsTags.COMPARE_ADVICE).performScrollTo()
            .assertTextContains("Keep the candidate version", substring = true)
        composeRule.onNodeWithTag(InsightsTags.COMPARE_SOURCES).performScrollTo()
            .assertTextContains("Mixed sources", substring = true)
        composeRule.onNodeWithTag(InsightsTags.COMPARE_CAVEAT).performScrollTo()
            .assertTextContains("another cause", substring = true)
            .assertTextContains("never promises more matches", substring = true)
    }

    @Test
    @Config(qualifiers = INNER)
    fun deleteConfirmationAndDeleteAllRemoveFileAndKey() {
        val state = StoredInsightsState(
            versions = listOf(
                StoredVersion(
                    id = "v-del",
                    kind = StoredAssetKind.BIO,
                    label = "Short bio draft (TEST DATA)",
                    platform = "Tinder",
                    createdDate = "2026-12-01",
                    livePeriods = listOf(StoredLivePeriod("p1", "2026-12-01", "2026-12-10")),
                ),
            ),
        )
        runBlocking { store.save(state) }
        val loadedVm = InsightsViewModel(store, fixedClock)
        show(loadedVm)

        // Cancel delete keeps version
        composeRule.onNodeWithTag(InsightsTags.versionDeleteButton("v-del")).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(InsightsTags.CANCEL_DELETE_BUTTON).performClick()
        composeRule.waitForIdle()
        assertEquals(1, loadedVm.versions.size)

        // Delete all confirms and removes both encrypted file and Keystore key
        composeRule.onNodeWithTag(InsightsTags.DELETE_ALL).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(InsightsTags.CONFIRM_DELETE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertTrue(loadedVm.versions.isEmpty())
        assertFalse(File(folder, INSIGHTS_FILE_NAME).exists())
        assertNull(keystoreKey)
        composeRule.onNodeWithTag(InsightsTags.EMPTY_STATE).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsTypedDraftAndSelectionIntact() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(InsightsTags.EMPTY_ADD_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(InsightsTags.VERSION_NAME_INPUT).performScrollTo()
            .performTextInput("Evening prompt test (TEST DATA)")
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals("Evening prompt test (TEST DATA)", viewModel.versionDraft?.label)
        composeRule.onNodeWithTag(InsightsTags.VERSION_NAME_INPUT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Evening prompt test (TEST DATA)").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun unreadableEncryptedFileShowsRecoveryBannerWithoutOverwriting() {
        val encryptedFile = File(folder, INSIGHTS_FILE_NAME)
        encryptedFile.writeBytes(byteArrayOf(1, 4, 9, 9, 9, 9, 8, 8))
        val unreadableVm = InsightsViewModel(store, fixedClock)
        show(unreadableVm)

        composeRule.onNodeWithTag(InsightsTags.UNREADABLE_BANNER).assertIsDisplayed()
        assertTrue(encryptedFile.exists())

        composeRule.onNodeWithTag(InsightsTags.UNREADABLE_RESET).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(InsightsTags.CONFIRM_DELETE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertFalse(unreadableVm.storageUnreadable)
        assertFalse(encryptedFile.exists())
        composeRule.onNodeWithTag(InsightsTags.EMPTY_STATE).performScrollTo().assertIsDisplayed()
    }

    /** MainActivity's manifest entry handles fold/unfold changes itself, so the test host must too. */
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
