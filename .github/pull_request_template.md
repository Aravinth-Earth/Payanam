## What does this PR do?

<!-- One or two sentences on what changed and why. -->

## Related issue

<!-- "Closes #123" when this PR finishes an issue. Leave this section out when it does not. -->

## Platforms and verification

<!-- Say which surface the change touches, then which verification you ran for it. -->

- **Touched:** Android / Linux desktop / Shared (`core/`, `gradle/`)
- **Verified with:** `python3 build-tools/preflight/build.py --platform android|linux|all`

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] UI/UX improvement
- [ ] Documentation or templates
- [ ] Refactor / code quality
- [ ] Performance improvement
- [ ] Security improvement
- [ ] Database schema or migration

## How has this been tested?

<!-- What you ran, on what, and what you saw. Say plainly which checks you did not run. -->

- **Device or machine:** phone make and model plus Android version, or desktop hardware plus OS version
- **Build type:** Debug / Release
- **Steps:**
  1.
  2.

## Screenshots or recordings

<!-- For UI changes, include before and after. -->

## Checklist

- [ ] I have read [CONTRIBUTING.md](../../docs/CONTRIBUTING.md) and the change fits [VISION.md](../../docs/VISION.md)
- [ ] The verification matching the touched surface passed (see *Build verification* in CONTRIBUTING.md)
- [ ] New Kotlin source files include SPDX license headers
- [ ] No hardcoded user-facing strings; new strings live in `strings.xml` with `values-ta` parity
- [ ] Tests are added or updated for behaviour changes, or the PR says why they are not
- [ ] The branch is under the 80-file review ceiling

## Concerns or tradeoffs

<!-- Architectural decisions, tradeoffs, or anything a reviewer should push back on. -->

## Additional context

<!-- Performance implications, follow-up work, or anything else worth knowing. -->
