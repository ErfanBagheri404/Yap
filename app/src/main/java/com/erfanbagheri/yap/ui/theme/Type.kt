package com.erfanbagheri.yap.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.erfanbagheri.yap.R

val YekanBakh = FontFamily(
    Font(R.font.yekan_regular, FontWeight.Normal),
    Font(R.font.yekan_medium, FontWeight.Medium),
    Font(R.font.yekan_bold, FontWeight.Bold),
    Font(R.font.yekan_heavy, FontWeight.Black),
)

fun yapTypography(fa: Boolean): Typography {
    val family = if (fa) YekanBakh else FontFamily.Default
    val x = if (fa) 1.15f else 1f
    fun s(size: Int, weight: FontWeight = FontWeight.Normal, line: Int) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (line * x).sp,
    )
    return Typography(
        displaySmall = s(32, FontWeight.Medium, 40),
        headlineSmall = s(24, FontWeight.Medium, 32),
        titleLarge = s(20, FontWeight.Medium, 28),
        titleMedium = s(16, FontWeight.Medium, 24),
        bodyLarge = s(16, FontWeight.Normal, 24),
        bodyMedium = s(14, FontWeight.Normal, 20),
        labelMedium = s(12, FontWeight.Medium, 16),
        labelSmall = s(11, FontWeight.Medium, 16),
    )
}
