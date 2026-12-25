package app.parlance.feature.dates

import app.parlance.core.model.ConnectionId

/** Who date ideas are for, and what their profile says, from another screen. In memory only: [toString] shows neither. */
class DatesStart(val person: ConnectionId?, val about: String) {
    override fun toString(): String = "DatesStart"
}
