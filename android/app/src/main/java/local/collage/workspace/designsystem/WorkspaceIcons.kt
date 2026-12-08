package local.collage.workspace.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight crisp geometric vector icon set inspired by SF Symbols.
 * Keeps APK ultra-small by avoiding material-icons-extended (~30 MB debug overhead).
 */
object WorkspaceIcons {
    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        ).build()

    private fun filledIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        ).build()

    val Folder: ImageVector by lazy {
        icon("Folder") {
            moveTo(3f, 6.5f)
            curveTo(3f, 5.4f, 3.9f, 4.5f, 5f, 4.5f)
            horizontalLineTo(9.5f)
            lineTo(11.5f, 6.8f)
            horizontalLineTo(19f)
            curveTo(20.1f, 6.8f, 21f, 7.7f, 21f, 8.8f)
            verticalLineTo(17.5f)
            curveTo(21f, 18.6f, 20.1f, 19.5f, 19f, 19.5f)
            horizontalLineTo(5f)
            curveTo(3.9f, 19.5f, 3f, 18.6f, 3f, 17.5f)
            close()
        }
    }

    val PhotoGallery: ImageVector by lazy {
        icon("PhotoGallery") {
            moveTo(4f, 6f)
            curveTo(4f, 4.9f, 4.9f, 4f, 6f, 4f)
            horizontalLineTo(18f)
            curveTo(19.1f, 4f, 20f, 4.9f, 20f, 6f)
            verticalLineTo(18f)
            curveTo(20f, 19.1f, 19.1f, 20f, 18f, 20f)
            horizontalLineTo(6f)
            curveTo(4.9f, 20f, 4f, 19.1f, 4f, 18f)
            close()
            moveTo(4.5f, 16f)
            lineTo(9.2f, 11.3f)
            lineTo(13.2f, 15.2f)
            lineTo(15.8f, 12.8f)
            lineTo(19.5f, 16.5f)
            moveTo(15.5f, 8.5f)
            arcToRelative(1f, 1f, 0f, true, true, -2f, 0f)
            arcToRelative(1f, 1f, 0f, true, true, 2f, 0f)
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            moveTo(20f, 12f)
            arcToRelative(8f, 8f, 0f, true, true, -2.3f, -5.6f)
            moveTo(20f, 4.5f)
            verticalLineTo(8.5f)
            horizontalLineTo(16f)
        }
    }

    val Undo: ImageVector by lazy {
        icon("Undo") {
            moveTo(9f, 7f)
            lineTo(4f, 11.5f)
            lineTo(9f, 16f)
            moveTo(4.5f, 11.5f)
            horizontalLineTo(14.5f)
            curveTo(17.8f, 11.5f, 20f, 13.7f, 20f, 16.5f)
            curveTo(20f, 17.5f, 19.7f, 18.3f, 19.2f, 19f)
        }
    }

    val Redo: ImageVector by lazy {
        icon("Redo") {
            moveTo(15f, 7f)
            lineTo(20f, 11.5f)
            lineTo(15f, 16f)
            moveTo(19.5f, 11.5f)
            horizontalLineTo(9.5f)
            curveTo(6.2f, 11.5f, 4f, 13.7f, 4f, 16.5f)
            curveTo(4f, 17.5f, 4.3f, 18.3f, 4.8f, 19f)
        }
    }

    val Shuffle: ImageVector by lazy {
        icon("Shuffle") {
            moveTo(3f, 7f)
            horizontalLineTo(7.2f)
            lineTo(15.2f, 17f)
            horizontalLineTo(20.5f)
            moveTo(18f, 14.5f)
            lineTo(20.5f, 17f)
            lineTo(18f, 19.5f)
            moveTo(3f, 17f)
            horizontalLineTo(7.2f)
            lineTo(9.8f, 13.8f)
            moveTo(13.1f, 9.7f)
            lineTo(15.2f, 7f)
            horizontalLineTo(20.5f)
            moveTo(18f, 4.5f)
            lineTo(20.5f, 7f)
            lineTo(18f, 9.5f)
        }
    }

    val Sparkles: ImageVector by lazy {
        icon("Sparkles") {
            moveTo(12f, 3f)
            lineTo(13.8f, 8.7f)
            lineTo(19.5f, 10.5f)
            lineTo(13.8f, 12.3f)
            lineTo(12f, 18f)
            lineTo(10.2f, 12.3f)
            lineTo(4.5f, 10.5f)
            lineTo(10.2f, 8.7f)
            close()
            moveTo(18.5f, 16f)
            lineTo(19.2f, 18f)
            lineTo(21f, 18.7f)
            lineTo(19.2f, 19.4f)
            lineTo(18.5f, 21.2f)
            lineTo(17.8f, 19.4f)
            lineTo(16f, 18.7f)
            lineTo(17.8f, 18f)
            close()
        }
    }

    val Pin: ImageVector by lazy {
        icon("Pin") {
            moveTo(14.5f, 4.5f)
            lineTo(19.5f, 9.5f)
            lineTo(17.5f, 11.5f)
            lineTo(15.5f, 10.8f)
            lineTo(11.5f, 14.8f)
            lineTo(12.2f, 17.2f)
            lineTo(10.5f, 18.8f)
            lineTo(5.2f, 13.5f)
            lineTo(6.8f, 11.8f)
            lineTo(9.2f, 12.5f)
            lineTo(13.2f, 8.5f)
            lineTo(12.5f, 6.5f)
            close()
            moveTo(7.8f, 16.2f)
            lineTo(4f, 20f)
        }
    }

    val Eyedropper: ImageVector by lazy {
        icon("Eyedropper") {
            moveTo(18.8f, 5.2f)
            arcToRelative(2.2f, 2.2f, 0f, false, false, -3.1f, 0f)
            lineTo(13.5f, 7.4f)
            lineTo(16.6f, 10.5f)
            lineTo(18.8f, 8.3f)
            arcToRelative(2.2f, 2.2f, 0f, false, false, 0f, -3.1f)
            close()
            moveTo(12.2f, 6.2f)
            lineTo(17.8f, 11.8f)
            moveTo(15.2f, 11.8f)
            lineTo(8.5f, 18.5f)
            lineTo(5f, 19.5f)
            lineTo(6f, 16f)
            lineTo(12.7f, 9.3f)
        }
    }

    val Palette: ImageVector by lazy {
        icon("Palette") {
            moveTo(12f, 3.5f)
            curveTo(7.2f, 3.5f, 3.5f, 7.2f, 3.5f, 12f)
            curveTo(3.5f, 16.8f, 7.2f, 20.5f, 12f, 20.5f)
            curveTo(13.2f, 20.5f, 14.2f, 19.6f, 14.2f, 18.4f)
            curveTo(14.2f, 17.8f, 13.9f, 17.3f, 13.7f, 16.9f)
            curveTo(13.4f, 16.3f, 13.8f, 15.5f, 14.5f, 15.5f)
            horizontalLineTo(16.5f)
            curveTo(19f, 15.5f, 20.5f, 13.8f, 20.5f, 11.4f)
            curveTo(20.5f, 7f, 16.8f, 3.5f, 12f, 3.5f)
            close()
        }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    val Minus: ImageVector by lazy {
        icon("Minus") {
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            moveTo(4.5f, 7f)
            horizontalLineTo(19.5f)
            moveTo(9.5f, 7f)
            verticalLineTo(4.8f)
            horizontalLineTo(14.5f)
            verticalLineTo(7f)
            moveTo(6.5f, 7f)
            lineTo(7.4f, 19.5f)
            horizontalLineTo(16.6f)
            lineTo(17.5f, 7f)
            moveTo(10f, 11f)
            verticalLineTo(16f)
            moveTo(14f, 11f)
            verticalLineTo(16f)
        }
    }

    val ChevronUp: ImageVector by lazy {
        icon("ChevronUp") {
            moveTo(6.5f, 14.5f)
            lineTo(12f, 9f)
            lineTo(17.5f, 14.5f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown") {
            moveTo(6.5f, 9.5f)
            lineTo(12f, 15f)
            lineTo(17.5f, 9.5f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            moveTo(9.5f, 6.5f)
            lineTo(15f, 12f)
            lineTo(9.5f, 17.5f)
        }
    }

    val GridReview: ImageVector by lazy {
        icon("GridReview") {
            moveTo(4f, 4f); horizontalLineTo(10f); verticalLineTo(10f); horizontalLineTo(4f); close()
            moveTo(14f, 4f); horizontalLineTo(20f); verticalLineTo(10f); horizontalLineTo(14f); close()
            moveTo(4f, 14f); horizontalLineTo(10f); verticalLineTo(20f); horizontalLineTo(4f); close()
            moveTo(14f, 14f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(14f); close()
        }
    }

    val Export: ImageVector by lazy {
        icon("Export") {
            moveTo(12f, 15f)
            verticalLineTo(4f)
            moveTo(8f, 8f)
            lineTo(12f, 4f)
            lineTo(16f, 8f)
            moveTo(5f, 14f)
            verticalLineTo(18.5f)
            curveTo(5f, 19.3f, 5.7f, 20f, 6.5f, 20f)
            horizontalLineTo(17.5f)
            curveTo(18.3f, 20f, 19f, 19.3f, 19f, 18.5f)
            verticalLineTo(14f)
        }
    }

    val PaperPlane: ImageVector by lazy {
        icon("PaperPlane") {
            moveTo(20.5f, 3.5f)
            lineTo(3.5f, 10.5f)
            lineTo(10.5f, 13.5f)
            lineTo(13.5f, 20.5f)
            close()
            moveTo(20.5f, 3.5f)
            lineTo(10.5f, 13.5f)
        }
    }

    val SidebarLeft: ImageVector by lazy {
        icon("SidebarLeft") {
            moveTo(4f, 5f); horizontalLineTo(20f); verticalLineTo(19f); horizontalLineTo(4f); close()
            moveTo(9.5f, 5f); verticalLineTo(19f)
        }
    }

    val SidebarRight: ImageVector by lazy {
        icon("SidebarRight") {
            moveTo(4f, 5f); horizontalLineTo(20f); verticalLineTo(19f); horizontalLineTo(4f); close()
            moveTo(14.5f, 5f); verticalLineTo(19f)
        }
    }

    val Swap: ImageVector by lazy {
        icon("Swap") {
            moveTo(4.5f, 8.5f); horizontalLineTo(19.5f)
            moveTo(16f, 5f); lineTo(19.5f, 8.5f); lineTo(16f, 12f)
            moveTo(19.5f, 15.5f); horizontalLineTo(4.5f)
            moveTo(8f, 12f); lineTo(4.5f, 15.5f); lineTo(8f, 19f)
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19.5f, 7f)
        }
    }

    val Save: ImageVector by lazy {
        icon("Save") {
            moveTo(5f, 4f); horizontalLineTo(16.5f); lineTo(20f, 7.5f); verticalLineTo(19f)
            curveTo(20f, 19.6f, 19.6f, 20f, 19f, 20f); horizontalLineTo(5f)
            curveTo(4.4f, 20f, 4f, 19.6f, 4f, 19f); verticalLineTo(5f)
            curveTo(4f, 4.4f, 4.4f, 4f, 5f, 4f); close()
            moveTo(8f, 4f); verticalLineTo(9f); horizontalLineTo(15f); verticalLineTo(4f)
            moveTo(8f, 20f); verticalLineTo(14f); horizontalLineTo(16f); verticalLineTo(20f)
        }
    }

    val LayoutStacked: ImageVector by lazy {
        icon("LayoutStacked") {
            moveTo(5f, 4f); horizontalLineTo(19f); verticalLineTo(10.5f); horizontalLineTo(5f); close()
            moveTo(5f, 13.5f); horizontalLineTo(19f); verticalLineTo(20f); horizontalLineTo(5f); close()
        }
    }

    val LayoutSingle: ImageVector by lazy {
        icon("LayoutSingle") {
            moveTo(4.5f, 5.5f); horizontalLineTo(19.5f); verticalLineTo(18.5f); horizontalLineTo(4.5f); close()
        }
    }

    val LayoutStaggered: ImageVector by lazy {
        icon("LayoutStaggered") {
            moveTo(4f, 4.5f); horizontalLineTo(15f); verticalLineTo(10.5f); horizontalLineTo(4f); close()
            moveTo(9f, 13.5f); horizontalLineTo(20f); verticalLineTo(19.5f); horizontalLineTo(9f); close()
        }
    }

    val LayoutGrid: ImageVector by lazy {
        icon("LayoutGrid") {
            moveTo(4.5f, 4.5f); horizontalLineTo(10.5f); verticalLineTo(10.5f); horizontalLineTo(4.5f); close()
            moveTo(13.5f, 4.5f); horizontalLineTo(19.5f); verticalLineTo(10.5f); horizontalLineTo(13.5f); close()
            moveTo(4.5f, 13.5f); horizontalLineTo(10.5f); verticalLineTo(19.5f); horizontalLineTo(4.5f); close()
            moveTo(13.5f, 13.5f); horizontalLineTo(19.5f); verticalLineTo(19.5f); horizontalLineTo(13.5f); close()
        }
    }

    val LayoutFree: ImageVector by lazy {
        icon("LayoutFree") {
            moveTo(4f, 5f); horizontalLineTo(13.5f); verticalLineTo(13f); horizontalLineTo(4f); close()
            moveTo(10.5f, 11f); horizontalLineTo(20f); verticalLineTo(19f); horizontalLineTo(10.5f); close()
        }
    }

    val ZoomIn: ImageVector by lazy {
        icon("ZoomIn") {
            moveTo(10.5f, 4.5f)
            arcToRelative(6f, 6f, 0f, true, true, 0f, 12f)
            arcToRelative(6f, 6f, 0f, true, true, 0f, -12f)
            moveTo(15f, 15f); lineTo(19.5f, 19.5f)
            moveTo(10.5f, 8f); verticalLineTo(13f)
            moveTo(8f, 10.5f); horizontalLineTo(13f)
        }
    }

    val ZoomOut: ImageVector by lazy {
        icon("ZoomOut") {
            moveTo(10.5f, 4.5f)
            arcToRelative(6f, 6f, 0f, true, true, 0f, 12f)
            arcToRelative(6f, 6f, 0f, true, true, 0f, -12f)
            moveTo(15f, 15f); lineTo(19.5f, 19.5f)
            moveTo(8f, 10.5f); horizontalLineTo(13f)
        }
    }

    val LayersFront: ImageVector by lazy {
        icon("LayersFront") {
            moveTo(4f, 9f); lineTo(12f, 5f); lineTo(20f, 9f); lineTo(12f, 13f); close()
            moveTo(4f, 14f); lineTo(12f, 18f); lineTo(20f, 14f)
        }
    }

    val LayersBack: ImageVector by lazy {
        icon("LayersBack") {
            moveTo(4f, 15f); lineTo(12f, 19f); lineTo(20f, 15f); lineTo(12f, 11f); close()
            moveTo(4f, 10f); lineTo(12f, 6f); lineTo(20f, 10f)
        }
    }

    val Sliders: ImageVector by lazy {
        icon("Sliders") {
            moveTo(4f, 7f); horizontalLineTo(20f)
            moveTo(4f, 12f); horizontalLineTo(20f)
            moveTo(4f, 17f); horizontalLineTo(20f)
            moveTo(9f, 5f); verticalLineTo(9f)
            moveTo(15f, 10f); verticalLineTo(14f)
            moveTo(11f, 15f); verticalLineTo(19f)
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            // Classic 6-tooth mechanical cogwheel outline (Lucide/SF-style gear, unmistakable from a sun)
            moveTo(10.3f, 3.2f)
            horizontalLineTo(13.7f)
            lineTo(14.3f, 5.6f)
            lineTo(16.1f, 6.6f)
            lineTo(18.5f, 5.9f)
            lineTo(20.2f, 8.8f)
            lineTo(18.4f, 10.6f)
            verticalLineTo(13.4f)
            lineTo(20.2f, 15.2f)
            lineTo(18.5f, 18.1f)
            lineTo(16.1f, 17.4f)
            lineTo(14.3f, 18.4f)
            lineTo(13.7f, 20.8f)
            horizontalLineTo(10.3f)
            lineTo(9.7f, 18.4f)
            lineTo(7.9f, 17.4f)
            lineTo(5.5f, 18.1f)
            lineTo(3.8f, 15.2f)
            lineTo(5.6f, 13.4f)
            verticalLineTo(10.6f)
            lineTo(3.8f, 8.8f)
            lineTo(5.5f, 5.9f)
            lineTo(7.9f, 6.6f)
            lineTo(9.7f, 5.6f)
            close()
            // Center circular bore
            moveTo(12f, 9f)
            arcToRelative(3f, 3f, 0f, true, true, 0f, 6f)
            arcToRelative(3f, 3f, 0f, true, true, 0f, -6f)
        }
    }

    val StorageDrive: ImageVector by lazy {
        icon("StorageDrive") {
            moveTo(4f, 6.5f)
            curveTo(4f, 5.4f, 4.9f, 4.5f, 6f, 4.5f)
            horizontalLineTo(18f)
            curveTo(19.1f, 4.5f, 20f, 5.4f, 20f, 6.5f)
            verticalLineTo(17.5f)
            curveTo(20f, 18.6f, 19.1f, 19.5f, 18f, 19.5f)
            horizontalLineTo(6f)
            curveTo(4.9f, 19.5f, 4f, 18.6f, 4f, 17.5f)
            close()
            moveTo(4.5f, 14f); horizontalLineTo(19.5f)
            moveTo(16f, 16.8f); horizontalLineTo(17.2f)
        }
    }

    val DotFilled: ImageVector by lazy {
        filledIcon("DotFilled") {
            moveTo(12f, 7f)
            arcToRelative(5f, 5f, 0f, true, true, 0f, 10f)
            arcToRelative(5f, 5f, 0f, true, true, 0f, -10f)
        }
    }
}
