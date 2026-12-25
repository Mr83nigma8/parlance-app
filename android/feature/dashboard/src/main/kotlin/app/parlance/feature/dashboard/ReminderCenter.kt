package app.parlance.feature.dashboard

import java.time.Clock
import java.time.MonthDay
import java.time.ZonedDateTime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * How things stand now, for the screen.
 *
 * @property state null when the saved reminders can't be read.
 * @property people null when X Vault can't be read.
 * @property blocked Android is blocking the notifications.
 */
internal class DashboardSnapshot(
    val state: DashboardState?,
    val people: List<DashboardPerson>?,
    val blocked: Boolean,
    val now: ZonedDateTime,
) {
    override fun toString(): String = "DashboardSnapshot(readable=${state != null})"
}

/** @property saved false if the change couldn't be saved, so nothing changed. */
internal class DashboardUpdate(val saved: Boolean, val snapshot: DashboardSnapshot)

/**
 * The one place that changes reminders, shows what's due and sets the next alarm. The screen, the
 * alarm and Android's restart, clock and update broadcasts all come through here, one at a time.
 * It only ever notifies the owner: nothing is sent to anyone, and nothing counts how long someone
 * has been quiet.
 *
 * @param clock asked each time, because the phone's time zone can change while Parlance runs.
 */
internal class ReminderCenter(
    private val store: DashboardStore,
    private val people: DashboardPeople,
    private val notifier: ReminderNotifier,
    private val alarm: ReminderAlarm,
    private val words: NoticeWords,
    private val clock: () -> Clock,
) {
    private val lock = Mutex()

    /** Reading a backup must not deliver reminders or change scheduling. */
    suspend fun backupReminders(): List<StoredReminder>? = lock.withLock { store.load()?.reminders }

    /** How things stand, without showing or scheduling anything. */
    suspend fun look(): DashboardSnapshot = lock.withLock { DashboardSnapshot(store.load(), people.load(), !notifier.canShow(), now()) }

    /** Shows anything due, sets the next alarm and says how things stand. It finishes even if the screen closes. */
    suspend fun refresh(): DashboardSnapshot = withContext(NonCancellable) { lock.withLock { settle(store.load()) } }

    /** After an alarm or one of Android's broadcasts. X Vault stays closed while notifications are off. */
    suspend fun wake() = lock.withLock {
        val state = store.load()
        if (state == null || state.notificationsOn) settle(state)
    }

    /** Saves a change, even if the screen closes meanwhile, and then does what [refresh] does. */
    suspend fun update(change: (DashboardState, ZonedDateTime) -> DashboardState): DashboardUpdate = withContext(NonCancellable) {
        lock.withLock {
            val before = store.load() ?: return@withContext DashboardUpdate(saved = false, settle(null))
            val after = change(before, now())
            val saved = after == before || store.save(after)
            DashboardUpdate(saved, settle(if (saved) after else before))
        }
    }

    suspend fun snooze(key: String, step: SnoozeStep): DashboardUpdate {
        val update = update { state, now -> state.snoozed(key, step, now) }
        if (update.saved) notifier.clear(key)
        return update
    }

    /** Takes a reminder's notification down, once it's been edited, turned off or deleted. */
    fun clearNotification(key: String) = notifier.clear(key)

    private fun now(): ZonedDateTime = ZonedDateTime.now(clock())

    private suspend fun settle(state: DashboardState?): DashboardSnapshot {
        val known = people.load()
        val now = now()
        val canShow = notifier.canShow()
        if (state == null) {
            // The Keystore may only be busy, so look again later instead of ending every reminder.
            alarm.set(now.plusHours(UNREADABLE_RETRY_HOURS).toInstant())
            return DashboardSnapshot(null, known, !canShow, now)
        }
        if (!state.notificationsOn) {
            alarm.cancel()
            return DashboardSnapshot(state, known, !canShow, now)
        }
        val plan = ReminderPlanner.plan(state, known?.birthdays(), now)
        if (canShow) {
            for (notice in plan.due) {
                notifier.show(notice.key, if (state.showDetails) words.of(notice, state, known, now.toLocalDate()) else null)
            }
        }
        // While Android blocks them, what comes due counts as done, so allowing them again brings no burst.
        val after = state.after(plan, now, counted = canShow)
        val saved = after == state || store.save(after)
        // Without a record of what was shown, wait before showing it again.
        alarm.set(if (saved) plan.nextAt else now.plusHours(1).toInstant())
        return DashboardSnapshot(if (saved) after else state, known, !canShow, now)
    }

    private fun List<DashboardPerson>.birthdays(): Map<String, MonthDay> =
        mapNotNull { person -> person.birthday?.let { person.id to it } }.toMap()

    private companion object {
        const val UNREADABLE_RETRY_HOURS = 6L
    }
}
