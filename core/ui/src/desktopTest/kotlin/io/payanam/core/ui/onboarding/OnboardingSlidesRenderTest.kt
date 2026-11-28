//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.onboarding

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeLeft
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.theme.PayanamTheme
import java.io.File
import kotlin.test.Test
import org.jetbrains.skia.Image

/**
 * Every slide of the tour, in both themes and both languages, rendered from code.
 *
 * The tour is a pager, so the slides after the first are only reachable by swiping - which is exactly
 * what this does, rather than rendering the slide composable directly: a frame that cannot be reached
 * the way a person reaches it is not evidence about the screen.
 */
class OnboardingSlidesRenderTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun renderEverySlideInBothThemesAndLanguages() {
        val out = File(System.getenv("PAYANAM_RENDER_OUT") ?: "/tmp/payanam-slides").apply { mkdirs() }
        for (dark in listOf(false, true)) {
            for (language in listOf(UiLanguage.ENGLISH, UiLanguage.TAMIL)) {
                runDesktopComposeUiTest(width = 412, height = 915) {
                    setContent {
                        PayanamTheme(darkTheme = dark, dynamicColor = false) {
                            OnboardingIntroScreen(language = language, onFinished = {})
                        }
                    }
                    waitForIdle()
                    for (slide in 1..3) {
                        val bitmap = onRoot().captureToImage()
                        val bytes =
                            Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()
                                ?.bytes ?: error("encodeToData returned null")
                        val name = "onboarding-${if (dark) "dark" else "light"}-${language.name.lowercase()}-slide$slide.png"
                        File(out, name).writeBytes(bytes)
                        if (slide < 3) {
                            onRoot().performTouchInput {
                                swipeLeft(startX = width * 0.9f, endX = width * 0.1f, durationMillis = 150)
                            }
                            waitForIdle()
                        }
                    }
                }
            }
        }
    }
}
