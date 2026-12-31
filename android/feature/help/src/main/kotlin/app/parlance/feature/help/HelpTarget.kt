package app.parlance.feature.help

/**
 * Every Parlance feature that can be opened straight from its Help page or a related
 * troubleshooting entry (issue #191). The coordinator maps each entry to its navigation route.
 */
enum class HelpTarget {
    REPLY,
    PEOPLE,
    ASSIST,
    KEYBOARD,
    KEYBOARD_RULES,
    CHAT_CHECK,
    VOICE,
    ABOUT_YOU,
    TOPICS,
    KEEP_IN_TOUCH,
    DASHBOARD,
    DATES,
    PLAN_FINDER,
    SAFE_DATE,
    RECORDING,
    PHOTOS,
    STUDIO,
    POSE,
    FACE_OFF,
    MAKEOVER,
    INSIGHTS,
    SETUP,
    BACKUP,
    SETTINGS,
}
