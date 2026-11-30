package io.github.mrafik92.quran

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Small Material-style 24dp icons, drawn here instead of pulling in the full extended icon set.
internal object PlayerIcons {
    // Rounded path data from the Material icons set (Apache 2.0): play_arrow, pause and stop.
    val Play: ImageVector = material(
        "Play",
        "M8,6.82v10.36c0,0.79 0.87,1.27 1.54,0.84l8.14,-5.18c0.62,-0.39 0.62,-1.29 0,-1.69L9.54,5.98C8.87,5.55 8,6.03 8,6.82z"
    )
    val Pause: ImageVector = material(
        "Pause",
        "M8,19c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2v10c0,1.1 0.9,2 2,2z" +
            "M14,7v10c0,1.1 0.9,2 2,2s2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2z"
    )
    val Stop: ImageVector = material(
        "Stop",
        "M8,6h8c1.1,0 2,0.9 2,2v8c0,1.1 -0.9,2 -2,2H8c-1.1,0 -2,-0.9 -2,-2V8c0,-1.1 0.9,-2 2,-2z"
    )
    // Rounded skip_previous and skip_next (Apache 2.0). They are not mirrored: transport controls stay left to right.
    val SkipPrevious: ImageVector = material(
        "SkipPrevious",
        "M7,6c0.55,0 1,0.45 1,1v10c0,0.55 -0.45,1 -1,1s-1,-0.45 -1,-1V7c0,-0.55 0.45,-1 1,-1z" +
            "M10.66,12.82l5.77,4.07c0.66,0.47 1.58,-0.01 1.58,-0.82V7.93c0,-0.81 -0.91,-1.28 -1.58,-0.82l-5.77,4.07" +
            "c-0.57,0.4 -0.57,1.24 0,1.64z"
    )
    val SkipNext: ImageVector = material(
        "SkipNext",
        "M7.58,16.89l5.77,-4.07c0.56,-0.4 0.56,-1.24 0,-1.63L7.58,7.11C6.91,6.65 6,7.12 6,7.93v8.14" +
            "c0,0.81 0.91,1.28 1.58,0.82zM16,7v10c0,0.55 0.45,1 1,1s1,-0.45 1,-1V7c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1z"
    )
    val Repeat: ImageVector = material("Repeat", "M7,7h10v3l4,-4 -4,-4v3H5v6h2zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2z")
    val Bookmark: ImageVector = material("Bookmark", "M6,3h12a1,1 0,0 1,1 1v17l-7,-4 -7,4V4a1,1 0,0 1,1 -1z")
    val BookmarkOutline: ImageVector = material(
        "BookmarkOutline", "M6,3h12a1,1 0,0 1,1 1v17l-7,-4 -7,4V4a1,1 0,0 1,1 -1zM7,5v12.5l5,-2.9 5,2.9V5z",
        PathFillType.EvenOdd
    )
    val Study: ImageVector = material(
        "Study", "M2,5c3.5,-1.2 7,-0.8 10,1.4C15,4.2 18.5,3.8 22,5v14c-3.7,-1.3 -7,-0.7 -10,1.6C9,18.3 5.7,17.7 2,19z" +
            "M4,6.5v10c2.7,-0.5 5,-0.1 7,1V8c-2,-1.5 -4.4,-2.1 -7,-1.5zM13,8v9.5c2,-1.1 4.3,-1.5 7,-1v-10c-2.6,-0.6 -5,0 -7,1.5z",
        PathFillType.EvenOdd
    )

    /** Rounded arrow_back. It mirrors in RTL, so it points right toward where the reader came from. */
    val Back: ImageVector = material(
        "Back",
        "M19,11H7.83l4.88,-4.88c0.39,-0.39 0.39,-1.03 0,-1.42 -0.39,-0.39 -1.02,-0.39 -1.41,0l-6.59,6.59" +
            "c-0.39,0.39 -0.39,1.02 0,1.41l6.59,6.59c0.39,0.39 1.02,0.39 1.41,0 0.39,-0.39 0.39,-1.02 0,-1.41L7.83,13H19" +
            "c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1z",
        autoMirror = true
    )
    /** Rounded arrow_upward, pointing back to a note given with an earlier ayah. */
    val ArrowUpward: ImageVector = material(
        "ArrowUpward",
        "M13,19V7.83l4.88,4.88c0.39,0.39 1.03,0.39 1.42,0 0.39,-0.39 0.39,-1.02 0,-1.41l-6.59,-6.59" +
            "c-0.39,-0.39 -1.02,-0.39 -1.41,0l-6.6,6.58c-0.39,0.39 -0.39,1.02 0,1.41 0.39,0.39 1.02,0.39 1.41,0L11,7.83V19" +
            "c0,0.55 0.45,1 1,1s1,-0.45 1,-1z"
    )

