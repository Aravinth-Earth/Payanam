//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font

/** Mukta Malar from the JVM classpath, shipped in this module's resources. */
// no-test: platform binding; OnboardingSlidesRenderTest renders Tamil with it.
actual fun tamilFontFamily(): FontFamily = FontFamily(Font("fonts/MuktaMalar-Regular.ttf"))
