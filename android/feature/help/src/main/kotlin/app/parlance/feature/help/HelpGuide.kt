package app.parlance.feature.help

/** Home-like grouping for the feature guide list. */
internal enum class HelpGroup {
    CHATS,
    DATES,
    PROFILE,
    APP,
}

/**
 * Reference to a real button or control label inside [module]'s `strings.xml`.
 * Verified by `HelpButtonVerificationTest` so renamed or removed buttons fail CI immediately.
 */
internal data class HelpButtonRef(
    val module: String,
    val label: String,
)

/** One short offline guide page for a Parlance feature (issue #191). */
internal data class HelpFeaturePage(
    val target: HelpTarget,
    val group: HelpGroup,
    val title: String,
    val summary: String,
    val steps: List<String>,
    val leavesPhone: String,
    val neverLeavesPhone: String,
    val buttons: List<HelpButtonRef>,
)

/** One entry in the "Something isn't working" section (issue #191). */
internal data class TroubleshootingTopic(
    val id: String,
    val title: String,
    val cause: String,
    val steps: List<String>,
    val relatedTarget: HelpTarget,
    val relatedFeatureName: String,
    val buttons: List<HelpButtonRef>,
)

/**
 * Offline plain-language guide to every Parlance feature and common troubleshooting steps
 * (issue #191). Uses no screenshots and makes no network requests.
 */
internal object HelpGuide {

