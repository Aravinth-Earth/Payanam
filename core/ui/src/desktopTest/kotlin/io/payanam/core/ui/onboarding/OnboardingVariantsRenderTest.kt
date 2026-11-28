//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.onboarding

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.theme.PayanamTheme
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test

/**
 * Renders the onboarding tour from CODE, four ways, with no Android build and no device.
 *
 * The four variants are the two axes a density review actually needs: the two themes the app ships and
 * the two languages it ships. A fixed palette is forced (`dynamicColor = false`) because a device's
 * dynamic colour is not reproducible off-device and would make every frame different for a reason that
 * has nothing to do with the layout being reviewed.
 */
class OnboardingVariantsRenderTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun renderOnboardingInBothThemesAndLanguages() {
        val out = File(System.getenv("PAYANAM_RENDER_OUT") ?: "/tmp/payanam-render").apply { mkdirs() }
        for (dark in listOf(false, true)) {
            for (language in listOf(UiLanguage.ENGLISH, UiLanguage.TAMIL)) {
                runDesktopComposeUiTest(width = 412, height = 915) {
                    setContent {
                        PayanamTheme(darkTheme = dark, dynamicColor = false) {
                            OnboardingIntroScreen(language = language, onFinished = {})
                        }
                    }
                    waitForIdle()
                    val bitmap = onRoot().captureToImage()
                    val bytes =
                        Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()
                            ?.bytes ?: error("encodeToData returned null")
                    val name = "onboarding-${if (dark) "dark" else "light"}-${language.name.lowercase()}.png"
                    File(out, name).writeBytes(bytes)
                }
            }
        }
    }
}
