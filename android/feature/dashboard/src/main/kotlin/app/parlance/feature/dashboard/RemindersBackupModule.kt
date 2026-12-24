package app.parlance.feature.dashboard

import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
internal object RemindersBackupModule {
    @Provides
    @IntoSet
    fun part(store: ReminderCenter): BackupPart = StoredPart<List<StoredReminder>>(
        id = "dashboard",
        read = store::backupReminders,
        empty = { it.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<List<StoredReminder>>(it) },
        save = { records ->
            require(records.size <= MAX_REMINDERS && records.distinctBy { it.id }.size == records.size)
            for (row in records) {
                require(row.text.isNotBlank() && row.text.length <= MAX_REMINDER_TEXT)
                java.time.LocalDateTime.parse(row.at)
            }
            store.update { state, _ -> state.copy(reminders = records) }.saved
        },
        remap = { rows, ids ->
            rows.mapNotNull { row ->
                if (row.personId == null) row
                else ids[row.personId]?.let { row.copy(personId = it) }
            }
        },
    )
}
