package com.nchat.app.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * NChat theme supporting bright violet glassmorphism (Light) as well as Obsidian Aurora
 * and AMOLED Pure Black glassmorphism (Dark).
 */
@Composable
fun NChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        val activity = view.context.findActivity()
        if (activity != null) {
            SideEffect {
                val controller = WindowCompat.getInsetsController(activity.window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val extras = extraColors(darkTheme = darkTheme, amoled = amoled)
    CompositionLocalProvider(LocalNcColors provides extras) {
        MaterialTheme(
            colorScheme = colorSchemeFor(darkTheme = darkTheme, amoled = amoled),
            typography = NcTypography,
            shapes = NcShapes,
            content = content
        )
    }
}

object NcTheme {
    val extra: NcExtraColors
        @Composable
        @ReadOnlyComposable
        get() = LocalNcColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalNcColors.current.isDark
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
