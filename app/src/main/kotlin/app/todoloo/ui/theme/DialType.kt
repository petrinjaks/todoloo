package app.todoloo.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.todoloo.R

/**
 * Hanken Grotesk, bundled in the app as one variable font file (SIL Open Font Licence).
 * Only weights 400, 500 and 600 are used. Nothing is fetched at run time.
 */
val HankenGrotesk = FontFamily(
    Font(
        R.font.hanken_grotesk,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        R.font.hanken_grotesk,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        R.font.hanken_grotesk,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
)

/** The text styles of the Dial design, named after where they are used. */
object DialType {
    private fun style(size: Float, weight: FontWeight, color: Color = DialColors.Ink) = TextStyle(
        fontFamily = HankenGrotesk,
        fontSize = size.sp,
        fontWeight = weight,
        lineHeight = (size * 1.25f).sp,
        color = color,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

    /** "19 December" in the header. */
    val Date = style(22f, FontWeight.SemiBold)

    /** The task title at the top of the detail sheet; screen titles. */
    val Title = style(18f, FontWeight.SemiBold)

    /** A task title in a row; the number on a day key. */
    val Row = style(15f, FontWeight.Medium)

    /** Typed text in the input; a finished task's title (drawn in the done colour). */
    val Input = style(15f, FontWeight.Normal)

    /** A step in the detail sheet; notes. */
    val Step = style(14f, FontWeight.Normal)

    /** Chips. */
    val Chip = style(13f, FontWeight.Normal)

    /** The weekday above the date, "5 open". */
    val Caption = style(13f, FontWeight.Normal, DialColors.Muted)

    /** The label on a word key such as "Settings". */
    val Key = style(13f, FontWeight.Medium)

    /** List name, repeat word and step count in a row; section labels; sheet labels. */
    val Meta = style(12.5f, FontWeight.Normal, DialColors.Muted)

    /** A reminder time in a row. */
    val Time = style(12.5f, FontWeight.Medium)

    /** The carried-over tag, "from Fri". */
    val Tag = style(12f, FontWeight.Normal)

    /** The weekday on a day key. */
    val DayKeyLabel = style(11f, FontWeight.Normal, DialColors.Muted)
}
