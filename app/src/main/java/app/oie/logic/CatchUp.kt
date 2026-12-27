package app.oie.logic

/**
 * Catching up after a new link of the same WhatsApp (v0.61, docs/flows/staying-connected.md): from
 * when, whose, and what the message rule needs to judge an old message as if it had just arrived.
 */
object CatchUp {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    const val MAX_DAYS = 60
    /** While connected, how often "last connected" is noted. */
    const val NOTE_EVERY_MS = 10L * 60 * 1000
    /** Conexão stops saying "Trazendo…" after this, even if WhatsApp sent nothing. */
    const val GIVE_UP_MS = 3L * 60 * 1000

    /**
     * From when to take messages: the last time the link was up, or (a tablet that lost the link before
     * v0.61) its newest message. 0 when there is nothing to catch up from: a first link.
     */
    fun since(lastOnlineAt: Long, newestMessageAt: Long, now: Long): Long {
        val from = if (lastOnlineAt > 0) lastOnlineAt else newestMessageAt
        return if (from <= 0 || from >= now) 0 else maxOf(from, now - MAX_DAYS * DAY_MS)
    }

    /**
     * When the parent last wrote in the chat before [at]. For a live message that's the saved time; for an
     * old one it may be an earlier time from the same history ([writes]), or what the family wrote next to
     * the parent back then would reach the kid.
     */
    fun parentWroteBefore(at: Long, saved: Long?, writes: List<Long>): Long? =
        (writes + listOfNotNull(saved)).filter { it <= at }.maxOrNull()
}

/** When Oiê tries again by itself after the link dropped and whatsmeow gave up (rule L5, v0.61). */
object LinkRetry {
    private val MINUTES = longArrayOf(1, 2, 5, 10, 15, 30)

    /** The wait before try number [attempt] (0 = the first), in ms. */
    fun waitMs(attempt: Int): Long = MINUTES[attempt.coerceIn(0, MINUTES.lastIndex)] * 60_000L
}
