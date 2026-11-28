//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import io.payanam.core.ui.R

/** Mukta Malar from this module's own font resource. */
// no-test: platform binding; OnboardingSlidesRenderTest renders Tamil with it.
actual fun tamilFontFamily(): FontFamily = FontFamily(Font(R.font.mukta_malar_regular))
