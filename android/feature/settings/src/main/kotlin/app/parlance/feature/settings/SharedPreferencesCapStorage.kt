package app.parlance.feature.settings

import android.content.Context
import app.parlance.core.gateway.CapRecord
import app.parlance.core.gateway.CapStorage

/**
 * Keeps the daily cap's record in a small private preferences file: a day and two numbers, never
 * anything about a conversation. Android backup never copies it (the app's backup rules exclude
 * all of its data).
 */
internal class SharedPreferencesCapStorage(context: Context) : CapStorage {

    private val preferences = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun read(): CapRecord? {
        if (!preferences.contains(DAY)) return null
        return CapRecord(
            epochDay = preferences.getLong(DAY, 0),
            used = preferences.getInt(USED, 0),
            limit = preferences.getInt(LIMIT, 0),
        )
    }

    override fun write(record: CapRecord) {
        preferences.edit()
            .putLong(DAY, record.epochDay)
            .putInt(USED, record.used)
            .putInt(LIMIT, record.limit)
            .apply()
    }

    private companion object {
        const val FILE_NAME = "parlance-ai-usage"
        const val DAY = "day"
        const val USED = "used"
        const val LIMIT = "limit"
    }
}
