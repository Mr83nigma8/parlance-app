package app.parlance.di

import app.parlance.MainActivity
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.StyleHandoff
import app.parlance.core.gateway.WritingStyle
import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.makeover.PhotoCategory
import app.parlance.core.makeover.PhotoGap
import app.parlance.feature.assist.ReplyScreenLauncher
import app.parlance.feature.keyboard.KeyboardAppRules
import app.parlance.feature.keyboardrules.KeyboardRules
import app.parlance.feature.makeover.ProfilePhotoLineup
import app.parlance.feature.makeover.ProfilePhotoSummary
import app.parlance.feature.makeover.ProfilePhotos
import app.parlance.feature.photos.LineupReader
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

    /** The bubble opens the reply screen in a fresh window of its own; Back returns to the chat. */
    @Provides
    fun provideReplyScreenLauncher(): ReplyScreenLauncher =
        ReplyScreenLauncher { context -> context.startActivity(MainActivity.replyToCaptureIntent(context)) }
}
