package app.todoloo.domain

/**
 * The short sound of a task that is ticked off. There is none while
 * [SettingsRepository.observeFinishSound] is off or the phone is silent or only vibrates.
 */
interface FinishSound {

    /** Gets the sound ready, so that the first one is not late. */
    fun prepare()

    /** Plays the sound over whatever else is playing. Returns at once. */
    fun play()
}
