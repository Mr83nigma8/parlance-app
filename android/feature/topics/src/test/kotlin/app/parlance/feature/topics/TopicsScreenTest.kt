package app.parlance.feature.topics

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.topics.TopicStage
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.io.File
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Things to talk about screen tests at Galaxy Z Fold8 cover, cover sideways, and inner sizes on
 * Android 17 (Robolectric). TEST DATA throughout.
 */
@OptIn(UnencryptedVaultForTests::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class TopicsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var key: SecretKey? = null
    private lateinit var store: EncryptedTopicsStore
    private lateinit var database: app.parlance.core.vault.UnencryptedTestVault
    private var personId: ConnectionId = ConnectionId("00000000-0000-0000-0000-000000000000")
    private lateinit var viewModel: TopicsViewModel
    private var lastAskText: String? = null
    private var lastAskConnectionId: ConnectionId? = null

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        folder = Files.createTempDirectory("topics-screen-test").toFile()
        store = EncryptedTopicsStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = TOPICS_KEY_PURPOSE,
                keyForWrapping = {
                    key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
                },
                keyForUnwrapping = { key },
            ),
            deleteKey = { key = null },
            io = Dispatchers.Unconfined,
        )
        database = unencryptedVaultForTests(
            context,
            context.getDatabasePath("topics-screen-${UUID.randomUUID()}.db"),
            AndroidSQLiteDriver(),
        )
        personId = runBlocking {
            val id = database.createConnection("Tessa Testwell").id
            database.withConnection(id) { scope ->
                scope.facts.add(FactCategory.INTEREST, "Coffee and hiking", Provenance.USER_ENTERED)
            }
            id
        }
        viewModel = TopicsViewModel(database, store)
        settle { viewModel.loaded }
    }

    @After
    fun tearDown() {
        database.close()
        folder.deleteRecursively()
    }

    private fun settle(until: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!until()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for TopicsScreen" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun show(vm: TopicsViewModel = viewModel) {
        composeRule.setContent {
            ParlanceTheme {
                TopicsContent(
                    onBack = {},
                    onUseInReply = { text, connId ->
                        lastAskText = text
                        lastAskConnectionId = connId
                    },
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun runBrowsePersonUsedAndAskMyWayFlow() {
        show()

        // Starting-points & nothing-sent note is visible
        composeRule.onNodeWithTag(TopicsTags.STARTING_POINTS_NOTE).performScrollTo()
            .assertTextContains("starting points", substring = true)
            .assertTextContains("Nothing is sent", substring = true)

        // Pick Tessa Testwell -> shows whose confirmed interests matched
        composeRule.onNodeWithTag(TopicsTags.personChip(personId)).performScrollTo().performClick()
        settle { !viewModel.loadingPersonInterests && viewModel.matchedInterests.isNotEmpty() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TopicsTags.PERSON_MATCHED_TEXT).performScrollTo()
            .assertTextContains("Tessa Testwell", substring = true)

        val firstPrompt = viewModel.suggestions.first()
        composeRule.onNodeWithTag(TopicsTags.askMyWayButton(firstPrompt.id)).performScrollTo().performClick()
        assertEquals(firstPrompt.text, lastAskText)
        assertEquals(personId, lastAskConnectionId)

        // Save and Mark used -> prompt disappears from suggestions for Tessa
        composeRule.onNodeWithTag(TopicsTags.saveButton(firstPrompt.id)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.isSaved(firstPrompt.id))

        composeRule.onNodeWithTag(TopicsTags.usedButton(firstPrompt.id)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(viewModel.suggestions.any { it.id == firstPrompt.id })
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenBrowsePersonAndAskMyWay() = runBrowsePersonUsedAndAskMyWayFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysBrowsePersonAndAskMyWay() = runBrowsePersonUsedAndAskMyWayFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenBrowsePersonAndAskMyWay() = runBrowsePersonUsedAndAskMyWayFlow()

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsSelectedPersonAndStageFilter() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(TopicsTags.personChip(personId)).performScrollTo().performClick()
        settle { !viewModel.loadingPersonInterests }
        composeRule.onNodeWithTag(TopicsTags.stageChip(TopicStage.FIRST_MESSAGE)).performScrollTo().performClick()
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals(personId, viewModel.selectedPerson?.id)
        assertEquals(TopicStage.FIRST_MESSAGE, viewModel.selectedStage)
        composeRule.onNodeWithTag(TopicsTags.PERSON_MATCHED_TEXT).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun copyPromptMarksClipboardClipAsSensitive() {
        show()
        val firstPrompt = viewModel.suggestions.first()
        composeRule.onNodeWithTag(TopicsTags.copyButton(firstPrompt.id)).performScrollTo().performClick()
        composeRule.waitForIdle()

        val clipboard = RuntimeEnvironment.getApplication().getSystemService(android.content.ClipboardManager::class.java)
        val clip = checkNotNull(clipboard?.primaryClip)
        assertEquals(firstPrompt.text, clip.getItemAt(0).text.toString())
        assertTrue(
            "Copied topic prompts must be marked sensitive on Android 13+",
            clip.description.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true,
        )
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
