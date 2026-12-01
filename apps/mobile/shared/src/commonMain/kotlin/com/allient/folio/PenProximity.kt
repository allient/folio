package com.allient.folio

/**
 * Palm rejection by timing: remembers when the pen last touched or hovered, and says whether a finger touching now is
 * probably the hand that holds the pen. Pens that report hover keep the block alive while they are in range, so after
 * contact they only need a short grace; pens that never hover get the long [CONTACT_GRACE_MS] after each contact.
 *
 * Hover used to restart the long grace on every hover event, so an active pen held near the glass (Redmi Smart Pen,
 * issue #9) kept finger swipes and pinches blocked most of the time.
 */
class PenProximity {
    private var lastContact = Long.MIN_VALUE / 2
    private var lastHover = Long.MIN_VALUE / 2
    private var reportsHover = false

    /** The pen touches the screen at [time] (event time, ms). */
    fun touched(time: Long) { lastContact = time }

    /** The pen hovers (enters, moves or leaves hover range) at [time]. */
    fun hovered(time: Long) { lastHover = time; reportsHover = true }

    /** True when a finger going down at [time] should be ignored as a palm. */
    fun near(time: Long): Boolean =
        time - lastHover < HOVER_GRACE_MS || time - lastContact < if (reportsHover) CONTACT_GRACE_WITH_HOVER_MS else CONTACT_GRACE_MS

    companion object {
        /** After the last contact, for pens that never report hover. */
        const val CONTACT_GRACE_MS = 700L
        /** After the last contact, for pens that report hover (hover covers the pauses between strokes). */
        const val CONTACT_GRACE_WITH_HOVER_MS = 300L
        /** After the last hover event (hover streams many events a second while the pen is in range). */
        const val HOVER_GRACE_MS = 250L
    }
}
