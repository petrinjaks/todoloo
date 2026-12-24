package app.todoloo.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The colours that tell the lists apart, in the order of `TaskList.colour`. They mark a
 * list and nothing else. [DialColors.Panel] text is readable on each of them, each stands
 * out on the housing and on a panel, and none comes near [DialColors.Signal].
 */
object ListColors {
    val All: List<Color> = listOf(
        Color(0xFF2C67C0), // Blue
        Color(0xFFBF3F22), // Brick
        Color(0xFF2A7638), // Green
        Color(0xFF7440A4), // Purple
        Color(0xFF12788C), // Teal
        Color(0xFFB83D82), // Pink
        Color(0xFF5E4028), // Brown
        Color(0xFF262A72), // Navy
    )

    /** The colour for a list's stored colour number. */
    fun of(colour: Int): Color = All[colour.mod(All.size)]
}
