package app.parlance.feature.welcome

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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

    /** What's coming up, when there's anything. */
    const val COMING_UP = "welcome_coming_up"

    /** His places, and whether the bubble is ready for them. */
    const val PLACES = "welcome_places"
    const val TURN_BUBBLE_ON = "welcome_turn_bubble_on"

    fun note(index: Int): String = "welcome_note_$index"

    fun noteAction(index: Int): String = "welcome_note_action_$index"

    fun noteDone(index: Int): String = "welcome_note_done_$index"
}

/** The gold line drawings on the home screen, one for each feature. */
enum class HomeIcon(@param:DrawableRes internal val picture: Int) {
    CHAT_CHECK(R.drawable.home_ic_chat_check),
    STYLE(R.drawable.home_ic_style),
    ABOUT_YOU(R.drawable.home_ic_about_you),
    TOPICS(R.drawable.home_ic_topics),
    IN_TOUCH(R.drawable.home_ic_in_touch),
    DASHBOARD(R.drawable.home_ic_dashboard),
    DATES(R.drawable.home_ic_dates),
    PLANS(R.drawable.home_ic_plans),
    SAFE(R.drawable.home_ic_safe),
    PHOTOS(R.drawable.home_ic_photos),
    STUDIO(R.drawable.home_ic_studio),
    CAMERA(R.drawable.home_ic_camera),
    FACE_OFF(R.drawable.home_ic_face_off),
    MAKEOVER(R.drawable.home_ic_makeover),
    INSIGHTS(R.drawable.home_ic_insights),
    SETUP(R.drawable.home_ic_setup),
    KEYBOARD(R.drawable.home_ic_keyboard),
    BACKUP(R.drawable.home_ic_backup),
    HELP(R.drawable.home_ic_help),
}

/** A feature's button on the welcome screen, under Get reply ideas. */
class HomeLink(val label: String, val icon: HomeIcon? = null, val onOpen: () -> Unit)

/** An app or website he uses most, one tap away. */
class HomePlace(val label: String, val onOpen: () -> Unit)

/** Whether the bubble can read a chat or a profile right now, and how to turn it on when it can't. */
class HomeBubble(val ready: Boolean, val onTurnOn: () -> Unit)

/**
 * Something that's coming up, or just was, under People. It's personal, so [toString] leaves it out.
 *
 * @property action the name of [onAction]'s button, or null when there's nothing to do but look.
 * @property onDismiss takes it off the list, or null when it goes by itself.
 */
class HomeNote(
    val title: String,
    val whenText: String,
    val onOpen: () -> Unit,
    val action: String? = null,
    val onAction: () -> Unit = {},
    val onDismiss: (() -> Unit)? = null,
) {
    override fun toString(): String = "HomeNote"
}

/** Features that belong together, under a heading. */
class HomeSection(val title: String, val links: List<HomeLink>)

/**
 * Welcome screen. Both decorations are excluded from accessibility and carry no actions.
 *
 * @param appName the installed app's name.
 * @param versionName the app's version, shown under the buttons.
 * @param onGetReplyIdeas opens the reply screen.
 * @param onOpenPeople opens People, X Vault's list of people.
 * @param notes what's coming up, if anything.
 * @param sections the other features, as tiles under their headings, after People.
 * @param greeting such as "Good morning", above the name.
 * @param onAddRecording opens the screen recording screen, beside People.
 * @param places the apps and websites he uses most, one tap away, with [bubble] saying whether it's ready for them.
 */
