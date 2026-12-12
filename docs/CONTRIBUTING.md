# Contributing to Payanam
Last Updated: 2026-12-11

Payanam is a local-first, FOSS (AGPL-3.0) project. Contributions are welcome — this
guide keeps the codebase consistent and the quality gates green for everyone.

**Before you start:** read [VISION.md](VISION.md) to understand what Payanam is
and isn't, and which contributions align with our direction.

## Code of Conduct

- **Be respectful** — We're building a community where privacy, autonomy, and thoughtful design matter
- **Assume good intent** — Most misunderstandings are just that
- **Respect the vision** — Contributions should strengthen Payanam's core purpose, not derail it
- **Value privacy** — Never propose features that compromise user data sovereignty

## Reporting bugs & proposing features

Every issue starts from a template. The environment questions in it are required, because a
report without them usually cannot be reproduced and sits waiting instead of being fixed.

Check the existing [Issues](https://github.com/Aravinth-Earth/Payanam/issues) first, so the
same report does not arrive twice.

What a bug report needs:

- **Platform** — the Android app or the Linux desktop app.
- **Where you got the build** — GitHub Releases, F-Droid, or built from source.
- **App version** — Settings → About.
- **Device and OS** — on Android, the phone make and model plus the Android version; on
  desktop, your hardware and the OS version.
- **A screenshot** whenever the problem is something you can see.

Feature ideas open as an issue too, using the **Feature request** template: say which app it is
for, describe the problem it solves, and check [VISION.md](VISION.md) first — user-driven, not
feature-bloat.

## Development setup

- **Java 17** (toolchain enforced in Gradle)
- **Python 3** (build preflight checks and the `build-tools/scripts/*.py` tools)
- **Android SDK 36** (for the `app` module)
- Clone, then build once to warm Gradle:

```bash
./gradlew assembleDebug
```

## Branching

- Branch off `dev` (the active development line), not `main`.
- Use descriptive branch names: `feature/...`, `fix/...`, `chore/...`.
- One logical change per PR. Small, focused PRs review faster.

## Build verification

Pick the command that matches what you touched — never the narrowest one you can get away with:

| Touched | Run |
|---|---|
| `app/`, Android manifests or resources, ProGuard rules | `python3 build-tools/preflight/build.py --platform android` |
| `desktop/` | `python3 build-tools/preflight/build.py --platform linux` (or `--platform windows` on Windows) |
| `core/`, `gradle/`, root Gradle files, version catalogs | `python3 build-tools/preflight/build.py --platform all` |

Docs, issue/PR templates, and workflow files need no platform build — validate the YAML and stop there.

## Pull requests

Open against `dev`, and fill in the template that GitHub puts in the body. It asks three things,
and all three are required:

- **What changed** — one or two sentences, and the issue it closes when it closes one.
- **Which surface it touches** — Android, Linux desktop, or shared code.
- **What you ran** — the verification from *Build verification* above, or a plain statement of
  what you did not run. A PR that claims a build it did not run costs more than one that admits
  the gap.

A Windows desktop build is supported from source but is not released, so name it when that is
what you tested on.

## Versioning & releases

Releases are **stable only** and ship from `main`. `dev` is the integration line and never publishes.

| Branch | Role |
|---|---|
| `dev` | integration; every feature and fix lands here first |
| `main` | release line; only what is ready to ship |

### Version rule

Semantic versioning, bumped **once per release, on `main`**:

- **MAJOR** — breaking change to user data or behaviour, or a contract that cannot migrate
- **MINOR** — a new user-facing capability
- **PATCH** — fixes, copy, internal changes

Never hand-edit `gradle/version.properties`. The task writes both lines and refuses a non-increasing version:

```bash
./gradlew bumpVersion -Pto=1.1.0
```

Each segment must be `0`–`999`. `versionCode` packs them as three-digit fields, so `bumpVersion` refuses a segment above `999` — `1.1000.0` cannot be declared.

`versionCode` is packed as `major×1,000,000 + minor×1,000 + patch`:

| Version | versionCode |
|---|---:|
| 1.0.0 | 1000000 |
| 1.0.1 | 1000001 |
| 1.1.0 | 1001000 |
| 2.0.0 | 2000000 |

### Release checklist

1. All intended work is merged to `dev` and green.
2. Open a `dev → main` pull request titled `Release x.y.z` and merge it — CodeRabbit skips
   automatic reviews whose title contains the whole word `Release` (`Fix Releases panel` is still
   reviewed); `@coderabbitai review` still starts one.
3. On `main`: `./gradlew bumpVersion -Pto=x.y.z`.
4. On `main`: add `## [x.y.z] - YYYY-MM-DD` to `CHANGELOG.md` (English and Tamil) and `fastlane/metadata/android/{en-US,ta-IN}/changelogs/<versionCode>.txt`.
5. Commit `Release x.y.z` on `main` and push.
6. `python3 build-tools/preflight/build.py --platform all --release`.
7. `pwsh build-tools/scripts/publish-release.ps1` — creates tag `v<x.y.z>` and the release.
8. **Back-merge `main → dev`** so the version and changelog reach the development line.

`publish-release.ps1` refuses unless the tree is clean, `HEAD == origin/main`, the changelog exists at that commit, and the tag is unused.

Feature and fix PRs never touch the version or the changelog.

## Before opening a PR

1. Run the quick gate locally — Spotless (formatting) + detekt (static
   analysis) across all modules:

   ```bash
   ./gradlew preCommitCheck
   ```

2. Run the full build script (unit tests, regression locks, coverage,
   detekt, guardrails, APK assembly):

   ```bash
   python3 build-tools/preflight/build.py --platform android
   ```

   This must pass before submitting a PR.

3. Test manually on a real device — install the built APK, exercise the
   changed flows, and verify app data survives (database migrations).

Fix what it reports. The CI pipeline runs the same checks on every PR, so a
green local run is the fastest path to merge.

## Documentation standard (KDoc)

Public API surface must be documented:

- Every `public`/`override` **function** needs a KDoc block (`/** ... */`).
- Every public **property** and **class** needs a KDoc block.

This is enforced by detekt (`UndocumentedPublicFunction`,
`UndocumentedPublicProperty`, `UndocumentedPublicClass`). New undocumented
public code fails the build.

Existing code that predates this rule is whitelisted in
`config/detekt/baseline.xml` so the build stays green. **Do not hand-edit the
baseline** — if you legitimately remove a violation, regenerate it:

```bash
./gradlew detektBaseline
```

## Code style

- Kotlin formatting is enforced by Spotless (ktlint). Run `./gradlew spotlessApply`
  to auto-format a module you changed.
- The build gate also runs a **spotless ratchet** (the `formatting_ratchet` step in
  `build-tools/preflight/checks/common/`), which fails when a `.kt` file *changed in your working
  tree* is unformatted. Pre-existing drift elsewhere is ignored, so you are only on the hook for
  files you touch.
- **Known limitation:** a repo-wide `./gradlew spotlessApply` currently fails and writes
  nothing, because `core/database` and `app` contain unfixable `ktlint(standard:kdoc)` errors
  ("A KDoc is not allowed inside 'modifier_list'"). Format only the module you touched
  (`./gradlew :<module>:spotlessApply`), and note that `spotlessApply` can delete comments —
  read every removed line before committing.
- Keep numeric literals in scoring/config logic as named constants where the
  value's meaning isn't obvious (detekt `MagicNumber` rule).
- Every source file must carry the AGPL SPDX header (Spotless enforces this).

## Tests

- Add or update unit tests for behavior changes.
- Run the suite: `./gradlew test coverageCheck`

## Pull requests

- Describe the change, not the planning: PR descriptions and commit messages never reference a
  local planning or work-item id. GitHub's own issue and PR numbers are fine.

## License

By contributing, you agree your contributions are licensed under AGPL-3.0-or-later,
matching the project.
