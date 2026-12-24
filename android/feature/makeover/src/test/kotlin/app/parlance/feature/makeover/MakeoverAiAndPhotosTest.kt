package app.parlance.feature.makeover

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ProfileSuggestionOption
import app.parlance.core.gateway.ProfileTextKind
import app.parlance.core.gateway.ProfileWriter
import app.parlance.core.gateway.ProfileWritingOutcome
import app.parlance.core.gateway.ProfileWritingRequest
import app.parlance.core.makeover.PhotoCategory
import app.parlance.core.makeover.PhotoGap
import app.parlance.core.makeover.ReadinessStatus
import app.parlance.feature.makeover.di.MakeoverClock
import java.time.LocalDate
import java.util.Optional
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Tests for Gemini wording suggestions (first-request preview, bio + prompt suggestions, clarifying
 * questions when specifics are missing) and connected [ProfilePhotos] in `:feature:makeover`
 * (issue #190) across Galaxy Z Fold8 cover, cover sideways, inner, and fold/unfold. TEST DATA.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MakeoverAiAndPhotosTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = object : MakeoverClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 24)
    }

    private class InMemoryStore : MakeoverStore {
        private var current = StoredMakeoverState()
        override suspend fun load(): StoredMakeoverState = current
        override suspend fun save(state: StoredMakeoverState): Boolean {
            current = state
            return true
        }
        override suspend fun deleteAll(): Boolean {
            current = StoredMakeoverState()
            return true
        }
    }

    private class RecordingProfileWriter(
        private val reply: (ProfileWritingRequest) -> ProfileWritingOutcome,
    ) : ProfileWriter {
        val requests = mutableListOf<ProfileWritingRequest>()
        override suspend fun suggestProfileWording(request: ProfileWritingRequest): ProfileWritingOutcome {
            requests += request
            return reply(request)
        }
    }

    private fun sampleConnectedPhotos(): ProfilePhotos = object : ProfilePhotos {
        override suspend fun currentLineup(): ProfilePhotoLineup = ProfilePhotoLineup(
            slots = listOf(
                ProfilePhotoSummary(
                    slotId = "slot-1",
                    categories = setOf(PhotoCategory.PRIMARY, PhotoCategory.OUTDOORS),
                    craftScore = 88,
                    clearSoloFace = true,
                ),
                ProfilePhotoSummary(
                    slotId = "slot-2",
                    categories = setOf(PhotoCategory.HOBBIES, PhotoCategory.FULL_BODY),
                    craftScore = 82,
                    clearSoloFace = true,
                ),
            ),
            missing = setOf(PhotoGap.SOCIAL),
        )
    }

    private fun runPreviewSuggestionsQuestionsAndPhotosFlow() {
        val writer = RecordingProfileWriter { req ->
            if (req.kind == ProfileTextKind.BIO) {
                ProfileWritingOutcome.Suggested(
                    options = listOf(
                        ProfileSuggestionOption(
                            text = "Weekend trail runner and pour-over coffee fan — tell me your go-to local café.",
                            why = "Specific and invites an easy reply.",
                        ),
                    ),
                    questions = emptyList(),
                )
            } else {
                ProfileWritingOutcome.Suggested(
                    options = emptyList(),
                    questions = listOf("Which trail or trip was your favorite recently?"),
                )
            }
        }
        val vm = MakeoverViewModel(
            store = InMemoryStore(),
            clock = clock,
            writer = writer,
            profilePhotos = Optional.of(sampleConnectedPhotos()),
        )

        composeRule.setContent {
            ParlanceTheme {
                MakeoverContent(onBack = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()

        // Connected ProfilePhotos replaces the manual Add photo slot form and scores photos automatically
        composeRule.onNodeWithTag(MakeoverWordingTags.CONNECTED_PHOTOS_CARD).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(MakeoverTags.ADD_PHOTO).assertDoesNotExist()
        assertEquals(ReadinessStatus.SCORED, vm.evaluation.report.photos.status)

        // Type bio -> tap Suggest better wording -> preview MUST show first, and 0 requests sent yet
        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo()
            .performTextInput("TEST DATA: I like running and coffee.")
        composeRule.onNodeWithTag(MakeoverWordingTags.BIO_SUGGEST_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(0, writer.requests.size)
        composeRule.onNodeWithTag(MakeoverWordingTags.PREVIEW_CARD).performScrollTo().assertIsDisplayed()

        // Cancel preview -> still 0 requests sent
        composeRule.onNodeWithTag(MakeoverWordingTags.PREVIEW_CANCEL).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, writer.requests.size)
        composeRule.onNodeWithTag(MakeoverWordingTags.PREVIEW_CARD).assertDoesNotExist()

        // Re-open preview and confirm Send -> 1 request sent, option shown, Use applies it live
        composeRule.onNodeWithTag(MakeoverWordingTags.BIO_SUGGEST_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(MakeoverWordingTags.PREVIEW_SEND).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, writer.requests.size)
        composeRule.onNodeWithTag(MakeoverWordingTags.resultCard("bio")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(MakeoverWordingTags.optionUseButton("bio", 0)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(vm.draft.bioText.contains("pour-over coffee"))

        // Add prompt with vague answer -> returns clarifying question without inventing facts
        composeRule.onNodeWithTag(MakeoverTags.ADD_PROMPT).performScrollTo().performClick()
        composeRule.onNodeWithTag(MakeoverTags.promptQuestion(0)).performScrollTo().performTextInput("Simple pleasures")
        composeRule.onNodeWithTag(MakeoverTags.promptAnswer(0)).performScrollTo().performTextInput("TEST DATA: Good vibes.")
        composeRule.onNodeWithTag(MakeoverWordingTags.promptSuggestButton(0)).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(2, writer.requests.size)
        composeRule.onNodeWithTag(MakeoverWordingTags.questionsBox("prompt_0")).performScrollTo().assertIsDisplayed()
        assertFalse(vm.toString().contains("pour-over"))
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenWordingSuggestionsAndConnectedPhotos() = runPreviewSuggestionsQuestionsAndPhotosFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysWordingSuggestionsAndConnectedPhotos() = runPreviewSuggestionsQuestionsAndPhotosFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenWordingSuggestionsAndConnectedPhotos() = runPreviewSuggestionsQuestionsAndPhotosFlow()

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsWordingSuggestionsAndUnboundPhotosKeepsManualForm() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        val writer = RecordingProfileWriter {
            ProfileWritingOutcome.Suggested(
                options = listOf(
                    ProfileSuggestionOption("Clear, specific bio rewrite (TEST DATA).", "Short and warm."),
                ),
                questions = emptyList(),
            )
        }
        val vm = MakeoverViewModel(
            store = InMemoryStore(),
            clock = clock,
            writer = writer,
            profilePhotos = Optional.empty(),
        )
        composeRule.setContent {
            ParlanceTheme {
                MakeoverContent(onBack = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()

        // Without ProfilePhotos bound, the manual Add photo slot form stays available
        composeRule.onNodeWithTag(MakeoverTags.ADD_PHOTO).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(MakeoverWordingTags.CONNECTED_PHOTOS_CARD).assertDoesNotExist()

        composeRule.onNodeWithTag(MakeoverTags.BIO_INPUT).performScrollTo().performTextInput("TEST DATA: Weekend baker.")
        composeRule.onNodeWithTag(MakeoverWordingTags.BIO_SUGGEST_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(MakeoverWordingTags.PREVIEW_SEND).performScrollTo().performClick()
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MakeoverWordingTags.resultCard("bio")).performScrollTo()
            .assert(hasAnyDescendant(hasText("Clear, specific bio rewrite", substring = true)))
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
