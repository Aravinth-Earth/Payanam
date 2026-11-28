//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.theme

import androidx.compose.ui.text.font.FontFamily

/**
 * The family Tamil is set in: Mukta Malar (SIL Open Font License 1.1, Ek Type).
 *
 * Chosen against eight other Tamil families by measuring the same sentence at the same size: it is the
 * narrowest of the sans options (355px against Noto Sans Tamil's 422px at 24px), which is what keeps a
 * Tamil line from running a third wider than its English counterpart, and it carries Latin in the same
 * family, so a bilingual screen can read as one voice.
 *
 * The licence text ships beside the file on both platforms, because OFL requires the notice to travel
 * with the font.
 */
// no-test: platform binding; OnboardingSlidesRenderTest renders Tamil with it.
expect fun tamilFontFamily(): FontFamily