@Composable
fun WelcomeScreen(
    appName: String,
    versionName: String,
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
    modifier: Modifier = Modifier,
    sections: List<HomeSection> = emptyList(),
    notes: List<HomeNote> = emptyList(),
    greeting: String? = null,
    onAddRecording: (() -> Unit)? = null,
    places: List<HomePlace> = emptyList(),
    bubble: HomeBubble? = null,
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
            val columns = if (LocalDensity.current.fontScale > 1.25f) 1 else if (maxWidth >= WIDE) 3 else 2
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .testTag(WelcomeScreenTags.SCREEN),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = MaxContentWidth)
                        .fillMaxWidth()
                        .testTag(WelcomeScreenTags.CONTENT)
                        .padding(horizontal = 20.dp, vertical = if (compact) 8.dp else 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Masthead(appName, greeting, compact, showCrest)
                    MainActions(onGetReplyIdeas, onOpenPeople, onAddRecording, compact, columns)
                    if (places.isNotEmpty() || bubble != null) Places(places, bubble)
                    if (notes.isNotEmpty()) ComingUp(notes)
                    sections.forEach { Section(it, columns) }
                    Text(
                        text = stringResource(R.string.welcome_version, versionName),
                        modifier = Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** From here on there's room for three columns: the inner screen, and the cover turned sideways. */
private val WIDE = 600.dp
private val ACTIONS_WIDTH = 440.dp
private val shape = RoundedCornerShape(18.dp)
private val gold = listOf(Color(0xFFD4AF37), Color(0xFFF5E4A5), Color(0xFFE6BD52))

/** The emblem in a soft gold glow, a greeting, the name and its tagline. */
@Composable
private fun Masthead(appName: String, greeting: String?, compact: Boolean, showCrest: Boolean) {
    val scheme = MaterialTheme.colorScheme
    if (showCrest) {
        Image(
            painter = painterResource(R.drawable.parlance_sun_dark),
            contentDescription = null,
            modifier = Modifier
                .background(Brush.radialGradient(listOf(scheme.primary.copy(alpha = 0.16f), Color.Transparent)))
                .widthIn(max = if (compact) 132.dp else 264.dp)
                .fillMaxWidth()
                .aspectRatio(360f / 174f),
        )
    }
    if (greeting != null) {
        Text(
            text = greeting,
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 3.sp),
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    Text(
        text = appName,
        modifier = Modifier.semantics { heading() },
        color = scheme.tertiary,
        fontSize = if (compact) 34.sp else 48.sp,
        lineHeight = if (compact) 38.sp else 52.sp,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.displaySmall,
    )
    Text(
        text = stringResource(R.string.welcome_tagline),
        style = MaterialTheme.typography.titleMedium,
        color = scheme.primary,
        textAlign = TextAlign.Center,
    )
}

/** What he opens Parlance for: a reply, a recording to read, and his people. */
@Composable
private fun MainActions(
    onGetReplyIdeas: () -> Unit,
    onOpenPeople: () -> Unit,
    onAddRecording: (() -> Unit)?,
    compact: Boolean,
    columns: Int,
) {
    Button(
        onClick = onGetReplyIdeas,
        modifier = Modifier
            .padding(top = if (compact) 2.dp else 12.dp)
            .widthIn(max = ACTIONS_WIDTH)
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(Brush.horizontalGradient(gold), shape),
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onPrimary),
    ) {
        Icon(painterResource(R.drawable.home_ic_reply), contentDescription = null, modifier = Modifier.size(24.dp))
        Text(
            text = stringResource(R.string.welcome_get_reply_ideas),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
    val others = buildList {
        if (onAddRecording != null) add(Triple(R.string.welcome_recording, R.drawable.home_ic_recording, onAddRecording))
        add(Triple(R.string.welcome_people, R.drawable.home_ic_people, onOpenPeople))
    }
    others.chunked(if (columns == 1) 1 else 2).forEach { row ->
        Row(
            modifier = Modifier.widthIn(max = ACTIONS_WIDTH).fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            row.forEach { (label, icon, open) -> Tile(stringResource(label), icon, Modifier.weight(1f), open) }
        }
    }
}

/** His places one tap away, and whether the bubble is ready for them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Places(places: List<HomePlace>, bubble: HomeBubble?) {
    Column(
        modifier = Modifier.widthIn(max = ACTIONS_WIDTH).fillMaxWidth().padding(top = 4.dp).testTag(WelcomeScreenTags.PLACES),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            places.forEach { place ->
                TextButton(onClick = place.onOpen) {
                    Text(place.label, style = MaterialTheme.typography.titleSmall)
                    Icon(
                        painter = painterResource(R.drawable.home_ic_open),
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp).size(16.dp),
                    )
                }
            }
            if (bubble?.ready == false) {
                TextButton(onClick = bubble.onTurnOn, modifier = Modifier.testTag(WelcomeScreenTags.TURN_BUBBLE_ON)) {
                    Text(stringResource(R.string.welcome_turn_bubble_on), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (bubble != null) {
            Text(
                text = stringResource(if (bubble.ready) R.string.welcome_bubble_ready else R.string.welcome_bubble_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Features that belong together, as tiles with their own drawing. */
@Composable
private fun Section(section: HomeSection, columns: Int) {
    SectionTitle(section.title)
    // Four features make a tidy square rather than three and one left over.
    val across = if (columns == 3 && section.links.size % 3 != 0) 2 else columns
    section.links.chunked(across).forEach { row ->
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { link -> Tile(link.label, link.icon?.picture, Modifier.weight(1f), link.onOpen) }
            // A short last row keeps its tiles as wide as the others.
            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A heading that runs out into a fine gold line. */
@Composable
private fun SectionTitle(text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            Modifier
                .padding(start = 14.dp)
                .weight(1f)
                .height(1.dp)
                .background(Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.outline, Color.Transparent))),
        )
    }
}

@Composable
private fun Tile(label: String, @DrawableRes icon: Int?, modifier: Modifier, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxHeight().heightIn(min = 60.dp),
        shape = shape,
        color = scheme.surfaceContainerLow,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** The next few things on his mind, each with what he could do about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComingUp(notes: List<HomeNote>) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(WelcomeScreenTags.COMING_UP),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(stringResource(R.string.welcome_coming_up))
        notes.forEachIndexed { index, note ->
            Surface(
                onClick = note.onOpen,
                modifier = Modifier.fillMaxWidth().testTag(WelcomeScreenTags.note(index)),
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = if (note.action == null) 12.dp else 4.dp)) {
                    Text(note.title, style = MaterialTheme.typography.titleMedium)
                    Text(note.whenText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (note.action != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = note.onAction, modifier = Modifier.testTag(WelcomeScreenTags.noteAction(index))) { Text(note.action) }
                            note.onDismiss?.let { dismiss ->
                                TextButton(onClick = dismiss, modifier = Modifier.testTag(WelcomeScreenTags.noteDone(index))) {
                                    Text(stringResource(R.string.welcome_note_done))
                                }
                            }
                        }
                    }
                }
            }
        }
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
