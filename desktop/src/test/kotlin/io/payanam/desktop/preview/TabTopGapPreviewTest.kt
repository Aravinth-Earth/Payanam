//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.desktop.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.theme.PayanamTheme
import java.io.File
import org.jetbrains.skia.Image
import org.junit.Test

/**
 * The reported top gap (issue #111), drawn from the app's own chrome.
 *
 * A desktop render has no system bars, so the gap cannot appear by itself here. What this does instead is
 * reproduce the arithmetic the phone performs: the nav host's Scaffold consumes the status bar into its
 * content padding, and each destination's `TopAppBar` then adds the same inset again unless it is zeroed -
 * which is why the Views tab (the one that zeroes it) has no gap. The renders inject a status-bar height of
 * 24dp, the value Android reports on the reported device, so the frames show the two cases side by side.
 *
 * The body below each app bar is a placeholder: the tab screens need their view models and a database, which
 * a render harness does not have. What is being measured here is the chrome above the body.
 */
class TabTopGapPreviewTest {
    /** What Android reports for the status bar on the device in the report. */
    private val statusBar = 24.dp

    @OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
    @Test
    fun renderTabsWithAndWithoutTheDoubleInset() {
        val out = File(System.getenv("PAYANAM_RENDER_OUT") ?: "/tmp/payanam-topgap").apply { mkdirs() }
        val tabs =
            listOf(
                "tasks" to "Tasks",
                "habits" to "Habits",
                "time" to "Time",
                "notes" to "Notes",
                "views" to "Views",
            )
        for (dark in listOf(false, true)) {
            for (language in listOf(UiLanguage.ENGLISH, UiLanguage.TAMIL)) {
                for ((slug, title) in tabs) {
                    runDesktopComposeUiTest(width = 412, height = 915) {
                        setContent {
                            val strings = UiStrings.of(language)
                            CompositionLocalProvider(LocalUiStrings provides strings) {
                                PayanamTheme(darkTheme = dark, dynamicColor = false, language = language) {
                                    // `views` is the tab that zeroes its app bar's insets; every other tab
                                    // takes the status bar twice, once from the host and once from itself.
                                    val doubleInset = slug != "views"
                                    Surface(
                                        modifier = Modifier.fillMaxSize(),
                                        color = MaterialTheme.colorScheme.background,
                                    ) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            // The host's copy of the inset, drawn so the space is visible.
                                            InsetBand("host inset · 24dp", MaterialTheme.colorScheme.outlineVariant)
                                            TopAppBarWithInset(title = title, addInset = doubleInset, statusBar = statusBar)
                                            TabBodyPlaceholder(title = title)
                                        }
                                    }
                                }
                            }
                        }
                        waitForIdle()
                        val bitmap = onRoot().captureToImage()
                        val bytes =
                            Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()?.bytes
                                ?: error("encodeToData returned null")
                        File(out, "tab-$slug-${if (dark) "dark" else "light"}-${language.name.lowercase()}.png")
                            .writeBytes(bytes)
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TopAppBarWithInset(title: String, addInset: Boolean, statusBar: androidx.compose.ui.unit.Dp) {
        Column {
            if (addInset) {
                // The second copy of the inset, the one a destination's TopAppBar adds by default.
                InsetBand("app bar inset · 24dp (the bug)", MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
            }
            TopAppBar(title = { Text(title) })
        }
    }

    @Composable
    private fun InsetBand(label: String, color: Color) {
        Box(
            modifier = Modifier.fillMaxWidth().height(statusBar).background(color),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }

    @Composable
    private fun TabBodyPlaceholder(title: String) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            listOf("First row of $title", "Second row of $title", "Third row of $title").forEach { line ->
                Text(line, modifier = Modifier.padding(vertical = 10.dp))
            }
            Box(
                modifier =
                    Modifier
                        .padding(top = 24.dp)
                        .fillMaxWidth()
                        .height(120.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
    }

    @Composable
    @Suppress("unused")
    private fun bottomBarPreview(strings: UiStrings) {
        NavigationBar {
            NavigationBarItem(selected = true, onClick = {}, icon = { Box(Modifier.size(24.dp)) }, label = { Text(strings.locTasks) })
        }
    }
}
