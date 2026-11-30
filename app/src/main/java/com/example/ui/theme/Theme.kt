package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import com.example.core.i18n.AppLanguage

private val StudioDarkColorScheme = darkColorScheme(
    primary = CyanCADHighlight,
    onPrimary = Color.Black,
    primaryContainer = CyanCAD,
    onPrimaryContainer = Color.White,
    secondary = AmberWarm,
    onSecondary = Color.Black,
    tertiary = EmeraldSnap,
    onTertiary = Color.Black,
    background = SlateDark950,
    onBackground = SlateLight100,
    surface = SlateDark900,
    onSurface = SlateLight100,
    surfaceVariant = SlateDark800,
    onSurfaceVariant = SlateMuted300, // Phase C Slice 3: raised from SlateMuted400 (audit F11)
    outline = SlateDark700,
    error = CoralError
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Kitchen CAD studio defaults to precision dark theme
    content: @Composable () -> Unit
) {
    // Phase D Slice 7 — locale-aware typography: the locale is the Slice 3
    // wrapped-configuration locale (the persisted app language), so the
    // bundled font follows the language the user picked — Arabic gets
    // Noto Sans Arabic, zh/ja/ko get the CJK subset, Latin keeps the
    // system font — without threading ViewModel state through MainActivity.
    // A language change recreates the Activity, so this recomposes.
    val language = AppLanguage.fromLocaleTag(
        LocalConfiguration.current.locales[0].toLanguageTag()
    )
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = AppFonts.typographyFor(AppFonts.fontFamilyFor(language)),
        content = content
    )
}
