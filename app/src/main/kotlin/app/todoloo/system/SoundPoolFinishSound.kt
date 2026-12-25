package app.todoloo.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.util.Log
import app.todoloo.R
import app.todoloo.domain.FinishSound
import app.todoloo.domain.SettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * [FinishSound] with a [SoundPool], which holds the decoded sound and lets several overlap when
 * tasks are ticked off quickly. It is called on [background] only, one thing after the other, so
 * that a tick never waits for the audio system.
 *
 * It is a system sound: it has the volume of those, and as it does not ask for audio focus,
 * music plays on as it is. Nothing is loaded while the setting is off.
 */
class SoundPoolFinishSound(
    private val context: Context,
    settings: SettingsRepository,
    background: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : FinishSound {

    private val scope = CoroutineScope(SupervisorJob() + background)
    private val audio = context.getSystemService(AudioManager::class.java)

    /** Null until it has been read, which is when the sound is first needed. */
    private val on = settings.observeFinishSound().stateIn(scope, SharingStarted.Lazily, null)

    private val pool by lazy {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        SoundPool.Builder().setMaxStreams(MAX_STREAMS).setAudioAttributes(attributes).build()
    }

    /** The id of the sound in the [pool], from when it is first needed. */
    private var sound: Deferred<Int>? = null

    /** The [sound] once it is loaded. When it cannot be, that is tried again the next time. */
    private suspend fun loaded(): Int {
        val loading = sound ?: load().also { sound = it }
        try {
            return loading.await()
        } catch (e: IllegalStateException) {
            if (sound === loading) sound = null
            throw e
        }
    }

    private fun load(): Deferred<Int> {
        val result = CompletableDeferred<Int>()
        fun fail() = result.completeExceptionally(IllegalStateException("It cannot be loaded"))
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) result.complete(id) else fail() }
        if (pool.load(context, R.raw.finish, 1) == 0) fail()
        return result
    }

    override fun prepare() = whenOn { loaded() }

    override fun play() = whenOn {
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) pool.play(loaded(), 1f, 1f, 0, 0, 1f)
    }

    private fun whenOn(block: suspend () -> Unit) {
        scope.launch {
            try {
                if (on.filterNotNull().first()) block()
            } catch (e: RuntimeException) {
                // A phone without working audio still finishes tasks.
                Log.w("Todoloo", "The finish sound is not available", e)
            }
        }
    }

    private companion object {
        const val MAX_STREAMS = 4
    }
}
