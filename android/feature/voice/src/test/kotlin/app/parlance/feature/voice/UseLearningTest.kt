package app.parlance.feature.voice

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** TEST DATA. Learning from use is off until he turns it on, and never keeps a message. */
class UseLearningTest {
    private var saved = StoredVoiceLibrary()
    private val repository = VoiceStyleRepository(
        object : VoiceStore {
            override suspend fun load() = saved
            override suspend fun save(library: StoredVoiceLibrary): Boolean {
                saved = library
                return true
            }
            override suspend fun deleteAll() = true
        },
    )

    @Test
    fun nothingIsLearnedUntilHeTurnsItOnAndThenOnlyHabits() = runBlocking {
        repeat(5) { repository.ideaUsed("FUNNY") }
        repository.ownMessageUsed("TEST haha secret words")
        assertEquals(StoredVoiceLibrary(), saved)

        saved = StoredVoiceLibrary(learnFromUse = true)
        repeat(2) { repository.ideaUsed("FUNNY") }
        assertNull("Not clear yet", repository.favoriteTone())
        repository.ideaUsed("FUNNY")
        assertEquals("FUNNY", repository.favoriteTone())
        repository.ownMessageUsed("TEST haha secret words")
        assertEquals(1, saved.styles.single().profile.messageCount)
        assertFalse("secret words" in kotlinx.serialization.json.Json.encodeToString(StoredVoiceLibrary.serializer(), saved))
    }
}
