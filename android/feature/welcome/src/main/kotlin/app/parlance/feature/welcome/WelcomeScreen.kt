package app.parlance.feature.welcome

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.parlance.core.common.BuildEdition
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.theme.ParlanceTheme

/** Test tags for the welcome screen's layout, used by UI tests. */
object WelcomeScreenTags {
    /** The scrolling area that fills the window. */
    const val SCREEN = "welcome_screen"

    /** The column of text and the button, centered and no wider than [MaxContentWidth]. */
    const val CONTENT = "welcome_content"
}

/**
 * Placeholder first screen for the project skeleton. Onboarding replaces it.
 *
 * @param appName the installed app's name, which differs per build version.
 * @param onGetReplyIdeas opens the reply screen.
 */
@Composable
fun WelcomeScreen(
    appName: String,
    edition: BuildEdition,
    versionName: String,
    onGetReplyIdeas: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Centered in the window and no wider than MaxContentWidth on wide windows such as the Fold8's
    // inner screen. It scrolls when the window is too short, such as the cover screen turned sideways.
    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .testTag(WelcomeScreenTags.SCREEN),
        contentAlignment = Alignment.Center,
    ) {
        WelcomeContent(appName, edition, versionName, onGetReplyIdeas)
    }
}

@Composable
private fun WelcomeContent(appName: String, edition: BuildEdition, versionName: String, onGetReplyIdeas: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = MaxContentWidth)
            .fillMaxWidth()
            .testTag(WelcomeScreenTags.CONTENT)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = appName,
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            text = stringResource(R.string.welcome_tagline),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Button(onClick = onGetReplyIdeas, modifier = Modifier.padding(vertical = 12.dp)) {
            Text(stringResource(R.string.welcome_get_reply_ideas))
        }
        Text(
            text = stringResource(R.string.welcome_build_label, stringResource(edition.labelRes()), versionName),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@StringRes
internal fun BuildEdition.labelRes(): Int = when (this) {
    BuildEdition.PLAY_SAFE -> R.string.welcome_edition_play_safe
    BuildEdition.FULL -> R.string.welcome_edition_full
}

@Preview(showBackground = true)
@Composable
private fun WelcomeScreenPreview() {
    ParlanceTheme {
        WelcomeScreen(
            appName = "Parlance",
            edition = BuildEdition.PLAY_SAFE,
            versionName = "0.1.0",
            onGetReplyIdeas = {},
        )
    }
}
