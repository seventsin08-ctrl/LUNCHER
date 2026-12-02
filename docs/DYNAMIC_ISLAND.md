# Dynamic Island (launcher 189)

The island is the launcher's own view on the Home Screen, plus an optional copy over other apps
(`TYPE_APPLICATION_OVERLAY`, only with "Display over other apps"). It never replaces or hides
Android's status bar, privacy indicators, permission dialogs or navigation gestures.

## Architecture

| Spec module | Where it lives |
|---|---|
| DynamicIslandController / IslandStateManager / GestureController | `DynamicIsland.kt` (states: idle, compact, minimal bubble, expanded, split, tools, game-quiet) |
| IslandAnimationEngine | `Motion.kt` springs (interruptible, refresh-rate independent) + `IslandVisuals.kt` (rings, pulse, radar, check, lock, edge light) |
| ActivityPriorityManager | `IslandPriority.kt` (pure Kotlin, unit tested) |
| LiveActivityManager | `MainActivity.kt` (`refreshIslandTimer`, `refreshIslandStopwatch`, `refreshOngoing`, music, battery, ringer, system receiver) |
| NotificationIntegration | `NotificationService.kt`, `IslandServices.kt` |
| MediaIntegration | `MediaSessionManager` / `MediaController` in `MainActivity.kt`; colours in `IslandColors.kt` |
| BatteryIntegration | `ACTION_BATTERY_CHANGED`, `ACTION_POWER_DISCONNECTED`, `ACTION_POWER_SAVE_MODE_CHANGED` |
| BluetoothIntegration | `HeadsetPopup.kt` (headphones) + ACL connect / disconnect in `MainActivity.kt` |
| IslandSettings | `Settings.kt` (SharedPreferences, persists across restarts), UI in `SettingsActivity.kt` |
| Demo mode | `IslandDemo.kt` |

Everything is event driven: broadcasts, notification callbacks and media callbacks. The only
1-second tickers run while a timer, stopwatch, call or demo is on screen, and every looping
animation stops when its view leaves the screen.

## Real vs simulated

| Activity | Source | Status |
|---|---|---|
| Music (art, title, artist, progress, controls, colours) | Android media sessions (needs notification access) | **Real** |
| Waveform | Real audio levels when "Beat Animation" has microphone/visualizer permission; otherwise decorative bars | Real or decorative |
| Timer (ring, pause, resume, restart, cancel) | Launcher timer; the ringing is handed to the Clock app | **Real** |
| Stopwatch with laps | Launcher stopwatch (time-based, exact when closed / screen off) | **Real** |
| Calls (answer / decline / hang up) | The dialer's own ongoing-call notification and its buttons | **Real** when the dialer posts them; the launcher never controls calls itself |
| Navigation (direction, distance, ETA) | Navigation apps' ongoing notifications (Maps, Waze…) | **Real**, wording is whatever the app provides |
| Screen / voice recording | Recorder apps' ongoing notifications | **Real** when the recorder posts one |
| Microphone / camera in use | `AudioRecordingCallback` / camera availability | **Real** (shown alongside, never instead of, Android's indicators) |
| Downloads, transfers, workouts | Ongoing notifications with progress | **Real** |
| AI voice (ChatGPT, Gemini Live…) | The AI app's ongoing notification | **Real** |
| Charging, low battery, fully charged, unplugged, Low Power Mode | Battery / power broadcasts | **Real** |
| Silent / Vibrate / Ring, Do Not Disturb | Audio / notification-policy broadcasts | **Real** |
| Bluetooth accessories | ACL broadcasts; battery only if the device reports it | **Real** (battery device-dependent) |
| Notifications | Notification listener | **Real** |
| Authentication result | Android `BiometricPrompt` (Island Demo › Real authentication) | **Real**; the lock/scan animation is only a presentation |
| Heart rate, cycling, racing laps | — | **Demo only** (no Health Connect integration yet) |
| Sports scores, trains, flights, deliveries, rides | Shown for real only when such an app posts an ongoing notification; no data providers are built in | **Demo** unless an app provides it |
| Payment | — | **Demo only** ("simulated, no money moved") |
| Find My device | — | **Demo only** |

Every demo activity says "Demo" in the compact island, "· DEMO" in its subtitle and shows a
yellow **DEMO DATA** tag when expanded.

## Position and the Settings preview (190)

- `IslandGeometry.place` is the only placement formula. MainActivity (the real island), `IslandPreview`
  (actual-size preview at the top of Settings), `IslandPhoneMock` (to-scale phone in Settings) and
  `FeatureLayoutEditor` all call it, so they always agree.
- Centre on Camera on (and the phone reports its camera cutout): the camera is the pill's centre, plus
  `islandCamDx` / `islandCamDy` (dp). Off, or no camera reported: status-bar placement plus `islandX` /
  `islandNudge` (dp).
- Dragging (Home Screen long-press, the phone drawing, the arrow buttons, Adjust the Features) goes through
  `IslandGeometry.applyDrag`, which changes the camera offsets in camera mode and the free position otherwise.
- `DeviceScreen.read` takes the measurements from the phone itself: full resolution (window metrics),
  density, status bar height, display cutout and the screen corner radius. On a vivo Y31d that is its own
  720 × 1570 panel and camera. If the phone doesn't report a camera, a centred estimate is drawn (and
  labelled as estimated), and the island is not placed on it.

