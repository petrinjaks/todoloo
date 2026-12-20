package app.todoloo.domain

import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/**
 * The current date, as something screens can observe. It changes at midnight, when the
 * owner changes the phone's clock or time zone, and it is re-read whenever the app comes
 * back to the foreground. Screens that depend on "today" collect [today] and re-query.
 */
interface TodaySource {
    val today: StateFlow<LocalDate>

    /** Re-reads the date from the clock. */
    fun refresh()
}
