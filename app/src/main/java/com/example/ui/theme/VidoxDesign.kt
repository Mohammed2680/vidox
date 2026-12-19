package com.example.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Shared spacing, corner radius, elevation, and sizing tokens for VIDOX.
 * All screens and reusable components pull from this single source of truth.
 */
object VidoxTokens {
    // Layout spacing (8.dp rhythm)
    val ScreenHorizontal = 16.dp
    val ScreenVertical = 16.dp
    val SectionGap = 20.dp
    val CardGap = 12.dp
    val CardPadding = 16.dp
    val ElementGap = 8.dp

    // Corner radii
    val RadiusChip = 12.dp
    val RadiusControl = 14.dp
    val RadiusThumbnail = 14.dp
    val RadiusCard = 20.dp
    val RadiusHero = 24.dp
    val RadiusDialog = 28.dp
    val RadiusPill = 50.dp

    // Borders & elevation
    val HairlineBorder = 0.9.dp
    val ActiveBorder = 1.4.dp
    val CardElevation = 1.dp
    val ElevatedElevation = 3.dp

    // Accessibility & iconography
    val MinTouchTarget = 48.dp
    val IconXs = 14.dp
    val IconSm = 18.dp
    val IconMd = 20.dp
    val IconLg = 22.dp
    val IconXl = 24.dp
    val IconBadgeBox = 38.dp
}
