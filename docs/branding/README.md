# Payanam brand assets — Compass of Dimensions

The primary identity is **Compass of Dimensions**: a compass rose for the
journey, nine beads for life dimensions, four medallions for tasks/habits,
time, journal and route, all pivoting on an encrypted keyhole.

## Palette

| Role | Colour |
| --- | --- |
| Parchment field | `#F3EBDD` → `#E2D5C0` |
| Ink | `#1B2A2A` |
| Brass | `#A9743A` (light `#D9B07A`, dark `#6E451D`) |
| Deep teal accent | `#0E6B5C` |

## Asset map

| Asset | Purpose |
| --- | --- |
| `assets/branding/payanam-icon-512.png` | The single rich Compass emblem: app icon, store icon, desktop icon and banner source |
| `assets/branding/payanam-icon.ico` | Windows packaged + runtime icon (16–256 px) |
| `assets/branding/payanam-banner-1024x500.png` | Store / social banner |
| `app/src/main/res/drawable-nodpi/ic_launcher_foreground.png` | Adaptive-icon foreground (safe-zone sized) |
| `app/src/main/res/drawable-nodpi/ic_launcher_monochrome.png` | Android 13+ themed-icon layer |
| `app/src/main/res/drawable/ic_notification.xml` | 24 dp monochrome notification glyph |
| `app/src/main/res/drawable/ic_launcher_background.xml` | Parchment adaptive-icon background |
| `fastlane/metadata/android/{en-US,ta-IN}/images/icon.png` | Store listing icons |
| `fastlane/metadata/android/en-US/images/featureGraphic.png` | Store feature graphic |

## Notes

- The Compass replaces the old three-white-wedge Life Wheel, which read as a
  radiation trefoil in the notification slot.
- One rich emblem is used everywhere in colour: app icon, store icon, desktop
  icon and banner.
- The adaptive icon uses the same emblem as a transparent foreground at 72 dp
  safe-zone scale, plus a monochrome layer for Android 13+ themed icons.
- The only derived artwork is the monochrome notification silhouette, which
  Android requires in the status bar.
- All artwork is rendered from local vector geometry; no image-generation
  model or credits were used.
