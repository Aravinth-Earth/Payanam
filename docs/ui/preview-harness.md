# Previewing a screen from code

The fastest way to see a screen is to render the composable, not to build an APK and install it. This page
says how it is done here, what it can and cannot show, and what to add when a screen needs state.

## What exists

`core/ui/src/desktopTest/kotlin/io/payanam/core/ui/onboarding/OnboardingSlidesRenderTest.kt` is the worked
example. It renders `OnboardingIntroScreen` in four variants - light/dark × English/Tamil - by swiping the
real pager, writes one PNG per slide per variant, and asserts the primary button does not move between
slides.

Run it:

```bash
./gradlew :core:ui:desktopTest --tests "*OnboardingSlidesRenderTest*" --rerun-tasks
```

PNGs land in `$PAYANAM_RENDER_OUT` (default `/tmp/payanam-slides`). On a headless host, prefix with
`DISPLAY=:99` and keep an `Xvfb :99` running, and make sure a Tamil font is installed (`fonts-noto-core`) or
Tamil renders as boxes. `--rerun-tasks` matters: without it Gradle treats the task as up to date and the
files are not rewritten.

## What it shows, and what it cannot

| It shows | It cannot show |
|---|---|
| layout, spacing, copy, type, both languages, both themes | the device's dynamic colour (wallpaper-derived) |
| exact pixel positions (measure them from the PNG) | the OS status bar, insets and edge-to-edge behaviour |
| the real composable and its real strings | anything that needs a live database, network or permissions |

The theme is forced (`dynamicColor = false`) on purpose: a device palette would make every frame different
for a reason that has nothing to do with the layout under review.

## The one thing that blocks a screen: state

The renderer is not the problem - the input is. A composable that takes plain parameters renders today.
A composable that takes a ViewModel needs the ViewModel, and this app's ViewModels take repositories and
platform seams (`DatabaseInitViewModel` alone takes eleven).

Two ways to supply that, in order of preference:

1. **Fixtures (no production change).** Build the real ViewModel over a real repository set backed by
   `PayanamDatabaseSession.forGeneratedFixture`, and answer the platform seams with small fakes. The
   desktop tests already do exactly this to stand up `desktopPayanamDataLayer`; a preview reuses that setup
   and only adds the fakes the screen needs. One fixture serves every screen that shares those repositories.
2. **A stateless content split.** Hoist the screen into `…Content(state, callbacks)` and keep the ViewModel
   in a thin wrapper. The preview then renders the content with a hand-written state. This is Compose's own
   guidance and improves tests too, but it touches production code per screen.

Prefer (1). Add (2) only for a screen whose state is genuinely hard to build - or where the split makes the
screen materially simpler.

## Adding a screen

1. Find the composable the nav graph mounts for that destination.
2. List what it needs: plain data, or a ViewModel (and through it, which repositories and seams).
3. Write a test in `core/ui/src/desktopTest/...` or `desktop/src/test/...` following
   `OnboardingSlidesRenderTest`:

```kotlin
runDesktopComposeUiTest(width = 412, height = 915) {
    setContent { PayanamTheme(darkTheme = dark, dynamicColor = false) { TheScreen(...) } }
    waitForIdle()
    onRoot().captureToImage().let { /* write PNG */ }
}
```

4. Loop the variants you need - `dark ∈ {false,true} × language ∈ {ENGLISH,TAMIL}` is the default set - and
   name the files `<screen>-<theme>-<language>.png`.
5. If the screen has a rule worth protecting (a button that must not move, a line that must not wrap),
   assert it in the same test rather than leaving it for someone to spot in an image.

## Reviewing a change

Put the before and after PNGs in one local page and read them side by side; that is all the "design layer"
this work needs. A frame that cannot be reached the way a person reaches it - by tapping, not by calling the
composable directly - is not evidence about the screen, which is why the onboarding example swipes the real
pager.
