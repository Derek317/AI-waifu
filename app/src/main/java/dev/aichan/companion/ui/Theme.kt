package dev.aichan.companion.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The app's colour, the same in light and dark. White on it has a contrast of 7.8 to 1. */
val Brand = Color(0xFF5E24D4)

private val light = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9DDFF),
    onPrimaryContainer = Color(0xFF23005C),
    inversePrimary = Color(0xFFCFBCFF),
    secondary = Color(0xFF625B71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DEF8),
    onSecondaryContainer = Color(0xFF1E192B),
    tertiary = Color(0xFF7A5900),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDEA0),
    onTertiaryContainer = Color(0xFF261900),
    background = Color(0xFFFDF8FF),
    onBackground = Color(0xFF1D1B20),
    surface = Color(0xFFFDF8FF),
    onSurface = Color(0xFF1D1B20),
    surfaceVariant = Color(0xFFE7E0EB),
    onSurfaceVariant = Color(0xFF49454E),
    surfaceTint = Brand,
    outline = Color(0xFF7A757F),
    outlineVariant = Color(0xFFCBC4CF),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F2FE),
    surfaceContainer = Color(0xFFF2EBFB),
    surfaceContainerHigh = Color(0xFFECE4F7),
    surfaceContainerHighest = Color(0xFFE6DEF1),
)

// Text in Brand cannot be read on a dark ground (2 to 1), so primary is a light tint of it here.
private val dark = darkColorScheme(
    primary = Color(0xFFCFBCFF),
    onPrimary = Color(0xFF3A0093),
    primaryContainer = Brand,
    onPrimaryContainer = Color.White,
    inversePrimary = Brand,
    secondary = Color(0xFFCBC2DB),
    onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458),
    onSecondaryContainer = Color(0xFFE8DEF8),
    tertiary = Color(0xFFF5BE48),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFFFDEA0),
    background = Color(0xFF131019),
    onBackground = Color(0xFFE7E0E8),
    surface = Color(0xFF131019),
    onSurface = Color(0xFFE7E0E8),
    surfaceVariant = Color(0xFF49454E),
    onSurfaceVariant = Color(0xFFCBC4CF),
    surfaceTint = Color(0xFFCFBCFF),
    outline = Color(0xFF958F99),
    outlineVariant = Color(0xFF49454E),
    surfaceContainerLowest = Color(0xFF0E0B13),
    surfaceContainerLow = Color(0xFF1B1722),
    surfaceContainer = Color(0xFF201B29),
    surfaceContainerHigh = Color(0xFF2A2534),
    surfaceContainerHighest = Color(0xFF352F40),
)

@Composable
fun CompanionTheme(content: @Composable () -> Unit) = MaterialTheme(
    if (isSystemInDarkTheme()) dark else light,
    shapes = Shapes(medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
    content = content,
)

/** The main action of a screen: filled with the app's colour in dark mode too. */
@Composable
internal fun BrandButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Button(
        onClick,
        modifier,
        enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
        content = content,
    )

@Composable
internal fun Heading(@StringRes text: Int, modifier: Modifier = Modifier) = Text(
    stringResource(text),
    modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.titleSmall,
)

/** Things that belong together, on one card. */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
