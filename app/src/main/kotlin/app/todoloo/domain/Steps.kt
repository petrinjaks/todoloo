package app.todoloo.domain

/**
 * Where a new step goes: under the step [parentId], or directly under the task when it is
 * null; before the step [beforeId] there, or last when it is null.
 */
data class StepPlace(val parentId: Long? = null, val beforeId: Long? = null) {

    /**
     * This place as far as it exists among [steps], the steps of one task. Only a step directly
     * under the task can have steps under it; with any other parent the new step goes directly
     * under the task, so there are never more than two levels.
     */
    fun within(steps: List<Step>): StepPlace {
        val parent = parentId?.takeIf { id -> steps.any { it.id == id && it.parentId == null } }
        return StepPlace(parent, beforeId?.takeIf { id -> steps.any { it.id == id && it.parentId == parent } })
    }
}

/** These steps of one task, in position order, as they are listed: each one followed by the steps under it. */
fun List<Step>.outline(): List<Step> {
    if (none { it.parentId != null }) return this
    val under = groupBy { it.parentId }
    return under[null].orEmpty().flatMap { step -> listOf(step) + under[step.id].orEmpty() }
}

/**
 * The positions that change, by id, when the step [stepId] of this task moves to where [toId]
 * is; see [TaskRepository.reorderStep]. Where the steps under a step are does not depend on it.
 */
fun List<Step>.reordered(stepId: Long, toId: Long): Map<Long, Int> {
    val from = indexOfFirst { it.id == stepId }
    val to = indexOfFirst { it.id == toId }
    if (from < 0 || to < 0 || this[from].parentId != this[to].parentId) return emptyMap()
    return toMutableList().apply { add(to, removeAt(from)) }
        .withIndex().filter { (i, step) -> step.position != i }
        .associate { (i, step) -> step.id to i }
}

/** The index in this [outline] at which a step added at [place] is listed. */
fun List<Step>.indexFor(place: StepPlace): Int {
    val (parent, before) = place.within(this)
    return when {
        before != null -> indexOfFirst { it.id == before }
        parent != null -> indexOfLast { it.id == parent || it.parentId == parent } + 1
        else -> size
    }
}

/** These steps, in their [outline], with one more that is not stored yet at [place]. */
fun List<Step>.withNew(title: String, taskId: Long, place: StepPlace): List<Step> {
    val steps = outline()
    val new = Step(taskId = taskId, title = title, parentId = place.within(steps).parentId)
    return steps.toMutableList().apply { add(steps.indexFor(place), new) }
}
