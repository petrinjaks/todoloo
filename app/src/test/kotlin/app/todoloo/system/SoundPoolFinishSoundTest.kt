package app.todoloo.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.todoloo.R
import app.todoloo.fake.InMemoryAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSoundPool

/** When the finish sound is played, and how. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SoundPoolFinishSoundTest.LoadingSoundPool::class])
class SoundPoolFinishSoundTest {

    /** A pool that has loaded a sound at once, and that the test can look at. */
    @Implements(SoundPool::class)
    class LoadingSoundPool : ShadowSoundPool() {
        @Implementation
        override fun load(context: Context, resId: Int, priority: Int): Int {
            made = this
            return super.load(context, resId, priority).also { notifyResourceLoaded(resId, works) }
        }

        companion object {
            var made: LoadingSoundPool? = null
            var works = true
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val settings = InMemoryAppContainer.preview().settings
    private val sound = SoundPoolFinishSound(context, settings, Dispatchers.Unconfined)

    @Before
    fun nothingLoadedYet() {
        LoadingSoundPool.made = null
        LoadingSoundPool.works = true
    }

    private fun played(): Int {
        shadowOf(Looper.getMainLooper()).idle()
        return LoadingSoundPool.made?.getResourcePlaybacks(R.raw.finish)?.size ?: 0
    }

    @Test
    fun `each tick plays the sound, also before the last one has ended`() {
        sound.prepare()
        assertEquals("getting ready makes no sound", 0, played())
        repeat(3) { sound.play() }
        assertEquals(3, played())
    }

    @Test
    fun `the first tick plays it too when it was not ready`() {
        sound.play()
        assertEquals(1, played())
    }

    @Test
    fun `nothing plays while the phone is silent or only vibrates`() {
        for (mode in listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE)) {
            audio.ringerMode = mode
            sound.play()
        }
        assertEquals(0, played())
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        sound.play()
        assertEquals(1, played())
    }

    @Test
    fun `nothing is loaded or played while the setting is off, and it works as soon as it is on`() = runBlocking {
        settings.setFinishSound(false)
        sound.prepare()
        sound.play()
        assertEquals(0, played())
        assertNull(LoadingSoundPool.made)

        settings.setFinishSound(true)
        sound.play()
        assertEquals(1, played())
        settings.setFinishSound(false)
        sound.play()
        assertEquals(1, played())
    }

    @Test
    fun `a sound that cannot be loaded does no harm, and is tried again`() {
        val uncaught = mutableListOf<Throwable>()
        val thread = Thread.currentThread()
        val handler = thread.uncaughtExceptionHandler
        thread.setUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            LoadingSoundPool.works = false
            sound.prepare()
            repeat(2) { sound.play() }
            assertEquals(0, played())
            LoadingSoundPool.works = true
            sound.play()
            assertEquals(1, played())
        } finally {
            thread.uncaughtExceptionHandler = handler
        }
        assertEquals("nothing is thrown at the app", emptyList<Throwable>(), uncaught)
    }

    @Test
    fun `other audio is left alone`() {
        sound.play()
        assertEquals(1, played())
        assertNull("no audio focus is asked for", shadowOf(audio).lastAudioFocusRequest)
    }

    @Test
    fun `the sound is short, starts and ends in silence and is not too loud`() {
        val wav = context.resources.openRawResource(R.raw.finish).use { it.readBytes() }
        assertEquals("RIFF", String(wav, 0, 4))
        val samples = (44 until wav.size step 2).map { (wav[it].toInt() and 0xff) or (wav[it + 1].toInt() shl 8) }
        assertTrue("${samples.size} samples at 44100 a second", samples.size in 10_000..25_000)
        assertEquals(0, samples.first())
        assertEquals(0, samples.last())
        assertTrue(samples.maxOf { kotlin.math.abs(it) } in 10_000..20_000)
    }
}
