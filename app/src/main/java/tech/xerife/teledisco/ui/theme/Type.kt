package tech.xerife.teledisco.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.sp
import tech.xerife.teledisco.R

/**
 * Arabic-first typography loaded dynamically from Google Fonts:
 * `Cairo` for display/headlines and `IBM Plex Sans Arabic` for body text.
 * No .ttf files are bundled; the Google Fonts provider ships them on demand.
 */
private val googleFontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private val cairoFont = GoogleFont("Cairo")
private val ibmPlexSansArabicFont = GoogleFont("IBM Plex Sans Arabic")

private val cairoFamily = FontFamily(
    Font(googleFont = cairoFont, fontProvider = googleFontProvider, weight = FontWeight.Normal),
    Font(googleFont = cairoFont, fontProvider = googleFontProvider, weight = FontWeight.Medium),
    Font(googleFont = cairoFont, fontProvider = googleFontProvider, weight = FontWeight.SemiBold),
    Font(googleFont = cairoFont, fontProvider = googleFontProvider, weight = FontWeight.Bold),
)

private val ibmPlexSansArabicFamily = FontFamily(
    Font(googleFont = ibmPlexSansArabicFont, fontProvider = googleFontProvider, weight = FontWeight.Normal),
    Font(googleFont = ibmPlexSansArabicFont, fontProvider = googleFontProvider, weight = FontWeight.Medium),
    Font(googleFont = ibmPlexSansArabicFont, fontProvider = googleFontProvider, weight = FontWeight.SemiBold),
    Font(googleFont = ibmPlexSansArabicFont, fontProvider = googleFontProvider, weight = FontWeight.Bold),
)

val XerifeTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 56.sp,
    ),
    displayMedium = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 46.sp,
    ),
    displaySmall = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = cairoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = ibmPlexSansArabicFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)
