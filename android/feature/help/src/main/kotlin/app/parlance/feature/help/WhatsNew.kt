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
const val NEWS_NUMBER = 3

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
    const val DATE = "December 30"

    val items = listOf(
        NewsItem(
            title = "ChatGPT can write your replies",
            text = "In Settings, under Who writes your replies, tap \"Sign in with ChatGPT\" and allow it. It uses the plan you already pay for, with no extra bill. Gemini still reads your screenshots, recordings and profiles.",
            target = HelpTarget.SETTINGS,
            buttons = listOf(HelpButtonRef("settings", "Sign in with ChatGPT")),
        ),
        NewsItem(
            title = "Switch whenever you like",
            text = "Then tap \"ChatGPT\" or \"Gemini\" above your ideas and the other one writes new ones, so you can compare. If ChatGPT can't right now, Gemini steps in and says why.",
            buttons = listOf(HelpButtonRef("reply", "ChatGPT"), HelpButtonRef("reply", "Gemini")),
        ),
        NewsItem(
            title = "Rewrites that get them",
            text = "Under Say it in your words, type a message or just the idea and tap \"Rewrite with Gemini\". You get three real takes on it, built on their profile and the chat: close to yours, made for them, and fresh.",
            target = HelpTarget.REPLY,
            buttons = listOf(HelpButtonRef("reply", "Rewrite with Gemini")),
        ),
        NewsItem(
            title = "Push it your way",
            text = "Tap \"Shorter\", \"Funnier\", \"Flirtier\" or \"More heartfelt\" for more in that direction. \"Edit it\" puts any idea in the box, so you can make it yours first.",
            buttons = listOf(
                HelpButtonRef("reply", "Shorter"), HelpButtonRef("reply", "Funnier"), HelpButtonRef("reply", "Flirtier"),
                HelpButtonRef("reply", "More heartfelt"), HelpButtonRef("reply", "Edit it"),
            ),
        ),
        NewsItem(
            title = "Bring over what ChatGPT knows",
            text = "In About you, tap \"Ask ChatGPT\", copy its answer and tap \"Paste the answer\". Then ideas know what you love, how you joke and what you're looking for.",
            target = HelpTarget.ABOUT_YOU,
            buttons = listOf(HelpButtonRef("aboutyou", "Ask ChatGPT"), HelpButtonRef("aboutyou", "Paste the answer")),
        ),
        NewsItem(
            title = "Fewer interviews",
            text = "First messages react, tease and guess instead of all starting with a hello and ending with a question.",
        ),
        NewsItem(
            title = "Google's newest Gemini",
            text = "Your ideas come from the model Google released on December 18, at the same price.",
        ),
        NewsItem(
            title = "The keyboard stays out of the way",
            text = "It no longer comes back over your ideas when you return to Parlance.",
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
