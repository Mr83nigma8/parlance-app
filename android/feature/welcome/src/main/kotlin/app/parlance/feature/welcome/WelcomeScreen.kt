package app.parlance.feature.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.theme.ParlanceTheme

/** Test tags for the welcome screen's layout, used by UI tests. */
object WelcomeScreenTags {
    /** The scrolling area that fills the window. */
    const val SCREEN = "welcome_screen"

    /** The column of text and the button, centered and no wider than [MaxContentWidth]. */
    const val CONTENT = "welcome_content"
}

/** A feature's button on the welcome screen, under Get reply ideas. */
class HomeLink(val label: String, val onOpen: () -> Unit)

/** Features that belong together, under a heading. */
class HomeSection(val title: String, val links: List<HomeLink>)

/**
 * Welcome screen. Both decorations are excluded from accessibility and carry no actions.
 *
 * @param appName the installed app's name.
 * @param versionName the app's version, shown under the buttons.
 * @param onGetReplyIdeas opens the reply screen.
 * @param onOpenPeople opens People, X Vault's list of people.
 * @param sections the other features, in one or two columns under their headings, after People.
 */
@Composable
fun WelcomeScreen(
    appName: String,
    versionName: String,
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
    modifier: Modifier = Modifier,
    sections: List<HomeSection> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().background(scheme.surface)) {
        // Behind the safe, scrollable content. Keep its contrast low even under large text.
        Image(
            painter = painterResource(R.drawable.parlance_horizon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(scheme.primary),
            alpha = 0.45f,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 150.dp).aspectRatio(600f / 166f),
        )
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val compact = maxHeight < 540.dp
            val showCrest = maxHeight >= 360.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .testTag(WelcomeScreenTags.SCREEN),
                contentAlignment = Alignment.Center,
            ) {
                WelcomeContent(appName, versionName, onGetReplyIdeas, onOpenPeople, sections, compact, showCrest)
            }
        }
    }
}

@Composable
private fun WelcomeContent(
    appName: String,
    versionName: String,
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
    sections: List<HomeSection>,
    compact: Boolean,
    showCrest: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(16.dp)
    val button = Modifier.widthIn(max = 316.dp).fillMaxWidth().heightIn(min = 54.dp)
    Column(
        modifier = Modifier
            .widthIn(max = MaxContentWidth)
            .fillMaxWidth()
            .testTag(WelcomeScreenTags.CONTENT)
            .padding(horizontal = 24.dp, vertical = if (compact) 8.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showCrest) {
            Image(
                painter = painterResource(if (dark) R.drawable.parlance_sun_dark else R.drawable.parlance_sun_light),
                contentDescription = null,
                modifier = Modifier.widthIn(max = if (compact) 144.dp else 342.dp).fillMaxWidth().aspectRatio(360f / 174f),
            )
        }
        Text(
            text = appName,
            modifier = Modifier.semantics { heading() },
            color = if (dark) scheme.onPrimaryContainer else scheme.onSurface,
            fontSize = if (compact) 36.sp else 48.sp,
            lineHeight = if (compact) 42.sp else 58.sp,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            text = stringResource(R.string.welcome_tagline),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        val gold = if (dark) {
            listOf(Color(0xFFD4AF37), Color(0xFFF5E4A5), Color(0xFFE6BD52))
        } else {
            listOf(scheme.primary, Color(0xFF846117), scheme.primary)
        }
        Button(
            onClick = onGetReplyIdeas,
            modifier = Modifier.padding(top = if (compact) 2.dp else 20.dp).then(button).background(Brush.horizontalGradient(gold), shape),
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = scheme.onPrimary),
        ) {
            Text(stringResource(R.string.welcome_get_reply_ideas))
        }
        OutlinedButton(onClick = onOpenPeople, modifier = button, shape = shape) {
            Text(stringResource(R.string.welcome_people))
        }
        val columns = if (LocalDensity.current.fontScale > 1.25f) 1 else 2
        sections.forEach { section ->
            Text(
                text = section.title,
                modifier = Modifier.widthIn(max = 316.dp).fillMaxWidth().padding(top = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
            )
            section.links.chunked(columns).forEach { pair ->
                Row(modifier = Modifier.widthIn(max = 316.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { link ->
                        OutlinedButton(onClick = link.onOpen, modifier = Modifier.weight(1f).heightIn(min = 54.dp), shape = shape) {
                            Text(link.label, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.welcome_version, versionName),
            modifier = Modifier.padding(top = if (compact) 0.dp else 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun WelcomeScreenPreview() {
    ParlanceTheme {
        WelcomeScreen(
            appName = "Parlance",
            versionName = "0.1.0",
            onGetReplyIdeas = {},
            onOpenPeople = {},
        )
    }
}
