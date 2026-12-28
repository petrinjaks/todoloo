package app.todoloo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.reminders.rememberNotificationPermissionRequest
import app.todoloo.ui.cleanup.CleanUpSheet
import app.todoloo.ui.cleanup.CleanUpViewModel
import app.todoloo.ui.components.DialPress
import app.todoloo.ui.day.DayRoute
import app.todoloo.ui.detail.TaskDetailRoute
import app.todoloo.ui.list.ListRoute
import app.todoloo.ui.lists.ListsRoute
import app.todoloo.ui.settings.SettingsRoute
import java.time.LocalDate
import java.time.LocalTime

/**
 * The root of the UI: the screen on top of the back stack in [NavState], with the task
 * detail sheet over it when one is open, and the Dial pressed state as the default
 * indication so nothing in the app ever shows a ripple.
 *
 * Today is home. Back closes a sheet, then walks down the stack, and finally (from Today)
 * leaves the app. Where the owner was survives rotation and process death.
 *
 * [requestedDay] is a day a reminder notification asked to open: the stack goes back to
 * the day screen, any sheet closes, and [onRequestedDayHandled] is called. MainActivity has
 * already told the day screen's view model which day to show.
 *
 * It also starts the clean-up of old finished tasks, and shows its question; see [CleanUpViewModel].
 */
@Composable
fun TodolooRoot(
    requestedDay: LocalDate?,
    onRequestedDayHandled: () -> Unit,
) {
    var nav by rememberSaveable(stateSaver = NavState.Saver) { mutableStateOf(NavState()) }
    // Asked the moment a reminder is set anywhere, never at first launch.
    val askForNotifications = rememberNotificationPermissionRequest()
    val onReminderChosen: (LocalTime) -> Unit = { askForNotifications() }
    val openTask: (Long) -> Unit = { nav = nav.openTask(it) }
    val back: () -> Unit = { nav = nav.back() }
    val container = LocalAppContainer.current
    val cleanUp: CleanUpViewModel = viewModel { CleanUpViewModel(container) }
    val question by cleanUp.question.collectAsStateWithLifecycle()
    // Only on the day screen, and not over an open task: a second tap on the button of the question
    // lands on what is below it, and that must not be a sheet that deletes or replaces something.
    val mayAsk = nav.top == Screen.Day && nav.openTask == null
    LaunchedEffect(mayAsk) { cleanUp.setMayAsk(mayAsk) }

    LaunchedEffect(requestedDay) {
        if (requestedDay != null) {
            nav = nav.home()
            onRequestedDayHandled()
        }
    }
    // Registered first, so every screen's and sheet's own back handling comes before it.
    BackHandler(enabled = nav.openTask == null && nav.stack.size > 1, onBack = back)

    CompositionLocalProvider(LocalIndication provides DialPress) {
        Box(Modifier.fillMaxSize()) {
            when (val top = nav.top) {
                Screen.Day -> DayRoute(
                    onOpenLists = { nav = nav.push(Screen.Lists) },
                    onOpenTask = openTask,
                    onReminderChosen = onReminderChosen,
                )
                Screen.Lists -> ListsRoute(
                    onBack = back,
                    onOpenAll = { nav = nav.push(Screen.All) },
                    onOpenList = { nav = nav.push(Screen.ListOf(it)) },
                    onOpenSettings = { nav = nav.push(Screen.Settings) },
                )
                is Screen.ListOf -> key(top.listId) {
                    ListRoute(
                        listId = top.listId,
                        onBack = back,
                        onOpenTask = openTask,
                        onReminderChosen = onReminderChosen,
                    )
                }
                Screen.All -> ListRoute(
                    listId = null,
                    onBack = back,
                    onOpenTask = openTask,
                    onReminderChosen = onReminderChosen,
                )
                Screen.Settings -> SettingsRoute(onBack = back, onRemindersRestored = askForNotifications)
            }
            question?.takeIf { mayAsk }?.let { asked ->
                CleanUpSheet(asked, onChoose = { cleanUp.choose(asked, it) }, onNotNow = cleanUp::notNow)
            }
            nav.openTask?.let { taskId ->
                key(taskId) {
                    TaskDetailRoute(
                        taskId = taskId,
                        onClose = { nav = nav.closeTask() },
                        onReminderChosen = onReminderChosen,
                    )
                }
            }
        }
    }
}
