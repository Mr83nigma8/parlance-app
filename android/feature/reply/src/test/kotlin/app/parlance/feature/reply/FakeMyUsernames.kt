package app.parlance.feature.reply

import app.parlance.core.common.ChatAreaFrames
import app.parlance.core.common.ChatSource
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.Usernames

/**
 * TEST FAKE, for tests only: keeps the owner's usernames in memory instead of encrypting them under
 * the Android Keystore. [stored] null stands for saved usernames that can't be read.
 */
class FakeMyUsernames(var stored: List<OwnUsername>? = emptyList()) : MyUsernames {
    var saveWorks = true
    var saves = 0

    override suspend fun load(): List<OwnUsername>? = stored

    override suspend fun save(usernames: List<OwnUsername>): Boolean {
        if (!saveWorks) return false
        saves++
        stored = Usernames.clean(usernames)
        return true
    }
}

/** TEST FAKE, for tests only: records which chat's frame was asked for, instead of showing one over another app. */
class FakeChatAreaFrames(var shows: Boolean = true) : ChatAreaFrames {
    val asked = mutableListOf<ChatSource>()

    override fun adjust(source: ChatSource): Boolean {
        asked += source
        return shows
    }
}
