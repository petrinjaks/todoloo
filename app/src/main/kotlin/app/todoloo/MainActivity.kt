package app.todoloo

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.todoloo.reminders.ReminderIntents
import app.todoloo.reminders.ReminderNotifier
import app.todoloo.ui.TodolooRoot
import app.todoloo.ui.day.DayViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The only activity. It hosts [TodolooRoot] and passes on "open this day" requests from
 * reminder notifications to the day screen's [DayViewModel], which it shares with the UI.
 *
 * A request is handled once: when the intent arrives, never again after a rotation or a
 * process restore (the saved state says it was already seen), and never when Recents
 * relaunches the task from its old notification intent. Leaving and returning are reported
 * to the day screen, so a picked day lapses after a long time away.
 */
class MainActivity : ComponentActivity() {

    /** A day a notification asked to open, until the UI has gone back to the day screen. */
    private var requestedDay by mutableStateOf<LocalDate?>(null)

    private val day: DayViewModel by viewModels { DayViewModel.factory(appContainer) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Always light: dark icons on transparent system bars, whatever the phone's theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        // A restored activity's intent is the one it was first started with: already handled.
        if (savedInstanceState == null) handleRequest(intent)
        lifecycleScope.launch {
            // Not while the app starts, which it would slow down.
            delay(SOUND_AFTER_MILLIS)
            appContainer.finishSound.prepare()
        }

        setContent {
            CompositionLocalProvider(LocalAppContainer provides appContainer) {
                TodolooRoot(
                    requestedDay = requestedDay,
                    onRequestedDayHandled = { requestedDay = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRequest(intent)
    }

    override fun onStart() {
        super.onStart()
        // The date may have changed while the app was in the background.
        appContainer.today.refresh()
        day.onAppReturned(SystemClock.elapsedRealtime())
    }

    override fun onResume() {
        super.onResume()
        appContainer.today.refresh()
    }

    override fun onStop() {
        day.onAppLeft(SystemClock.elapsedRealtime())
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // Before Android 9 this comes before onStop: the moment of leaving must be saved too.
        day.onAppLeft(SystemClock.elapsedRealtime())
        super.onSaveInstanceState(outState)
    }

    private fun handleRequest(intent: Intent) {
        // Recents replays the intent that first started the task, perhaps a day-old reminder.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        ReminderNotifier.onReminderOpened(this, intent)
        val requested = intent.requestedDay() ?: return
        day.openRequestedDay(requested, ReminderIntents.openedTaskId(intent))
        requestedDay = requested
    }

    private fun Intent.requestedDay(): LocalDate? = when {
        hasExtra(EXTRA_OPEN_DAY) -> LocalDate.ofEpochDay(getLongExtra(EXTRA_OPEN_DAY, 0L))
        getBooleanExtra(EXTRA_OPEN_TODAY, false) -> appContainer.today.run {
            refresh()
            today.value
        }
        else -> null
    }

    companion object {
        /** How long after the start the finish sound is loaded. A tick before that loads it itself. */
        private const val SOUND_AFTER_MILLIS = 1_000L

        /** Long extra: the day to show, as [LocalDate.toEpochDay]. */
        const val EXTRA_OPEN_DAY = "app.todoloo.extra.OPEN_DAY"

        /** Boolean extra: show Today (the reminders' group summary). */
        const val EXTRA_OPEN_TODAY = "app.todoloo.extra.OPEN_TODAY"

        /** The intent a reminder notification uses to open the app on the task's day. */
        fun openDayIntent(context: Context, day: LocalDate): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN_DAY, day.toEpochDay())

        /** The intent the reminders' group summary uses to open the app on Today. */
        fun openTodayIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN_TODAY, true)
    }
}
