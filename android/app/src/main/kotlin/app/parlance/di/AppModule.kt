package app.parlance.di

import android.content.Context
import android.graphics.Bitmap
import app.parlance.MainActivity
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ProfileHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.StyleHandoff
import app.parlance.core.gateway.WritingStyle
import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.makeover.PhotoCategory
import app.parlance.core.makeover.PhotoGap
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.assist.BubblePrefs
import app.parlance.feature.assist.PictureStack
import app.parlance.feature.assist.ReplyScreenLauncher
import app.parlance.feature.assist.ScreenPictures
import app.parlance.feature.keyboard.KeyboardAppRules
import app.parlance.feature.keyboardrules.KeyboardRules
import app.parlance.feature.makeover.ProfilePhotoLineup
import app.parlance.feature.makeover.ProfilePhotoSummary
import app.parlance.feature.makeover.ProfilePhotos
import app.parlance.feature.photos.LineupReader
import app.parlance.feature.recording.GoesStraightToIdeas
import app.parlance.feature.recording.LiveRecording
import app.parlance.feature.recording.LiveStack
import app.parlance.feature.voice.VoiceStyleSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** App-wide bindings. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** The reply chosen for Parlance Keyboard: one holder for the whole app, in memory only. */
    @Provides
    @Singleton
    fun provideReplyHandoff(): ReplyHandoff = ReplyHandoff()

    /** The chat read from the screen when the bubble was tapped, for the reply screen: in memory only. */
    @Provides
    @Singleton
    fun provideConversationHandoff(): ConversationHandoff = ConversationHandoff()

    /** A profile read from a screen recording, for first messages on the reply screen: in memory only. */
    @Provides
    @Singleton
    fun provideProfileHandoff(): ProfileHandoff = ProfileHandoff()

    /** His choice in Settings to have the bubble's pictures read without checking them first. */
    @Provides
    fun provideGoesStraightToIdeas(assist: AssistSetup): GoesStraightToIdeas = GoesStraightToIdeas { assist.goesStraightToIdeas() }

    /** The bubble's pictures are checked on the recording screen, which opens beside the app like replies do. */
    @Provides
    fun provideScreenPictures(live: LiveRecording): ScreenPictures = object : ScreenPictures {
        override fun begin(source: ChatSource): PictureStack = BubbleStack(live.begin(source))

        override fun open(context: Context) = context.startActivity(MainActivity.checkPicturesIntent(context, beside = opensBeside(context)))
    }

    /** The recording screen's set of pictures, as the bubble knows it: neither module needs the other. */
    private class BubbleStack(private val stack: LiveStack) : PictureStack {
        override val count: Int get() = stack.count
        override val isFull: Boolean get() = stack.isFull

        override fun add(picture: Bitmap) = stack.add(picture)

        override fun finish(): Boolean = stack.finish()

        override fun cancel() = stack.cancel()
    }

    /** His own messages from a screen recording, for Your style: in memory only. */
    @Provides
    @Singleton
    fun provideStyleHandoff(): StyleHandoff = StyleHandoff()

    /** Reply ideas use the style he chose in Your style (issue #142). */
    @Provides
    fun provideWritingStyle(source: VoiceStyleSource): WritingStyle = WritingStyle { source.guidance() }

    /** The keyboard follows Keyboard rules (issue #167). The box itself is checked by the keyboard. */
    @Provides
    fun provideKeyboardAppRules(rules: KeyboardRules): KeyboardAppRules = KeyboardAppRules { packageName ->
        rules.evaluate(packageName, FieldPolicyInput()) is KeyboardDecision.AllowInsert
    }

    /** Profile makeover reads the lineup from Photos: categories and scores, never a picture (issue #190). */
    @Provides
    fun provideProfilePhotos(reader: LineupReader): ProfilePhotos = object : ProfilePhotos {
        override suspend fun currentLineup(): ProfilePhotoLineup? {
            val lineup = reader.current() ?: return null
            return ProfilePhotoLineup(
                slots = lineup.photos.map { photo ->
                    ProfilePhotoSummary(
                        slotId = photo.id,
                        categories = PhotoCategory.entries.filter { it.name in photo.categories }.toSet(),
                        craftScore = photo.score,
                        clearSoloFace = photo.clearAndAlone,
                    )
                },
                missing = buildSet {
                    if (lineup.needsFullBody) add(PhotoGap.WIDER_FRAMING)
                    if (lineup.needsLifestyle) add(PhotoGap.LIFESTYLE_VARIETY)
                    if (lineup.needsEveryday) add(PhotoGap.EVERYDAY_OR_CANDID)
                    if (lineup.needsSocial) add(PhotoGap.SOCIAL)
                },
            )
        }
    }

    /** The bubble opens the reply screen in a fresh window of its own, beside the chat on the open phone; Back returns to the chat. */
    @Provides
    fun provideReplyScreenLauncher(): ReplyScreenLauncher =
        ReplyScreenLauncher { context -> context.startActivity(MainActivity.replyToCaptureIntent(context, beside = opensBeside(context))) }

    /**
     * Only with room for two apps, and not while Parlance shares the screen already: asking Android again
     * would move Parlance over the chat.
     */
    private fun opensBeside(context: Context): Boolean =
        BubblePrefs.opensBeside(context) && !MainActivity.sharesTheScreen &&
            context.resources.configuration.smallestScreenWidthDp >= INNER_SCREEN_DP

    /** Android's own line between phones and larger screens. The Fold8 is 475 dp across folded and 739 unfolded. */
    private const val INNER_SCREEN_DP = 600
}
