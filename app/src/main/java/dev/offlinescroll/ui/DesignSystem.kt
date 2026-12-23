package dev.offlinescroll.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import dev.offlinescroll.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Mono {
    val White = Color(0xFFFFFFFF)
    val Surface = Color(0xFFF5F5F5)
    val Ink = Color(0xFF111111)
    val Secondary = Color(0xFF626262)
    val Border = Color(0xFFE4E4E4)
    val Black = Color(0xFF000000)
    val Radius = RoundedCornerShape(12.dp)
}

@OptIn(ExperimentalTextApi::class)
private val dmSans = FontFamily(
    Font(R.font.dm_sans, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.dm_sans, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.dm_sans, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.dm_sans, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private fun TextStyle.withFamily() = copy(fontFamily = dmSans)

@Composable
fun OfflineTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val default = Typography()
    val typography = Typography(
        displayLarge = default.displayLarge.withFamily(),
        displayMedium = default.displayMedium.withFamily(),
        displaySmall = default.displaySmall.withFamily(),
        headlineLarge = default.headlineLarge.withFamily().copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
        headlineMedium = default.headlineMedium.withFamily(),
        headlineSmall = default.headlineSmall.withFamily(),
        titleLarge = default.titleLarge.withFamily().copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = default.titleMedium.withFamily(),
        titleSmall = default.titleSmall.withFamily(),
        bodyLarge = default.bodyLarge.withFamily(),
        bodyMedium = default.bodyMedium.withFamily(),
        bodySmall = default.bodySmall.withFamily(),
        labelLarge = default.labelLarge.withFamily(),
        labelMedium = default.labelMedium.withFamily(),
        labelSmall = default.labelSmall.withFamily().copy(fontSize = 12.sp, lineHeight = 16.sp),
    )
    val colors = if (dark) darkColorScheme(
        primary = Mono.White, onPrimary = Mono.Black, primaryContainer = Color(0xFF303030), onPrimaryContainer = Mono.White,
        secondary = Color(0xFFC4C4C4), onSecondary = Mono.Black, secondaryContainer = Color(0xFF303030),
        onSecondaryContainer = Mono.White, tertiary = Mono.White, onTertiary = Mono.Black,
        background = Color(0xFF111111), onBackground = Mono.White, surface = Color(0xFF171717), onSurface = Mono.White,
        surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFFBEBEBE), outline = Color(0xFF767676),
        outlineVariant = Color(0xFF3E3E3E), surfaceTint = Color.Transparent, surfaceContainer = Color(0xFF222222),
        surfaceContainerLow = Color(0xFF191919), surfaceContainerHigh = Color(0xFF282828),
        surfaceContainerHighest = Color(0xFF333333), surfaceContainerLowest = Mono.Black,
    ) else lightColorScheme(
        primary = Mono.Ink, onPrimary = Mono.White, primaryContainer = Mono.Surface, onPrimaryContainer = Mono.Ink,
        secondary = Mono.Secondary, onSecondary = Mono.White, secondaryContainer = Mono.Surface,
        onSecondaryContainer = Mono.Ink, tertiary = Mono.Ink, onTertiary = Mono.White,
        background = Mono.White, onBackground = Mono.Ink, surface = Mono.White, onSurface = Mono.Ink,
        surfaceVariant = Mono.Surface, onSurfaceVariant = Mono.Secondary, outline = Color(0xFF777777),
        outlineVariant = Mono.Border, surfaceTint = Color.Transparent, surfaceContainer = Mono.Surface,
        surfaceContainerLow = Mono.Surface, surfaceContainerHigh = Mono.Surface,
        surfaceContainerHighest = Mono.Surface, surfaceContainerLowest = Mono.White,
    )
    MaterialTheme(colorScheme = colors, typography = typography,
        shapes = Shapes(small = Mono.Radius, medium = Mono.Radius, large = RoundedCornerShape(16.dp)), content = content)
}

@Composable
fun AppIcon(@DrawableRes icon: Int, description: String? = null, tint: Color = LocalContentColor.current) {
    Icon(painterResource(icon), description, Modifier.size(24.dp), tint)
}

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, tint: Color = LocalContentColor.current, enabled: Boolean = true, action: () -> Unit) {
    IconButton(onClick = action, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
        AppIcon(icon, label, if (enabled) tint else Mono.Secondary)
    }
}

@Composable
fun ListRow(title: String, supporting: String? = null, icon: Int? = null, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 20.dp, vertical = 12.dp)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (icon != null) AppIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionLabel(title: String) {
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
}

@Composable
fun ScreenTitle(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
        actions()
    }
}

@Composable
fun EmptyState(title: String, message: String? = null, actionLabel: String? = null, action: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (message != null) Text(message, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null) Button(shape = Mono.Radius, onClick = action, modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp)) { Text(actionLabel) }
    }
}
