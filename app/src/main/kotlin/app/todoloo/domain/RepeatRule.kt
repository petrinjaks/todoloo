package app.todoloo.domain

import java.time.DayOfWeek
import java.time.LocalDate

/** Ends a daily repeat after [days] calendar days, counted from and including [firstDay]. */
data class RepeatLimit(val firstDay: LocalDate, val days: Int) {
    init {
        require(days >= 1) { "days must be at least 1, was $days" }
    }

    /** The last calendar day the task repeats on. */
    val lastDay: LocalDate get() = firstDay.plusDays(days - 1L)

    companion object {
        /** What can be chosen; one day would not be a repeat. */
        val CHOICES: IntRange = 2..365

        /** What the choice starts at. */
        const val DEFAULT_DAYS = 7
    }
}

/** The choices offered in the "Repeats" row of the detail sheet, in display order. */
enum class RepeatKind(val label: String) {
    NEVER("Never"),
    DAILY("Daily"),

    /** The daily rule with a [RepeatLimit]. */
    DAILY_FOR_N_DAYS("Daily for N days"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    EVERY_N_DAYS("Every N days"),
}

/**
 * How a task repeats. "Never" is a null rule.
 *
 * Weekly, monthly and yearly rules carry their own anchor (which weekday, which day of
 * the month, which date). The anchor is taken from the task's day at the moment the
 * rule is chosen (see [of]) and is not changed by moving a single occurrence to another
 * day. That is what lets "monthly on the 31st" fall on 28 February and still return to
 * 31 March.
 *
 * Stored as text: see [encode] and [decode].
 */
sealed interface RepeatRule {

    val kind: RepeatKind

    data object Daily : RepeatRule {
        override val kind get() = RepeatKind.DAILY
    }

    /** Monday to Friday. */
    data object Weekdays : RepeatRule {
        override val kind get() = RepeatKind.WEEKDAYS
    }

    data class Weekly(val dayOfWeek: DayOfWeek) : RepeatRule {
        override val kind get() = RepeatKind.WEEKLY
    }

    /** [dayOfMonth] is 1..31; months that lack it use their last day. */
    data class Monthly(val dayOfMonth: Int) : RepeatRule {
        init {
            require(dayOfMonth in 1..31) { "dayOfMonth must be 1..31, was $dayOfMonth" }
        }

        override val kind get() = RepeatKind.MONTHLY
    }

    /** [month] is 1..12. 29 February falls on 28 February in years without it. */
    data class Yearly(val month: Int, val dayOfMonth: Int) : RepeatRule {
        init {
            require(month in 1..12) { "month must be 1..12, was $month" }
            require(dayOfMonth in 1..31) { "dayOfMonth must be 1..31, was $dayOfMonth" }
        }

        override val kind get() = RepeatKind.YEARLY
    }

    /** Every [days] days, counted from the day of the occurrence being finished. */
    data class EveryNDays(val days: Int) : RepeatRule {
        init {
            require(days in MIN_INTERVAL..MAX_INTERVAL) { "days must be $MIN_INTERVAL..$MAX_INTERVAL, was $days" }
        }

        override val kind get() = RepeatKind.EVERY_N_DAYS
    }

    /** Text form for the database and the backup file. Round-trips through [decode]. */
    fun encode(): String = when (this) {
        Daily -> "DAILY"
        Weekdays -> "WEEKDAYS"
        is Weekly -> "WEEKLY:${dayOfWeek.value}"
        is Monthly -> "MONTHLY:$dayOfMonth"
        is Yearly -> "YEARLY:$month:$dayOfMonth"
        is EveryNDays -> "EVERY:$days"
    }

    /** Lower-case words for a task row: "daily", "weekly", "every 3 days". */
    val shortLabel: String
        get() = when (this) {
            Daily -> "daily"
            Weekdays -> "weekdays"
            is Weekly -> "weekly"
            is Monthly -> "monthly"
            is Yearly -> "yearly"
            is EveryNDays -> if (days == 1) "daily" else "every $days days"
        }

    companion object {
        const val MIN_INTERVAL = 1
        const val MAX_INTERVAL = 365

        /** Null for null, blank or unrecognised text. Never throws. */
        fun decode(text: String?): RepeatRule? {
            if (text.isNullOrBlank()) return null
            val parts = text.trim().split(':')
            return try {
                when (parts[0]) {
                    "DAILY" -> if (parts.size == 1) Daily else null
                    "WEEKDAYS" -> if (parts.size == 1) Weekdays else null
                    "WEEKLY" -> if (parts.size == 2) Weekly(DayOfWeek.of(parts[1].toInt())) else null
                    "MONTHLY" -> if (parts.size == 2) Monthly(parts[1].toInt()) else null
                    "YEARLY" -> if (parts.size == 3) Yearly(parts[1].toInt(), parts[2].toInt()) else null
                    "EVERY" -> if (parts.size == 2) EveryNDays(parts[1].toInt()) else null
                    else -> null
                }
            } catch (_: RuntimeException) {
                // NumberFormatException, DateTimeException (bad weekday) or a failed require().
                null
            }
        }

        /**
         * The rule for [kind], anchored to [day] (the task's current day).
         * [everyDays] is only used for [RepeatKind.EVERY_N_DAYS]. Null for [RepeatKind.NEVER].
         */
        fun of(kind: RepeatKind, day: LocalDate, everyDays: Int = 2): RepeatRule? = when (kind) {
            RepeatKind.NEVER -> null
            RepeatKind.DAILY, RepeatKind.DAILY_FOR_N_DAYS -> Daily
            RepeatKind.WEEKDAYS -> Weekdays
            RepeatKind.WEEKLY -> Weekly(day.dayOfWeek)
            RepeatKind.MONTHLY -> Monthly(day.dayOfMonth)
            RepeatKind.YEARLY -> Yearly(day.monthValue, day.dayOfMonth)
            RepeatKind.EVERY_N_DAYS -> EveryNDays(everyDays.coerceIn(MIN_INTERVAL, MAX_INTERVAL))
        }
    }
}
