package dev.shampoore.app.ui.theme

import android.app.Activity
import android.app.WallpaperManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay





val ShampooreDarkColorScheme = darkColorScheme(
    primary = ShampoorePrimaryDark,
    onPrimary = ShampooreOnPrimaryDark,
    primaryContainer = ShampoorePrimaryContainerDark,
    onPrimaryContainer = ShampooreOnPrimaryContainerDark,
    inversePrimary = ShampooreInversePrimaryDark,
    secondary = ShampooreSecondaryDark,
    onSecondary = ShampooreOnSecondaryDark,
    secondaryContainer = ShampooreSecondaryContainerDark,
    onSecondaryContainer = ShampooreOnSecondaryContainerDark,
    tertiary = ShampooreTertiaryDark,
    onTertiary = ShampooreOnTertiaryDark,
    tertiaryContainer = ShampooreTertiaryContainerDark,
    onTertiaryContainer = ShampooreOnTertiaryContainerDark,
    background = ShampooreBackgroundDark,
    onBackground = ShampooreOnSurfaceDark,
    surface = ShampooreBackgroundDark,
    onSurface = ShampooreOnSurfaceDark,
    surfaceVariant = ShampooreSurfaceVariantDark,
    onSurfaceVariant = ShampooreOnSurfaceVariantDark,
    surfaceTint = ShampoorePrimaryDark,
    inverseSurface = ShampooreInverseSurfaceDark,
    inverseOnSurface = ShampooreInverseOnSurfaceDark,
    error = ShampooreErrorDark,
    onError = ShampooreOnErrorDark,
    errorContainer = ShampooreErrorContainerDark,
    onErrorContainer = ShampooreOnErrorContainerDark,
    outline = ShampooreOutlineDark,
    outlineVariant = ShampooreOutlineVariantDark,
    scrim = ShampooreScrim,
    surfaceBright = ShampooreSurfaceBrightDark,
    surfaceDim = ShampooreSurfaceDimDark,
    surfaceContainer = ShampooreSurfaceContainerDark,
    surfaceContainerHigh = ShampooreSurfaceContainerHighDark,
    surfaceContainerHighest = ShampooreSurfaceContainerHighestDark,
    surfaceContainerLow = ShampooreSurfaceContainerLowDark,
    surfaceContainerLowest = ShampooreSurfaceContainerLowestDark
)

val ShampooreLightColorScheme = lightColorScheme(
    primary = ShampoorePrimaryLight,
    onPrimary = ShampooreOnPrimaryLight,
    primaryContainer = ShampoorePrimaryContainerLight,
    onPrimaryContainer = ShampooreOnPrimaryContainerLight,
    inversePrimary = ShampooreInversePrimaryLight,
    secondary = ShampooreSecondaryLight,
    onSecondary = ShampooreOnSecondaryLight,
    secondaryContainer = ShampooreSecondaryContainerLight,
    onSecondaryContainer = ShampooreOnSecondaryContainerLight,
    tertiary = ShampooreTertiaryLight,
    onTertiary = ShampooreOnTertiaryLight,
    tertiaryContainer = ShampooreTertiaryContainerLight,
    onTertiaryContainer = ShampooreOnTertiaryContainerLight,
    background = ShampooreBackgroundLight,
    onBackground = ShampooreOnSurfaceLight,
    surface = ShampooreSurfaceLight,
    onSurface = ShampooreOnSurfaceLight,
    surfaceVariant = ShampooreSurfaceVariantLight,
    onSurfaceVariant = ShampooreOnSurfaceVariantLight,
    surfaceTint = ShampoorePrimaryLight,
    inverseSurface = ShampooreInverseSurfaceLight,
    inverseOnSurface = ShampooreInverseOnSurfaceLight,
    error = ShampooreErrorLight,
    onError = ShampooreOnErrorLight,
    errorContainer = ShampooreErrorContainerLight,
    onErrorContainer = ShampooreOnErrorContainerLight,
    outline = ShampooreOutlineLight,
    outlineVariant = ShampooreOutlineVariantLight,
    scrim = ShampooreScrim,
    surfaceBright = ShampooreSurfaceBrightLight,
    surfaceDim = ShampooreSurfaceDimLight,
    surfaceContainer = ShampooreSurfaceContainerLight,
    surfaceContainerHigh = ShampooreSurfaceContainerHighLight,
    surfaceContainerHighest = ShampooreSurfaceContainerHighestLight,
    surfaceContainerLow = ShampooreSurfaceContainerLowLight,
    surfaceContainerLowest = ShampooreSurfaceContainerLowestLight
)



















@Composable
fun ShampooreTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val useDynamicColor = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var wallpaperEvent by remember { mutableIntStateOf(0) }
    var paletteRevision by remember { mutableIntStateOf(0) }

    if (useDynamicColor) {
        val wallpaperManager = remember(context) { WallpaperManager.getInstance(context) }

        DisposableEffect(wallpaperManager) {
            val listener = WallpaperManager.OnColorsChangedListener { _, _ ->
                wallpaperEvent++
            }
            wallpaperManager.addOnColorsChangedListener(
                listener,
                Handler(Looper.getMainLooper())
            )
            onDispose { wallpaperManager.removeOnColorsChangedListener(listener) }
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    paletteRevision++
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        LaunchedEffect(wallpaperEvent) {
            if (wallpaperEvent == 0) return@LaunchedEffect
            
            
            
            paletteRevision++
            delay(600)
            paletteRevision++
        }
    }

    val systemAccent = if (useDynamicColor) {
        context.getColor(android.R.color.system_accent1_200)
    } else {
        0
    }

    val colorScheme = if (useDynamicColor) {
        
        
        
        remember(context, configuration, paletteRevision, systemAccent, darkTheme) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
    } else if (darkTheme) {
        ShampooreDarkColorScheme
    } else {
        ShampooreLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}