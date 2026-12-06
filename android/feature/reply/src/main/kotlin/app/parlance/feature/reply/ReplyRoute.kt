package app.parlance.feature.reply

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Navigation key for the reply screen. It carries no conversation: Android saves navigation keys,
 * and a conversation must never be written anywhere. Shared text goes through [SharedConversationInbox].
 */
@Serializable
data object ReplyRoute : NavKey
