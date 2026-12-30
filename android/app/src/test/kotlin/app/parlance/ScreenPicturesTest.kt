package app.parlance

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.gateway.ChatGptWriter
import app.parlance.core.gateway.GeminiService
import app.parlance.core.gateway.PhotoRater
import app.parlance.core.gateway.PhotoRating
import app.parlance.core.gateway.PhotoRatingOutcome
import app.parlance.core.gateway.PhotoRatingRequest
import app.parlance.core.gateway.PreparedReplyRequest
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.WriterChoice
import app.parlance.di.GeminiModule
import app.parlance.di.quickReminder
import app.parlance.feature.assist.di.AssistDependencies
import app.parlance.feature.photos.PhoneAccess
import app.parlance.feature.photos.PhonePhoto
import app.parlance.feature.photos.PhonePhotos
import app.parlance.feature.photos.PhotosTags
import app.parlance.feature.photos.di.PhotosModule
import app.parlance.feature.reply.ReplyScreenTags
import app.parlance.feature.settings.SettingsScreenTags
import app.parlance.feature.welcome.WelcomeScreenTags
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver

/** TEST DATA. Returns invented reply ideas without touching Gemini or any API key. */
@Implements(GeminiModule::class, isInAndroidSdk = false)
class PicturesGeminiModule {
    @Implementation
    @Suppress("UNUSED_PARAMETER")
    fun provideReplyRepository(service: GeminiService, chatGpt: ChatGptWriter, choice: WriterChoice): ReplyRepository =
        object : ReplyRepository {
            override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome =
                ReplyOutcome.Suggestions(
                    suggestions = listOf(
                        ReplySuggestion(
                            text = "TEST DATA Saturday afternoon works great — want to try that new coffee spot?",
                            why = "Accepts clearly and suggests a simple plan.",
                        ),
                        ReplySuggestion(
                            text = "TEST DATA I'm free after 2 on Saturday. What kind of mood are you in?",
                            why = "Gives a concrete time window and keeps it open.",
                        ),
                        ReplySuggestion(
                            text = "TEST DATA Saturday sounds good! Tacos or a walk by the park?",
                            why = "Offers two easy, low-pressure options.",
                        ),
                    ),
                )
        }
}

/** TEST DATA. Supplies one synthetic photo and an invented rating without touching the phone gallery or Gemini. */
@Implements(PhotosModule::class, isInAndroidSdk = false)
class PicturesPhotosModule {
    @Implementation
    fun providePhotoRater(@Suppress("UNUSED_PARAMETER") service: GeminiService): PhotoRater =
        object : PhotoRater {
            override suspend fun ratePhotos(request: PhotoRatingRequest): PhotoRatingOutcome =
                PhotoRatingOutcome.Rated(
                    ratings = listOf(
                        PhotoRating(
                            photo = 0,
                            clearFace = 8,
                            lighting = 9,
                            composition = 8,
                            authenticity = 9,
                            fitsCategory = 8,
                        ),
                    ),
                )
        }

    @Implementation
    fun providePhonePhotos(@Suppress("UNUSED_PARAMETER") context: Context): PhonePhotos =
        object : PhonePhotos {
            override fun access(): PhoneAccess = PhoneAccess.ALL
            override suspend fun list(): List<PhonePhoto> = listOf(
                PhonePhoto(
                    photo = ScreenPicturesTest.SAMPLE_PHOTO_URI,
                    key = "test-sample:1",
                    atMillis = 1_700_000_000_000L,
                ),
            )
        }
}

