package app.todoloo.data

import app.todoloo.domain.DeleteFinishedAfter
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

    /** What [read] makes of the stored settings, keyed by name, now and after every change. */
    private fun <T> observe(read: (Map<String, String>) -> T): Flow<T> =
        settings.observeAll()
            .map { rows -> read(rows.associate { it.key to it.value }) }
            .distinctUntilChanged()

    override fun observePresetTimes(): Flow<List<LocalTime>> = observe(::presetTimesFrom)

    override suspend fun setPresetTime(index: Int, time: LocalTime) {
        require(index in 0..2) { "There are three preset times" }
        settings.put(SettingEntity(SettingKeys.presetTime(index), time.toString()))
    }

    override fun observeDeleteFinishedAfter(): Flow<DeleteFinishedAfter> = observe(::deleteFinishedAfterFrom)

    override suspend fun setDeleteFinishedAfter(value: DeleteFinishedAfter) = settings.putAll(chosen(value))

    override fun observeFinishSound(): Flow<Boolean> = observe(::finishSoundFrom)

    override suspend fun setFinishSound(on: Boolean) =
        settings.put(SettingEntity(SettingKeys.FINISH_SOUND, on.toString()))

    companion object {
        /** The three preset times held in [values] (settings keyed by name), defaults filling gaps. */
        fun presetTimesFrom(values: Map<String, String>): List<LocalTime> =
            SettingsRepository.DEFAULT_PRESET_TIMES.mapIndexed { index, default ->
                values[SettingKeys.presetTime(index)]?.let(::parseTimeOrNull) ?: default
            }

        /**
         * The default when it was never set. Text that cannot be read counts as "Never", so
         * a damaged value can never cause a deletion.
         */
        fun deleteFinishedAfterFrom(values: Map<String, String>): DeleteFinishedAfter {
            val code = values[SettingKeys.DELETE_FINISHED_AFTER] ?: return DeleteFinishedAfter.DEFAULT
            return DeleteFinishedAfter.fromCode(code) ?: DeleteFinishedAfter.NEVER
        }

        /** What is stored when [value] was chosen. */
        fun chosen(value: DeleteFinishedAfter): List<SettingEntity> = listOf(
            SettingEntity(SettingKeys.DELETE_FINISHED_AFTER, value.code),
            SettingEntity(SettingKeys.DELETE_FINISHED_AFTER_CHOSEN, "true"),
        )

        fun deleteFinishedAfterChosen(values: Map<String, String>): Boolean =
            values[SettingKeys.DELETE_FINISHED_AFTER_CHOSEN] == "true"

        /** On unless it was switched off. */
        fun finishSoundFrom(values: Map<String, String>): Boolean = values[SettingKeys.FINISH_SOUND] != "false"

        private fun parseTimeOrNull(text: String): LocalTime? =
            try {
                LocalTime.parse(text)
            } catch (_: DateTimeParseException) {
                null
            }
    }
}
