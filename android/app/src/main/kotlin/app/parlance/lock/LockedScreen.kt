package app.parlance.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.parlance.R

/** Test tag of the button that asks again. */
const val UNLOCK_TAG = "lock_unlock"

/**
 * Covers Parlance until he unlocks it. What he was doing stays underneath, as he left it. Android's
 * sheet comes up by itself; the button brings it back after he closed it. Back leaves Parlance.
 */
@Composable
fun LockedScreen(onUnlock: () -> Unit, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) {
        // Puts the keyboard away, which would otherwise go on typing underneath.
        focus.clearFocus()
        onUnlock()
    }
    BackHandler(onBack = onLeave)
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.lock_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.lock_note), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Button(onClick = onUnlock, modifier = Modifier.testTag(UNLOCK_TAG)) { Text(stringResource(R.string.lock_unlock)) }
        }
    }
}
