package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The open player's own icons: drawn on one 24-unit grid, every glyph filling the same 18-unit
 * area, with rounded corners and joins. Line icons are drawn for the size they're shown at, so
 * their lines all come out about 1.9 dp thick. The menus and Settings use the same drawing
 * ([com.abn3li.telemusic.ui.theme.LineIcons]).
 */
internal object PlayerIcons {
    private const val LINE_DP = 1.9f

    /** Line width, in grid units, that draws [LINE_DP] at [shownAt] dp. */
    private fun line(shownAt: Float) = LINE_DP * 24f / shownAt

    internal fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r},$y H${x + w - r} A$r,$r 0 0 1 ${x + w},${y + r} V${y + h - r} A$r,$r 0 0 1 ${x + w - r},${y + h} " +
            "H${x + r} A$r,$r 0 0 1 $x,${y + h - r} V${y + r} A$r,$r 0 0 1 ${x + r},$y Z"

    internal fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},$cy a$r,$r 0 1 0 ${2 * r},0 a$r,$r 0 1 0 ${-2 * r},0 Z"

    internal class Part(val d: String, val fill: Boolean, val strokeWidth: Float)

    /** [mirrored]: drawn the other way round in a right-to-left layout, for arrows and lists. */
    internal fun icon(name: String, vararg parts: Part, mirrored: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored).apply {
            parts.forEach { p ->
                addPath(
                    pathData = addPathNodes(p.d),
                    fill = if (p.fill) SolidColor(Color.Black) else null,
                    stroke = if (p.strokeWidth > 0f) SolidColor(Color.Black) else null,
                    strokeLineWidth = p.strokeWidth,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round
                )
            }
        }.build()

    internal fun solid(d: String, roundness: Float = 0f) = Part(d, fill = true, strokeWidth = roundness)
    internal fun lines(d: String, shownAt: Float) = Part(d, fill = false, strokeWidth = line(shownAt))

    // Two rounded solid triangles, 12 units tall: the same height as the pause bars' middle.
    val Previous = icon("Previous",
        solid("M11.2,6 L3.4,12 L11.2,18 Z", 1.5f), solid("M20.6,6 L12.8,12 L20.6,18 Z", 1.5f))
    val Next = icon("Next",
        solid("M3.4,6 L11.2,12 L3.4,18 Z", 1.5f), solid("M12.8,6 L20.6,12 L12.8,18 Z", 1.5f))
    val Pause = icon("Pause",
        solid(rect(5.8f, 4.6f, 4.4f, 14.8f, 1.5f)), solid(rect(13.8f, 4.6f, 4.4f, 14.8f, 1.5f)))
    // Set a little right of centre, where a triangle looks centred.
    val Play = icon("Play", solid("M7.6,5.2 L19,12 L7.6,18.8 Z", 2.2f))

    val Star = icon("Star", lines("M12,3.4 l2.6,5.3 5.8,.8 -4.2,4.1 1,5.8 L12,16.7 l-5.2,2.7 1,-5.8 -4.2,-4.1 5.8,-.8 Z", 20f))
    val StarFilled = icon("StarFilled",
        Part("M12,3.4 l2.6,5.3 5.8,.8 -4.2,4.1 1,5.8 L12,16.7 l-5.2,2.7 1,-5.8 -4.2,-4.1 5.8,-.8 Z", true, line(20f)))
    val More = icon("More", solid(circle(5f, 12f, 1.55f)), solid(circle(12f, 12f, 1.55f)), solid(circle(19f, 12f, 1.55f)))

    // The same speaker in both; only the waves differ.
    private const val SPEAKER = "M3.5,9.4 H6.4 L10.5,6 V18 L6.4,14.6 H3.5 Z"
    val VolumeDown = icon("VolumeDown", solid(SPEAKER, 1.4f), lines("M14.2,9.3 a3.8,3.8 0 0 1 0,5.4", 20f))
    val VolumeUp = icon("VolumeUp", solid(SPEAKER, 1.4f),
        lines("M14.2,9.3 a3.8,3.8 0 0 1 0,5.4 M17.3,6.4 a8,8 0 0 1 0,11.2", 20f))

    // A speech bubble with quote marks: the lyrics page.
    val Lyrics = icon("Lyrics",
        lines("M6,4.2 H18 a3,3 0 0 1 3,3 V14.8 a3,3 0 0 1 -3,3 H12.6 L8.2,20.8 V17.8 H6 a3,3 0 0 1 -3,-3 V7.2 a3,3 0 0 1 3,-3 Z", 24f),
        Part("M8.4,9.2 H10.8 V11.4 C10.8,12.6 10.2,13.4 9,13.8 M13.6,9.2 H16 V11.4 C16,12.6 15.4,13.4 14.2,13.8", false, line(24f) * 0.85f))
    val Headphones = icon("Headphones",
        lines("M3.6,15.6 V12 a8.4,8.4 0 0 1 16.8,0 V15.6", 26f),
        solid(rect(3f, 13.4f, 4.6f, 7f, 2f)), solid(rect(16.4f, 13.4f, 4.6f, 7f, 2f)))
    // No output named: a screen with a triangle under it.
    val Cast = icon("Cast",
        lines("M7,17.5 H5.5 a2.5,2.5 0 0 1 -2.5,-2.5 V6.5 A2.5,2.5 0 0 1 5.5,4 H18.5 A2.5,2.5 0 0 1 21,6.5 V15 a2.5,2.5 0 0 1 -2.5,2.5 H17", 26f),
        solid("M12,14.5 L16.5,20 H7.5 Z", 1.2f))
    val Queue = icon("Queue",
        lines("M9,6 H20.5 M9,12 H20.5 M9,18 H20.5", 24f),
        solid(circle(4.6f, 6f, 1.35f)), solid(circle(4.6f, 12f, 1.35f)), solid(circle(4.6f, 18f, 1.35f)))

    // ---- The ••• menu ----
    val Download = icon("Download", lines("M12,4 V14.5 M7.5,10 L12,14.5 16.5,10 M5,19.5 H19", 24f))
    val Downloaded = icon("Downloaded", lines("${circle(12f, 12f, 8.6f)} M8.4,12.2 L10.9,14.7 15.8,9.6", 24f))
    val Share = icon("Share", lines("M12,3.8 V14.5 M8,7.6 L12,3.8 16,7.6 " +
        "M8.6,10.6 H7.2 a2.2,2.2 0 0 0 -2.2,2.2 V18.4 a2.2,2.2 0 0 0 2.2,2.2 H16.8 a2.2,2.2 0 0 0 2.2,-2.2 V12.8 a2.2,2.2 0 0 0 -2.2,-2.2 H15.4", 24f))
    val SleepTimer = icon("SleepTimer", Part("M19.6,14.8 A8,8 0 1 1 9.2,4.4 a6.4,6.4 0 0 0 10.4,10.4 Z", true, line(24f)))
    val Search = icon("Search", lines("${circle(10.6f, 10.6f, 6.4f)} M15.4,15.4 L20.2,20.2", 22f))
    // A row's "more" arrow, drawn for 22 dp and for 14 dp.
    val Chevron = icon("Chevron", lines("M10,7.2 L14.8,12 L10,16.8", 22f), mirrored = true)
    val ChevronSmall = icon("ChevronSmall", lines("M9.4,6.4 L15,12 L9.4,17.6", 14f), mirrored = true)
    val Back = icon("Back", lines("M14.6,5.6 L8.2,12 L14.6,18.4", 16f), mirrored = true)

    // ---- Queue ----
    val Shuffle = icon("Shuffle", lines("M3.5,16.5 H6.1 C8,16.5 9.1,15.7 10.1,14.2 L13.5,9.3 C14.5,7.8 15.6,7 17.5,7 H20.5 " +
        "M18,4.6 L20.5,7 18,9.4 M3.5,7.5 H6.1 C7.4,7.5 8.3,7.9 9.1,8.6 M14.6,15.4 C15.4,16.1 16.3,16.5 17.6,16.5 H20.5 " +
        "M18,14.1 L20.5,16.5 18,18.9", 22f))
    private const val LOOP = "M17,4.3 L19.6,6.9 17,9.5 M19.6,6.9 H8.2 A4.2,4.2 0 0 0 4,11.1 V11.7 " +
        "M7,19.7 L4.4,17.1 7,14.5 M4.4,17.1 H15.8 A4.2,4.2 0 0 0 20,12.9 V12.3"
    val Repeat = icon("Repeat", lines(LOOP, 22f))
    val RepeatOne = icon("RepeatOne", lines("$LOOP M11,10.9 L12.3,10 V14.3", 22f))
    val DragHandle = icon("DragHandle", lines("M5,9.5 H19 M5,14.5 H19", 24f))

    // ---- Lyrics ----
    val NoLyrics = icon("NoLyrics",
        lines("M6,4.2 H18 a3,3 0 0 1 3,3 V14.8 a3,3 0 0 1 -3,3 H12.6 L8.2,20.8 V17.8 H6 a3,3 0 0 1 -3,-3 V7.2 a3,3 0 0 1 3,-3 Z", 40f),
        Part("M8.4,9.2 H10.8 V11.4 C10.8,12.6 10.2,13.4 9,13.8 M13.6,9.2 H16 V11.4 C16,12.6 15.4,13.4 14.2,13.8", false, line(40f) * 0.85f))
    val Retry = icon("Retry", lines("M19.5,12 a7.5,7.5 0 1 1 -2.2,-5.3 l2.2,2.1 M19.5,4.6 V8.8 H15.3", 16f))
    val SearchSmall = icon("SearchSmall", lines("${circle(10.6f, 10.6f, 6.4f)} M15.4,15.4 L20.2,20.2", 16f))
    val ShareSmall = icon("ShareSmall", lines("M12,3.8 V14.5 M8,7.6 L12,3.8 16,7.6 " +
        "M8.6,10.6 H7.2 a2.2,2.2 0 0 0 -2.2,2.2 V18.4 a2.2,2.2 0 0 0 2.2,2.2 H16.8 a2.2,2.2 0 0 0 2.2,-2.2 V12.8 a2.2,2.2 0 0 0 -2.2,-2.2 H15.4", 18f))
    val Translate = icon("Translate", lines("M3.8,5.6 H12.2 M8,3.8 V5.6 M10.6,5.6 C9.9,8.6 7.9,11 4.8,12.5 M6.4,8.4 C7.4,10 8.9,11.2 10.7,12 " +
        "M12.6,20.2 L16.3,11.4 20,20.2 M14,16.9 H18.6", 18f))
    val SwapSource = icon("SwapSource", lines("M16,4.6 L19.4,8 16,11.4 M19.4,8 H5 M8,12.6 L4.6,16 8,19.4 M4.6,16 H19", 18f))
}
