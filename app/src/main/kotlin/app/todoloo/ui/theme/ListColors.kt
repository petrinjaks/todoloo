package app.todoloo.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The colours that tell the lists apart, in the order of `TaskList.colour`, and [None] for
 * tasks without a list. They mark a list and nothing else. [DialColors.Panel] text is
 * readable on each colour in [All], each stands out on the housing and on a panel, and none
 * comes near [DialColors.Signal]. [None] is only drawn on a panel.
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

    /** What each colour is called, in the same order. TalkBack reads it. */
    val Names: List<String> = listOf("Blue", "Brick red", "Green", "Purple", "Teal", "Pink", "Brown", "Navy blue")

    /** The grey of tasks that are in no list. */
    val None = Color(0xFF8C8A82)

    /** The colour for a list's stored colour number, or [None] for null. */
    fun of(colour: Int?): Color = if (colour == null) None else All[colour.mod(All.size)]
}