    /** Material translate, for the translation choice. */
    val Translate: ImageVector = material(
        "Translate",
        "M12.87,15.07l-2.54,-2.51 0.03,-0.03c1.74,-1.94 2.98,-4.17 3.71,-6.53H17V4h-7V2H8v2H1v1.99h11.17" +
            "C11.5,7.92 10.44,9.75 9,11.35 8.07,10.32 7.3,9.19 6.69,8h-2c0.73,1.63 1.73,3.17 2.98,4.56l-5.09,5.02L4,19" +
            "l5,-5 3.11,3.11 0.76,-2.04zM18.5,10h-2L12,22h2l1.12,-3h4.75L21,22h2l-4.5,-12zM15.88,17l1.62,-4.32L19.12,17h-3.24z"
    )

    val Check: ImageVector = material("Check", "M9,16.2L4.8,12l-1.4,1.4L9,19 21,7l-1.4,-1.4z")
    val ExpandMore: ImageVector = material("ExpandMore", "M16.6,8.6L12,13.2 7.4,8.6 6,10l6,6 6,-6z")

    // Path data from the Material Symbols set (Apache 2.0): search, close and more_vert.
    // Material zoom_in and zoom_out (Apache 2.0): the search glass with a plus or a minus.
    val ZoomIn: ImageVector = material(
        "ZoomIn",
        "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16" +
            "c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
            "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14zM12,10h-2v2H9v-2H7V9h2V7h1v2h2v1z"
    )
    val ZoomOut: ImageVector = material(
        "ZoomOut",
        "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16" +
            "c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
            "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14zM7,9h5v1H7z"
    )
    // Material history (Apache 2.0): a clock with an arrow turning back.
    val History: ImageVector = material(
        "History",
        "M13,3c-4.97,0 -9,4.03 -9,9H1l3.89,3.89 0.07,0.14L9,12H6c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7" +
            "c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9z" +
            "M12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08V8H12z"
    )
    val Search: ImageVector = material(
        "Search",
        "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16" +
            "c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5z" +
            "M9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z"
    )
    val Close: ImageVector = material(
        "Close",
        "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z"
    )

    /** Material expand_less (Apache 2.0), for opening the panel that sits above the practice controls. */
    val ExpandLess: ImageVector = material("ExpandLess", "M12,8l-6,6 1.41,1.41L12,10.83l4.59,4.59L18,14z")

    /** Three vertical dots (Material Symbols more_vert), for the ayah options in landscape. */
    val More: ImageVector = material(
        "More",
        "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z" +
            "M12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"
    )

    /** Three sliders (Material tune, Apache 2.0), for the settings sheet. */
    val Tune: ImageVector = material(
        "Tune",
        "M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10z" +
            "M15,9h2V7h4V5h-4V3h-2v6z"
    )

    /** Material mic (Apache 2.0), for reciting from memory. */
    val Mic: ImageVector = material(
        "Mic",
        "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
            "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"
    )

    /** Material visibility_off (Apache 2.0), for hiding the page's words during recall practice. */
    val HideWording: ImageVector = material(
        "HideWording",
        "M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75" +
            "c-1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7z" +
            "M2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84" +
            "l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27z" +
            "M7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08" +
            "l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2z" +
            "M11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z"
    )

    /** Material record_voice_over (Apache 2.0), for reciting an ayah from memory with its words hidden. */
    val Recite: ImageVector = material(
        "Recite",
        "M9,13c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4z" +
            "M9,15c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z" +
            "M16.76,5.36l-1.68,1.69c0.84,1.18 0.84,2.71 0,3.89l1.68,1.69c2.02,-2.02 2.02,-5.07 0,-7.27z" +
            "M20.07,2l-1.63,1.63c2.77,3.02 2.77,7.56 0,10.74L20.07,16c3.9,-3.89 3.91,-9.95 0,-14z",
        autoMirror = true
    )

    /** Material file_download and delete (Apache 2.0), for the Downloads screen. */
    val Download: ImageVector = material("Download", "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z")
    val Delete: ImageVector = material(
        "Delete",
        "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z"
    )

    private fun material(
        name: String,
        pathData: String,
        fillType: PathFillType = PathFillType.NonZero,
        autoMirror: Boolean = false
    ) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
            .addPath(addPathNodes(pathData), fill = SolidColor(Color.Black), pathFillType = fillType)
            .build()
}
