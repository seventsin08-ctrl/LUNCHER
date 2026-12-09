# BLACKGATE LUNCHER

<img src="app/src/main/res/drawable-nodpi/blackgate_shield.png" width="96" alt="BLACKGATE shield">

BLACKGATE LUNCHER (formerly BLACKGATE LUNCHER, by John) is an Android home-screen launcher with a black, graphite and silver "dark clear glass" look:
monochrome glass app icons, photo widgets, a live calendar widget, a live
analog clock icon, a batteries ring widget, a frosted dock, swipe-down search,
and an App Library page.

## Install on your phone

1. On your Android phone, open the repo's **Releases** page and download
   `Luncher.apk` from the **latest** release.
2. Open the file. If Android asks, allow "Install unknown apps" for your browser/files app.
3. Open **BLACKGATE LUNCHER**, then tap the banner at the top (or press Home) and pick
   **BLACKGATE LUNCHER** as your default Home app.
4. Long-press an empty spot on the home screen → **Use Dark Glass Wallpaper**
   to get the smoky gray background from the reference look.

## How to use

| Action | What it does |
| --- | --- |
| Swipe left/right | Change pages (the last page is the App Library) |
| Swipe down | Search (apps, calculator, web) — or Notifications, in Settings |
| Swipe up | Off by default; optionally open the App Library |
| Double-tap empty space | Lock the screen (turn on in Settings) |
| Long-press a home-screen app | Hold and drag to reorder or group it |
| Long-press empty space | Edit Home Screen, Settings, wallpaper |
| Edit Home Screen | Icons jiggle: drag to reorder, drag across pages, drag into the dock, tap − to remove |

Hold a home-screen app or widget to drag it. Drop an app over the center of
another app to create a folder, or over an existing folder to add it. Apps can
also be placed into an empty grid cell. Apps animate as they rearrange when
animations are enabled. Tap a folder to open apps, rename it, remove an app, or
ungroup it. Widgets can be moved to an area without another widget; apps reflow
around them.

To add a widget, long-press an empty part of the Home Screen and choose
**Add Widgets**, or tap **+** in edit mode. Choose a built-in widget such as
Photo or Clock, or choose **Widgets from installed apps**. Android may ask for
permission or show the widget provider's setup. Only apps that provide a
compatible Android home-screen widget appear, and widgets must fit the grid.

## Settings

Open from the long-press menu or the ⚙ button on the App Library page.

- **Appearance:** icon style (Clear, Tinted, Dark, Light, Color), accent color, glass on/off, tinted widgets, wallpaper dimming
- **Home Screen:** icon size, app names, 4 or 5 columns, badges, hidden apps, reset layout
- **Widgets:** turn each widget on or off, restore removed ones
- **Animations:** on/off, speed, app-opening style (Zoom, Fade, Slide Up), page swipe (Depth, Flat, Cube, Zoom), blur, haptics
- **Gestures:** swipe down, swipe up, double-tap to lock

Some features need a permission you grant once in Android settings:
notification access (badges, Now Playing), and the "Luncher Gestures"
accessibility helper (double-tap to lock). Android's own system navigation and
recent-apps screen are unchanged.

## Build

GitHub Actions builds the APK on every push (`.github/workflows/build.yml`).
Locally: `./gradlew assembleDebug` (requires the Android SDK).
For a separate installation alongside the earlier launcher and preview, build
`assemblePreview`; its app name is BLACKGATE LUNCHER Preview 2 and its application
ID ends in `.preview2`.
