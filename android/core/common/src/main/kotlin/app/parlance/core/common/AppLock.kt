package app.parlance.core.common

/** The optional lock on the whole app. It uses the phone's own fingerprint or screen lock, which Parlance never sees. */
interface AppLock {
    val isOn: Boolean

    /** The phone has a fingerprint, PIN, pattern or password to ask for. */
    val canTurnOn: Boolean

    /** Turning it on locks Parlance at once, so he sees right away how it opens. */
    fun setOn(on: Boolean)
}
