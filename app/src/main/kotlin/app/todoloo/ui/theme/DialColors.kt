package app.todoloo.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The Dial palette. These seven colours, and [ListColors] for marking lists, are the whole
 * palette: the app is always light and never reads the phone's dark mode or wallpaper colours.
 */
object DialColors {
    /** App background, the "device body". */
    val Housing = Color(0xFFE3E2DC)

    /** Task panel, day keys, input, chips. */
    val Panel = Color(0xFFFAFAF7)

    /** Text, outlines, the selected chip. */
    val Ink = Color(0xFF1C1C1A)

    /** Secondary text. */
    val Muted = Color(0xFF6F6D65)

    /**
     * The one signature colour. It has exactly four uses: today's day key, the keys that
     * add (the add key and "Add to calendar"), a reminder dot, and the carried-over tag.
     * It is never decoration, and text on it is [Ink].
     */
    val Signal = Color(0xFFF2B600)

    /** Dividers inside a panel. */
    val Hair = Color(0xFFECEBE5)

    /** Finished tasks. */
    val Done = Color(0xFFA3A199)
}
