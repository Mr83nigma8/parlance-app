package app.parlance.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.parlance.R
import app.parlance.core.model.ConnectionId
import app.parlance.di.deliverReplyStart
import app.parlance.di.openNotificationSettings
import app.parlance.di.quickReminder
import app.parlance.di.setupStatus
import app.parlance.feature.aboutyou.AboutYouRoute
import app.parlance.feature.aboutyou.AboutYouScreen
import app.parlance.feature.assist.openAppearOnTopSettings
import app.parlance.feature.assist.openScreenReadingSettings
import app.parlance.feature.backup.BackupRoute
import app.parlance.feature.backup.BackupScreen
import app.parlance.feature.chatcheck.ChatCheckRoute
import app.parlance.feature.chatcheck.ChatCheckScreen
import app.parlance.feature.connections.PeopleRoute
import app.parlance.feature.connections.PeopleScreen
import app.parlance.feature.dashboard.DashboardRoute
import app.parlance.feature.dashboard.DashboardScreen
import app.parlance.feature.dates.DatesRoute
import app.parlance.feature.dates.DatesScreen
import app.parlance.feature.dates.DatesStart
import app.parlance.feature.dates.PersonalDatesRoute
import app.parlance.feature.faceoff.FaceOffRoute
import app.parlance.feature.faceoff.FaceOffScreen
import app.parlance.feature.help.HelpRoute
import app.parlance.feature.help.HelpScreen
import app.parlance.feature.help.HelpTarget
import app.parlance.feature.help.WhatsNewRoute
import app.parlance.feature.help.WhatsNewScreen
import app.parlance.feature.insights.InsightsRoute
import app.parlance.feature.insights.InsightsScreen
import app.parlance.feature.keepintouch.KeepInTouchRoute
import app.parlance.feature.keepintouch.KeepInTouchScreen
import app.parlance.feature.keyboard.openKeyboardList
import app.parlance.feature.keyboardrules.KeyboardRulesRoute
import app.parlance.feature.keyboardrules.KeyboardRulesScreen
import app.parlance.feature.makeover.MakeoverRoute
import app.parlance.feature.makeover.MakeoverScreen
import app.parlance.feature.photos.PhotosRoute
import app.parlance.feature.photos.PhotosScreen
import app.parlance.feature.planfinder.PlanFinderRoute
import app.parlance.feature.planfinder.PlanFinderScreen
import app.parlance.feature.pose.PoseRoute
import app.parlance.feature.pose.PoseScreen
import app.parlance.feature.recording.RecordingRoute
import app.parlance.feature.recording.RecordingScreen
import app.parlance.feature.reply.ReplyRoute
import app.parlance.feature.reply.ReplyScreen
import app.parlance.feature.reply.ReplyStart
import app.parlance.feature.safedate.SafeDateRoute
import app.parlance.feature.safedate.SafeDateScreen
import app.parlance.feature.settings.OpenSettingsButton
import app.parlance.feature.settings.SettingsRoute
import app.parlance.feature.settings.SettingsScreen
import app.parlance.feature.setup.SetupRoute
import app.parlance.feature.setup.SetupScreen
import app.parlance.feature.studio.StudioEditRoute
import app.parlance.feature.studio.StudioRoute
import app.parlance.feature.studio.StudioScreen
import app.parlance.feature.topics.DatePrepRoute
import app.parlance.feature.topics.TopicsRoute
import app.parlance.feature.topics.TopicsScreen
import app.parlance.feature.voice.VoiceRoute
import app.parlance.feature.voice.VoiceScreen
import app.parlance.feature.welcome.HomeIcon
import app.parlance.feature.welcome.HomeLink
import app.parlance.feature.welcome.HomeSection
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.feature.welcome.WelcomeScreen
import java.time.LocalTime

