package app.parlance.feature.reply

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import app.parlance.core.common.TimeSpan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** When he's busy, from the phone's calendar. Only times are read: never a title, a place or who's coming. */
fun interface PhoneCalendar {
    /** Null when the calendar can't be read. */
    suspend fun busy(from: Instant, until: Instant): List<TimeSpan>?
}

internal class AndroidPhoneCalendar(private val context: Context) : PhoneCalendar {
    override suspend fun busy(from: Instant, until: Instant): List<TimeSpan>? = withContext(Dispatchers.IO) {
        val week = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, until.toEpochMilli())
        }.build()
        val columns = arrayOf(Instances.BEGIN, Instances.END, Instances.ALL_DAY)
        // Things marked free, turned down or canceled don't take up his time, nor do calendars he hides.
        val takesTime = "${Instances.AVAILABILITY} != ${Events.AVAILABILITY_FREE} AND ${Instances.VISIBLE} = 1 AND " +
            "${Instances.SELF_ATTENDEE_STATUS} != ${Attendees.ATTENDEE_STATUS_DECLINED} AND " +
            "(${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Events.STATUS_CANCELED})"
        try {
            context.contentResolver.query(week, columns, takesTime, null, null)?.use { rows ->
                buildList {
                    while (rows.moveToNext()) {
                        val allDay = rows.getInt(2) == 1
                        add(TimeSpan(at(rows.getLong(0), allDay), at(rows.getLong(1), allDay)))
                    }
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            // A calendar app that misbehaves. Its message could name an event.
            null
        }
    }

    /** All-day things are stored as midnight UTC, whatever the phone's time zone. */
    private fun at(millis: Long, allDay: Boolean): Instant {
        val instant = Instant.ofEpochMilli(millis)
        if (!allDay) return instant
        return LocalDate.ofInstant(instant, ZoneOffset.UTC).atStartOfDay(ZoneId.systemDefault()).toInstant()
    }
}