/**
 * TEST DATA. Draws every screen reachable from Home, plus Settings, Recording, and the five
 * filled-in states (reply ideas, person page, dashboard reminders, rated photo, chat check
 * warnings) at all three Galaxy Z Fold8 sizes with Android in light mode (`notnight`).
 *
 * Checks that every screen stays black/obsidian and has no large warm dark brown-looking area
 * outside photos.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [37],
    shadows = [
        JourneyVaultModule::class,
        JourneyKeystore::class,
        PicturesGeminiModule::class,
        PicturesPhotosModule::class,
    ],
    instrumentedPackages = [
        "app.parlance.core.vault.di",
        "app.parlance.core.security",
        "app.parlance.di",
        "app.parlance.feature.photos.di",
    ],
)
class ScreenPicturesTest {

    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp-notnight-xhdpi")
    fun cover() = captureAll("cover")

    @Test
    @Config(qualifiers = "w751dp-h475dp-notnight-xhdpi")
    fun sideways() = captureAll("sideways")

    @Test
    @Config(qualifiers = "w739dp-h979dp-notnight-xhdpi")
    fun inner() = captureAll("inner")

    private fun captureAll(size: String) {
        val context = ui.activity.applicationContext
        val sampleFile = writeSamplePhotoJpeg(context)
        try {
            registerSamplePhotoProvider(context, sampleFile)
            captureScreens(size)
        } finally {
            sampleFile.delete()
        }
    }

    private fun captureScreens(size: String) {
        val version = "Version " + BuildConfig.VERSION_NAME
        await(hasText(version))

        // 01: Home
        draw("$size-01-home")

        // 02: Reply ideas (empty), 03: Recording, 24: Reply ideas (filled)
        openHome("Get reply ideas")
        await(hasTestTag(ReplyScreenTags.CONVERSATION))
        draw("$size-02-reply")

        tap(hasTestTag(ReplyScreenTags.ADD_RECORDING))
        await(hasTestTag("recording_choose"))
        draw("$size-03-recording")
        backOnce()
        await(hasTestTag(ReplyScreenTags.CONVERSATION))

        // 31: pictures the bubble took, ready to check
        takePicturesLikeTheBubble()
        tap(hasTestTag(ReplyScreenTags.ADD_RECORDING))
        await(hasTestTag("recording_first_messages"))
        draw("$size-31-state-check-pictures")
        backOnce()
        await(hasTestTag(ReplyScreenTags.CONVERSATION))

        ui.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .performScrollTo()
            .performTextInput("Them: TEST DATA Free Saturday afternoon?")
        tap(hasTestTag(ReplyScreenTags.GET_IDEAS))
        await(hasTestTag(ReplyScreenTags.suggestion(0)))
        scrollToIfNeeded(hasTestTag(ReplyScreenTags.suggestion(0)))
        draw("$size-24-state-reply-ideas")

        // 32: Spice turned up
        tap(hasTestTag(ReplyScreenTags.spice(ReplySpice.HOT)))
        scrollToIfNeeded(hasTestTag(ReplyScreenTags.SPICE_NOTE))
        draw("$size-32-state-spice")

        // 29: first messages from a profile
        tap(hasTestTag(ReplyScreenTags.CLEAR))
        ui.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .performScrollTo()
            .performTextInput("TEST DATA Weekend potter, weekday architect\nTEST DATA Ask me about my llama\nTEST DATA Looking for a climbing partner")
        tap(hasTestTag(ReplyScreenTags.TEXT_IS_PROFILE))
        await(hasTestTag(ReplyScreenTags.PROFILE))
        scrollToIfNeeded(hasTestTag(ReplyScreenTags.PROFILE))
        draw("$size-29-state-first-message")
        backToHome(version)

        // 33: a chat the bubble read: its ideas come first, with the chat folded away
        offerAChatTheBubbleRead()
        openHome("Get reply ideas")
        await(hasTestTag(ReplyScreenTags.suggestion(0)))
        draw("$size-33-state-ideas-first")
        backToHome(version)

        // 04: People (empty), 25: Person page (filled)
        openHome("People")
        await(hasTestTag("people_add_person"))
        draw("$size-04-people")

        tap(hasTestTag("people_add_person"))
        await(hasTestTag("people_add_name"))
        ui.onNodeWithTag("people_add_name").performScrollTo().performTextInput("TEST DATA Rowan Vale")
        tap(hasTestTag("people_add_confirm"))
        await(hasTestTag("people_person_name"))
        draw("$size-25-state-person-page")
        backToHome(version)

        // 05: Settings
        ui.onNodeWithTag(SettingsScreenTags.OPEN).performClick()
        await(hasTestTag(SettingsScreenTags.KEY_STATUS))
        draw("$size-05-settings")
        backToHome(version)

        // 06: Chat check (empty), 26: Chat check (with warnings)
        openHome("Chat check")
        await(hasText("Paste"))
        draw("$size-06-chatcheck")

        val clipboard = checkNotNull(ui.activity.getSystemService(ClipboardManager::class.java))
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                "TEST DATA",
                "Me: TEST DATA Hey\nThem: TEST DATA Please send me the verification code now.",
            ),
        )
        tap(hasText("Paste"))
        ui.waitUntil(timeoutMillis = 10_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodesWithText(CHAT_CHECK_WARNING).fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithTag("check_jump").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithTag("check_jump").fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithTag("check_jump").performClick()
        }
        await(hasText(CHAT_CHECK_WARNING))
        scrollToIfNeeded(hasText(CHAT_CHECK_WARNING))
        draw("$size-26-state-chatcheck-warnings")
        backToHome(version)

        // 07..09
        captureSimpleHomeScreen(size, "07-voice", "Your style")
        captureSimpleHomeScreen(size, "07-aboutyou", "About you")
        captureSimpleHomeScreen(size, "08-topics", "Things to talk about")
        captureSimpleHomeScreen(size, "09-keepintouch", "Keep in touch")

        // 10: Dashboard (empty), 27: Dashboard (with reminders)
        openHome("Dashboard")
        await(hasText("Dashboard"))
        draw("$size-10-dashboard")
        backToHome(version)

        val now = System.currentTimeMillis()
        runBlocking {
            val reminders = ui.activity.quickReminder()
            reminders.add("TEST DATA Pick up coffee beans", now + 4 * 3_600_000L)
            reminders.add("TEST DATA Confirm dinner spot", now + 26 * 3_600_000L)
        }

        // 34: What's new. 30: Home, with what's coming up, which is read again each time Home shows.
        openHome("Help")
        await(hasText("Help"))
        tap(hasText("What's new"))
        await(hasText("Rewrites that get them"))
        draw("$size-34-state-whats-new")
        backOnce()
        await(hasText("Search help"))
        backToHome(version)
        await(hasTestTag(WelcomeScreenTags.COMING_UP))
        scrollToIfNeeded(hasTestTag(WelcomeScreenTags.COMING_UP))
        draw("$size-30-state-home")

        openHome("Dashboard")
        await(hasText("TEST DATA Pick up coffee beans", substring = true))
        scrollToIfNeeded(hasText("TEST DATA Pick up coffee beans", substring = true))
        draw("$size-27-state-dashboard-reminders")
        backToHome(version)

        // 11..13
        captureSimpleHomeScreen(size, "11-dates", "Date ideas")
        captureSimpleHomeScreen(size, "12-planfinder", "Plan finder")
        captureSimpleHomeScreen(size, "13-safedate", "Safe date")

        // 14: Photos (empty), 28: Photos (rated photo)
        openHome("Photos")
        await(hasTestTag(PhotosTags.GRID))
        draw("$size-14-photos")

        tap(hasTestTag("photos_tab_CHECK"))
        await(hasTestTag(PhotosTags.SCAN))
        tap(hasTestTag(PhotosTags.SCAN))
        awaitInGrid(PhotosTags.candidate(0))
        scrollToInGrid(PhotosTags.ADD_CHOSEN)
        tap(hasTestTag(PhotosTags.ADD_CHOSEN))
        await(hasTestTag(PhotosTags.menuCategory(0)))
        tap(hasTestTag(PhotosTags.menuCategory(0)))
        await(hasTestTag(PhotosTags.NOTICE))

        tap(hasTestTag("photos_tab_RATINGS"))
        awaitInGrid(PhotosTags.rate(0))
        scrollToInGrid(PhotosTags.TICK_UNRATED)
        tap(hasTestTag(PhotosTags.TICK_UNRATED))
        scrollToInGrid(PhotosTags.RATE)
        tap(hasTestTag(PhotosTags.RATE))
        await(hasText("out of 10", substring = true))
        scrollToInGrid(PhotosTags.rate(0))

        val density = ui.activity.resources.displayMetrics.density
        val cardBounds = ui.onNodeWithTag(PhotosTags.rate(0)).fetchSemanticsNode().boundsInRoot
        val padPx = (12f * density).roundToInt()
        val thumbPx = (96f * density).roundToInt()
        val photoLeft = cardBounds.left.roundToInt() + padPx
        val photoTop = cardBounds.top.roundToInt() + padPx
        val photoRect = Rect(photoLeft, photoTop, photoLeft + thumbPx, photoTop + thumbPx)
        draw("$size-28-state-rated-photo", excludePhotos = listOf(photoRect))
        backToHome(version)

        // 15..23
        captureSimpleHomeScreen(size, "15-studio", "Photo editor")
        captureSimpleHomeScreen(size, "16-pose", "Camera")
        captureSimpleHomeScreen(size, "17-faceoff", "Photo face-off")
        captureSimpleHomeScreen(size, "18-makeover", "Profile makeover")
        captureSimpleHomeScreen(size, "19-insights", "What works")
        captureSimpleHomeScreen(size, "20-setup", "Setup")
        captureSimpleHomeScreen(size, "21-keyboardrules", "Keyboard rules")
        captureSimpleHomeScreen(size, "22-backup", "Backup")
        captureSimpleHomeScreen(size, "23-help", "Help")
    }

    /** TEST DATA. A made-up profile page, pictured as he'd scroll through it. */
    private fun takePicturesLikeTheBubble() {
        val page = Bitmap.createBitmap(540, 3_600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        canvas.drawColor(Color.rgb(24, 24, 24))
        val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(225, 225, 225)
            textSize = 28f
        }
        for (line in 0 until 72) {
            canvas.drawText("TEST DATA $line " + "weekend pottery, salsa".take(4 + line * 7 % 19), 30f, 50f * line + 40f, words)
        }
        val stack = EntryPointAccessors.fromApplication(ui.activity.applicationContext, AssistDependencies::class.java)
            .screenPictures().begin(ChatSource("com.android.chrome", site = "example.com"))
        for (at in 0..2_400 step 300) {
            val screen = Bitmap.createBitmap(540, 1_200, Bitmap.Config.ARGB_8888)
            Canvas(screen).drawBitmap(page, 0f, -at.toFloat(), null)
            stack.add(screen)
        }
        check(stack.finish()) { "There should be pictures to check" }
    }

    private fun offerAChatTheBubbleRead() {
        val messages = listOf(
            CapturedSender.THEM to "TEST DATA Your profile says you make the best chili in town. Bold claim.",
            CapturedSender.ME to "TEST DATA I have a ribbon. It's from my own kitchen, but still.",
            CapturedSender.THEM to "TEST DATA So when do I get to judge it for myself?",
        ).map { (sender, text) -> CapturedMessage(text, sender) }
        EntryPointAccessors.fromApplication(ui.activity, AssistDependencies::class.java).conversationHandoff().offer(
            CapturedConversation(
                messages,
                CaptureMethod.RECORDING,
                source = ChatSource("com.android.chrome", "sdc.com", "Chrome"),
                person = "TestCanyon42",
            ),
        )
    }

    private fun captureSimpleHomeScreen(size: String, fileSuffix: String, label: String) {
        val version = "Version " + BuildConfig.VERSION_NAME
        openHome(label)
        draw("$size-$fileSuffix")
        backToHome(version)
    }

    private fun openHome(label: String) {
        if (label == "Settings") {
            ui.onNodeWithContentDescription(label).performClick()
        } else {
            ui.onNodeWithText(label).performScrollTo().performClick()
        }
        ui.waitForIdle()
    }

    private fun backOnce() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun backToHome(version: String) {
        repeat(5) {
            if (ui.onAllNodesWithText(version).fetchSemanticsNodes().isNotEmpty()) return
            backOnce()
        }
        await(hasText(version))
    }

    private fun await(matcher: SemanticsMatcher) {
        ui.waitUntil(timeoutMillis = 15_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitInGrid(tag: String) {
        ui.waitUntil(timeoutMillis = 15_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            try {
                ui.onNodeWithTag(PhotosTags.GRID).performScrollToNode(hasTestTag(tag))
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

    private fun scrollToInGrid(tag: String) {
        ui.onNodeWithTag(PhotosTags.GRID).performScrollToNode(hasTestTag(tag))
        ui.waitForIdle()
    }

    private fun scrollToIfNeeded(matcher: SemanticsMatcher) {
        if (ui.onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNode(matcher).performScrollTo()
            ui.waitForIdle()
        }
    }

    private fun tap(matcher: SemanticsMatcher) {
        // A button is off while something is still being saved, and a tap on it then does nothing.
        await(matcher and isEnabled())
        scrollToIfNeeded(matcher)
        ui.onNode(matcher).performClick()
        ui.waitForIdle()
    }

    private fun draw(name: String, excludePhotos: List<Rect> = emptyList()) {
        ui.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val view = ui.activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(picture)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val density = ui.activity.resources.displayMetrics.density
        ScreenAppearanceCheck.assertPasses(name, picture, density, excludePhotos)
    }

    private fun writeSamplePhotoJpeg(context: Context): File {
        val file = File(context.cacheDir, "test_data_sample_photo.jpg")
        val width = 640
        val height = 800
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bg = Paint().apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                intArrayOf(Color.rgb(42, 92, 132), Color.rgb(112, 152, 184), Color.rgb(212, 186, 138)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        // High-contrast crisp geometric shapes so PhotoQualityAnalyzer scores this well above minQualityScore.
        val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (y in 80 until 720 step 80) {
            for (x in 80 until 560 step 80) {
                shapePaint.color = if (((x + y) / 80) % 2 == 0) Color.rgb(235, 224, 198) else Color.rgb(34, 52, 74)
                canvas.drawCircle(x.toFloat(), y.toFloat(), 26f, shapePaint)
            }
        }
        shapePaint.color = Color.rgb(245, 228, 165)
        canvas.drawCircle(320f, 340f, 110f, shapePaint)
        shapePaint.color = Color.rgb(20, 30, 48)
        canvas.drawRect(190f, 470f, 450f, 650f, shapePaint)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        bitmap.recycle()
        return file
    }

    private fun registerSamplePhotoProvider(context: Context, file: File) {
        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null
            override fun getType(uri: Uri): String = "image/jpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
            }
        }
        val info = ProviderInfo().apply { authority = SAMPLE_AUTHORITY }
        provider.attachInfo(context, info)
        ShadowContentResolver.registerProviderInternal(SAMPLE_AUTHORITY, provider)
    }

    companion object {
        private const val SAMPLE_AUTHORITY = "parlance.test"
        private const val CHAT_CHECK_WARNING = "Don’t send money or share verification codes."
        val SAMPLE_PHOTO_URI: Uri = Uri.parse("content://$SAMPLE_AUTHORITY/sample-photo")
    }
}