/**
 * The app's screens. Each feature module provides its route key and screen; this maps keys to screens.
 *
 * @param versionName the app's version, shown on the welcome screen.
 * @param startRoute the first screen: the welcome screen, the reply screen when text was shared in
 *   or the bubble read a chat, or the recording screen when a video was shared in.
 * @param onExit closes this window, for Back on the first screen.
 * @param onReadScreenshotInstead closes this window and reads one screenshot of the chat that the
 *   bubble read, when screen reading got it wrong.
 * @param onScreen says which screen shows now.
 */
@Composable
fun ParlanceNavHost(
    versionName: String,
    startRoute: NavKey,
    onExit: () -> Unit,
    onReadScreenshotInstead: () -> Unit = {},
    onScreen: (NavKey) -> Unit = {},
) {
    val backStack = rememberNavBackStack(startRoute)
    val shown = backStack.lastOrNull()
    val tellScreen by rememberUpdatedState(onScreen)
    LaunchedEffect(shown) { shown?.let(tellScreen) }
    // A chat on its way to Plan finder: in memory only, dropped on any Back (including system Back).
    val planChat = remember { PlanChatHandoff() }
    // Who the date on the home screen is with: in memory only, like the chat.
    var dateWith by remember { mutableStateOf<ConnectionId?>(null) }
    var datesStart by remember { mutableStateOf<DatesStart?>(null) }
    val goBack: () -> Unit = { popParlanceBackStack(backStack, planChat, onExit) }
    val openSettings: () -> Unit = {
        if (backStack.lastOrNull() != SettingsRoute) backStack.add(SettingsRoute)
    }

    val open: (NavKey) -> Unit = { route -> if (backStack.lastOrNull() != route) backStack.add(route) }
    val openRecording: (RecordingRoute) -> Unit = { route ->
        if (backStack.lastOrNull() !is RecordingRoute) backStack.add(route)
    }
    // The chat read from a recording waits in memory. Go back to the reply screen it was opened
    // from, or open one in the recording screen's place.
    val openRecordedChat: () -> Unit = {
        val last = backStack.lastIndex
        if (backStack.getOrNull(last - 1) == ReplyRoute) {
            backStack.removeAt(last)
        } else {
            backStack.add(ReplyRoute)
            backStack.removeAt(last)
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = { goBack() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            // Each screen gets its own ViewModels, cleared when it leaves the back stack:
            // leaving the reply screen forgets the pasted conversation.
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { key ->
            when (key) {
                WelcomeRoute -> NavEntry(key) {
                    val notes = rememberHomeNotes(
                        onOpen = { open(DashboardRoute) },
                        onReply = { open(ReplyRoute) },
                        onGetReady = { person ->
                            dateWith = person
                            open(DatePrepRoute)
                        },
                        onWhatsNew = { open(WhatsNewRoute) },
                    )
                    // Settings' gear sits in its top corner here, so the welcome screen needs nothing from Settings.
                    Box(modifier = Modifier.fillMaxSize()) {
                        WelcomeScreen(
                            appName = stringResource(R.string.app_name),
                            versionName = versionName,
                            onGetReplyIdeas = {
                                if (backStack.lastOrNull() != ReplyRoute) backStack.add(ReplyRoute)
                            },
                            onOpenPeople = { open(PeopleRoute) },
                            onAddRecording = { openRecording(RecordingRoute()) },
                            greeting = stringResource(greetingAt(LocalTime.now())),
                            places = rememberHomePlaces(),
                            bubble = rememberHomeBubble(openSettings),
                            notes = notes,
                            sections = listOf(
                                HomeSection(
                                    stringResource(R.string.home_section_chats),
                                    listOf(
                                        HomeLink(stringResource(R.string.home_chat_check), HomeIcon.CHAT_CHECK) { open(ChatCheckRoute) },
                                        HomeLink(stringResource(R.string.home_about_you), HomeIcon.ABOUT_YOU) { open(AboutYouRoute) },
                                        HomeLink(stringResource(R.string.home_voice), HomeIcon.STYLE) { open(VoiceRoute) },
                                        HomeLink(stringResource(R.string.home_topics), HomeIcon.TOPICS) { open(TopicsRoute) },
                                        HomeLink(stringResource(R.string.home_keep_in_touch), HomeIcon.IN_TOUCH) { open(KeepInTouchRoute) },
                                    ),
                                ),
                                HomeSection(
                                    stringResource(R.string.home_section_dates),
                                    listOf(
                                        HomeLink(stringResource(R.string.home_dashboard), HomeIcon.DASHBOARD) { open(DashboardRoute) },
                                        HomeLink(stringResource(R.string.home_dates), HomeIcon.DATES) { open(DatesRoute) },
                                        HomeLink(stringResource(R.string.home_plan_finder), HomeIcon.PLANS) {
                                            planChat.clear()
                                            open(PlanFinderRoute)
                                        },
                                        HomeLink(stringResource(R.string.home_safe_date), HomeIcon.SAFE) { open(SafeDateRoute) },
                                    ),
                                ),
                                HomeSection(
                                    stringResource(R.string.home_section_photos),
                                    listOf(
                                        HomeLink(stringResource(R.string.home_photos), HomeIcon.PHOTOS) { open(PhotosRoute) },
                                        HomeLink(stringResource(R.string.home_studio), HomeIcon.STUDIO) { open(StudioRoute) },
                                        HomeLink(stringResource(R.string.home_camera), HomeIcon.CAMERA) { open(PoseRoute) },
                                        HomeLink(stringResource(R.string.home_face_off), HomeIcon.FACE_OFF) { open(FaceOffRoute) },
                                        HomeLink(stringResource(R.string.home_makeover), HomeIcon.MAKEOVER) { open(MakeoverRoute) },
                                        HomeLink(stringResource(R.string.home_insights), HomeIcon.INSIGHTS) { open(InsightsRoute) },
                                    ),
                                ),
                                HomeSection(
                                    stringResource(R.string.home_section_app),
                                    listOf(
                                        HomeLink(stringResource(R.string.home_setup), HomeIcon.SETUP) { open(SetupRoute) },
                                        HomeLink(stringResource(R.string.home_keyboard_rules), HomeIcon.KEYBOARD) { open(KeyboardRulesRoute) },
                                        HomeLink(stringResource(R.string.home_backup), HomeIcon.BACKUP) { open(BackupRoute) },
                                        HomeLink(stringResource(R.string.home_help), HomeIcon.HELP) { open(HelpRoute) },
                                    ),
                                ),
                            ),
                        )
                        OpenSettingsButton(
                            onClick = openSettings,
                            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(4.dp),
                        )
                    }
                }

                ReplyRoute -> NavEntry(key) {
                    ReplyScreen(
                        onBack = goBack,
                        onOpenSettings = openSettings,
                        onReadScreenshotInstead = onReadScreenshotInstead,
                        onAddRecording = { openRecording(RecordingRoute()) },
                        onFindDates = { profile, person ->
                            datesStart = DatesStart(person, profile)
                            open(PersonalDatesRoute)
                        },
                        onFindPlan = { chat, person ->
                            planChat.offer(chat, person)
                            open(PlanFinderRoute)
                        },
                        onOpenAboutYou = { open(AboutYouRoute) },
                    )
                }
                // Who he is, for ideas that sound like him (owner request, 2026-12-30).
                AboutYouRoute -> NavEntry(key) {
                    AboutYouScreen(onBack = goBack)
                }

                SettingsRoute -> NavEntry(key) {
                    SettingsScreen(onBack = goBack)
                }
                // X Vault's people (issue #56). Its ViewModel, with every name and detail it read,
                // is cleared when People leaves the back stack.
                PeopleRoute -> NavEntry(key) {
                    PeopleScreen(onBack = goBack, onAddRecording = { openRecording(RecordingRoute(it.value)) })
                }
                // Reminders and upcoming dates (issue #139).
                DashboardRoute -> NavEntry(key) {
                    DashboardScreen(onBack = goBack)
                }
                // His own photos (issue #140).
                PhotosRoute -> NavEntry(key) {
                    PhotosScreen(onBack = goBack, onOpenSettings = openSettings, onEdit = { open(StudioEditRoute(it)) })
                }
                // Date ideas (issue #141).
                DatesRoute, PersonalDatesRoute -> NavEntry(key) {
                    val context = LocalContext.current
                    DatesScreen(
                        onBack = goBack,
                        start = datesStart.takeIf { key == PersonalDatesRoute },
                        onSuggest = { idea, person ->
                            context.deliverReplyStart(ReplyStart(person, idea))
                            // A new Reply ideas with the idea ready, in place of the one he came from.
                            backStack.removeAll { it == ReplyRoute || it == PersonalDatesRoute }
                            open(ReplyRoute)
                        },
                    )
                }
                // How he writes (issue #142).
                VoiceRoute -> NavEntry(key) {
                    VoiceScreen(onBack = goBack, onAddRecording = { openRecording(RecordingRoute(forStyle = true)) })
                }
                // Warnings and what to do next in a pasted chat (issue #151).
                ChatCheckRoute -> NavEntry(key) {
                    ChatCheckScreen(onBack = goBack)
                }
                // Which photos and lines work (issue #152).
                InsightsRoute -> NavEntry(key) {
                    InsightsScreen(onBack = goBack)
                }
                // Backup and restore (issue #159).
                BackupRoute -> NavEntry(key) {
                    BackupScreen(onBack = goBack)
                }
                // Something to ask about, and who to message next (issues #166 and #163).
                TopicsRoute, DatePrepRoute -> NavEntry(key) {
                    val context = LocalContext.current
                    TopicsScreen(
                        onBack = goBack,
                        forDate = key == DatePrepRoute,
                        dateWith = dateWith,
                        onUseInReply = { text, person ->
                            context.deliverReplyStart(ReplyStart(person, text))
                            open(ReplyRoute)
                        },
                    )
                }
                KeepInTouchRoute -> NavEntry(key) {
                    val context = LocalContext.current
                    KeepInTouchScreen(
                        onBack = goBack,
                        onOpenReply = { person ->
                            context.deliverReplyStart(ReplyStart(person))
                            open(ReplyRoute)
                        },
                    )
                }
                // From a message to the calendar (issue #168).
                PlanFinderRoute -> NavEntry(key) {
                    val context = LocalContext.current
                    PlanFinderScreen(
                        onBack = goBack,
                        initialText = planChat.text,
                        onAddReminder = { title, startMillis -> context.quickReminder().add(title, startMillis, planChat.person?.value) },
                    )
                }
                // The better of two photos, and the whole profile (issues #164 and #158).
                FaceOffRoute -> NavEntry(key) {
                    FaceOffScreen(onBack = goBack)
                }
                MakeoverRoute -> NavEntry(key) {
                    MakeoverScreen(onBack = goBack)
                }
                // Where the keyboard may insert a reply (issue #167).
                KeyboardRulesRoute -> NavEntry(key) {
                    KeyboardRulesScreen(onBack = goBack)
                }
                // How everything works (issue #191).
                HelpRoute -> NavEntry(key) {
                    HelpScreen(
                        onBack = goBack,
                        onOpen = { target ->
                            planChat.clear()
                            open(target.route())
                        },
                        onWhatsNew = { open(WhatsNewRoute) },
                    )
                }
                WhatsNewRoute -> NavEntry(key) {
                    WhatsNewScreen(
                        onBack = goBack,
                        onOpen = { target ->
                            planChat.clear()
                            open(target.route())
                        },
                    )
                }
                // Check-ins during a date (issue #160).
                SafeDateRoute -> NavEntry(key) {
                    SafeDateScreen(onBack = goBack)
                }
                // Photo editor (issue #157).
                StudioRoute -> NavEntry(key) {
                    StudioScreen(onBack = goBack)
                }
                is StudioEditRoute -> NavEntry(key) {
                    StudioScreen(onBack = goBack, photoId = key.photoId)
                }
                // Timer camera (issue #161).
                PoseRoute -> NavEntry(key) {
                    PoseScreen(onBack = goBack)
                }
                // What's ready and what's left (issue #162).
                SetupRoute -> NavEntry(key) {
                    val context = LocalContext.current
                    SetupScreen(
                        onBack = goBack,
                        status = remember(context) { context.setupStatus() },
                        onKeySettings = openSettings,
                        onOverlay = { openAppearOnTopSettings(context) },
                        onAccessibility = { openScreenReadingSettings(context) },
                        onKeyboardList = { openKeyboardList(context) },
                        onMainKeyboard = openSettings,
                        onPeople = { open(PeopleRoute) },
                        onNotifications = { openNotificationSettings(context) },
                    )
                }
                // Screen recordings (issue #118). Leaving it forgets the frames.
                is RecordingRoute -> NavEntry(key) {
                    RecordingScreen(
                        personId = key.personId,
                        onBack = goBack,
                        onChatReady = if (key.forStyle) goBack else openRecordedChat,
                        onOpenSettings = openSettings,
                        forStyle = key.forStyle,
                    )
                }

                else -> error("Unknown route: $key")
            }
        },
    )
}

/** The screen a help page is about. The bubble and the keyboard are set up in Settings. */
private fun HelpTarget.route(): NavKey = when (this) {
    HelpTarget.REPLY -> ReplyRoute
    HelpTarget.PEOPLE -> PeopleRoute
    HelpTarget.ASSIST, HelpTarget.KEYBOARD, HelpTarget.SETTINGS -> SettingsRoute
    HelpTarget.KEYBOARD_RULES -> KeyboardRulesRoute
    HelpTarget.CHAT_CHECK -> ChatCheckRoute
    HelpTarget.VOICE -> VoiceRoute
    HelpTarget.ABOUT_YOU -> AboutYouRoute
    HelpTarget.TOPICS -> TopicsRoute
    HelpTarget.KEEP_IN_TOUCH -> KeepInTouchRoute
    HelpTarget.DASHBOARD -> DashboardRoute
    HelpTarget.DATES -> DatesRoute
    HelpTarget.PLAN_FINDER -> PlanFinderRoute
    HelpTarget.SAFE_DATE -> SafeDateRoute
    HelpTarget.RECORDING -> RecordingRoute()
    HelpTarget.PHOTOS -> PhotosRoute
    HelpTarget.STUDIO -> StudioRoute
    HelpTarget.POSE -> PoseRoute
    HelpTarget.FACE_OFF -> FaceOffRoute
    HelpTarget.MAKEOVER -> MakeoverRoute
    HelpTarget.INSIGHTS -> InsightsRoute
    HelpTarget.SETUP -> SetupRoute
    HelpTarget.BACKUP -> BackupRoute
}

/**
 * Holds a conversation handed from Reply to Plan finder in memory only. Cleared when leaving
 * Plan finder by any Back action so the private chat never lingers in memory.
 */
internal class PlanChatHandoff {
    var text by mutableStateOf<String?>(null)
        private set

    /** Who he'd chosen for that chat, so the plan is known to be with them. */
    var person: ConnectionId? = null
        private set

    fun offer(chat: String, with: ConnectionId? = null) {
        text = chat
        person = with
    }

    fun clear() {
        text = null
        person = null
    }

    override fun toString(): String = "PlanChatHandoff(waiting=${text != null})"
}

/** Pops the back stack and drops any pending plan-finder chat when leaving Plan finder. */
internal fun popParlanceBackStack(
    backStack: MutableList<NavKey>,
    planChat: PlanChatHandoff,
    onExit: () -> Unit,
) {
    if (backStack.lastOrNull() == PlanFinderRoute) planChat.clear()
    if (backStack.size > 1) backStack.removeLastOrNull() else onExit()
}
