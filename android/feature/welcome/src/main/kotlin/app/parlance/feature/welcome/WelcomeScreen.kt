package app.parlance.feature.welcome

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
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
 * @param appName the installed app's name.
 * @param versionName the app's version, shown under the buttons.
 * @param buildNumber the build's number (its versionCode), shown with the version so the owner can
 *   tell builds apart.
 * @param onGetReplyIdeas opens the reply screen.
 * @param onOpenPeople opens People, X Vault's list of people.
 */
@Composable
fun WelcomeScreen(
    appName: String,
    versionName: String,
    buildNumber: Int,
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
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
        WelcomeContent(appName, versionName, buildNumber, onGetReplyIdeas, onOpenPeople)
    }
}

@Composable
private fun WelcomeContent(
    appName: String,
    versionName: String,
    buildNumber: Int,
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
) {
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
        Button(onClick = onGetReplyIdeas, modifier = Modifier.padding(top = 12.dp)) {
            Text(stringResource(R.string.welcome_get_reply_ideas))
        }
        OutlinedButton(onClick = onOpenPeople, modifier = Modifier.padding(bottom = 12.dp)) {
            Text(stringResource(R.string.welcome_people))
        }
        Text(
            text = stringResource(R.string.welcome_version, versionName, buildNumber),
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
            buildNumber = 45,
            onGetReplyIdeas = {},
            onOpenPeople = {},
        )
    }
}
