package app.todoloo.ui

import androidx.compose.runtime.saveable.Saver

/** A screen of the app. The day screen is home and is always at the bottom of the stack. */
sealed interface Screen {
    data object Day : Screen
    data object Lists : Screen

    /** Every task, with and without a list. */
    data object All : Screen
    data class ListOf(val listId: Long) : Screen
    data object Settings : Screen
}

/**
 * Where the owner is: a back stack of screens with the day screen at the bottom, and the
 * task whose detail sheet is open over the top screen, if any. Immutable; each move
 * returns a new state. No navigation library: this is the whole of it.
 */
data class NavState(
    val stack: List<Screen> = listOf(Screen.Day),
    /** The task whose detail sheet is open, or null. */
    val openTask: Long? = null,
) {
    init {
        require(stack.firstOrNull() == Screen.Day) { "The day screen is always at the bottom" }
    }

    val top: Screen get() = stack.last()

    /** True when back has somewhere to go inside the app (otherwise it leaves the app). */
    val canGoBack: Boolean get() = openTask != null || stack.size > 1

    /** Opens [screen] on top, closing any sheet. Opening the screen already on top does nothing. */
    fun push(screen: Screen): NavState =
        if (top == screen) copy(openTask = null) else NavState(stack + screen, openTask = null)

    /** Back: closes the sheet if one is open, otherwise leaves the top screen. */
    fun back(): NavState = when {
        openTask != null -> copy(openTask = null)
        stack.size > 1 -> copy(stack = stack.dropLast(1))
        else -> this
    }

    fun openTask(taskId: Long): NavState = copy(openTask = taskId)

    fun closeTask(): NavState = copy(openTask = null)

    /** A notification asked for a day: back to the day screen, with any sheet closed. */
    fun home(): NavState = NavState()

    /** The state as text, to survive rotation and process death. */
    fun encode(): List<String> = stack.map {
        when (it) {
            Screen.Day -> "day"
            Screen.Lists -> "lists"
            Screen.All -> "all"
            is Screen.ListOf -> "list:${it.listId}"
            Screen.Settings -> "settings"
        }
    } + listOfNotNull(openTask?.let { "task:$it" })

    companion object {
        /** Reads [encode]'s text back; anything unreadable is left out. */
        fun decode(parts: List<String>): NavState {
            var task: Long? = null
            val screens = parts.mapNotNull { part ->
                when {
                    part == "day" -> Screen.Day
                    part == "lists" -> Screen.Lists
                    part == "all" -> Screen.All
                    part == "settings" -> Screen.Settings
                    part.startsWith("list:") -> part.removePrefix("list:").toLongOrNull()?.let(Screen::ListOf)
                    part.startsWith("task:") -> {
                        task = part.removePrefix("task:").toLongOrNull()
                        null
                    }
                    else -> null
                }
            }
            val stack = listOf(Screen.Day) + screens.filter { it != Screen.Day }
            return NavState(stack, task)
        }

        val Saver: Saver<NavState, ArrayList<String>> = Saver(
            save = { ArrayList(it.encode()) },
            restore = { decode(it) },
        )
    }
}