    val featurePages: List<HelpFeaturePage> = listOf(
        // --- Chats ---
        HelpFeaturePage(
            target = HelpTarget.REPLY,
            group = HelpGroup.CHATS,
            title = "Reply ideas",
            summary = "Turn a chat into up to five natural reply ideas matched to your goal, tone, and optional saved person profile. What now? under the chat suggests a next step and warns about anything risky, worked out on your phone.",
            steps = listOf(
                "Tap the P bubble on a chat or a profile, or here tap \"Paste\", \"Add screenshots\" for up to 10 pictures, or \"Add recording\" for a screen recording.",
                "A chat or profile read from pictures gets its ideas at once, first on the screen. Tap \"Show all\" to check that Me and Them are right. If it could be someone in People, say so first, or tap \"Choose person\" to use their confirmed details.",
                "Pick your goal and tone, and once you're signed in with ChatGPT in Settings, whether \"ChatGPT\" or \"Gemini\" writes. Then tap \"Get reply ideas\". For plans, \"Use my free times\" offers times your calendar is clear. No chat yet? Tap \"Add recording\" for a recording of their profile, or add screenshots of it and tap \"Read as a profile\", then \"Start the conversation\".",
                "When things get hot, or you'd like them to, set Spice to \"Warm it up\" or \"Hot and heavy\", or tap \"Make them spicier\" under the ideas.",
                "Tap \"Copy and go back\" to return to the chat with an idea copied, or \"Copy\", or \"Use with Parlance Keyboard\" to insert it. Under Say it in your words, type a message or just the idea and tap \"Rewrite with Gemini\" (or \"Rewrite with ChatGPT\"), or \"Shorter\", \"Funnier\", \"Flirtier\" or \"More heartfelt\". \"Edit it\" puts any idea there too.",
            ),
            leavesPhone = "Only when you have a chat or profile read, or tap \"Get reply ideas\", \"Get different ideas\" or \"Rewrite with Gemini\": the masked chat or profile and your own message, any confirmed details for the chosen person, your notes from About you, or downscaled screenshots without metadata go directly to Gemini over HTTPS with logging turned off. If ChatGPT writes, the text for ideas and rewrites goes to OpenAI instead, never pictures.",
            neverLeavesPhone = "Your Gemini key, unconfirmed details, other people in People, hidden names/handles/emails/phones/links, and anything you never tap to send.",
            buttons = listOf(
                HelpButtonRef("reply", "Paste"),
                HelpButtonRef("reply", "Add screenshots"),
                HelpButtonRef("reply", "Add recording"),
                HelpButtonRef("reply", "Choose person"),
                HelpButtonRef("reply", "Get reply ideas"),
                HelpButtonRef("reply", "Get different ideas"),
                HelpButtonRef("reply", "Rewrite with Gemini"),
                HelpButtonRef("reply", "Rewrite with ChatGPT"),
                HelpButtonRef("reply", "ChatGPT"),
                HelpButtonRef("reply", "Gemini"),
                HelpButtonRef("reply", "Shorter"),
                HelpButtonRef("reply", "Funnier"),
                HelpButtonRef("reply", "Flirtier"),
                HelpButtonRef("reply", "More heartfelt"),
                HelpButtonRef("reply", "Edit it"),
                HelpButtonRef("reply", "Start the conversation"),
                HelpButtonRef("reply", "Read as a profile"),
                HelpButtonRef("reply", "Use my free times"),
                HelpButtonRef("reply", "Warm it up"),
                HelpButtonRef("reply", "Hot and heavy"),
                HelpButtonRef("reply", "Make them spicier"),
                HelpButtonRef("reply", "Show all"),
                HelpButtonRef("reply", "Copy and go back"),
                HelpButtonRef("reply", "Copy"),
                HelpButtonRef("reply", "Use with Parlance Keyboard"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.PEOPLE,
            group = HelpGroup.CHATS,
            title = "People",
            summary = "Your encrypted local notebook (X Vault) for keeping each person's name, usernames, and details separate so nothing ever mixes between people.",
            steps = listOf(
                "Tap \"Add person\" and enter a name, a username with its app or website, or both.",
                "Open a person's page to add details, or tap \"Add a username\" to link another app.",
                "Review any suggested details and tap \"Confirm\" only for facts you want Reply ideas allowed to use.",
                "If two entries are the same person, tap \"Merge with someone\" and review both sides before confirming.",
            ),
            leavesPhone = "Nothing leaves People on its own. Confirmed facts for one selected person go to Gemini only when you explicitly ask for reply ideas for that person.",
            neverLeavesPhone = "Unconfirmed details, everyone else in your vault, your database encryption key, and any deleted person (erased and overwritten on the phone).",
            buttons = listOf(
                HelpButtonRef("connections", "Add person"),
                HelpButtonRef("connections", "Add a username"),
                HelpButtonRef("connections", "Confirm"),
                HelpButtonRef("connections", "Merge with someone"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.ASSIST,
            group = HelpGroup.CHATS,
            title = "Parlance Assist bubble",
            summary = "A floating P bubble that works like a screen recording of the chat or profile open in another app, without leaving that app.",
            steps = listOf(
                "In Settings, allow \"Allow Appear on top\" and \"Open accessibility settings\", then switch on \"Show the bubble\". \"Add it to Quick Settings\" puts that switch in your phone's quick panel.",
                "Open a chat or a profile in another app and tap the P bubble. It turns gold and counts the pictures while you scroll through slowly. Touch and hold it to cancel.",
                "Tap \"Done\" on the bubble, check the pictures, then tap \"Read the chat\", \"Write first messages\" or \"Suggest details for a person\". To skip the check, turn on \"Go straight to ideas\" in Settings.",
                "For just the words on the screen, turn off \"Take pictures while you scroll\" in Settings, or touch and hold the P bubble, frame the messages and tap \"Done\" (or \"Whole screen\").",
                "With the phone unfolded, Parlance opens next to the chat, so you see both. Turn off \"Open beside the chat\" in Settings for full screen.",
            ),
            leavesPhone = "Nothing leaves the phone when you tap the bubble. The pictures you leave ticked go to Gemini only when you tap \"Read the chat\", \"Write first messages\" or \"Suggest details for a person\". With \"Go straight to ideas\" on, they go when you tap \"Done\".",
            neverLeavesPhone = "Pictures you untick, and any other app: the bubble pictures only the app you're in, only from one tap to the next, and forgets the pictures when you leave.",
            buttons = listOf(
                HelpButtonRef("settings", "Allow Appear on top"),
                HelpButtonRef("settings", "Open accessibility settings"),
                HelpButtonRef("settings", "Show the bubble"),
                HelpButtonRef("settings", "Add it to Quick Settings"),
                HelpButtonRef("settings", "Take pictures while you scroll"),
                HelpButtonRef("settings", "Go straight to ideas"),
                HelpButtonRef("settings", "Open beside the chat"),
                HelpButtonRef("assist", "Done"),
                HelpButtonRef("assist", "Whole screen"),
                HelpButtonRef("recording", "Read the chat"),
                HelpButtonRef("recording", "Write first messages"),
                HelpButtonRef("recording", "Suggest details for a person"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.KEYBOARD,
            group = HelpGroup.CHATS,
            title = "Parlance Keyboard",
            summary = "A visit-mode keyboard panel that inserts a chosen reply into a chat box in one tap and returns you to your regular keyboard.",
            steps = listOf(
                "Turn on Parlance Keyboard via \"Open keyboard list\" in Settings and pick your regular Main keyboard to return to.",
                "In Reply ideas, tap \"Use with Parlance Keyboard\" under the reply you want. After a chat from the bubble, every idea is there already, and Next idea on the keyboard shows the others.",
                "Switch to Parlance Keyboard in your chat app and tap \"Insert reply\" to put the text into the box.",
                "Tap \"Back to my keyboard\" if Android doesn't switch back automatically.",
            ),
            leavesPhone = "Nothing. Parlance Keyboard has no internet code and asks for no permissions.",
            neverLeavesPhone = "Anything you type, anything already in the text box (it never reads the box), and any password, one-time code, number-only, or private field.",
            buttons = listOf(
                HelpButtonRef("settings", "Open keyboard list"),
                HelpButtonRef("reply", "Use with Parlance Keyboard"),
                HelpButtonRef("keyboard", "Insert reply"),
                HelpButtonRef("keyboard", "Back to my keyboard"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.KEYBOARD_RULES,
            group = HelpGroup.CHATS,
            title = "Keyboard rules",
            summary = "Choose which apps may use Parlance Keyboard and keep banking apps, password managers, authenticators, and wallets off limits.",
            steps = listOf(
                "Scroll or search for an app on your phone and tap it to view its current rule.",
                "Choose \"Starting rule\", \"Allowed\", \"Visit only\", or \"Blocked\" for that app.",
                "Use the pause buttons to temporarily disable Parlance Keyboard in that app for 1, 8, or 24 hours.",
                "Tap \"Reset to the starting rules\" at any time to restore the built-in safety defaults.",
            ),
            leavesPhone = "Nothing. App discovery uses Android's launcher list locally and sends nothing off the phone.",
            neverLeavesPhone = "Your installed app list, your per-app rules (stored encrypted on the phone), and password/code/PIN/card fields which always stay blocked.",
            buttons = listOf(
                HelpButtonRef("keyboardrules", "Starting rule"),
                HelpButtonRef("keyboardrules", "Allowed"),
                HelpButtonRef("keyboardrules", "Visit only"),
                HelpButtonRef("keyboardrules", "Blocked"),
                HelpButtonRef("keyboardrules", "Reset to the starting rules"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.CHAT_CHECK,
            group = HelpGroup.CHATS,
            title = "Chat check",
            summary = "An on-device check (X Shield) that spots scam patterns, pressure tactics, or off-balance momentum in a pasted conversation.",
            steps = listOf(
                "Tap \"Paste\" or type a conversation into the box.",
                "Tap any message bubble to fix who sent it (\"Me\", \"Them\", or \"Not sure\").",
                "Read any flagged warnings linked to specific messages and the suggested next step.",
                "Tap \"Clear\" when finished to wipe the chat from memory.",
            ),
            leavesPhone = "Nothing. Every safety and momentum check runs 100% on your phone with no AI call.",
            neverLeavesPhone = "Any pasted messages, sender edits, or check results — nothing is saved to disk or sent anywhere.",
            buttons = listOf(
                HelpButtonRef("chatcheck", "Paste"),
                HelpButtonRef("chatcheck", "Me"),
                HelpButtonRef("chatcheck", "Them"),
                HelpButtonRef("chatcheck", "Not sure"),
                HelpButtonRef("chatcheck", "Clear"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.ABOUT_YOU,
            group = HelpGroup.CHATS,
            title = "About you",
            summary = "What you love, how you joke and what you're looking for, so ideas sound like you and only say things about you that are true. ChatGPT can't share its memory with other apps, but you can bring it over yourself.",
            steps = listOf(
                "Tap \"Ask ChatGPT\". It opens with a question about you. If the message box is empty, touch and hold it and tap Paste. Then send it.",
                "Copy ChatGPT's answer, come back and tap \"Paste the answer\". The same question works in Gemini or Claude: tap \"Copy the question\".",
                "Tap a note to change it, or the X beside it to take it out. \"Undo\" brings back the last one.",
                "Type anything else under Add something yourself and tap \"Add\". A newer answer never replaces what you wrote.",
                "Turn off \"Use these in ideas\" to keep your notes without using them.",
            ),
            leavesPhone = "Your notes go to Gemini along with reply ideas, rewrites and date ideas, with phone numbers, email addresses and links hidden. The question for ChatGPT holds nothing about you.",
            neverLeavesPhone = "The encrypted file with your notes, and every note you took out. It leaves only in a Parlance backup you make yourself.",
            buttons = listOf(
                HelpButtonRef("aboutyou", "Ask ChatGPT"),
                HelpButtonRef("aboutyou", "Paste the answer"),
                HelpButtonRef("aboutyou", "Copy the question"),
                HelpButtonRef("aboutyou", "Undo"),
                HelpButtonRef("aboutyou", "Add"),
                HelpButtonRef("aboutyou", "Use these in ideas"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.VOICE,
            group = HelpGroup.CHATS,
            title = "Your style",
            summary = "Learn your natural writing habits from messages you wrote so Reply ideas sound like you instead of a robot.",
            steps = listOf(
                "Tap \"New style\" if you want separate styles (such as Dating, Friends, or Work).",
                "Tap \"Add a screen recording\" to learn from a whole conversation. Check the pictures, then confirm which messages are yours.",
                "Paste only your own lines and tap \"Learn from pasted messages\", or tap \"Import a chat file\" and confirm \"Use only my messages\".",
                "Review the plain-English traits Parlance learned and remove any trait that doesn't feel right.",
                "Toggle \"Pause Your style\" whenever you want Reply ideas without style guidance.",
            ),
            leavesPhone = "Only a short one-line summary of your active style habits (never your messages) goes with Reply ideas unless paused. If you add a screen recording, the pictures you leave ticked go to Gemini to be read.",
            neverLeavesPhone = "Your pasted messages, imported chat files, the recording itself, and your encrypted style file.",
            buttons = listOf(
                HelpButtonRef("voice", "New style"),
                HelpButtonRef("voice", "Learn from pasted messages"),
                HelpButtonRef("voice", "Add a screen recording"),
                HelpButtonRef("voice", "Import a chat file"),
                HelpButtonRef("voice", "Use only my messages"),
                HelpButtonRef("voice", "Pause Your style"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.TOPICS,
            group = HelpGroup.CHATS,
            title = "Things to talk about",
            summary = "Browse offline conversation starters matched to a topic, stage, tone, or one person's confirmed interests in People.",
            steps = listOf(
                "Pick a person from People (or leave it on Anyone) and choose a stage, tone, or interest filter.",
                "Tap \"Surprise me\" whenever you want a fresh mix of starting points.",
                "Tap \"Copy\" to copy a line, \"Save\" to bookmark it, or \"Mark used\" so it isn't offered for that person again.",
                "Tap \"Ask it my way\" to open Reply ideas with that topic ready to put in your own words.",
            ),
            leavesPhone = "Nothing leaves while browsing. Only if you tap \"Ask it my way\" and then ask Gemini in Reply ideas is that topic line included.",
            neverLeavesPhone = "Your saved and used marks (stored encrypted using opaque IDs only, without names or prompt text) and your People vault.",
            buttons = listOf(
                HelpButtonRef("topics", "Surprise me"),
                HelpButtonRef("topics", "Copy"),
                HelpButtonRef("topics", "Save"),
                HelpButtonRef("topics", "Mark used"),
                HelpButtonRef("topics", "Ask it my way"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.KEEP_IN_TOUCH,
            group = HelpGroup.CHATS,
            title = "Keep in touch",
            summary = "Track whose turn it is to reply without storing any chat text, so good conversations don't quietly slip away.",
            steps = listOf(
                "Tap \"Choose from People\" to add someone you're chatting with.",
                "Tap \"Record a message\" and pick \"I just wrote\" or \"They just wrote\" to log the latest turn.",
                "Check the grouped lists to see who wrote last, who you're waiting on, or who has gone quiet. A chat you have Parlance read with someone in People is logged by itself.",
                "Tap \"Snooze for a day\" to hide someone until tomorrow.",
            ),
            leavesPhone = "Nothing. Turn history and grouping stay completely offline on your phone.",
            neverLeavesPhone = "Message content (never entered or stored), names (read from People on demand), and your encrypted turn log.",
            buttons = listOf(
                HelpButtonRef("keepintouch", "Choose from People"),
                HelpButtonRef("keepintouch", "Record a message"),
                HelpButtonRef("keepintouch", "I just wrote"),
                HelpButtonRef("keepintouch", "They just wrote"),
                HelpButtonRef("keepintouch", "Snooze for a day"),
            ),
        ),

        // --- Dates and reminders ---
        HelpFeaturePage(
            target = HelpTarget.DASHBOARD,
            group = HelpGroup.DATES,
            title = "Dashboard",
            summary = "See upcoming birthdays, holidays, and personal reminders in one quiet place with discreet lock-screen notifications.",
            steps = listOf(
                "If alerts are off, tap \"Turn on notifications\" (or \"Open Android's settings\") so reminders can ring on time.",
                "Tap \"Add a reminder\" to schedule a discreet alert linked to a person or note.",
                "Use \"Snooze\" on an active reminder to push it back by an hour, a day, or a week.",
                "Adjust quiet hours, daily alert limits, or per-person alerts anytime.",
                "The next few things also show under People when you open Parlance, with questions to ask before a date and a follow-up after it. Turn off \"Show on the home screen\" in Dashboard Settings if you'd rather not see them there.",
            ),
            leavesPhone = "Nothing. Reminders and notification schedules run locally through Android alarms and notifications.",
            neverLeavesPhone = "Your reminder notes, person IDs (stored encrypted on this phone), and private details — lock-screen notifications stay discreet by default.",
            buttons = listOf(
                HelpButtonRef("dashboard", "Turn on notifications"),
                HelpButtonRef("dashboard", "Open Android's settings"),
                HelpButtonRef("dashboard", "Add a reminder"),
                HelpButtonRef("dashboard", "Snooze"),
                HelpButtonRef("dashboard", "Show on the home screen"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.DATES,
            group = HelpGroup.DATES,
            title = "Date ideas",
            summary = "Generate realistic date ideas on your phone filtered by stage, budget, setting, and a person's confirmed interests.",
            steps = listOf(
                "Tap \"Choose from People\" to tailor ideas to someone's confirmed interests, or tap \"Plan without a person\".",
                "Pick the stage, budget limit, and indoor/outdoor setting.",
                "For dates made for them, add their bio if you like and tap \"Ask Gemini for ideas\". Gemini uses the likes and dislikes you confirmed in People.",
                "Tap \"Show ideas\" to browse tailored date plans, checklists, and conversation starters.",
                "Tap \"Find places\" on an idea to see real places near you in Google Maps, with ratings and opening hours.",
            ),
            leavesPhone = "When you tap \"Ask Gemini for ideas\", that person's confirmed details, the bio you added and your notes from About you go to Gemini with names hidden. When you tap \"Find places\", only the kind of place goes to Google Maps. Everything else stays on your phone.",
            neverLeavesPhone = "Saved date lists, checklists, details you haven't confirmed, and everyone else in People.",
            buttons = listOf(
                HelpButtonRef("dates", "Choose from People"),
                HelpButtonRef("dates", "Plan without a person"),
                HelpButtonRef("dates", "Show ideas"),
                HelpButtonRef("dates", "Ask Gemini for ideas"),
                HelpButtonRef("dates", "Find places"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.PLAN_FINDER,
            group = HelpGroup.DATES,
            title = "Plan finder",
            summary = "Pull dates and meetup times out of a message on your phone and open your calendar app with the event filled in.",
            steps = listOf(
                "Tap \"Paste\" or type a message mentioning a day or clock time.",
                "Check the highlighted match, pick the right date if a phrase is ambiguous, and review Title, date, time, and place.",
                "If the time has already passed, tap \"Move to next day\" to shift it forward.",
                "Tap \"Add to calendar\" to open your calendar app (nothing is saved until you confirm there), or tap \"Clear\" to erase the text.",
                "Tap \"Remind me too\" to add a reminder to your Dashboard as well.",
            ),
            leavesPhone = "Nothing. Time detection runs locally on your phone; tapping \"Add to calendar\" only hands the draft to your own calendar app.",
            neverLeavesPhone = "Pasted messages and event drafts, which vanish when you clear or leave the screen. A reminder you add is kept encrypted on your phone.",
            buttons = listOf(
                HelpButtonRef("planfinder", "Paste"),
                HelpButtonRef("planfinder", "Move to next day"),
                HelpButtonRef("planfinder", "Add to calendar"),
                HelpButtonRef("planfinder", "Remind me too"),
                HelpButtonRef("planfinder", "Clear"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.SAFE_DATE,
            group = HelpGroup.DATES,
            title = "Safe date",
            summary = "A local check-in timer for dates that reminds you to tap in at regular intervals and prepares an optional check-in message if you miss one.",
            steps = listOf(
                "Enter where you're meeting, start and end times, check-in interval, and an optional trusted person.",
                "Tap \"Turn on check-ins\" to start the local discreet timer.",
                "When a check-in arrives, tap \"I’m OK\", \"Snooze 10 min\", or \"Extend 30 min\".",
                "Tap \"End\" when you're safely home to remove the plan and contact details.",
            ),
            leavesPhone = "Nothing leaves automatically. Safe date never sends SMS or shares your location on its own.",
            neverLeavesPhone = "Your date location, timer schedule, and optional trusted contact (encrypted locally and deleted as soon as you tap \"End\").",
            buttons = listOf(
                HelpButtonRef("safedate", "Turn on check-ins"),
                HelpButtonRef("safedate", "I’m OK"),
                HelpButtonRef("safedate", "Snooze 10 min"),
                HelpButtonRef("safedate", "Extend 30 min"),
                HelpButtonRef("safedate", "End"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.RECORDING,
            group = HelpGroup.DATES,
            title = "Screen recording",
            summary = "Turn a short screen recording of a long chat or a profile into replies, first messages or saved details, without taking ten separate screenshots.",
            steps = listOf(
                "Tap \"Choose a recording\" (or share a recording directly into Parlance).",
                "Review the picked frames on your phone and untick any frame you don't want used.",
                "For a chat, tap \"Read the chat\" to open it in Reply ideas. If part of it is unclear, Parlance shows you where first: then tap \"Use this chat\".",
                "For a profile, tap \"Write first messages\" for ways to introduce yourself, or \"Suggest details for a person\" to save what it says. \"Someone new\" adds them to People first.",
                "Tap \"Save as screenshots\" to keep the ticked frames in your gallery.",
            ),
            leavesPhone = "Only the ticked, downscaled frames (stripped of metadata) go to Gemini, and only when you tap \"Read the chat\", \"Write first messages\" or \"Suggest details for a person\". The first two then ask for ideas about what was read.",
            neverLeavesPhone = "The original video file, unticked frames, and anything when you choose \"Save as screenshots\".",
            buttons = listOf(
                HelpButtonRef("recording", "Choose a recording"),
                HelpButtonRef("recording", "Read the chat"),
                HelpButtonRef("recording", "Write first messages"),
                HelpButtonRef("recording", "Suggest details for a person"),
                HelpButtonRef("recording", "Someone new"),
                HelpButtonRef("recording", "Save as screenshots"),
                HelpButtonRef("recording", "Use this chat"),
            ),
        ),

        // --- Photos and profile ---
        HelpFeaturePage(
            target = HelpTarget.PHOTOS,
            group = HelpGroup.PROFILE,
            title = "Photos",
            summary = "Organize your profile photos, check blur and duplicates on your phone, optionally ask Gemini to rate photo craft, and arrange your 6- or 9-photo lineup.",
            steps = listOf(
                "In Library, tap \"Add photos\" to pick photos without full-library access, or use Check to tap \"Scan all my photos\" on your phone.",
                "Tag categories and mark favorites or your main photo on the phone.",
                "In Ratings, tap \"Tick all unrated\" or select specific photos if you want Gemini to rate lighting, clarity, and composition.",
                "In Lineup, arrange your slots, check what categories are missing, and tap \"Save to gallery\" when ready.",
                "Open a photo and tap \"Edit\" to improve it. The edited one is filed beside it, and the original stays.",
            ),
            leavesPhone = "Only the exact photos you tick and explicitly submit on the Ratings tab go to Gemini as downscaled JPEGs without metadata (judging craft, never looks).",
            neverLeavesPhone = "Your full photo library scan, unticked photos, original files, and encrypted library index on your phone.",
            buttons = listOf(
                HelpButtonRef("photos", "Add photos"),
                HelpButtonRef("photos", "Scan all my photos"),
                HelpButtonRef("photos", "Tick all unrated"),
                HelpButtonRef("photos", "Save to gallery"),
                HelpButtonRef("photos", "Edit"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.STUDIO,
            group = HelpGroup.PROFILE,
            title = "Photo editor",
            summary = "Make clean, non-destructive photo adjustments (lighting, crop, rotate, straighten, warmth) on your phone and export a fresh copy.",
            steps = listOf(
                "Tap \"Open photo\" to pick an image from your phone.",
                "Tap \"Auto enhance\" or adjust exposure, contrast, warmth, and crop sliders.",
                "Tap \"Compare with original\" (or hold the preview) to check your changes, and use \"Undo\" anytime.",
                "Tap \"Save a copy\" to export a fresh JPEG to Pictures/Parlance without touching the original.",
                "Tap \"Add to Parlance Photos\" to keep the edited photo in Photos, encrypted.",
            ),
            leavesPhone = "Only when you tap \"Clean background\" and confirm: that one photo, without its location, goes to Gemini. Every other edit runs on your phone.",
            neverLeavesPhone = "A photo's location and details, and any photo you don't send.",
            buttons = listOf(
                HelpButtonRef("studio", "Open photo"),
                HelpButtonRef("studio", "Auto enhance"),
                HelpButtonRef("studio", "Compare with original"),
                HelpButtonRef("studio", "Undo"),
                HelpButtonRef("studio", "Save a copy"),
                HelpButtonRef("studio", "Add to Parlance Photos"),
                HelpButtonRef("studio", "Clean background"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.POSE,
            group = HelpGroup.PROFILE,
            title = "Camera",
            summary = "A hands-free timer and burst camera designed for taking your own profile photos, including Fold tabletop mode.",
            steps = listOf(
                "Tap \"Open camera\", choose front or back camera, and set a 3, 5, or 10 second countdown.",
                "Pick single shot, \"Burst of 3\", or \"Auto · 3 timed shots\" and optionally enable spoken countdown.",
                "Tap \"Take photo\" and step into frame.",
                "Review each shot in memory and tap \"Keep\" for ones you want in Pictures/Parlance, \"Add to Parlance Photos\" to file them under Everyday, or \"Delete\" to drop them.",
            ),
            leavesPhone = "Nothing. Camera capture, countdown speech (using your phone's offline voice), and review stay completely on the phone.",
            neverLeavesPhone = "Every shot. Ones you don't keep or add are only ever in memory.",
            buttons = listOf(
                HelpButtonRef("pose", "Open camera"),
                HelpButtonRef("pose", "Burst of 3"),
                HelpButtonRef("pose", "Auto · 3 timed shots"),
                HelpButtonRef("pose", "Take photo"),
                HelpButtonRef("pose", "Keep"),
                HelpButtonRef("pose", "Add to Parlance Photos"),
                HelpButtonRef("pose", "Delete"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.FACE_OFF,
            group = HelpGroup.PROFILE,
            title = "Photo face-off",
            summary = "Rank your candidate photos privately two at a time — on your own or by handing the phone to a friend in Friend mode.",
            steps = listOf(
                "Pick a category and tap \"Choose photos\" to select the photos you want to compare.",
                "Turn on \"Friend mode\" if you're handing your unlocked phone to a friend so rankings and navigation stay hidden.",
                "Tap \"Start comparing\" and pick the stronger photo in each pair (or tap \"Too close to call\").",
                "Tap \"Finish and keep ranking\" to save the final ranking and drop temporary copies.",
            ),
            leavesPhone = "Nothing. Photo face-off never calls AI, never scores attractiveness, and never uses the internet.",
            neverLeavesPhone = "Your photos (temporary copies are encrypted during an open round and deleted on finish) and your saved rankings.",
            buttons = listOf(
                HelpButtonRef("faceoff", "Choose photos"),
                HelpButtonRef("faceoff", "Friend mode"),
                HelpButtonRef("faceoff", "Start comparing"),
                HelpButtonRef("faceoff", "Too close to call"),
                HelpButtonRef("faceoff", "Finish and keep ranking"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.MAKEOVER,
            group = HelpGroup.PROFILE,
            title = "Profile makeover",
            summary = "Check your dating bio, prompt answers, and photo lineup together on your phone to see what to improve first and track progress over time.",
            steps = listOf(
                "Pick your app (Hinge, Tinder, Bumble, or Other) and type or paste your bio.",
                "Tap \"Add prompt\" to check each prompt answer with live highlighted tips.",
                "Your lineup from Photos is counted by itself. You can also tap \"Add photo slot\" to describe one.",
                "Tap \"Save report\" to snapshot your score for before-and-after comparisons, or \"Delete all saved data\" to wipe it.",
                "Tap \"Suggest better wording\" for new ideas for your bio from Gemini.",
            ),
            leavesPhone = "Live writing checks, readiness scores, and saved snapshots run 100% on your phone. \"Suggest better wording\" sends the bio you typed to Gemini, only when you tap it.",
            neverLeavesPhone = "Your saved drafts, encrypted snapshot history, encryption key, and your actual photos.",
            buttons = listOf(
                HelpButtonRef("makeover", "Add prompt"),
                HelpButtonRef("makeover", "Add photo slot"),
                HelpButtonRef("makeover", "Suggest better wording"),
                HelpButtonRef("makeover", "Save report"),
                HelpButtonRef("makeover", "Delete all saved data"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.INSIGHTS,
            group = HelpGroup.PROFILE,
            title = "What works",
            summary = "Log which profile versions (photos, bio, prompts, or openers) you ran and compare honest, clearly labeled results.",
            steps = listOf(
                "Tap \"Add a version\" (or \"Add version\") and name the photo set, bio, prompts, or opener style you tried.",
                "Tap \"Add results\" to log actual, user-reported, or estimated counts with dates.",
                "Compare any two versions to see rates, confidence ranges, and plain-English guidance.",
                "Tap \"Delete\" whenever you want to remove an entry or version.",
            ),
            leavesPhone = "Nothing. All versions, counts, statistics, and comparisons run locally on your phone.",
            neverLeavesPhone = "Your logged counts, version notes, and encrypted insights file.",
            buttons = listOf(
                HelpButtonRef("insights", "Add a version"),
                HelpButtonRef("insights", "Add version"),
                HelpButtonRef("insights", "Add results"),
                HelpButtonRef("insights", "Delete"),
            ),
        ),

        // --- Parlance and setup ---
        HelpFeaturePage(
            target = HelpTarget.SETUP,
            group = HelpGroup.APP,
            title = "Setup",
            summary = "A step-by-step readiness checklist for your Gemini key, Assist bubble, Parlance Keyboard, notifications, first person, and Fold tips.",
            steps = listOf(
                "Check which items show Ready vs Needs setup — you can use the rest of Parlance at any time.",
                "Use \"Open key settings\", \"Open appear on top\", \"Open Accessibility\", \"Open keyboard list\", or \"Open People\" to finish each item.",
                "Tap \"Skip\" to hide any optional step for now, or \"Resume\" to bring it back.",
                "Review \"Samsung Fold tips\" for smooth cover-to-inner folding on Galaxy Z Fold.",
                "To lock Parlance, open its Settings and turn on \"Ask for my fingerprint\".",
            ),
            leavesPhone = "Nothing. Every permission and readiness check runs locally on Android.",
            neverLeavesPhone = "Your setup progress and skip preferences (stored in an encrypted no-backup file on your phone).",
            buttons = listOf(
                HelpButtonRef("setup", "Open key settings"),
                HelpButtonRef("setup", "Open appear on top"),
                HelpButtonRef("setup", "Open Accessibility"),
                HelpButtonRef("setup", "Open keyboard list"),
                HelpButtonRef("setup", "Open People"),
                HelpButtonRef("setup", "Skip"),
                HelpButtonRef("setup", "Resume"),
                HelpButtonRef("setup", "Samsung Fold tips"),
                HelpButtonRef("settings", "Ask for my fingerprint"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.BACKUP,
            group = HelpGroup.APP,
            title = "Backup",
            summary = "Save People, reminders, writing styles and your other saved lists to one password-encrypted file you control, and choose what to restore.",
            steps = listOf(
                "Under Save a backup, pick a strong password only you know and type it twice.",
                "Tap \"Save backup\" and choose where to save the encrypted file (such as local storage or Google Drive).",
                "To restore on this or another phone, tap \"Choose a backup\", enter the password, and tap \"Open backup\".",
                "Tick what you want back, then tap \"Restore selected\". Anything marked Replace overwrites what's on this phone.",
            ),
            leavesPhone = "Nothing is uploaded by Parlance itself — the encrypted file leaves your phone only if you save it to a cloud folder or copy it yourself.",
            neverLeavesPhone = "Your backup password (never stored or recoverable), and your photos, chats and Gemini key, which are never in a backup.",
            buttons = listOf(
                HelpButtonRef("backup", "Save backup"),
                HelpButtonRef("backup", "Choose a backup"),
                HelpButtonRef("backup", "Open backup"),
                HelpButtonRef("backup", "Restore selected"),
            ),
        ),
        HelpFeaturePage(
            target = HelpTarget.SETTINGS,
            group = HelpGroup.APP,
            title = "Settings",
            summary = "Manage your Gemini API key, who writes your replies, daily request limit, Parlance Keyboard, Parlance bubble permissions, and your own usernames.",
            steps = listOf(
                "Paste your Gemini API key, tap \"Save key\", and tap \"Test the key\" to confirm Gemini accepts it.",
                "To have your own ChatGPT write your replies, tap \"Sign in with ChatGPT\" and allow it on its page. \"See what it uses\" opens your allowance, and \"Disconnect ChatGPT\" ends it.",
                "Set your daily request cap and tap \"Save limit\" to protect your Google AI Pro credit.",
                "Turn on \"Show the bubble\" or open \"Open keyboard list\" to set up the Assist bubble and keyboard.",
                "Under My usernames, tap \"Add\" so Parlance recognizes your own messages automatically in website chats.",
            ),
            leavesPhone = "Only when you tap \"Test the key\": one tiny test request goes to Gemini over HTTPS with your key in the header and logging turned off. \"Sign in with ChatGPT\" opens OpenAI's own page in your browser.",
            neverLeavesPhone = "Your ChatGPT password, which Parlance never sees, your daily count, and your encrypted usernames list. Your Gemini key and ChatGPT sign-in are encrypted under Android Keystore, and each goes only to the company it's for.",
            buttons = listOf(
                HelpButtonRef("settings", "Save key"),
                HelpButtonRef("settings", "Test the key"),
                HelpButtonRef("settings", "Sign in with ChatGPT"),
                HelpButtonRef("settings", "See what it uses"),
                HelpButtonRef("settings", "Disconnect ChatGPT"),
                HelpButtonRef("settings", "Save limit"),
                HelpButtonRef("settings", "Show the bubble"),
                HelpButtonRef("settings", "Open keyboard list"),
                HelpButtonRef("settings", "Add"),
            ),
        ),
    )

    val troubleshooting: List<TroubleshootingTopic> = listOf(
        TroubleshootingTopic(
            id = "bubble_not_showing",
            title = "The bubble isn't showing",
            cause = "Android hides floating bubbles until both Appear on top and Accessibility are allowed, and the switch in Settings is on.",
            steps = listOf(
                "Open Settings and tap \"Allow Appear on top\" to allow Parlance to draw over other apps.",
                "Tap \"Open accessibility settings\" and turn on Parlance Assist.",
                "Back in Settings, turn on \"Show the bubble\" (if you dragged the bubble to ✕ earlier, turning it back on restores it).",
                "Check Android notification permissions if the bubble disappears after leaving Parlance.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("settings", "Allow Appear on top"),
                HelpButtonRef("settings", "Open accessibility settings"),
                HelpButtonRef("settings", "Show the bubble"),
            ),
        ),
        TroubleshootingTopic(
            id = "restricted_settings",
            title = "Restricted settings blocks screen reading",
            cause = "Because Parlance is installed directly as an APK rather than from Google Play, Android blocks Accessibility until you allow restricted settings once.",
            steps = listOf(
                "In Settings, tap \"Open App info\" for Parlance.",
                "Tap the three-dot menu (⋮) in the top-right corner of Android's App info screen and tap Allow restricted settings.",
                "Unlock with your fingerprint or PIN if Android asks.",
                "Return to Settings and tap \"Open accessibility settings\" — Parlance Assist can now be switched on.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("settings", "Open App info"),
                HelpButtonRef("settings", "Open accessibility settings"),
            ),
        ),
        TroubleshootingTopic(
            id = "keyboard_not_switching_back",
            title = "The keyboard isn't switching back",
            cause = "Some Android versions won't let an input method jump straight back to another keyboard unless you picked your Main keyboard in Settings or use Android's switcher.",
            steps = listOf(
                "Open Settings and choose your everyday keyboard (such as Samsung Keyboard or Gboard) under Main keyboard.",
                "After tapping \"Insert reply\", tap \"Back to my keyboard\" on the Parlance Keyboard panel.",
                "If Android still stays on Parlance Keyboard, tap \"Open keyboard list\" (or the keyboard icon in Android's bottom navigation bar) to pick your regular keyboard.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("keyboard", "Insert reply"),
                HelpButtonRef("keyboard", "Back to my keyboard"),
                HelpButtonRef("settings", "Open keyboard list"),
            ),
        ),
        TroubleshootingTopic(
            id = "chatgpt_sign_in",
            title = "ChatGPT's sign-in doesn't finish",
            cause = "ChatGPT's page hands its answer to Parlance on your phone. That only works from your browser, while Parlance is waiting for it.",
            steps = listOf(
                "On ChatGPT's page, sign in the way you always do and tap Allow. If Parlance doesn't come back by itself, open it and wait a few seconds.",
                "If Settings still waits, tap \"Cancel\", then \"Sign in with ChatGPT\" again.",
                "If it says ChatGPT didn't let Parlance use your plan, check that the page shows the account your plan is on, then tap \"Sign in again\" and allow it.",
                "If the page itself shows an error, for example after you removed Parlance in ChatGPT's settings, tap \"Disconnect ChatGPT\" and sign in as new.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("settings", "Cancel"),
                HelpButtonRef("settings", "Sign in with ChatGPT"),
                HelpButtonRef("settings", "Sign in again"),
                HelpButtonRef("settings", "Disconnect ChatGPT"),
            ),
        ),
        TroubleshootingTopic(
            id = "refused_gemini_key",
            title = "Gemini refused my API key",
            cause = "The key may have a stray space, may have been revoked or rotated in Google AI Studio, or its Google Cloud project may need billing enabled.",
            steps = listOf(
                "Open Settings and tap \"Replace\" under Gemini API key.",
                "Copy a fresh key from Google AI Studio, paste it, and tap \"Save key\".",
                "Tap \"Test the key\" to confirm Gemini accepts it.",
                "If it still fails with a quota or billing message, verify your Google AI Pro monthly credit at Google AI Studio billing.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("settings", "Replace"),
                HelpButtonRef("settings", "Save key"),
                HelpButtonRef("settings", "Test the key"),
            ),
        ),
        TroubleshootingTopic(
            id = "daily_limit",
            title = "Daily limit reached",
            cause = "Parlance tracks how many Gemini requests you make each day on your phone (default 50) to protect your monthly credit from surprises.",
            steps = listOf(
                "Wait until tomorrow for the local counter to reset automatically.",
                "If you want more requests today, open Settings, raise Requests a day, and tap \"Save limit\".",
                "Remember that offline tools — Chat check, Plan finder, Things to talk about, Date ideas, Photo editor, and Profile makeover live checks — never count against the limit.",
            ),
            relatedTarget = HelpTarget.SETTINGS,
            relatedFeatureName = "Settings",
            buttons = listOf(
                HelpButtonRef("settings", "Save limit"),
            ),
        ),
        TroubleshootingTopic(
            id = "late_reminders",
            title = "Reminders arrive late or don't ring",
            cause = "Samsung's battery optimization or disabled notification/alarm permissions can delay background reminders.",
            steps = listOf(
                "Open Dashboard and tap \"Turn on notifications\" if alerts are off.",
                "Tap \"Open Android's settings\" to confirm notifications and exact alarms are allowed for Parlance.",
                "In Samsung Battery settings, set Parlance to Unrestricted and make sure it isn't in Sleeping or Deep sleeping apps.",
            ),
            relatedTarget = HelpTarget.DASHBOARD,
            relatedFeatureName = "Dashboard",
            buttons = listOf(
                HelpButtonRef("dashboard", "Turn on notifications"),
                HelpButtonRef("dashboard", "Open Android's settings"),
            ),
        ),
        TroubleshootingTopic(
            id = "folding_closes_app",
            title = "Folding closes or restarts the app",
            cause = "By default, Samsung One UI can lock or restart apps when closing from the inner screen to the cover screen unless Continue apps on cover screen is turned on.",
            steps = listOf(
                "Open Setup and read \"Samsung Fold tips\".",
                "In Samsung Settings → Display → Continue apps on cover screen, turn on Parlance.",
                "Keep Parlance out of Samsung's Deep sleeping apps so Android doesn't kill in-memory drafts while folded.",
            ),
            relatedTarget = HelpTarget.SETUP,
            relatedFeatureName = "Setup",
            buttons = listOf(
                HelpButtonRef("setup", "Samsung Fold tips"),
            ),
        ),
    )

    fun pageFor(target: HelpTarget): HelpFeaturePage =
        featurePages.first { it.target == target }

    fun searchPages(query: String): List<HelpFeaturePage> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return featurePages
        return featurePages.filter { page ->
            page.title.lowercase().contains(needle) ||
                page.summary.lowercase().contains(needle) ||
                page.steps.any { it.lowercase().contains(needle) } ||
                page.leavesPhone.lowercase().contains(needle) ||
                page.neverLeavesPhone.lowercase().contains(needle) ||
                page.buttons.any { it.label.lowercase().contains(needle) }
        }
    }

    fun searchTroubleshooting(query: String): List<TroubleshootingTopic> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return troubleshooting
        return troubleshooting.filter { topic ->
            topic.title.lowercase().contains(needle) ||
                topic.cause.lowercase().contains(needle) ||
                topic.steps.any { it.lowercase().contains(needle) } ||
                topic.relatedFeatureName.lowercase().contains(needle) ||
                topic.buttons.any { it.label.lowercase().contains(needle) }
        }
    }
}
