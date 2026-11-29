//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.theme.tamilFontFamily
import kotlinx.coroutines.launch

/**
 * The three-slide onboarding tour, shared by every platform.
 *
 * This is Android's `AppOnboardingIntroScreen` moved rather than reimplemented: same pager, same spacing,
 * same indicator sizes, same copy, same actions. The differences are the two forced by leaving `app/`:
 *
 *  - the copy is read from [UiStrings] instead of `R.string`, because `R` is an Android
 *    artefact. The text is unchanged, and English and Tamil still sit together in one file.
 *  - [language] is a parameter. Deciding which language the user wants is OS interaction - per-app
 *    language on Android, `Locale.getDefault()` on the desktop - and this module holds none.
 *
 * There is no other platform-specific behaviour in this screen, which is why it is the right first
 * screen to prove the shared module on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingIntroScreen(
    language: UiLanguage,
    onFinished: () -> Unit,
) {
    val strings = UiStrings.of(language)
    val pages =
        listOf(
            OnboardingPage(title = strings.onboardingSlide1Title, icon = Icons.Default.Lock),
            OnboardingPage(title = strings.onboardingSlide2Title, icon = Icons.Default.AutoGraph),
            OnboardingPage(title = strings.onboardingSlide3Title, icon = Icons.Default.Style),
        )
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) { pageIndex ->
                OnboardingSlideContent(page = pages[pageIndex], messageStyle = onboardingMessageStyle(language))
            }

            // Pager Indicators & Actions
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // Indicators
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pages.size) { index ->
                        val isSelected = pagerState.currentPage == index
                        Box(
                            modifier =
                                Modifier
                                    .size(if (isSelected) 10.dp else 8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                        },
                                    ),
                        )
                    }
                }

                // The primary button owns the full width on every slide, and the quiet way out sits on the
                // line below it. Side by side, the two actions traded width: the button was narrower wherever
                // skip was present and full width on the last slide, which read as the button changing size
                // rather than as a second action appearing.
                val isLastPage = pagerState.currentPage == pages.size - 1
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Button(
                        onClick = {
                            if (isLastPage) {
                                onFinished()
                            } else {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag(TestTags.Onboarding.PRIMARY_BUTTON),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            text = if (isLastPage) strings.onboardingActionStart else strings.onboardingActionNext,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        )
                        if (!isLastPage) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.ArrowForward, contentDescription = null)
                        }
                    }
                    // The row keeps its height whether or not skip is in it. AnimatedVisibility alone
                    // removes the box on the last slide, the actions column shrinks by that height, and
                    // because the column sits under a weight(1f) pager everything above it - button, dots,
                    // icon and message - slides down. Reserving the height is what makes the last slide a
                    // button that says "start" rather than a screen that jumped.
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(SKIP_ROW_HEIGHT_DP.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!isLastPage) {
                            TextButton(
                                onClick = onFinished,
                                modifier = Modifier.testTag(TestTags.Onboarding.SKIP_BUTTON),
                            ) {
                                Text(
                                    text = strings.onboardingActionSkip,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One slide, laid out in SLOTS rather than centred by its content.
 *
 * The icon and the message sit at fixed offsets, and the message reserves two lines whether the language
 * fills one of them or both. That is what keeps English and Tamil agreeing on where things are: Tamil wraps
 * where English does not, and a content-centred column would move everything below it depending on the
 * language on screen. Position is a property of the screen, not of the copy.
 *
 * There is ONE piece of copy, set as body text rather than as a headline. The screen's job is orientation -
 * three ideas, one per slide - so a bold title over an explaining paragraph was reading the same thing
 * twice, and the paragraph is the part that grows longest in Tamil.
 */
@Composable
private fun OnboardingSlideContent(
    page: OnboardingPage,
    messageStyle: TextStyle,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Icon and message travel as ONE group, centred between the top of the slide and the controls.
        // Splitting them (icon pinned high, message pinned low) reads as two sparse bands rather than one
        // idea, and on a screen whose whole content is these two things that is space spent on nothing.
        Spacer(modifier = Modifier.weight(1f))
        Surface(
            modifier = Modifier.size(SLIDE_ICON_SIZE_DP.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = page.icon,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(modifier = Modifier.height(32.dp))
        Text(
            text = page.title,
            style = messageStyle,
            textAlign = TextAlign.Center,
            minLines = 2,
            modifier = Modifier.height(SLIDE_MESSAGE_HEIGHT_DP.dp),
        )
        Spacer(modifier = Modifier.weight(1f))
    }
}

private const val SLIDE_ICON_SIZE_DP = 104

/** Two lines of a 22sp message, reserved so the language cannot move the controls. */
private const val SLIDE_MESSAGE_HEIGHT_DP = 68

/** The height the skip row always occupies, so hiding skip cannot move anything above it. */
private const val SKIP_ROW_HEIGHT_DP = 48

/**
 * The message style per language.
 *
 * Title size because the line is the whole slide. Tamil takes a taller line box - its ascenders and
 * descenders reach further - and a slightly narrower size because the script sets wider per word, about
 * six percent: a nudge, not a different type role.
 */
@Composable
private fun onboardingMessageStyle(language: UiLanguage): TextStyle {
    // Title size, not body: with the explaining paragraph gone this line IS the screen, and 16sp left it
    // twice as small as the icon above it - the picture read as the content and the sentence as a caption.
    val base = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium)
    if (language != UiLanguage.TAMIL) return base
    return base.copy(
        fontFamily = tamilFontFamily(),
        fontSize = base.fontSize * 0.94f,
        lineHeight = base.lineHeight * 1.1f,
    )
}

private data class OnboardingPage(
    val title: String,
    val icon: ImageVector,
)
