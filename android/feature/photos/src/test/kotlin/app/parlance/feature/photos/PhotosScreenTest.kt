package app.parlance.feature.photos

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PhotoRatingOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The photos screen at the Galaxy Z Fold8's sizes, on Android 17 with Robolectric. Pictures are generated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotosScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var world: PhotosTestWorld
    private lateinit var model: PhotosViewModel
    private var settingsOpened = 0
    private var left = 0

    @Before
    fun setUp() {
        world = PhotosTestWorld()
    }

    private fun show(photos: Int = 3) {
        model = world.viewModel()
        composeRule.setContent {
            ParlanceTheme { PhotosScreen(onBack = { left++ }, onOpenSettings = { settingsOpened++ }, viewModel = model) }
        }
        composeRule.runOnIdle { if (photos > 0) model.add(EVERYDAY, List(photos) { world.photo(it) }) }
        composeRule.waitForIdle()
    }

    private fun scrollTo(tag: String) = composeRule.onNodeWithTag(PhotosTags.GRID).performScrollToNode(hasTestTag(tag))

    private fun tap(tag: String) = composeRule.onNodeWithTag(tag).performClick()

    private fun openTab(tab: PhotosTab) = tap(PhotosTags.tab(tab))

    /** Everything each part needs can be reached at this size. */
    private fun checkEveryPart(besideTheLibrary: Boolean) {
        show()
        scrollTo(PhotosTags.addTo(EVERYDAY_PLACE))
        composeRule.onNodeWithTag(PhotosTags.addTo(EVERYDAY_PLACE)).assertIsDisplayed().assertIsEnabled()
        scrollTo(PhotosTags.photo(EVERYDAY_PLACE, 0))
        tap(PhotosTags.photo(EVERYDAY_PLACE, 0))
        composeRule.onNodeWithTag(PhotosTags.DETAIL).assertIsDisplayed()
        if (besideTheLibrary) {
            composeRule.onNodeWithTag(PhotosTags.GRID).assertIsDisplayed()
        } else {
            composeRule.onNodeWithTag(PhotosTags.GRID).assertDoesNotExist()
        }
        composeRule.onNodeWithTag(PhotosTags.FAVORITE).performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(model.data.library.photos(EVERYDAY)[0].favorite) }
        composeRule.onNodeWithTag(PhotosTags.REMOVE).performScrollTo().performClick()
        composeRule.onNodeWithText("Photo removed").assertIsDisplayed()
        tap(PhotosTags.UNDO)
        composeRule.runOnIdle { assertEquals(3, model.idsIn(EVERYDAY).size) }

        openTab(PhotosTab.CHECK)
        scrollTo(PhotosTags.CHOOSE_TO_CHECK)
        composeRule.runOnIdle { model.onPickedToCheck(List(4) { world.photo(30 + it) }) }
        scrollTo(PhotosTags.candidate(3))
        composeRule.onNodeWithTag(PhotosTags.candidate(3)).assertIsOn()

        openTab(PhotosTab.RATINGS)
        scrollTo(PhotosTags.rate(2))
        tap(PhotosTags.rate(2))
        composeRule.onNodeWithTag(PhotosTags.rate(2)).assertIsOn()
        composeRule.runOnIdle { assertEquals(1, model.toRate.size) }

        openTab(PhotosTab.LINEUP)
        scrollTo(PhotosTags.slot(2))
        composeRule.onNodeWithTag(PhotosTags.slot(2)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreen() = checkEveryPart(besideTheLibrary = false)

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverScreenSideways() = checkEveryPart(besideTheLibrary = true)

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() = checkEveryPart(besideTheLibrary = true)

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsTheOpenPhotoAndTheTicks() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()
        composeRule.runOnIdle { model.onTickUnrated() }
        scrollTo(PhotosTags.photo(EVERYDAY_PLACE, 1))
        tap(PhotosTags.photo(EVERYDAY_PLACE, 1))
        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PhotosTags.DETAIL).assertIsDisplayed()
        composeRule.onNodeWithTag(PhotosTags.GRID).assertIsDisplayed()
        openTab(PhotosTab.RATINGS)
        composeRule.onNodeWithText("Rate 3 photos").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun ratingShowsItsCostFirstAndThenTheScores() {
        show()
        openTab(PhotosTab.RATINGS)
        composeRule.onNodeWithTag(PhotosTags.RATE).assertIsNotEnabled()
        tap(PhotosTags.TICK_UNRATED)
        composeRule.onNodeWithText("This uses 1 Gemini request. You have 50 left today.").assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(world.sent.isEmpty()) }
        tap(PhotosTags.RATE)
        composeRule.onNodeWithText("Rated 3 photos.").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, world.sent.size) }
    }

    @Test
    @Config(qualifiers = COVER)
    fun aMissingKeyLeadsToSettings() {
        world.answer = { PhotoRatingOutcome.Failed(GeminiProblem.NoKey) }
        show()
        openTab(PhotosTab.RATINGS)
        tap(PhotosTags.TICK_UNRATED)
        tap(PhotosTags.RATE)
        composeRule.onNodeWithText("Add your Gemini API key in Settings first.").assertIsDisplayed()
        tap(PhotosTags.OPEN_SETTINGS)
        composeRule.runOnIdle { assertEquals(1, settingsOpened) }
    }

    @Test
    @Config(qualifiers = COVER)
    fun aSlotCanBeGivenAnotherPhoto() {
        show()
        openTab(PhotosTab.LINEUP)
        scrollTo(PhotosTags.slot(0))
        composeRule.onNodeWithTag(PhotosTags.change(0)).performScrollTo().performClick()
        composeRule.onNodeWithText("Choose photo 1").assertIsDisplayed()
        scrollTo(PhotosTags.choice(2))
        tap(PhotosTags.choice(2))
        composeRule.runOnIdle { assertEquals(model.idsIn(EVERYDAY)[2], model.data.library.primaryId) }
        scrollTo(PhotosTags.slot(0))
        composeRule.onNodeWithText("Your main photo.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun aCategoryCanBeNamedAndBackLeaves() {
        show(photos = 0)
        scrollTo(PhotosTags.NEW_CATEGORY)
        tap(PhotosTags.NEW_CATEGORY)
        composeRule.onNodeWithTag(PhotosTags.NEW_CATEGORY_NAME).performTextInput("Kite days")
        tap(PhotosTags.NEW_CATEGORY_SAVE)
        composeRule.runOnIdle { assertEquals("Kite days", model.data.library.categories.last().name) }
        openTab(PhotosTab.CHECK)
        tap(PhotosTags.BACK)
        composeRule.runOnIdle { assertEquals(PhotosTab.LIBRARY to 0, model.tab to left) }
        tap(PhotosTags.BACK)
        composeRule.runOnIdle { assertEquals(1, left) }
    }

    @Test @Config(qualifiers = COVER) fun scanProgressCover() = checkProgress()
    @Test @Config(qualifiers = COVER_SIDEWAYS) fun scanProgressSideways() = checkProgress()
    @Test @Config(qualifiers = INNER) fun scanProgressInner() = checkProgress()

    private fun checkProgress() {
        var cancelled = false
        val work = androidx.compose.runtime.mutableStateOf(Work(WorkKind.SCANNING, 3, 1000))
        composeRule.setContent {
            ParlanceTheme { WorkProgress(work.value) { cancelled = true } }
        }
        composeRule.onNodeWithText("Scanning · 997 photos left").assertIsDisplayed()
        composeRule.runOnIdle { work.value = Work(WorkKind.SCANNING, 900, 1000, 85L) }
        composeRule.onNodeWithText("Scanning · 100 photos left · about 2 min").assertIsDisplayed()
        composeRule.runOnIdle { work.value = Work(WorkKind.SCANNING, 999, 1000, 1L) }
        composeRule.onNodeWithText("Scanning · 1 photo left · about 1 sec").assertIsDisplayed()
        composeRule.onNodeWithTag(PhotosTags.CANCEL).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertTrue(cancelled) }
    }

    @Test
    @Config(qualifiers = COVER)
    fun scanningThePhoneShowsWhatItFound() {
        world.faces = 1
        world.onPhone = List(3) { world.phonePhoto(it) }
        show(photos = 0)
        openTab(PhotosTab.CHECK)
        scrollTo(PhotosTags.SCAN)
        tap(PhotosTags.SCAN)
        composeRule.onNodeWithText("Scanned 3 photos.").assertIsDisplayed()
        scrollTo(PhotosTags.candidate(2))
        composeRule.onNodeWithTag(PhotosTags.candidate(2)).assertIsOn()

        world.phoneAccess = PhoneAccess.SOME
        composeRule.runOnIdle { model.onScan() }
        composeRule.onNodeWithTag(PhotosTags.PHOTO_ACCESS).assertIsDisplayed()
    }

    /** MainActivity's manifest entry handles these changes itself, so the test's activity must too. */
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val EVERYDAY_PLACE = 1
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
