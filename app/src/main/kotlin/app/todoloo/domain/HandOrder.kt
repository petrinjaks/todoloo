package app.todoloo.domain

/**
 * How [Task.position] keeps the order set by hand. The positions have gaps between them, so that
 * moving a task changes no other one: also one that was just deleted still has its place.
 */
object HandOrder {

    /** The distance between two tasks that nothing was moved between yet. */
    const val GAP = 1024

    /**
     * A position between two neighbours, either of which is null at that end of the order.
     * Null when there is none left; the tasks are then given [spacedOut] positions first.
     */
    fun between(before: Int?, after: Int?): Int? {
        val low = before?.toLong() ?: ((after ?: 0).toLong() - 2 * GAP)
        val high = after?.toLong() ?: (low + 2 * GAP)
        val middle = Math.floorDiv(low + high, 2)
        return middle.takeIf { it > low && it < high && it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    }

    /** A position after all of these, of which those that are null do not count; null when there is none left. */
    fun after(vararg positions: Int?): Int? = between(positions.filterNotNull().maxOrNull(), null)

    /** New positions for all tasks, by id, which leave them in the order they have. */
    fun spacedOut(tasks: List<Task>): Map<Long, Int> =
        tasks.sortedWith(DayRules.dayOrder).withIndex().associate { (i, task) -> task.id to (i + 1) * GAP }
}
