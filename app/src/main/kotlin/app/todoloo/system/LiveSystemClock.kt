package app.todoloo.system

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The system clock, with one difference from [Clock.systemDefaultZone]: the zone is read
 * every time it is asked for, so a change of the phone's time zone is picked up without
 * restarting the app.
 */
object LiveSystemClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()
}
