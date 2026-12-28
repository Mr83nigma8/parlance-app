package app.parlance.feature.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.header.ScreenHeader
import kotlinx.serialization.Serializable

/**
 * Goes up by one with every new list in [WhatsNew]. After an update the home screen points to the list
 * until he has opened it or put it away.
 */
const val NEWS_NUMBER = 1

/** Navigation 3 route for What's new. Carries no personal data. */
@Serializable
data object WhatsNewRoute : NavKey

/**
 * One new thing, in a line or two.
 *
 * @property target where it is, or null when it isn't inside Parlance.
 * @property buttons every label quoted in [text], which HelpButtonVerificationTest looks up.
 */
internal data class NewsItem(
    val title: String,
    val text: String,
    val target: HelpTarget? = null,
    val buttons: List<HelpButtonRef> = emptyList(),
)

internal object WhatsNew {
    const val DATE = "December 28"

    val items = listOf(
        NewsItem(
            title = "Ideas come by themselves",
            text = "Tap the P bubble on a chat or a profile, scroll through it and tap \"Done\". Pick \"Read the chat\" or \"Write first messages\", and your ideas are written at once and come first.",
            buttons = listOf(HelpButtonRef("assist", "Done"), HelpButtonRef("recording", "Read the chat"), HelpButtonRef("recording", "Write first messages")),
        ),
        NewsItem(
            title = "One tap back to the chat",
            text = "\"Copy and go back\" copies an idea and takes you back. Touch and hold the message box there, then tap Paste.",
            buttons = listOf(HelpButtonRef("reply", "Copy and go back")),
        ),
        NewsItem(
            title = "Parlance knows who it is",
            text = "It reads the name on the screen. If that could be someone you saved, it asks first, then uses what you know about them. If they're new, tap \"Save them\".",
            target = HelpTarget.PEOPLE,
            buttons = listOf(HelpButtonRef("reply", "Save them")),
        ),
        NewsItem(
            title = "It starts where you left off",
            text = "Your goal, tone and Spice stay as you had them, for SDC and BLK apart. When Gemini won't write it that hot, you get cooler ideas instead of none.",
            target = HelpTarget.REPLY,
        ),
        NewsItem(
            title = "Every idea waits in the keyboard",
            text = "Switch to Parlance Keyboard in the chat, go through the ideas with Next idea, and tap \"Insert reply\".",
            target = HelpTarget.KEYBOARD,
            buttons = listOf(HelpButtonRef("keyboard", "Insert reply")),
        ),
        NewsItem(
            title = "Quicker still, if you like",
            text = "In Settings, under Parlance bubble, \"Go straight to ideas\" skips checking the pictures. \"Add it to Quick Settings\" puts the bubble's switch in your phone's quick panel.",
            target = HelpTarget.SETTINGS,
            buttons = listOf(HelpButtonRef("settings", "Go straight to ideas"), HelpButtonRef("settings", "Add it to Quick Settings")),
        ),
        NewsItem(
            title = "Whose turn it is",
            text = "When you read a chat with someone from People, Parlance notes who wrote last. The home screen tells you when it's your turn.",
            target = HelpTarget.KEEP_IN_TOUCH,
        ),
        NewsItem(
            title = "More for SDC and BLK",
            text = "SDC opens from the home screen, and BLK too once it's on your phone. Things to talk about has Couples topics, and Profile makeover knows both.",
            target = HelpTarget.TOPICS,
        ),
        NewsItem(
            title = "Less than half the size",
            text = "Parlance is a much smaller download now and opens faster. New builds show up on the home screen sooner, and Update no longer gets stuck.",
        ),
    )
}

internal object WhatsNewTags {
    const val BACK = "whats_new_back"
    fun item(index: Int): String = "whats_new_$index"
    fun show(target: HelpTarget): String = "whats_new_show_${target.name}"
}

/** What changed in Parlance, each with a way to go and try it. Stored inside the app, like Help. */
@Composable
fun WhatsNewScreen(onBack: () -> Unit, onOpen: (HelpTarget) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(
                title = stringResource(R.string.help_news_title),
                subtitle = WhatsNew.DATE,
                onBack = onBack,
                backDescription = stringResource(R.string.help_back),
                backTag = WhatsNewTags.BACK,
            )
            val half = (WhatsNew.items.size + 1) / 2
            AdaptivePanes(
                first = { NewsColumn(0 until half, onOpen) },
                second = { NewsColumn(half until WhatsNew.items.size, onOpen) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onePaneModifier = Modifier.widthIn(max = MaxContentWidth),
                contentPadding = PaddingValues(16.dp),
                spacing = 12.dp,
            )
        }
    }
}

/** A button's name is in quotes in the list, and stands out on the screen instead. */
private fun String.withLabels(): AnnotatedString = buildAnnotatedString {
    split('"').forEachIndexed { index, part ->
        if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}

@Composable
private fun NewsColumn(which: IntRange, onOpen: (HelpTarget) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (index in which) {
            val item = WhatsNew.items[index]
            Card(
                modifier = Modifier.fillMaxWidth().testTag(WhatsNewTags.item(index)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = if (item.target == null) 16.dp else 6.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = item.text.withLabels(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    item.target?.let { target ->
                        TextButton(
                            onClick = { onOpen(target) },
                            contentPadding = PaddingValues(horizontal = 0.dp),
                            modifier = Modifier.testTag(WhatsNewTags.show(target)),
                        ) {
                            Text(stringResource(R.string.help_news_show))
                        }
                    }
                }
            }
        }
    }
}
