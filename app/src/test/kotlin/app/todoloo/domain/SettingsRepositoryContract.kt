package app.todoloo.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

/** What every [SettingsRepository] must do. Run against the fake and against Room. */
abstract class SettingsRepositoryContract : RepositoryContract() {

    @Test
    fun `preset times start at the defaults`() = runTest {
        assertEquals(
            listOf(LocalTime.of(7, 0), LocalTime.of(14, 55), LocalTime.of(19, 0)),
            settings.observePresetTimes().now(),
        )
    }

    @Test
    fun `setting one preset changes only that one`() = runTest {
        settings.setPresetTime(1, LocalTime.of(13, 30))
        settings.setPresetTime(2, LocalTime.of(21, 15))
        settings.setPresetTime(2, LocalTime.of(20, 45))
        assertEquals(
            listOf(LocalTime.of(7, 0), LocalTime.of(13, 30), LocalTime.of(20, 45)),
            settings.observePresetTimes().now(),
        )
    }

    @Test
    fun `there are exactly three presets`() = runTest {
        assertRejected { settings.setPresetTime(3, LocalTime.NOON) }
        assertRejected { settings.setPresetTime(-1, LocalTime.NOON) }
        assertEquals(SettingsRepository.DEFAULT_PRESET_TIMES, settings.observePresetTimes().now())
    }

    @Test
    fun `finished tasks are kept 90 days until changed`() = runTest {
        assertEquals(DeleteFinishedAfter.DAYS_90, settings.observeDeleteFinishedAfter().now())
        for (choice in DeleteFinishedAfter.entries) {
            settings.setDeleteFinishedAfter(choice)
            assertEquals(choice, settings.observeDeleteFinishedAfter().now())
        }
    }

    @Test
    fun `the finish sound is on until switched off`() = runTest {
        assertEquals(true, settings.observeFinishSound().now())
        settings.setFinishSound(false)
        assertEquals(false, settings.observeFinishSound().now())
        settings.setFinishSound(true)
        assertEquals(true, settings.observeFinishSound().now())
    }

    @Test
    fun `preset times update live`() = runTest {
        assertUpdates(
            settings.observePresetTimes(),
            before = { it == SettingsRepository.DEFAULT_PRESET_TIMES },
            after = { it[0] == LocalTime.of(6, 30) },
        ) { settings.setPresetTime(0, LocalTime.of(6, 30)) }
    }
}
