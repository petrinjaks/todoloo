package app.todoloo.data

import app.todoloo.domain.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalTime
import java.time.format.DateTimeParseException

/**
 * [SettingsRepository] on the Room database. A preset that was never set, or whose stored
 * text cannot be read, is the default from [SettingsRepository.DEFAULT_PRESET_TIMES].
 */
class RoomSettingsRepository(db: TodolooDatabase) : SettingsRepository {

    private val settings = db.settings()

    override fun observePresetTimes(): Flow<List<LocalTime>> =
        settings.observeAll()
            .map { rows -> presetTimesFrom(rows.associate { it.key to it.value }) }
            .distinctUntilChanged()

    override suspend fun setPresetTime(index: Int, time: LocalTime) {
        require(index in 0..2) { "There are three preset times" }
        settings.put(SettingEntity(SettingKeys.presetTime(index), time.toString()))
    }

    companion object {
        /** The three preset times held in [values] (settings keyed by name), defaults filling gaps. */
        fun presetTimesFrom(values: Map<String, String>): List<LocalTime> =
            SettingsRepository.DEFAULT_PRESET_TIMES.mapIndexed { index, default ->
                values[SettingKeys.presetTime(index)]?.let(::parseTimeOrNull) ?: default
            }

        private fun parseTimeOrNull(text: String): LocalTime? =
            try {
                LocalTime.parse(text)
            } catch (_: DateTimeParseException) {
                null
            }
    }
}
