//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:Suppress("MagicNumber")

package io.payanam.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.shared.logging.AppLogger
import kotlin.math.max
import kotlin.math.min

// Fallback palette, used whenever a platform's dynamic colours are unavailable.
val PayanamDarkPrimary = Color(0xFF80CBC4)

val PayanamDarkSecondary = Color(0xFFB0BEC5)

val PayanamDarkTertiary = Color(0xFFFFD54F)

val PayanamLightPrimary = Color(0xFF00796B)

val PayanamLightSecondary = Color(0xFF546E7A)

val PayanamLightTertiary = Color(0xFFFF8F00)

/**
 * Fallback colours per life dimension. Shared because a colour that differs between the two apps is a
 * visible divergence; a customised dimension carries its own colour stored with the dimension row.
 */
object LifeDimensionColors {
    private val fallbackLoggedDimensions = mutableSetOf<String>()
    val CareerWork = Color(0xFF4CAF50)
    val HealthWellness = Color(0xFF2196F3)
    val Relationships = Color(0xFFE91E63)
    val PersonalGrowth = Color(0xFF9C27B0)
    val Financial = Color(0xFFFF9800)
    val Spiritual = Color(0xFF795548)
    val Recreation = Color(0xFF00BCD4)
    val Learning = Color(0xFFFFC107)
    val Contribution = Color(0xFF607D8B)

    /** Taxonomy colour for a canonical dimension id, or null when unrecognized. */
    fun forDimensionId(dimensionId: String?): Color? {
        val normalizedId = dimensionId?.trim().orEmpty()
        val canonicalId = DimensionTaxonomyCatalog.fromCanonicalId(normalizedId)?.id
        val canonicalColorHex =
            DimensionTaxonomyCatalog.fromCanonicalId(canonicalId)?.defaultColorHex
                ?: return null
        return parseHexColor(canonicalColorHex)
    }

    /** Default dimension colours — used only for initial setup; UI reads the user's saved colour instead. */
    fun forDimension(dimension: String): Color {
        // Logged once per unknown dimension rather than per frame: this is called from draw paths.
        synchronized(fallbackLoggedDimensions) {
            if (fallbackLoggedDimensions.add(dimension)) {
                // AppLogger's un-installed default is a no-op, so this cannot throw and needs no guard -
                // the platform-specific logger used to be reachable only from the Android side.
                AppLogger.current.d(
                    "LifeDimensionColors.forDimension",
                    "Using fallback colours - UI should use the user's saved dimension colour instead",
                    mapOf("dimension" to dimension),
                )
            }
        }
        val canonicalId = DimensionTaxonomyCatalog.fromCanonicalId(dimension)?.id
        if (canonicalId == null) {
            AppLogger.current.w(
                "LifeDimensionColors.forDimension",
                "Missing canonical dimension id; using default palette colour",
                mapOf("dimension" to dimension),
            )
            return PayanamLightSecondary
        }
        return DimensionTaxonomyCatalog.fromCanonicalId(canonicalId)?.defaultColorHex?.let(::parseHexColor)
            ?: PayanamLightSecondary
    }

    /** Parses `#RRGGBB` / `RRGGBB` / `AARRGGBB` / `#AARRGGBB`; opaque when no alpha is given. */
    fun parseHexColor(hex: String): Color {
        val normalized = hex.removePrefix("#")
        val colorLong = normalized.toLong(16)
        return if (normalized.length <= 6) {
            Color((0xFF000000 or colorLong).toInt())
        } else {
            Color(colorLong.toInt())
        }
    }
}

/** Task status colours, shared so a completed task is the same green in both apps. */
object StatusColors {
    val Pending = Color(0xFF757575)
    val Completed = Color(0xFF4CAF50)
    val Skipped = Color(0xFFFF9800)
    val Missed = Color(0xFFF44336)
    val Archived = Color(0xFF9E9E9E)
}

/** Fill/accent colour for a 0..1 score. Bands are half-open (>= 0.8), so exactly 1.0 takes the top one. */
fun scoreColor(score: Float): Color =
    when {
        score >= 0.8f -> Color(0xFF4CAF50)
        score >= 0.6f -> Color(0xFF8BC34A)
        score >= 0.4f -> Color(0xFFFFC107)
        score >= 0.2f -> Color(0xFFFF9800)
        else -> Color(0xFFF44336)
    }

/** Score text colour for a 0..1 score: same bands as [scoreColor], each clearing 4.5:1 on its theme's surface. */
fun scoreTextColor(
    score: Float,
    darkTheme: Boolean,
): Color =
    if (darkTheme) {
        when {
            score >= 0.8f -> Color(0xFF81C784)
            score >= 0.6f -> Color(0xFF9CCC65)
            score >= 0.4f -> Color(0xFFFFD54F)
            score >= 0.2f -> Color(0xFFFFB74D)
            else -> Color(0xFFE57373)
        }
    } else {
        when {
            score >= 0.8f -> Color(0xFF1B5E20)
            score >= 0.6f -> Color(0xFF33691E)
            score >= 0.4f -> Color(0xFF7A5B00)
            score >= 0.2f -> Color(0xFF993300)
            else -> Color(0xFFB71C1C)
        }
    }

/**
 * A dimension colour blended toward black or white until it clears 4.6:1 on the worst surface it can be
 * painted on: `surfaceVariant` at 70% over `surface` (how ModuleCard paints) and `surfaceContainerHighest`.
 */
fun dimensionTextColor(
    color: Color,
    darkTheme: Boolean,
): Color {
    val scheme = if (darkTheme) PayanamDarkColorScheme else PayanamLightColorScheme
    val moduleCardLuminance =
        compositeOver(scheme.surfaceVariant, scheme.surface, MODULE_CARD_VARIANT_ALPHA).luminance()
    val containerLuminance = scheme.surfaceContainerHighest.luminance()
    val target = if (darkTheme) Color.White else Color.Black
    var candidate = color
    for (step in 0..TEXT_CONTRAST_STEPS) {
        if (step > 0) {
            val fraction = step / TEXT_CONTRAST_STEPS.toFloat()
            candidate =
                Color(
                    red = color.red + (target.red - color.red) * fraction,
                    green = color.green + (target.green - color.green) * fraction,
                    blue = color.blue + (target.blue - color.blue) * fraction,
                    alpha = color.alpha,
                )
        }
        val candidateLuminance = candidate.luminance()
        val worstContrast =
            min(
                contrastAgainst(moduleCardLuminance, candidateLuminance),
                contrastAgainst(containerLuminance, candidateLuminance),
            )
        if (worstContrast >= MIN_TEXT_CONTRAST) return candidate
    }
    return candidate
}

/** [foreground] drawn at [alpha] over [background], as the card surfaces composite on screen. */
private fun compositeOver(
    foreground: Color,
    background: Color,
    alpha: Float,
): Color =
    Color(
        red = foreground.red * alpha + background.red * (1f - alpha),
        green = foreground.green * alpha + background.green * (1f - alpha),
        blue = foreground.blue * alpha + background.blue * (1f - alpha),
        alpha = 1f,
    )

private fun contrastAgainst(
    first: Float,
    second: Float,
): Float = (max(first, second) + 0.05f) / (min(first, second) + 0.05f)

private const val MIN_TEXT_CONTRAST = 4.6f

private const val TEXT_CONTRAST_STEPS = 16

private const val MODULE_CARD_VARIANT_ALPHA = 0.7f