### 191 fixes
- The pill is clamped so it always stays fully on screen (`maxOff` in `IslandGeometry.place`).
- Width falls back to the display width before the first layout; the island is re-placed when the width changes.
- Camera: window cutout → the display's cutout → a centred estimate in the status bar.
- Over other apps: upright = the Home Screen spot plus `islandAppsDx/Dy`; sideways = top centre plus
  `islandLandDx/Dy`. A DisplayListener re-places it when the phone is turned.
- One-time `mig_191_island_pos` resets positions corrupted by the old camera-drag bug.

## Gestures

| Gesture | Action |
|---|---|
| Tap | Open the activity's app (expand if it has none) |
| Long-press / swipe down | Expand |
| Tap outside / swipe up when expanded | Collapse |
| Swipe up on a pop-up | Dismiss it (the previous activity returns) |
| Swipe left / right | Switch activity |
| Long-press when idle | Move the island (Home Screen) |

## Android versions and restrictions

- Android 8.0+ (minSdk 26). Cutout centring needs Android 9+. Blur effects need Android 12+.
- Over-apps island needs "Display over other apps"; Android itself hides it over permission dialogs.
- The launcher cannot answer, decline or end calls by itself (needs privileged telecom access);
  it only shows the dialer's own notification buttons.
- Screen recording state of other apps is only visible if the recorder posts a notification.
- Bluetooth battery uses a hidden-but-public-to-call API; many devices do not report it.
- Some phones (e.g. vivo/OPPO/Xiaomi) restrict background services; the over-apps island can be
  stopped by the system unless the launcher is allowed to run in the background.
- Sports, transit, flight, delivery, fitness and payment data have no built-in provider; they come
  from other apps' notifications or the demo.

## Testing

- Unit tests (`./gradlew testDebugUnitTest`, 49 tests): priority ordering and categories, pop-up
  takeover / restore, user order, stopwatch formatting, plus the existing launcher tests.
- On-device checks are done with **Settings › Dynamic Island › Island Demo**: start several
  activities ("Music + timer + nav") to test the split island, switching, expanding, dismissing,
  priority takeover and restore.
- Not yet measured on a device here: frame timing, battery drain, landscape / full-screen
  behaviour. These need a real phone (no emulator in the build environment).

## Not done yet (from the master spec)

- Health Connect fitness data, live sports / transit / payment providers.
- Separate landscape layout (the island currently hides in landscape when that setting is on).
- Settings for animation intensity, text/icon size and transparency of the island, and a
  per-app whitelist / blacklist for every activity type (notifications and audio sources
  already have app filters).
- A live preview inside the new priority editor.
