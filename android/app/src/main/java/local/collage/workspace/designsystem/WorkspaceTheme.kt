package local.collage.workspace.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

object WorkspaceTokens {
    val Unit = 4.dp
    val SpacingXS = 4.dp
    val SpacingS = 8.dp
    val SpacingM = 12.dp
    val SpacingL = 16.dp
    val SpacingXL = 20.dp

    val TopBarHeight = 48.dp
    val BottomBarHeight = 52.dp
    val SidebarWidthDefault = 286.dp
    val SidebarWidthMin = 220.dp
    val SidebarWidthMax = 400.dp
    val InspectorWidthDefault = 316.dp
    val InspectorWidthMin = 264.dp
    val InspectorWidthMax = 420.dp

    val TileRadius = 8.dp
    val ThumbRadius = 6.dp
    val CardRadius = 10.dp
    val PillRadius = 999.dp
    val Hairline = 0.5.dp

    val PaperLight = Color(0xFFF9F9F9)
    val PaperDark = Color(0xFF111111)

    // Refined neutral studio accent fallback
    val AccentBlueLight = Color(0xFF0A66D6)
    val AccentBlueDark = Color(0xFF64A9FF)
}

object WorkspaceMotion {
    const val SnappyMs = 200
    const val InteractiveMs = 260
    const val GentleMs = 140
}

@Composable
fun CollageWorkspaceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dynamicScheme = runCatching {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }.getOrNull()

    // Keep studio surfaces neutral and calm (Posterino / macOS inspired) while preserving Material 3 dynamic accent
    val colorScheme = if (darkTheme) {
        (dynamicScheme ?: darkColorScheme(primary = WorkspaceTokens.AccentBlueDark)).copy(
            background = Color(0xFF161719),
            surface = Color(0xFF1C1D20),
            surfaceContainerLowest = Color(0xFF141517),
            surfaceContainerLow = Color(0xFF1E1F22),
            surfaceContainer = Color(0xFF232529),
            surfaceContainerHigh = Color(0xFF2B2D32),
            outlineVariant = Color(0xFF35383E),
        )
    } else {
        (dynamicScheme ?: lightColorScheme(primary = WorkspaceTokens.AccentBlueLight)).copy(
            background = Color(0xFFF3F4F6),
            surface = Color(0xFFFAFBFD),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF6F7F9),
            surfaceContainer = Color(0xFFECEEF2),
            surfaceContainerHigh = Color(0xFFE4E7EC),
            outlineVariant = Color(0xFFD6DAE2),
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
