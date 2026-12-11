package com.allient.folio

/**
 * The editor's timer: one or more equal rounds (Crazy 8s is eight one-minute rounds, a focus session one round of 25
 * minutes). Pure arithmetic over elapsed milliseconds, so the host keeps the clock and the state survives rotation.
 */
object FocusTimer {
    /** A preset: an English id (saved as the last choice), the number of rounds and the length of each. */
    data class Plan(val id: String, val rounds: Int, val secondsPerRound: Int) {
        val totalMillis: Long get() = rounds.toLong() * secondsPerRound * 1000L
    }

    val plans: List<Plan> = listOf(
        Plan("crazy-8s", 8, 60),
        Plan("focus-25", 1, 25 * 60),
        Plan("minutes-5", 1, 5 * 60),
        Plan("minutes-10", 1, 10 * 60),
        Plan("minutes-15", 1, 15 * 60),
    )

    fun byId(id: String): Plan? = plans.firstOrNull { it.id == id }

    /** Where a timer stands: the round (1-based), the seconds left in it, and whether all rounds are over. */
    data class State(val round: Int, val secondsLeft: Int, val finished: Boolean)

    fun state(plan: Plan, elapsedMillis: Long): State {
        val roundMillis = plan.secondsPerRound * 1000L
        if (elapsedMillis >= plan.totalMillis) return State(plan.rounds, 0, true)
        val elapsed = elapsedMillis.coerceAtLeast(0L)
        val round = (elapsed / roundMillis).toInt() + 1
        val left = roundMillis - elapsed % roundMillis
        // Round up, so a new round starts at its full length (1:00, not 0:59).
        return State(round, ((left + 999) / 1000).toInt(), false)
    }

    /** "m:ss". */
    fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
