package io.github.mrafik92.quran

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Small Material-style 24dp icons, drawn here instead of pulling in the full extended icon set.
internal object PlayerIcons {
    val Play: ImageVector = icon("Play") {
        moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
    }
    val Pause: ImageVector = icon("Pause") {
        moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
        moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
    }
    val Stop: ImageVector = icon("Stop") {
        moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
    }
    val Repeat: ImageVector = material("Repeat", "M7,7h10v3l4,-4 -4,-4v3H5v6h2zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2z")
    val Headphones: ImageVector = material(
        "Headphones",
        "M12,3a9,9 0,0 0,-9 9v5a3,3 0,0 0,3 3h3v-8H5a7,7 0,0 1,14 0h-4v8h3a3,3 0,0 0,3 -3v-5a9,9 0,0 0,-9 -9z"
    )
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

    /** Magnifier with a plus, for large text. */
    val Zoom: ImageVector = ImageVector.Builder("Zoom", 24.dp, 24.dp, 24f, 24f)
        .path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(3.5f, 10f); arcTo(6.5f, 6.5f, 0f, true, true, 16.5f, 10f); arcTo(6.5f, 6.5f, 0f, true, true, 3.5f, 10f); close()
            moveTo(5.5f, 10f); arcTo(4.5f, 4.5f, 0f, true, true, 14.5f, 10f); arcTo(4.5f, 4.5f, 0f, true, true, 5.5f, 10f); close()
        }
        .path(fill = SolidColor(Color.Black)) {
            moveTo(14.2f, 15.6f); lineTo(15.6f, 14.2f); lineTo(20.8f, 19.4f); lineTo(19.4f, 20.8f); close()
            moveTo(7.5f, 9.25f); lineTo(12.5f, 9.25f); lineTo(12.5f, 10.75f); lineTo(7.5f, 10.75f); close()
            moveTo(9.25f, 7.5f); lineTo(10.75f, 7.5f); lineTo(10.75f, 12.5f); lineTo(9.25f, 12.5f); close()
        }
        .build()

    // Path data from the Material Symbols set (Apache 2.0): dark_mode, light_mode, search and close.
    val Moon: ImageVector = material(
        "Moon",
        "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9s9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36c-0.98,1.37 -2.58,2.26 -4.4,2.26" +
            "c-2.98,0 -5.4,-2.42 -5.4,-5.4c0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3L12,3z"
    )
    val Sun: ImageVector = material(
        "Sun",
        "M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5s5,-2.24 5,-5S14.76,7 12,7L12,7z" +
            "M2,13l2,0c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1l-2,0c-0.55,0 -1,0.45 -1,1S1.45,13 2,13z" +
            "M20,13l2,0c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1l-2,0c-0.55,0 -1,0.45 -1,1S19.45,13 20,13z" +
            "M11,2v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1V2c0,-0.55 -0.45,-1 -1,-1S11,1.45 11,2z" +
            "M11,20v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-2c0,-0.55 -0.45,-1 -1,-1C11.45,19 11,19.45 11,20z" +
            "M5.99,4.58c-0.39,-0.39 -1.03,-0.39 -1.41,0c-0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0" +
            "s0.39,-1.03 0,-1.41L5.99,4.58z" +
            "M18.36,16.95c-0.39,-0.39 -1.03,-0.39 -1.41,0c-0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0" +
            "c0.39,-0.39 0.39,-1.03 0,-1.41L18.36,16.95z" +
            "M19.42,5.99c0.39,-0.39 0.39,-1.03 0,-1.41c-0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41" +
            "s1.03,0.39 1.41,0L19.42,5.99z" +
            "M7.05,18.36c0.39,-0.39 0.39,-1.03 0,-1.41c-0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41" +
            "s1.03,0.39 1.41,0L7.05,18.36z"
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

    /** Alternating shaded and plain bands, for thematic passages. */
    val Passages: ImageVector = icon("Passages") {
        moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 9.5f); lineTo(3f, 9.5f); close()
        moveTo(3f, 11.25f); lineTo(21f, 11.25f); lineTo(21f, 12.75f); lineTo(3f, 12.75f); close()
        moveTo(3f, 14.5f); lineTo(21f, 14.5f); lineTo(21f, 20f); lineTo(3f, 20f); close()
    }

    private fun material(name: String, pathData: String, fillType: PathFillType = PathFillType.NonZero) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(pathData), fill = SolidColor(Color.Black), pathFillType = fillType)
            .build()

    private fun icon(name: String, shape: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .path(fill = SolidColor(Color.Black), pathBuilder = shape)
            .build()
}
