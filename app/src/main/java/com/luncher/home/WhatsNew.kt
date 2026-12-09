package com.luncher.home

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Every update's changes, shown once after the launcher updates ("What's New"), and any time
 * from Settings › General. Add the new version's notes at the top of [notes] with each release.
 */
object WhatsNew {
    /** Launcher number → what changed in it. */
    val notes: Map<Int, List<String>> = linkedMapOf(
        279 to listOf(
            "Timer done: a notification appears and the phone buzzes until you tap Stop or swipe it away (Settings › Timer Done Alert)",
            "Timer widget: tap the ring to set any length — drag the minute ruler, −5/−1/+1/+5, or quick picks up to 1 hour",
        ),
        278 to listOf(
            "Support BLACKGATE now shows John's real Maya / InstaPay QR — tap it to view full screen",
            "BLACKGATE website and Facebook page links added to the Support screens",
        ),
        277 to listOf(
            "BLACKGATE LUNCHER: the launcher has a new name and John's BLACKGATE shield as its app icon (rounded, circle and themed icons)",
            "First run on a fresh install: a 1.6 s shield intro (Skip any time), then an optional Support screen — “I will donate! 😁” or “Maybe next time 😞”, each with its own animation; both lead Home",
            "Support and Replay Intro are in Settings › About (with a First-Run Intro switch)",
            "ODIN'S VAULT is now the BLACKGATE lock system — same Vault code, timers and protection; only the name changed. A “Before you enable” note explains what it protects and how access is regained",
            "Search badges disappear once you've seen them (closing Search), tap them, or open that app — they come back only for new notifications (Hide Seen Badges switch)",
            "App Library: the outer columns and card shadows are no longer cut off at the sides, and the last row scrolls fully into view (also with the keyboard open)",
        ),
        276 to listOf(
            "Dynamic Island colour: Settings › Dynamic Island › Custom Island Color — presets or a full colour wheel with brightness and a live pill preview",
            "Timer, Stopwatch, the timer panels, the side bubble, Clock live activities and the Summary pop-up all use your colour (standard orange when off)",
            "Very dark picks are brightened just enough to read on the black island; the microphone privacy dot stays orange",
            "Every Custom Color row in Settings (Accent, Theme, Side Island, Island Tools) now has a colour-wheel button too",
        ),
        275 to listOf(
            "Search: optional Swipe Up Opens Search — the card follows your thumb upward; drag its top down to close",
            "Closing drags only start on the card's top (badges + field) or outside it — the results always scroll",
            "Smart Search Key: a typed website (example.com) opens the site; an exact or only matching app opens; otherwise web search",
            "The web row says “Open example.com” for addresses; if nothing can open it you get a message and Search stays",
            "Clear button (⊗) inside the field: empties it in place and keeps typing",
            "Recent-app cards are three equal tiles across the card; fewer apps keep their places",
            "Close button is a 48 dp target",
            "Fixes from Android lint: App Lock no longer crashes on Android 9; Screen Time access is detected on Android 8–9",
        ),
        274 to listOf(
            "Search follows your finger: swipe down and Home fades and dims while the card rises with you. Let go past halfway (or flick) and it settles open, otherwise it settles back. Swipe up on the card to close. Every open, close and reversal is the same smooth motion from wherever it is",
            "The field now stays put: typing, clearing, results arriving and the keyboard opening no longer move it. Only the results area grows or shrinks, and new rows fade in while existing ones keep their place",
            "The keyboard waits until you tap the field, so you see your recent apps first. Back closes the keyboard first, then Search",
            "Apps with notifications now appear above the field as logos with counts (needs notification access). The recent apps are now 3, and app and web results sit right under the field",
            "New switches in Settings › iPhone Features › Search · Focus · Extras: Swipe Follows Finger, Keyboard Opens Right Away, Notification Badges"
        ),
        273 to listOf(
            "Spotlight Search: Home's apps, widgets and dock now fade almost away and blur behind the card (even with the Blur setting off), under a darker backdrop. The card is a deeper frosted glass, so Home no longer shows through it",
            "A round ✕ now floats just off the card's top-right corner and pops in with a little bounce. Tap it, tap outside the card, or press Back to close",
            "Logo Bar fix: the highlight and the glowing halo now grow in fully behind the chosen app, instead of freezing as a thin sliver"
        ),
        272 to listOf(
            "Spotlight's recent apps are now a Logo Bar: just each app's logo in a dark rounded bar, with its name underneath. A soft glass highlight and a glowing halo mark the chosen app",
            "Slide your finger across the bar and the highlight glides from app to app on a spring, with a light tick on each. Lift to open, hold for the app's menu. When Search opens, the bar settles in and the logos pop in one after another",
            "Settings › iPhone Features › Search · Focus · Extras › Spotlight Recent Apps: Logo Bar or Cards"
        ),
        271 to listOf(
            "Spotlight Search: swipe down and Search pops up as a floating glass card in the middle of the screen while Home fades and blurs behind it. Type freely, and the card glides up out of the keyboard's way",
            "Under the field are your last 4 apps as cards you can slide sideways. Start typing and the results take their place. Tap outside the card or ✕ to close",
            "Settings › iPhone Features › Search · Focus · Extras › Spotlight Pop-Up (off brings back the classic full-screen Search)"
        ),
        270 to listOf(
            "ODIN'S VAULT now plays your real glass-orb clip in the orb. It's silent and loops seamlessly, a soft light brightens as you type, and it speeds up while your code is checked. When the code is right it blooms, then carries on over Home and dissolves",
            "You can switch it: Settings › ODIN'S VAULT › Appearance › Orb Style: Real Clip, Glass Swirl, Numerals or Off. Orb Animation keeps it still, and Opening Animation turns off the finish"
        ),
        269 to listOf(
            "ODIN'S VAULT has a new Glass Swirl orb: a black glass sphere with a glossy swirl that sways inside it on a seamless loop. It brightens while you type, turns while your code is checked, and spins up and glows when the code is right (Settings › ODIN'S VAULT › Appearance › Orb Style; the numeric orb is still there)",
            "Opening Animation: after a correct Vault code, the glass orb carries on over your Home screen. It swells, glows and dissolves while a ring of light spreads out. It starts only after the Vault has opened and never delays the check (Settings › ODIN'S VAULT › Appearance)"
        ),
        268 to listOf(
            "Search: the app list no longer slides over the “Siri Suggestions” heading when Search opens. It always starts at the top, clean, and the suggestions glide up one after another (Settings › iPhone Features › Search · Focus · Extras › Search Glide-In)",
            "Apple Fluid Motion (Settings › Animations & Gestures, on by default): every spring and transition in the launcher now uses Apple-style motion — springs described the way Apple does (response and damping) and Apple's soft ease-out curve — and the screen runs at its fastest refresh rate for the smoothest frames"
        ),
        267 to listOf(
            "New hello animation — Logo Motion: on white, a thin ring with a slash unwinds, blocks sweep in a fruit, a bite pops out and becomes a leaf that circles the fruit and lands on its stem, then “hello” grows in underneath",
            "Settings › Hello Screen: choose Logo Motion or the original Handwritten hello, and tap “Play Hello Now” to watch it any time"
        ),
        266 to listOf(
            "Spatial Wallpaper: no more grey outline beside the subject. The cut-out now takes the subject's dark rim with it, and the background is cleared further around it than the layers ever move apart, so no leftover edge shows as you tilt",
            "Spatial Wallpaper: no more soft blobs above and below the photo. When a photo doesn't fill the screen, the space is filled with a smooth gradient of the photo's own edge colours instead of a blurred copy. Your Depth, Smoothness and Drift settings and the motion stay as they are"
        ),
        265 to listOf(
            "Spatial Wallpaper: fixed the grey smudges at the sides. With Extend on, the blurred fill came from the whole photo, so the subject's glow showed through the faded edges. Photos that nearly fit the screen now simply fill it, and the fill is made from the background only",
            "Spatial Wallpaper: Pop-Out Subject now also works with Extend on (before, Extend quietly turned it off)",
            "Spatial motion: the scene now glides with a smooth spring on every frame, and your apps and widgets move with exactly the same motion. New in Settings › Wallpaper: Motion Smoothness (Snappy → Silky) and Gentle Drift (a slow float even while the phone is still; Off saves battery)"
        ),
        264 to listOf(
            "Spatial Wallpaper: real depth. The launcher finds what's in front in your photo (right on the phone, nothing uploaded), cuts it out with soft edges and floats it above the background with its own shadow. Tilt the phone: the background drifts one way, the subject the other. Photos without a clear subject keep the plain depth effect",
            "New in Settings › Wallpaper (each can be turned off): Pop-Out Subject, a Depth slider, and Floating Home Screen — your apps and widgets hover slightly above the wallpaper as you tilt"
        ),
        263 to listOf(
            "Realms: each realm now has its own red “Delete …” button under the list in Settings › ODIN'S VAULT › Realms (also “Delete Realm…” when you tap a realm). Only Primary can delete, after confirming with your Vault code",
            "Realms: new realms start with the same layout as Primary — pages, apps, folders, widgets, dock, icons, Island and Primary's saved wallpaper. “Primary's look only” and “Blank” are still there",
            "Realms: “Use Primary's Layout…” gives an existing realm Primary's current layout (its code, name and colour stay)"
        ),
        262 to listOf(
            "Dynamic Island: only ever one Island over your apps. A realm switch (or Android rebuilding the Home Screen) could leave the old Island window behind, showing a second, empty capsule over Home — the newest Island now always removes any older one, and a closed Home can no longer bring one back",
            "Dynamic Island: a smaller resting capsule (88 × 32 dp), a single live activity stays 120–160 dp wide with no empty middle, and the side bubble sits 7 dp from it"
        ),
        261 to listOf(
            "ODIN'S VAULT Realms (Settings › ODIN'S VAULT › Realms): up to three extra Home Screens, each opened by its own code at the same Vault screen — no chooser, no hints. Each realm has its own wallpaper, icons, layout, hidden apps and Simple Mode. Only Primary can add, rename, recolour, re-code, turn off or remove realms, and only Primary can change ODIN'S VAULT. Your current setup is Primary and is unchanged",
            "Realm codes are stored like your Vault code (Argon2id, never in plain text). Inactive realms are encrypted with an Android Keystore key. A realm can't restore backups or reset anything outside itself"
        ),
        260 to listOf(
            "Settings: the Themes row now shows on the main Settings page (above Appearance). In 259 it was built but left off the list, so it could not be opened"
        ),
        259 to listOf(
            "Themes (Settings › Themes): your current setup is kept as a read-only “Default” plus an editable “My Setup”. New Theme starts a clean look with original Black or Burgundy artwork (or your own image), Duplicate copies what you have, and Restore Default brings everything back. Reminders, timers and ODIN'S VAULT never change with a theme",
            "Reminders: one clear sheet — dimmed Home Screen, big title, open count, 48 dp rows, a Completed section and Undo. New Reminder opens a composer: press Enter to add one and keep typing, or paste several lines to add them all at once"
        ),
        258 to listOf(
            "Landscape Dynamic Island: sideways, the right-edge dock is now the only island — games, timers, music, steps and notifications can no longer bring back the top-centre island. Swipe in from the handle to see an activity, swipe out to send it back (it follows your finger and your flick speed)",
            "ODIN'S VAULT sealed: no island and no dock, upright or sideways"
        ),
        257 to listOf(
            "ODIN'S VAULT: no more \"Pin app?\" every time — the Vault code screen now has a \"Pin this screen\" button instead. Want it automatic? Settings › ODIN'S VAULT › Ask To Pin Automatically (asks once per lock, never twice)"
        ),
        256 to listOf(
            "ODIN'S VAULT › Lock Again If Left Sealed (on): if anyone gets out of the Vault code screen without the code, after 2 seconds the Vault screen comes back and the phone locks again — until the right Vault code is entered. Never during calls or while you're typing the code"
        ),
        255 to listOf(
            "ODIN'S VAULT › Pin While Sealed (on by default): while the Vault code screen shows, Android's app pinning blocks swipe up, Recents and the notification shade. Android asks \"Pin app?\" once each time; the launcher unpins itself after the right Vault code"
        ),
        254 to listOf(
            "ODIN'S VAULT now has two independent layers: after the phone's own unlock, Apple Launcher asks for your separate Vault code (passcode, passphrase or pattern) before Home appears. Knowing the phone's PIN isn't enough",
            "Set up the Vault code in Settings › ODIN'S VAULT. You get a one-time recovery code; wrong tries pause for 30 s, then longer (up to 15 min) — never a wipe",
            "Every real phone lock seals the Vault, and so does restarting the launcher. Settings, Gilbert, the Sidebar, Game Ball and the floating island stay closed until the Vault code is entered",
            "Optional: unlock the Vault with a strong fingerprint/face, tied to a hardware key. Adding a new fingerprint switches it off until you turn it on again with your Vault code",
            "Changes to Vault settings now ask for the Vault code, not the phone's PIN. The Vault's stored data is excluded from backups"
        ),
        253 to listOf(
            "ODIN'S VAULT (new, off by default): a Settings page that locks the phone after the Home Screen sits unused (30 s – 120 min, default 10 min) with a 5–60 s warning and Keep Unlocked. Home Screen only; Android does the real lock",
            "The Vault needs a screen lock and Android's lock-the-screen permission, and says so (Setup required) until both are on. A failed lock is reported, never shown as Sealed",
            "Vault changes ask for your face, fingerprint or screen lock first. Test Vault shows the numeric orb and hands over to Android's own check",
            "Dynamic Island sideways over apps: it now docks as a small handle at the right edge instead of covering games. Swipe in to peek, tap to open, swipe right to dock (Settings › Dynamic Island › Landscape Behavior)"
        ),
        252 to listOf(
            "Fixed two headers on open panels (Calendar, Microphone, Steps): swiping sideways on an open island also faded the small header back in on top of it. Switching now slides the open content inside the same shape",
            "The open island stays on what you opened or swiped to: a microphone update, a new event or a timer tick no longer swaps the open panel (Settings › Dynamic Island › Keep Open Panel)",
            "Opening a panel no longer shows a half-cut timer ruler or button: each row appears only once it fits whole inside the growing shape, and can't be pressed before that. Closing fades rows before the shape cuts into them (Settings › Dynamic Island › Reveal Rows As They Fit)"
        ),
        251 to listOf(
            "Liquid split/merge is one shape: the stretching neck is drawn over the seam with a single outline (no double rim where island and bubble meet)",
            "Opening an activity no longer shows an empty panel: the artwork/title is there from the start and the rest follows within ~0.2 s (it used to take up to ~0.8 s)",
            "Switching activities slides and crossfades in ~0.2 s inside the same shape (the old card flip made it look dimmed or gone)",
            "Resting Air lens is smaller (60 × 32 dp) with a deeper, subtler glass tint (no solid brown)",
            "Stopwatch, timer and other open panels show their live value large, with digits that don't shift",
            "New: Settings › Dynamic Island › Smoothness Check — measures the island's real frame timing on your phone (Smoothness Results…)"
        ),
        250 to listOf(
            "Music Pause fixed: a song that was buffering counted as \"not playing\", so Pause sent Play and the music kept going",
            "Play/Pause now goes to that exact song's app, using only the commands it supports; the button shows your tap at once and, if the app doesn't follow within 2 seconds, says so",
            "Pausing no longer rebuilds the open player (it used to jump back / go blank); skipping or reconnecting no longer closes it",
            "The launcher keeps controlling the same music app while it's paused instead of switching to another app's session",
            "Island, Now Playing widget and Control Center use the same playing rules, so they always agree",
            "Long lyrics stay on one line in the small island (ending in …) instead of making it jump taller"
        ),
        249 to listOf(
            "Tasks bubble next to the island: the red count badge is no longer cut off — it sits fully inside the round bubble"
        ),
        248 to listOf(
            "Air Glass island repaired: while something is live (music, timer…) it's a calm dark capsule — no light streak across the time or lyrics",
            "The song's colour is now only a small hint in the capsule; your theme leads (no more all-pink island)",
            "Resting island: a small dark lens with a soft theme-coloured glass bottom and one gentle curved line, no rainbow",
            "A running timer no longer also shows the Timer shortcut bubble next to it (it looked like two timers)",
            "Liquid split back to about 0.3 s with no seam; the glass stops redrawing while it has nothing to show"
        ),
        247 to listOf(
            "Liquid Split now works with the Air Glass island style too (it was switched off for it before)",
            "The neck takes the glass's own colour, and the split is slower so you can actually see it"
        ),
        246 to listOf(
            "Swipe up to close the open Dynamic Island: it follows your finger and shrinks as you push",
            "Let go past about a third, or flick up, and it closes; a short or downward pull springs it back open",
            "Swiping never also opens the app or the volume panel underneath",
            "New switch: Settings › Dynamic Island › Swipe Up to Close"
        ),
        245 to listOf(
            "Liquid split: a second activity's bubble now stretches out of the Dynamic Island and pinches off",
            "Liquid merge: when it ends it flows back into the island — and reverses smoothly if it comes back mid-way",
            "New switch: Settings › Dynamic Island › Liquid Split (off = the old fade)"
        ),
        244 to listOf(
            "Dynamic Island shows deliveries and rides (Grab, foodpanda, Lalamove, Uber…) from their own notifications — no guessed arrival times",
            "Android 16 Live Updates from any app now appear in the island",
            "Choose extra apps whose ongoing notifications appear in the island (Settings › Dynamic Island › Live Update Apps)",
            "No more leftover island activities after notification access reconnects"
        ),
        243 to listOf(
            "StandBy redesigned: colours now come from your wallpaper and theme, light or dark, always readable",
            "Big clock first, with a small battery ring and your next calendar event (or an honest note if there is none)",
            "Swipe sideways for Clock, Focus (start a 25-minute timer), Night (dim; red only if you choose) and Photo pages",
            "Touch and hold StandBy for options: seconds, next event, photo page, red night clock",
            "Smoother StandBy open and close; it respects Reduce Motion"
        ),
        242 to listOf(
            "Music player stays readable over bright album art: a soft dark layer adapts to each cover",
            "No more background flash in the player when the song updates — it only fades when the art really changes",
            "The open player never takes more than about half the screen; on short screens the lyrics fold away first",
            "Brighter artist name and Beat button in the player"
        ),
        241 to listOf(
            "Flashlight in the Dynamic Island: tap it to open a tall light control with a glowing beam",
            "Drag the beam to change flashlight strength (Android 13+ phones that support it); on/off everywhere else",
            "The island only shows the flashlight as on when the phone confirms it",
            "Each activity opens into its own shape: flashlight tall and narrow, timer wide and shallow",
            "Timers keep exact time even if the phone's clock or time zone changes",
            "Timer and step digits keep a steady width so the island doesn't twitch every second",
            "Pause and play swap with a small pop on the button"
        ),
        240 to listOf(
            "The red notification badge on the round island sits on its edge like an iPhone app badge — no longer cut off",
            "The badge pops in when it appears and bumps when the number changes",
            "Every Dynamic Island animation now follows your Animation Speed setting",
            "Android's Remove Animations setting turns off the launcher's spring animations too",
            "Quick actions open with the same smooth crossfade as the island"
        ),
        239 to listOf(
            "The Dynamic Island no longer switches between Calendar and Tasks by itself every few seconds",
            "Swipe the island to the activity you want and it stays there (Settings › Keep What You Swipe To)",
            "Pop-ups still appear for a moment, then the island goes back to your choice"
        ),
        238 to listOf(
            "Dynamic Island over apps no longer jumps sideways when it opens or closes",
            "Opening and closing crossfade smoothly — never an empty black island",
            "Small icons no longer get stretched to the edges while the island opens",
            "Tapping outside the island over apps folds it back; touches elsewhere go to the app",
            "Mic and camera dots get their own space instead of covering the count",
            "Softer liquid glass with less white glow at the bottom"
        ),
        237 to listOf(
            "Fixed: the island no longer flicks to the left when you close it by tapping outside",
            "The side bubble only appears after the island has finished resizing, and only on the right",
            "Liquid Rainbow is now thick and slow like syrup: it bends at both corners, leans with side tilts and dishes or domes with forward / back tilts",
            "Shakes, bumps and walking are ignored — only gentle, real tilting moves the water, and it never jiggles",
            "No constant motion: the line is still until you tilt"
        ),
        236 to listOf(
            "Fixed: closing the island (tap outside) no longer makes the side bubble flicker in from the right",
            "The side bubble now waits for the island to finish shrinking, then fades in where it belongs"
        ),
        235 to listOf(
            "Liquid Rainbow bends now: tilting sends waves in from the edges, the line curves into S-shapes and crests, then settles",
            "The rainbow line is always gently rippling like water — also in the open island",
            "Search: the side bubble no longer covers the search bar"
        ),
        234 to listOf(
            "Liquid Rainbow now works everywhere — over other apps too (the sensor stops when the screen is off)",
            "Mega liquid: the water lags, rushes over, climbs nearly twice as high, ripples and sloshes back",
            "Tap the resting island: it opens a little on Timer, Date, Tasks, Clock, Fitness and more",
            "Swipe it left or right to choose — it stays on your choice; tap to open, swipe up to close",
            "Nothing closes or switches on its own: it stays until you change it"
        ),
        233 to listOf(
            "Liquid Rainbow is now real water: tilting sends waves across that swing past, slosh back and settle",
            "New iPhone-style Timer: drag the minute ruler, then Start Timer",
            "Running timer: ring on the left and time on the right; open it for pause, end time, the big countdown and cancel",
            "An orange line runs around the open island showing the time left"
        ),
        232 to listOf(
            "Liquid Rainbow: tilt your phone left or right and the Air Glass rainbow flows to that side like liquid",
            "The glass surface leans, overshoots a little and sloshes back before it settles",
            "Turn it off in Settings › Dynamic Island › Liquid Rainbow"
        ),
        231 to listOf(
            "Side bubble is now as tall as the Dynamic Island and follows its size presets",
            "Swipe the side bubble left or right: Timer, Date, Tasks, Clock, Fitness, Weather, Battery, Stopwatch",
            "Tap it to use it — Tasks shows your nearest to-do with a Done button",
            "Turn it off in Settings › Dynamic Island › Side Bubble Functions"
        ),
        230 to listOf("🎨 Open music player: a new song's colour melts smoothly from the last one, and the colours are more vibrant (the art's most vivid colour)"),
        229 to listOf("🎵 Air Glass: the rainbow line jumps to the beat of the song that's playing",
            "📌 The island stays put: opening an app or going home no longer swings it in or grows it — it's just there",
            "⏱ Timer card in the island (Settings › Dynamic Island › Island Info › Timer, or in All): tap it, pick minutes, done"),
        228 to listOf("⚡ Island polish for 120 Hz: the glass is cached so frames don't stutter, and the island dips under your finger the instant you touch it",
            "〰️ When a notification pops in, the rainbow line ripples like a plucked string"),
        227 to listOf("🎨 Air Glass takes the colour of the song that's playing, and changes smoothly with each song",
            "🌈 With lyrics in the small island, the rainbow line fades away and lights up the lyric text instead",
            "🫧 The open island (music player and more) keeps the Air Glass look, so small → big is one smooth morph"),
        226 to listOf("🎨 Island symbols are drawn right into the island now (weather, calendar, steps, calories) — no more emoji",
            "🌈 The Air Glass rainbow line drifts and breathes gently",
            "🎵 Smoother opening and closing of the music player and other island panels",
            "⏱ The small bubble on the right of the island: tap it to open what it holds (like the timer's Pause / +1 min / Cancel) and it shows the timer's countdown ring; hold it to swap"),
        225 to listOf("🫧 Air Glass island redone to match iPhone Air: a real glass orb — black dome, bright white glass bowl, curved rainbow horizon and glossy rim, drawn under the text"),
        224 to listOf("🫧 New island style: Air Glass — the iPhone Air glass bubble with a rainbow light streak",
            "📏 Island Size Presets: iPhone 14 Pro, iPhone Air, iPhone 18 Pro Max and iPad Pro M5, plus a wider size slider (60–150%) — everything inside resizes with it"),
        223 to listOf("📁 The app menu now opens on top of the folder, and the folder stays open after",
            "✏️ Edit inside a folder: tap Edit (or ⋯ › Edit folder) — apps wiggle, drag to reorder, tap − to remove, rename it, then Done"),
        222 to listOf("📁 Apps inside folders: hold one and let go to get App Info, Uninstall, Remove from Folder, Edit and its shortcuts. Hold and move to drag it out"),
        221 to listOf("🫧 Smooth Drop: a dropped app glides from your finger into its new spot and settles — Settings › Animations"),
        220 to listOf("⌨️ Adjust the Search keyboard: Key Height, Position (how high it sits) and Width — Settings › Search · Focus · Extras"),
        219 to listOf("⌨️ Search keyboard fits the screen now (no more cut-off Q and P), with taller keys, rounded corners, and it sits higher above the gesture bar"),
        218 to listOf("💧 Droplet effect: no more circles around your finger — only the apps move like water when you drag and drop. (Want the rings back? Settings › Animations › Droplet Rings)"),
        217 to listOf("⌨️ Search has its own iPhone-style keyboard: dark keys with the letter popping up over your finger, ⇧ shift (double-tap for caps lock), ⌫ that repeats when held, a 123 page with numbers, maths (× ÷ + = %) and symbols, and a blue search key",
            "✨ The keys rise in row by row when Search opens; 🌐 switches to your phone's own keyboard",
            "⚙️ Settings › Search · Focus · Extras › Built-in Keyboard"),
        216 to listOf("🍎 New app icon: an apple with two bites",
            "🎤 Fixed island lyrics: songs like \"Lifetime (Reimagined)\" now find the timed lyrics (also under the plain song name, closest in length), so the island and the player follow the song instead of freezing on \"[Intro]\"",
            "ℹ️ If a song truly has no timed lyrics, it now says \"Lyrics not synced for this song\" instead of showing a stuck line"),
        215 to listOf("🛠 Fixed: turning the phone sideways crashed Apple Launcher in 214 (the phone then stopped using it as the Home app and the Home Screen showed empty). The Sideways Clock now opens properly, and tilting can never crash the launcher"),
        214 to listOf("🕰 iPhone Duo is gone — turning the phone sideways now shows the Sideways Clock: a big clock on one half and an Apple-style Timer on the other",
            "⏱ Timer like the Clock app: pick the length, Start, an orange ring counts down with the time it ends, Pause / Resume / Cancel (the phone's Clock app rings it)",
            "➕ Up to 3 slides — swipe between them. Each half can be a Clock, Analog Clock, Timer, Stopwatch, Date or Battery",
            "⚙️ Set up the slides in Settings → Sideways Clock"),
        213 to listOf("🚫 On iPhone Duo the phone's own Recents screen is now closed the moment it appears, and the Duo App Switcher opens instead (needs the Gesture helper — Apple Launcher's Accessibility switch — turned on)"),
        212 to listOf("🗂 On iPhone Duo, swipe up from the bottom to open the Duo App Switcher — the phone's own Recents no longer opens over Duo",
            "✨ New iPhone-style App Switcher: big rounded cards in a sliding deck (newest on the right, older ones tuck underneath), the app's icon and name above each card, flick up to close, tap to open",
            "⚙️ Settings → iPhone Duo → Duo Switcher Only (turn off to use the phone's Recents again)"),
        211 to listOf("🛠 Fixed: on the iPhone Duo page the phone's Recents (swipe up and hold), Home and Back gestures work again in one swipe — the navigation bar is no longer hidden there",
            "⚙️ Want it fully full-screen? Settings → iPhone Duo → Hide Navigation Bar (gestures then need two swipes)"),
        210 to listOf("🗂 iPhone Duo has its own sideways App Switcher: tap the stacked-cards button above Search. Your recent apps show as cards turned with the page — tap to open, swipe a card up to close it",
            "ℹ️ The phone's own Recents screen (swipe up and hold) is drawn by Android and always stays upright — use the Duo button for a sideways one",
            "⚙️ Turn it off in Settings → iPhone Duo → Sideways App Switcher"),
        209 to listOf("🛠 Fixed: coming back to the iPhone Duo page from an app (Back swipe or anything else) could leave it empty — no apps, no dock, no photo. The page now fills itself back in the moment your apps and photos are loaded"),
        208 to listOf("🔒 Stay in Duo really stays: while locked, the Back swipe, the Back button and Home no longer leave the Duo page (they only close what's open on it). Tap the battery → \"Staying in Duo\" to unlock"),
        207 to listOf("🔒 Stay in Duo: tap the battery on the Duo page, then \"Stay in Duo\" — the Duo page stays even when you turn the phone upright, like iPhone's rotation lock. A small lock shows in the status bar",
            "⚙️ The button can be turned off in Settings → iPhone Duo"),
        206 to listOf("📶 iPhone Duo now has the real iPhone status bar: the time on the left, and on the right your actual signal bars, 5G / LTE, Wi-Fi, a speaker with your volume, and the iPhone battery pill (number inside, green ⚡ when charging, red when low)",
            "✨ Apple-style animations: the Duo page fades up piece by piece, the dock slides in from the edge, and the sideways keyboard rises key by key",
            "⌨️ Keys pop when tapped, search results fade in, and the dock lifts when Search opens",
            "⚙️ Both can be turned off in Settings → iPhone Duo"),
        205 to listOf("🏝 Much smoother Dynamic Island: it no longer re-lays out the whole screen on every frame while it grows or shrinks — the view resizes once, and the shape morphs on the graphics thread (true 120 Hz)",
            "🏝 The small island contents stay centred at their real size while it morphs, so nothing jumps at the end"),
        204 to listOf("👆 Tap the Dynamic Island three times fast to hide it completely, touch area too, so it's never in the way of a search bar (Pinterest…). It comes back on the Home Screen or after 30 minutes. Switch: Settings › Dynamic Island › Triple-tap to Hide",
            "🏝 No more squashed/compressed look: the island keeps its proper shape every time it changes size (lyrics, songs, pop-ups)"),
        203 to listOf("🏝 Smoother Dynamic Island (120 Hz feel): it no longer slows down and then rushes — a new size keeps the current speed instead of restarting, the springs are quicker with no slow tail, and the corners morph with the size",
            "🎵 The music player opens once at its final size when lyrics are known (it used to open, then grow again), and its contents no longer re-wrap on every frame"),
        202 to listOf("🔍 Sideways Search: the dock, the Search button and the battery/time stay clear and tappable on top; only the rest fades",
            "⚙️ iPhone Duo has its own switches at the top of Settings: Duo on/off, Island on the Duo page, Volume buttons open Controls, Edit Duo widgets, Reset Duo widgets",
            "🧘 Simple Mode now shows just the normal Home Screen with the Dynamic Island: iPhone Duo, Sidebar, Side Island, Gilbert and pop-ups are off"),
        201 to listOf("📱 iPhone Duo: the middle fold is just a soft shadow now (no drawn line)",
            "✏️ iPhone Duo widgets are editable: long-press any widget, tap ⇄ and pick Photos, Clock, Month, Weather, Calendar, Steps, Music or Batteries; Reset and Done; Arrange apps… opens the Home Screen editor",
            "🔍 Sideways Search: the page behind fades and blurs right back, the keys are solid, and it always sits above the island",
            "🔕 The \"Apple Launcher is running\" notice no longer pops up every time you do something (it updates silently)"),
        200 to listOf("📱 iPhone Duo: the Dynamic Island now shows on the Duo page too (music, timers, charging…); tap it for the big player with ⏮ ❚❚ ⏭ and progress",
            "📱 iPhone Duo battery: the time over a round battery ring at the top-right corner, like Duo (⚡ while charging); tap it for Controls",
            "🎚 Controls on the Duo page: media and ring volume sliders, Mute, Flashlight, and Ring / Vibrate / Silent; the volume buttons open it too",
            "🔍 Search works sideways now: it opens on the Duo page with its own keyboard, shows matching apps and a web search, no flipping back to portrait",
            "🎵 Under the clock: Duo's red Music widget with Play/Pause while something plays, Steps otherwise"),
        199 to listOf("🏝 The open Dynamic Island is iPhone 17 Pro Max size: inset from the edges, never wider than ~372dp, and it fits its contents (no empty space under Steps)",
            "🏝 Opening and closing are calm now: no squash and no 3D fold, so the contents never look compressed",
            "📱 Landscape is now iPhone Duo: opens like a book with a hinge in the middle, a tall photo card (tap for next, ▶ slideshow), clock, date and battery on the left; Weather and Calendar widgets, your apps, a standing dock and Search on the right",
            "📱 Sideways while charging shows the Duo page too (with ⚡ battery), instead of the old sideways StandBy"),
        198 to listOf("🏝 Fixed the big empty island box that stayed on screen with only a lyric line after closing the music player",
            "👟 New Steps panel: a green progress ring to 10,000 steps, calories and distance, and the last 7 days as bars with day letters",
            "📅 Calendar panel tidied: today is a true red circle (no more stretched oval), taller rows, past days and weekends softened, and an events chip"),
        197 to listOf("🏝 The Dynamic Island now shows over every app automatically: music player, timers, notifications and the lens, all at the top while you use other apps",
            "🔁 If Android ever drops the floating island while you're in an app (or you've just allowed the permission), it comes back by itself within a few seconds",
            "🔓 If Android hasn't allowed the launcher to \"Display over other apps\" yet, the launcher now asks you (once a day) instead of silently not showing it"),
        196 to listOf("💧 Droplet effect you can actually see: dragging an app leaves soft ripple rings behind your finger, and dropping it sends three water waves out with a little splash",
            "🌊 Apps and widgets ride the wave: they dip and tip like leaves on water as it passes, then settle"),
        195 to listOf("🛠 Fixed: a faded oval and a rainbow line showed over the open music player. The Lens glass shine and the privacy dots now only show on the small island, never on open panels"),
        194 to listOf("🔒 The island is locked in place again (Lock Position on) — it can't be dragged by accident",
            "🎵 Tap the music in the island and the full player opens right there (tap the song title in the player to open the music app)",
            "⏸ Paused music stays in the island for 10 minutes so you can press play again",
            "👆 Tap the lens when nothing's playing for Music, Timer, Stopwatch, Tasks, Flashlight and Settings"),
        193 to listOf("👆 Tap the Lens island for your tools: Music (opens the player in the island), Timer, Stopwatch, Tasks, Flashlight, Settings and more — they fold back into the lens after a few seconds",
            "🎵 Music stays in the island: when something plays the lens grows into the music pill; hold it for the full player",
            "✋ Moving is back: hold the island and drag it. Lock Position is still in Settings › Dynamic Island if you want it fixed",
            "📐 The tools row only shows as many tools as fit your screen, so none get cut off"),
        192 to listOf("🔒 Lock Position: the Dynamic Island stays exactly where it is — holding it no longer moves it, on the Home Screen or over apps (it's on; turn it off in Settings › Dynamic Island to move it)",
            "🫧 New Lens style: a small round liquid-glass island around the front camera, with a soft highlight and a rainbow rim. It grows into a pill for music, timers and calls, then shrinks back",
            "🟠🟢 Privacy dots like iPhone: orange while any app uses the microphone, green while any app uses a camera",
            "⚡ The launcher and its floating windows ask for the screen's top refresh rate (120 Hz on the vivo Y31d) in both ways Android offers, so phones that ignore one still get it",
            "📷 The island centres the camera in its actual resting size (round or pill), not a fixed 36 dp"),
        191 to listOf("🛠 Fixed: the Dynamic Island could sit off the right edge of the screen. An older drag bug had saved the camera's offset as your position; it's reset once and the island goes back onto the camera",
            "📏 The island can never leave the screen now, however it's moved",
            "🔄 Over other apps the island follows the camera too, and when you turn the phone sideways it moves to the top centre (your sideways drag is remembered separately)",
            "📷 If the launcher isn't told where the camera is, it asks the phone's display, the same camera the Settings preview draws"),
        190 to listOf("📱 Settings › Dynamic Island now shows your phone drawn to scale: its real screen size, status bar and front camera (a vivo Y31d draws as its own 720 × 1570 screen). Drag the island in the drawing to move it",
            "🎯 Move the island 1 dp at a time with the arrow buttons (hold to keep moving), and read its exact size and position under the drawing",
            "📷 With Centre on Camera on, the island can now be moved too: your adjustment is kept as a distance from the camera. \"Snap Back onto the Camera\" puts it back",
            "🛠 Fixed: dragging the island on the Home Screen didn't stay put while it was centred on the camera",
            "📐 The live preview at the top of Settings and \"Adjust the Features\" now place the island with exactly the same maths as the Home Screen"),
        189 to listOf("🏝 Dynamic Island 2: the most important activity takes the main capsule (calls › navigation › recording › timers › music › fitness › charging), the next one goes to the small circle, the rest wait and come back by themselves",
            "✨ A thin light runs around the island in the activity's colour when something starts; rings, a pulsing record dot, radar and check marks grow out of the capsule",
            "👆 Tap the island to open the app, long-press or swipe down to expand it, swipe up to dismiss a pop-up, swipe sideways to switch",
            "⏱ Timer: progress ring, Pause / Resume / Restart / Cancel. New Stopwatch with laps (island controls)",
            "🎵 The music island takes its colour from the album art; downloads show a progress ring; navigation is cyan",
            "🔋 Low Power Mode, Do Not Disturb, unplugging and Bluetooth devices (with battery when the device reports it) show in the island; optional always-on charging",
            "🧪 Island Demo (Settings › Dynamic Island): try every activity — calls, navigation, recording, fitness, sports, transit, Face ID, payment, Find My — all clearly marked DEMO",
            "🔢 Activity Priorities: choose which activity wins the main capsule (Settings › Dynamic Island)"),
        188 to listOf("📱 Hold an app on the Home Screen or dock: it lifts and its menu opens right on it, like iPhone and Android",
            "🗑 Quick buttons at the top of the menu: App Info, Uninstall (Android asks to confirm), Remove and Edit — Uninstall hides for built-in apps",
            "✋ Keep holding and move your finger to pick the app up and drag it, as before",
            "📐 App Library: groups are now even squares with the icons centred, equal space between the two columns, and edges lined up with the search bar",
            "🏝 Dynamic Island: every notification now pops up in the top island (no more side-island messages)",
            "📷 The island is centred on your front camera — the camera sits in the middle of the pill (Settings › Dynamic Island › Centre on Camera)",
            "🎮 In games the island fades away, comes back when a notification arrives, and stays while music plays",
            "⏱ Timer and ✅ Tasks buttons in the island controls; 🔔 Silent / Ring and 🔋 Low Battery / Fully Charged show in the island with a haptic",
            "🤖 AI talking: while ChatGPT voice, Gemini Live, Claude, Copilot or Perplexity is talking, the island shows it with a live waveform — tap to go back (Settings › Dynamic Island › Island Services)",
            "💧 Droplet effect: dragging an app makes nearby apps and widgets dip like water, and dropping it sends a ripple across them (Settings › Animations)",
            "⚪ Removed the floating round game ball (the orb with a badge)"),
        187 to listOf("🗑 Removed for good: the old data-center system — its edge tab, the data-file drag from the side island, its sidebar button, voice commands and the information it had stored on the phone (deleted on first launch)",
            "📱 Landscape: the side island, sidebar (including the always-on one over apps) and tools strip now stay away the whole time it shows — even when the volume changes or a message arrives — and come back after",
            "📱 Landscape: the status and navigation bars stay hidden (they re-hide if something brings them back)",
            "🔧 Opening an app from the landscape page gives the side bars back to that app"),
        186 to listOf("📱 Landscape fixed: folders now open sideways inside the landscape page (they used to pop up upright on top)",
            "🔧 Landscape: the island, side bars, side island and tools circle hide while it shows and come back after",
            "🎨 Landscape: clock and status rings on dark frosted glass; rings show battery %, steps, date and temperature as text (no broken icons)",
            "🔧 Landscape: fills the whole screen, the dock only shows as many apps as fit, Back closes a folder first, and after Back it stays closed until you turn the phone upright",
            "✅ Turning is steady: upright closes at once, sideways must be held ~½ s, diagonal angles are ignored — checked with 1.1 million simulated checks"),
        185 to listOf("📅 Today View redesigned: fixed header below the status bar, dark frosted cards, cards float in one by one, press effect, large title shrinks as you scroll, Edit button",
            "🔧 Today: no more empty weather box (slim 'tap to update' row) and the steps chart no longer shows a green blob",
            "👋 New iPhone-style hello: one flowing pen stroke on a slate screen, soft glow, 'Swipe up to begin'",
            "📱 Landscape Home Screen: turn the phone sideways — clock and status rings on the left, apps in the middle, dock on the right; follows your rotation lock (Settings › iPhone Features)"),
        184 to listOf("🍎 35 iPhone features, each with its own switch in Settings › iPhone Features",
            "✨ Motion: spring bounce everywhere, zoom back into the icon, Liquid Glass shine, smoother folders and island stretch, bouncy Control Centre",
            "🏠 Home: icon stacking (tap other icons while dragging), fingerprint App Lock, the app's own shortcuts in its menu",
            "🧩 Widgets: Extra Large page widget, auto Smart Stack, tick-off Reminders, Screen Time, Stocks, Shortcuts grid; Today View (swipe right on page 1)",
            "🔔 Notification Centre (pull down from the top), Scheduled Summary, Split Island bubble, Control Centre page 2 with resizable controls",
            "🔍 Siri Suggestions, better Spotlight (launcher settings + photos), Siri Glow, Focus stay-on-page, StandBy, charging ring, live weather sky, lock-style page, tuned haptics",
            "🛡 One stage keeps them apart: never two panels at once, nothing added to your Home Screen by itself, one always-moving animation max — checked by 420,000+ simulations"),
        183 to listOf("🔧 Dragging files, photos or text into the share bar (Messenger, Telegram, Save to Files…) now works everywhere: the launcher’s floating pieces — tools circle, side island, side bars, game ball, pop-ups — turn see-through while you drag, then come back"),
        182 to listOf("🎯 Tools button: its touch area is now only its own circle — taps beside it (and the old tap line to its left) go through to whatever is underneath", "🔧 The tap ripple stays inside the circle; the unused Tap Line Length slider is gone"),
        181 to listOf("🔧 Everything else stays the same: Dynamic Island, lyrics and player styles, side island, sidebar, dock, App Library, themes, pop-ups, game mode and all settings (Settings › Notifications keeps Calm Mode, Priority and Quiet apps)"),
        179 to listOf("⬆ Colours follow your wallpaper / theme"),
        178 to listOf("⬆ The file holds the message showing on the side island, or everything that came in today"),
        177 to listOf("⬆ He acts by himself: tasks from deadlines (with a reminder), reminders when something is moved, pins announcements, logs money in/out, tracks client leads, files promos, flags battery / security — or only on what you drag onto him (switch under MODE)", "🔧 Trained on 93 simulated notifications and 10 deadline styles — all pass, and they run on every build"),
        176 to listOf("⬆ Double-tap Gilbert to talk: on the island, over any app, or his globe in the console — he opens already listening; talk back and forth, “that's all” to stop. One tap still opens his console", "🔧 The “System online” wake word is switched off (it's still in 07 SYSTEM as experimental) — no listening notification, better battery"),
        175 to listOf("⬆ Reminders: “remind me to submit the report at 5 pm / in 10 minutes / tomorrow at 8” — they ring even when Gilbert is closed (and after a restart)", "⬆ Follow-ups: “follow up with Jia about the menu tomorrow”; “send this to tasks” saves what's on screen as a task; “show it on my screen”; he asks “What's the task?” / “For how long?” when you leave it out", "⬆ Calendar: “what's on my calendar today/tomorrow/this week”, “add to calendar meeting with client tomorrow at 3 pm”", "⬆ Gmail: “check my email” (from Gmail notifications), “email Jia about the menu” opens a draft", "⬆ Photos & files: “show my photos / screenshots / downloads” — on screen, tap to open, hold a photo to scan it", "⬆ New window 08 AGENDA: today's calendar, reminders, tasks and follow-ups", "🔧 Simulations: 327 now (commands, wake word and times) — all pass"),
        174 to listOf("🔧 Gilbert was trained on 263 simulated commands (English, Tagalog/Taglish, speech-recognition slips, “please / can you / po”) — every failure fixed; they now run as an automatic test on every build", "🔧 Understands things like “pakibuksan yung gcash”, “tawagan mo si Jia”, “i-off ang dock”, “lakasan ang volume”, “tapos na task 5”, “finish task #4”, “alarm 7 ng umaga”, “5 minute timer”, “skip this song”", "🔧 No longer mistakes questions (“is it going to rain”, “draft a reply to my client”) for commands — they go to his brain; clearer replies when an app or setting isn't found"),
        173 to listOf("⬆ When Gilbert talks, his HUD comes alive — JARVIS: a ring of voice bars around his globe that moves with his voice, a wavy voice circle, rings spinning faster; or VISION: a glowing golden Mind Stone appears in the middle and pulses with every word, with light rays", "⬆ Choose in 07 SYSTEM › WHEN HE TALKS, or say “set talk style to vision”"),
        172 to listOf("⬆ Talk to Gilbert hands-free: say “System online” and he answers and starts listening — ask, he replies, then listens again. Say “that's all”, “thanks” or “salamat” (or stay quiet twice) to stop. Hold 🎤 to start the same conversation mode"),
        171 to listOf("⬆ Gilbert's brain upgraded from Gilbert_Brain: his new persona (calm, precise, dry wit, English/Tagalog/Taglish, never claims what he didn't do), task list (“add task: …”, “show tasks”, “complete task 2”), notes (“remember: …”, “show notes”)", "⬆ Ask him anything that isn't a command (“explain a while loop in Taglish”): his brain answers, the full answer shows on screen and he speaks the first sentences; he remembers the last two turns", "⬆ YOUR TASKS in 00 MIND with ✓ to complete; “Hey Gilbert” also wakes him"),
        170 to listOf("🔧 Wake word: listens continuously on phones with on-device speech (no more missing the start of “System online”), always in English, forgiving of how it's spelled, a chime when he hears it, a “Tap to open Gilbert” alert if Android blocks him from opening, and 07 SYSTEM shows the last thing he heard"),
        169 to listOf("🔧 Wake word fixed: the listening notification is now visible, turning it on also asks for notification permission, and 07 SYSTEM shows LISTENING ✓ or exactly why it isn't listening"),
        168 to listOf("⬆ Wake word “System online”: say it anywhere and Gilbert opens — or say it with a command (“System online, open Spotify”) and he just does it. Turn it on in 07 SYSTEM", "🔧 What you ask him to do now happens right away — no confirmation card. Only his own suggestions still ask for Allow"),
        167 to listOf("⬆ Gilbert can control the whole launcher: type or say it in his command bar (🎤) — turn any feature on/off, set any style (page transition, dock, animation speed, island, notification style…), set sizes (icons, columns, rows, island)", "⬆ And the phone: open any app, flashlight, volume, brightness, play/pause/next, Do Not Disturb, lock, alarms, timers, call a contact (opens the dialer), web search, Wi-Fi/Bluetooth/battery/display/sound settings, save a note", "⬆ Every command shows a PERMISSION REQUEST card — nothing happens until you tap Allow, and it's written to his action log", "⬆ 07 SYSTEM lists everything he can control; say “help” to jump there"),
        166 to listOf("⬆ Gilbert shows emotion in colour: calm = your theme, curious = mint, happy = gold, concerned = orange-red, amused = violet, tired = deep blue (fades smoothly)", "⬆ He has a body: a little particle person inside his globe — waves hello when you open him, gestures while talking, hand to chin when thinking, jumps when excited, slumps when tired, head down when concerned; now and then he melts back into the glowing cloud and reforms"),
        165 to listOf("⬆ Gilbert has a mind: 6 emotions (calm, curious, happy, concerned, amused, tired) that change with what happens and show on his face", "⬆ New window 00 MIND: priorities, tasks, problems, ideas, chats and updates he picked out — ✕ removes one and he learns to show you less of it", "⬆ He decides for himself: tap him and he usually answers, but sometimes chooses silence (and tells you why on screen)", "⬆ He learns you while his console is open: when you check in, how fast you type there, how the phone moves, how quickly you tap, which apps you open at which hour — WHAT I'VE LEARNED shows it; Forget wipes it", "⬆ Suggestions with permission: open the app someone just wrote in, your usual app for this hour, Battery Saver, the inbox — nothing happens until you tap Allow, and every action is logged", "⬆ His rules: he only thinks while you're there, never changes himself without your Allow, never acts without your Allow"),
        164 to listOf("⬆ New first window 00 UPDATES: everything since your last briefing, most important first — Priority (mentions, possible tasks/dates, battery), Messages & activity, Other — tap one to open that chat; ▶ Brief me / ✓ Mark as seen", "⬆ Gilbert talks like a composed AI assistant: calls you by name (and “sir” now and then), short and precise, with a little dry humour", "🔧 He only asks when you open him (“Would you like the update, John?”) and stays quiet until you tap him or the HUD — no more talking on every window or message", "⬆ About you (04→05 NOTES): your name and profile, saved only on this phone; Gilbert and his brain use it"),
        163 to listOf("⬆ Mute button: a 🔊 appears next to ✕ while Gilbert speaks — tap to mute him (🔇 stays so you can turn him back on)", "⬆ Tap his globe in the middle of the HUD: hushes him if he's talking, otherwise he tells you about the window you're on"),
        162 to listOf("⬆ Gilbert's greeting is short and never the same twice: he only tells you what's NEW since he last briefed you, picks the one or two things that matter most (mentions, a possible task, who messaged), and says “Welcome back” if you were just here"),
        161 to listOf("⬆ Pick Gilbert's voice: console › 06 SYSTEM › VOICE lists your phone's English voices (British first) — tap one to hear it", "⬆ AI echo: a soft room echo on his voice so he sounds like he's speaking through speakers (on/off in the same place)", "🔧 New-message announcements now wait a random 40 s – 2½ min between each, and group what came in (“3 new messages, from Jia and Contra”)"),
        160 to listOf("⬆ Gilbert speaks in his console: “Good afternoon, sir.” then a quick briefing (messages, who's most active, mentions, things that look like tasks, battery) and “What's the task for today?”", "⬆ He talks you through each window you open, reads out new messages as they arrive and reads your digest; his globe pulses while he talks and his words show as subtitles", "⬆ Settings › Gilbert: Gilbert's Voice on/off and Call Me (Sir, Ma'am, Boss or your name)"),
        159 to listOf("🔧 Gilbert's console closes the moment you swipe up or press Home / Recents, and any leftover is cleared from recent apps when you're back home"),
        158 to listOf("⬆ Files can now show photos from Messenger: allow saved photos and turn on Messenger's Save photos — each one lands on its “Sent a photo” and gets scanned", "⬆ Share → Gilbert: share any photo from any app and he keeps and scans it", "⬆ Photos that haven't arrived yet show the sender's picture with a 📷 tag instead of an empty camera"),
        157 to listOf("🔧 Gilbert's console no longer stays behind in the recent-apps screen after you leave it"),
        156 to listOf("🔧 Tapping Gilbert inside other apps now opens his HUD console too (it used to open the Notifications list)"),
        155 to listOf("🔧 Gilbert's red notification count is no longer cut off — it now sits fully inside his round face"),
        154 to listOf("⬆ One place for Gilbert: tapping him opens his HUD console straight away (the separate card is gone)", "⬆ New window 00 NOW: status, battery & calm meters, notifications he's holding (open / inbox / clear), noisiest apps with Normal › Priority › Quiet tags, phone check, and quick actions (Tools, Inbox, Scan image)"),
        153 to listOf("⬆ Gilbert's card now matches his HUD console: dark panel, glowing corner brackets, scan line and HUD labels", "⬆ The HUD (console, card, brain room and his globe face) follows your wallpaper / theme colour (cyan on Mono)", "🔧 New chats come in as a small notification only — tap it to open the chat window (it no longer pops open and covers the screen)", "🔧 The console title no longer hides behind the island"),
        152 to listOf("⬆ Gilbert is back (no more Pocher) with a new face: a cyan particle globe with a glowing core", "⬆ His console is now a full-screen HUD: rotating rings, side brackets and dot grids that boot up when you open it, then his globe forms in the middle", "⬆ Windows open like a HUD panel: the frame draws itself in, a scan line sweeps down and the rows slide in one by one", "⬆ Live updates: when a message or file comes in, a pulse ring flies out, a ticker types what arrived and the row glows cyan", "⬆ Summary has animated ring gauges; Names shows the people who message you most orbiting a particle planet"),
        151 to listOf("⬆ Gilbert is now Pocher — he doesn't chat anymore, he gives you data", "⬆ Pocher's console has 6 windows, one per program: Summary (today's counts, top chats, by app, a written digest), Chats (every conversation — tap to read it), Names (who messages you, ranked), Notes (your notes + mentions, dates and tasks he flagged), Files (photos & attachments from chats, scanned for text and what's in them — or scan any image yourself) and System (his brain & storage)", "⬇ Removed: chatting, the 🎤 voice and his talk bubbles (the talk bubbles can be turned back on in Settings)"),
        150 to listOf("🔧 Gilbert's brain now runs in its own space: if it needs more memory than the phone has free, only the brain closes — the launcher stays open and Gilbert tells you what happened", "⬆ If the launcher ever closes because of a bug, Gilbert tells you why the next time you open his chat"),
        149 to listOf("🔧 Gilbert's brain no longer switches off by mistake after an update — it only turns off if it really crashes twice, and the brain room has a “Try Again” button", "🔧 Gilbert understands “how do you feel?” (he used to mistake “you” for “yo” and just say hey)", "🔧 Cleaner names in his briefing: no more “jxhn.mrqs:” in front, and your own replies aren't counted as messages"),
        148 to listOf("⬇ Much smaller download: the app now only carries the parts for your phone's chip (about 4× smaller), so updates download fast"),
        147 to listOf("🧠 Brain room: tap 🧠 in Gilbert's chat — the card flips into his brain: his face in a glowing ring, what brain he's running, his memory and archive",
            "Give him a brain right there: he calibrates with an animation (waking up neurons → reading memory → indexing archive → loading → tuning voice) and wakes up happy",
            "Gilbert's Archive: every notification and chat is saved in a folder (one file per day, 60 days), and he searches it to answer about anything that came in",
            "All chats open in the same tidy window (Home Screen, over apps, Sidebar, Settings, Quick Settings tile)"),
        146 to listOf("Talk to Gilbert with your voice: tap 🎤 in his chat, speak, and he answers — out loud too (Settings › Gilbert › Gilbert Speaks)",
            "Sound effects keep playing during Do Not Disturb (Settings › Sounds › Sounds in Do Not Disturb)"),
        145 to listOf("Do Not Disturb: messages from your chat apps still show while it's on (Settings › Gilbert › Always Show Messages)",
            "The clipboard strip now sits joined to the top of the chat card, like one piece",
            "What's New shows every version: newest first, with ⬆ new/upgraded, 🔧 fixed and ⬇ removed/changed marks"),
        144 to listOf("Everything from 142–143 (those builds didn't finish): learning, search, chat anywhere, messages on silent; his replies type out word by word"),
        143 to listOf("Chat with Gilbert from anywhere: tap Gilbert over any app, use the Gilbert button at the top of the Sidebar, or add the “Gilbert” Quick Settings tile",
            "Messages from every chat app now always pop up — even when the phone is on silent, vibrate or Calm Mode (Settings › Gilbert › Always Show Messages)"),
        142 to listOf("Gilbert learns about you: say “remember that…”, or just talk (“I'm a BSIT student”, “I love NF”) — he remembers and uses it",
            "“search exam” / “find Jia” looks through everything he's seen; “search the web for …” opens a web search; “forget …” removes a fact",
            "Faster replies: his words now appear as he thinks, and his brain starts answering sooner"),
        141 to listOf("You can now use heavy brains (like the 1.99 GB “f32” file) — Gilbert warns you first and stays crash-safe"),
        140 to listOf("Gilbert's brain is crash-safe: too-heavy files (like the 2 GB “f32” ones) are refused, free memory and storage are checked first, your old brain is kept until the new one is fully copied, and a brain that ever crashes is switched off automatically"),
        139 to listOf("Gilbert talks like a professional personal assistant who's also your best friend — clear, helpful and warm",
            "Say “report” (or “brief”, “summary”) for a daily briefing: messages, mentions, what's waiting, your song on repeat and your phone",
            "Downloads and system notifications no longer count as messages; fixed stray “\\n” in his replies"),
        138 to listOf("Gilbert answers fast: time, “what did I miss?”, music, apps, battery and “who am I?” are answered instantly",
            "His brain now gets a short, proper chat prompt — quicker and real replies instead of repeating facts; it starts loading as soon as you open the chat, with typing dots while he thinks"),
        137 to listOf("Talk to Gilbert: tap him, then 💬 — ask “what did I miss?”, “what am I listening to?”, “who am I?” and more",
            "Gilbert's memory: he learns your favourite songs and artists, the apps you open most and who messages you — all kept on your phone (Settings › Gilbert › Brain & Memory, with Forget Everything)",
            "Gilbert's brain (optional): add a small offline AI model and he chats about anything — privately, on the phone, no internet needed"),
        136 to listOf("Fixed page transitions: pages are never left half-turned or see-through after opening an app",
            "Opening and closing apps now matches your Page Swipe style (Settings › Animations › Opening Apps › Match Page Swipe)"),
        135 to listOf("Headphones card: smaller and minimal like iPhone's AirPods card, never stretches across the screen (even in games / landscape), and takes your wallpaper / theme colour"),
        134 to listOf("Gilbert follows your wallpaper: his particles, his ring and his card take your wallpaper / theme colour and change when you change the wallpaper (Settings › Gilbert › Colours › Wallpaper)"),
        133 to listOf("The waiting-app logos next to Gilbert now pop up like a reminder for 5 seconds when something new arrives, then tuck away (Gilbert's red badge and his card still have them)"),
        132 to listOf("The music player keeps your last song (art, title, artist) after you close the music app — tap ▶ to pick up where you left off"),
        131 to listOf("Gilbert's waiting-app logos sit neatly in a small black capsule next to him ([logo] 2), never overlapping each other or your apps"),
        130 to listOf("Beat Animation on/off right in the island player: tap the ♫ button next to the speaker (also in Settings › Dynamic Island)"),
        129 to listOf("When music is paused, the island goes back to Gilbert after a few seconds (press play and the player comes right back)"),
        128 to listOf("Smoother everywhere: the launcher asks the screen for its fastest refresh rate (90/120 Hz when your phone has it)",
            "Snappier animations by default, plus a new “Instant” speed (Settings › Animations › Speed)",
            "Gilbert's orb only animates while it's on screen, freeing the phone for everything else",
            "Animations keep the same speed on 60, 90 and 120 Hz screens"),
        127 to listOf("Tools button by the camera: now a full circle with a ripple when you tap it",
            "It opens the tools even while music is in the island (the music comes back after a few seconds)",
            "Hold the button and drag it to move it — or move it in Settings › Adjust the Features"),
        126 to listOf("Beat Animation: the island pops to the beat of your music and its bars dance to the real sound (album art bounces when it's open)",
            "Sleeker lyrics: each new line glides up and sharpens out of a soft blur, Apple Music–style",
            "Settings › Dynamic Island › Beat Animation (asks for the Microphone permission so it can hear the music — nothing is recorded)"),
        125 to listOf("Fixed: long lyrics pushed the open island's buttons out of view — lyrics now have a fixed space and the island always fits its buttons"),
        124 to listOf("The island over apps always stays fully on screen: drag it to an edge or let it grow for a long lyric and it glides back in so every word shows"),
        123 to listOf("Over other apps, hold the island and drag it anywhere so it doesn't cover an app's buttons — it remembers the spot (the Home Screen island keeps its own place)"),
        122 to listOf("Long lyric lines: the small island grows a little taller and shows the whole sentence on two lines"),
        121 to listOf("Lyrics in the Home Screen player always fit now — long lines shrink a little instead of being cut off at the bottom"),
        120 to listOf("The small island now fits the whole lyric line (it still cut the end off with “…”)"),
        119 to listOf("Fixed: lyrics and the time froze in the open island after a few seconds",
            "Fixed: the small island flickered while music played",
            "The small island now widens smoothly to show the whole lyric line — no more scrolling back and forth"),
        118 to listOf("Fixed: the island flickered every 2–3 seconds while music played (it rebuilt itself on every music update)",
            "Lyrics Timing slider (Settings › Home Screen & Widgets): choose how far ahead of the singer the lyrics show",
            "The island over other apps always takes taps now",
            "Small-island lyrics keep following the song smoothly"),
        117 to listOf("Lyrics no longer flicker in the island or the player — lines glide in smoothly",
            "Whole lyric lines: long lines glide sideways in the small island, and the player shows up to 3 lines",
            "Lyrics run a little ahead of the song so you can read what's coming next"),
        116 to listOf("Lyrics in the small island too: while music plays, the line being sung shows right next to the album art"),
        115 to listOf("Lyrics now land on time (shown a touch early, updated 5× a second)",
            "Spotify / ArchiveTune look: three lyric lines — the one being sung is bright, the ones around it are blurred — and the album art glows blurred behind the player",
            "The island player has the same lyrics and blurred art too (it grows to fit them when the song has lyrics)",
            "Settings › Widgets › Lyrics turns them on or off"),
        114 to listOf("31 Now Playing styles: Vinyl, Vinyl Right, Album, Album Right, Disc, Poster and Minimal — in Dark, Light, Glass, Album Color and Theme Color",
            "Every player style now shows ⏮ ⏯ ⏭ buttons all the time",
            "Live lyrics in the player: the line being sung, sliding up as the song plays (from the free LRCLIB library)"),
        113 to listOf("Adjust the Features (top of Settings): drag the Dynamic Island, Sidebar, Side Island and Game Ball on a live phone preview",
            "Page transitions: Android, Roll, Flip, Card, Tilt, Fade, Cube, Depth, Zoom",
            "Layouts: 4×5, 4×6, 4×7, 5×6, 5×7 or Auto",
            "Icons: rounded-corner slider (square to circle) and app name size",
            "Featured colour themes: Coastal, Alpine, Trendy, Sunset, Rose, Lavender, Gold, Mint",
            "Notification Style: Launcher, Original (Android's own) or Both",
            "Sidebar in 1 or 2 columns",
            "Music player styles: Classic, Vinyl and Vinyl Light — tap the vinyl player and its buttons slide in",
            "Fixed: versions 110–111 didn't build",
            "Fixed: the open island player was see-through over apps — it's now solid so the song and buttons are easy to read"),
        111 to listOf("Moving Gilbert to the top no longer pushes your apps down",
            "Dock: turn it on/off, pick Glass, Dark, Light or Clear, and change roundness and icon size",
            "App Library: turn it on/off, choose Folders or an A–Z list, and rename it (Settings › Home Screen & Widgets)"),
        110 to listOf("Fixed: the 4th column of apps could run off the right edge of the screen — the grid now measures the real screen width and icons never grow bigger than their space"),
        109 to listOf("Game Ball: while gaming, a little movable orb (like Gilbert) replaces the Sidebar handle — no more clashing with the phone's game panel",
            "Tap the ball: choose who may pop up during games (Everyone / ★ Priority / No one), see the messages you missed, and open your Sidebar apps in a small window",
            "Allowed pop-ups show as a small banner beside the ball, never over your game",
            "Better game detection: game engines, big game makers and the phone's own game helper are recognised automatically. Not a game? Turn it off from the ball"),
        108 to listOf("Simple Mode (top of Settings): one switch turns off Gilbert, the Dynamic Island, Sidebar, Side Island and pop-ups — your look, icons, widgets and theme stay. Switch it off to get everything back exactly as it was"),
        107 to listOf("Quiet in the app you're using: no pop-ups or chat windows from an app while it's open on screen — other apps still pop up (Settings › Gilbert)"),
        106 to listOf("Gilbert's card opens only once — tap Gilbert again, press Back or Home to close it"),
        105 to listOf("Gilbert's card is redesigned: brushed graphite tiles with status chips (Ready, Holding, Mentions)",
            "Striped meters for battery, calm, temperature, storage and memory that fill in as the card opens",
            "Held notifications as a collapsible checklist with Open Inbox and Clear buttons",
            "Tiles rise in one after another, with soft open and close sounds"),
        104 to listOf("Gilbert talks: check-ins like “Have you eaten?”, water and break reminders, battery/heat warnings, steps, weather and more",
            "Held apps sit beside Gilbert with their own counts — tap a logo to see what it sent",
            "Gilbert's card: Mentions of you and Gilbert's Notes of every message",
            "Sound effects everywhere: pops, chirps, a sparkly hello chime (Settings › Sounds)"),
        103 to listOf("Gilbert has feelings: he watches videos with you, bops to music, reads along when you search, smiles at chats, gets sleepy at night, sad on low battery, excited when charging and surprised by new messages",
            "His eyes follow your finger on the Home Screen"),
        102 to listOf("Meet Gilbert — the living orb in the island. Tap him for his card: notifications he held, today's noisiest apps (make them Priority or Quiet) and a phone check",
            "Calm Mode: only Priority apps pop up; Gilbert holds the rest with a red bubble — no more screen full of pop-ups",
            "Customise Gilbert: colours, face (°~° ^‿^ •‿• -o-), size, particles and speed (Settings › Gilbert)"),
        101 to listOf("The island comes alive: a spinning sphere of glowing particles slowly gathers into the face, blinks, looks around, breathes and sometimes melts back to “think”",
            "New messages and updates: the particles swirl around the app's logo, then become the face again"),
        100 to listOf("The island is a cute round face  °~°  when nothing is happening — it blinks, looks around and wiggles",
            "New messages, notifications and app updates pop their app's logo in the face"),
        99 to listOf("Dynamic Info in the island: weather (tap for a temperature gauge with low/high and feels-like), steps, calories, date and today's events",
            "New Weather and Steps widgets",
            "Settings › Dynamic Island › Island Info to choose what shows"),
        98 to listOf("Shorter tap line at the camera, with a Tap Line Length slider in Settings › Island Tools"),
        97 to listOf("Tap the status bar strip just left of the camera to open the tools — it works even on the status bar",
            "A faint ring and line at the camera show where to tap (Settings › Island Tools › Show Tap Spot)"),
        96 to listOf("Chat windows look more like Apple: iMessage-style reply bar (send arrow appears when you type), line icons instead of emoji, solid background and an iPadOS-style resize corner"),
        95 to listOf("Clipboard strip: ✕ on every item to delete it, Clear to empty it, and it lines up with the chat window"),
        94 to listOf("Island tools tap area moved up and to the left, and you can fine-tune it in Settings › Island Tools"),
        93 to listOf("Copy & paste in chat windows: hold a message to copy it, 📋 pastes into the reply",
            "Clipboard strip above the chat window with everything you copied — tap to paste, hold to remove, drag to move"),
        92 to listOf("After “hello”, a short tour shows everything the launcher can do",
            "Links in chat windows are tappable and open right away",
            "Side island message text sits on its own bubble — no more mixing with the app underneath"),
        91 to listOf("Easier to open the island tools: bigger tap area around and below the camera"),
        90 to listOf("Gaming: the islands, chat windows and pop-ups hide while a game is on screen — the Sidebar stays",
            "Apps opened from the Sidebar during a game open in a small floating window"),
        89 to listOf("Tools are back in the Dynamic Island: hidden around the front camera — tap it to open the tools island",
            "Camera added to the island tools; the separate floating tools bar is gone"),
        88 to listOf("Tools on the side can look like the Sidebar: a panel with labelled tiles (Settings › Island Tools › On the Side)",
            "The tools can't dock on the Sidebar's side"),
        87 to listOf("Only one tools bar: the island no longer has its own pull-down controls"),
        86 to listOf("Tools bar never covers anything: it steps aside for the Sidebar and the open side island, and slides below the open Dynamic Island"),
        85 to listOf("What's New: every update's changes show once after updating (and any time in Settings › General)",
            "The “hello” screen plays once after every update"),
        84 to listOf("📷 Camera in the tools bar"),
        83 to listOf("Tools circle opening animations: Ripple, Blossom, Spin or Fade",
            "Push any part of the tools bar past a side and it becomes the half circle on that edge"),
        82 to listOf("Edge half circle is always complete — even while you drag it",
            "Tools spread evenly around a centred ✕, smoother opening and docking"),
        81 to listOf("Drag the tools bar to a side: it blossoms into a half circle with ✕ in the middle"),
        80 to listOf("In the launcher's Settings the tools bar turns into a ✕ that closes Settings"),
        79 to listOf("Tools bar always on screen — Home Screen and over every app",
            "Arrow to fold it into a small tab and open it again"),
        78 to listOf("Move the tools bar anywhere (hold, then drag)",
            "Tools bar size, colour, opacity, shape and angle in Settings"),
        77 to listOf("Classic Settings design is back; ⚙ in the tools opens the launcher's Settings"),
        74 to listOf("Tools when nothing is playing: Flashlight, Brightness, Silent, Game Mode, Lock Screen, Settings"),
        73 to listOf("Now Playing widget: keep the last song, oblong shape (optional)"),
        72 to listOf("Smoother Dynamic Island animations", "Move the open Sidebar (hold, then drag)"),
        71 to listOf("Smoother Sidebar and side island opening and closing"),
        70 to listOf("Sidebar is only as tall as its apps", "All AI features removed"),
        68 to listOf("Smooth switching between apps in Notifications history"),
        67 to listOf("Notifications history: every message kept, latest 3 per chat, blue dots for new, filters per app, Clear"),
        66 to listOf("Connected headphones (with battery) and phone temperature in the side island"),
        65 to listOf("Island, Sidebar, side island and chat windows make room for each other"),
        64 to listOf("Resize chat and Message History windows with a corner grip"),
        63 to listOf("Choose how many recent apps show in the side island, and their size"),
        62 to listOf("Recent apps under the side island — scroll and tap to switch apps")
    )

    /** Notes for every version after [from] up to [to] (newest first). */
    /** ⬆ new/upgraded, 🔧 fixed, ⬇ removed/changed back — guessed from each note's wording. */
    fun mark(line: String): String {
        val l = line.lowercase()
        return when {
            l.startsWith("fix") || l.contains("fixed") || l.contains("no longer") && l.contains("crash") -> "🔧"
            l.contains("removed") || l.contains("reverted") || l.contains("back to") || l.contains("turned off") ||
                l.contains("no longer") || l.contains("hidden") || l.startsWith("off by default") -> "⬇"
            else -> "⬆"
        }
    }

    fun between(from: Int, to: Int): List<Pair<Int, List<String>>> =
        notes.entries.filter { it.key in (from + 1)..to }.sortedByDescending { it.key }.map { it.key to it.value }

    /** The card: "What's New in BLACKGATE LUNCHER N" with each version's changes, and Continue. */
    fun show(act: Activity, root: FrameLayout, from: Int, to: Int, onDone: (() -> Unit)? = null) {
        fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
        // Every version, newest first (what's new in this update is highlighted at the top).
        val fresh = between(from, to).ifEmpty { between(to - 1, to) }.map { it.first }.toSet()
        val items = notes.entries.sortedByDescending { it.key }.map { it.key to it.value }
            .ifEmpty { listOf(to to listOf("Improvements and fixes")) }
        val layer = FrameLayout(act).apply {
            setBackgroundColor(Color.argb(150, 0, 0, 0)); isClickable = true
        }
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat(); setColor(0xF21C1C1E.toInt()); setStroke(maxOf(1, dp(1)), 0x33FFFFFF)
            }
            elevation = dp(16).toFloat()
        }
        card.addView(TextView(act).apply {
            text = "What's New"; textSize = 28f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        card.addView(TextView(act).apply {
            text = "BLACKGATE LUNCHER $to"; textSize = 14f; setTextColor(0x99FFFFFF.toInt()); setPadding(0, dp(2), 0, dp(14))
        })
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val accent = ThemeEngine.accent.takeIf { ThemeEngine.colorful } ?: 0xFF0A84FF.toInt()
        // Legend: what each mark means.
        list.addView(TextView(act).apply {
            text = "⬆ new / upgraded    🔧 fixed    ⬇ removed / changed back"; textSize = 12f; setTextColor(0x99FFFFFF.toInt())
            setPadding(0, 0, 0, dp(4))
        })
        var shownEarlier = false
        for ((ver, lines) in items) {
            if (ver !in fresh && !shownEarlier) {
                shownEarlier = true
                list.addView(TextView(act).apply {
                    text = "EARLIER VERSIONS"; textSize = 12f; setTextColor(0x80FFFFFF.toInt()); letterSpacing = 0.1f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, dp(18), 0, dp(2))
                })
            }
            list.addView(TextView(act).apply {
                text = if (ver in fresh) "VERSION $ver  ·  NEW" else "VERSION $ver"; textSize = 12f; setTextColor(if (ver in fresh) accent else 0xB3FFFFFF.toInt())
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); letterSpacing = 0.08f
                setPadding(0, dp(10), 0, dp(6))
            })
            for (line in lines) list.addView(TextView(act).apply {
                text = "${mark(line)}  $line"; textSize = 15f; setTextColor(if (ver in fresh) 0xF2FFFFFF.toInt() else 0xB3FFFFFF.toInt())
                setLineSpacing(0f, 1.15f); setPadding(0, dp(3), 0, dp(3))
            })
        }
        val scroll = object : ScrollView(act) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w,
                View.MeasureSpec.makeMeasureSpec((act.resources.displayMetrics.heightPixels * 0.5f).toInt(), View.MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(list) }
        card.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        lateinit var close: () -> Unit
        card.addView(TextView(act).apply {
            text = "Continue"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF0A84FF.toInt()) }
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply { topMargin = dp(18) })
        layer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = dp(18); rightMargin = dp(18)
        })
        close = {
            card.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(200).start()
            layer.animate().alpha(0f).setDuration(240).withEndAction { root.removeView(layer); onDone?.invoke() }.start()
        }
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        layer.alpha = 0f; layer.animate().alpha(1f).setDuration(260).start()
        card.scaleX = 0.88f; card.scaleY = 0.88f; card.alpha = 0f; card.translationY = dp(30).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(280).start()
        Motion.scaleTo(card, 1f, Motion.BOUNCY)
    }

    /** Everything the launcher can do — shown as a short tour right after "hello". */
    private val features = listOf(
        Triple("🏝️", "Dynamic Island", "Music, timers, calls and notifications live at the top. With nothing playing it hides around your camera — tap there for your tools: Flashlight, Brightness, Camera, Silent, Game Mode, Lock and Settings."),
        Triple("💬", "Side Island & Chats", "Messages pop out of the side of the screen. Reply right from the chat window, open links, download attachments, and see every message in Notifications."),
        Triple("🔊", "Smart Side Panel", "Swipe the side island for volume, your recent apps, connected headphones (with battery) and the phone's temperature."),
        Triple("📱", "Sidebar", "Your favourite apps on the edge of the screen — even over games. While gaming, apps open in a small window."),
        Triple("🎮", "Made for Gaming", "When a game is on screen the islands and pop-ups step away, so nothing covers your game."),
        Triple("🧩", "Widgets & Home Screen", "Photos, calendar, clocks, Now Playing, iPod and more — plus folders, an iPhone-style dock and a widget gallery with previews."),
        Triple("🎨", "Make It Yours", "Colours follow your wallpaper. Change the island, side island, sidebar and tools: size, colour, shape and animations in Settings."),
        Triple("💾", "Backup & Transfer", "Export your whole setup and bring it back on any phone — layout, folders, widgets and settings.")
    )

    /** The feature tour: swipe-free pages with Next / Skip, then [onDone]. */
    fun showTour(act: Activity, root: FrameLayout, onDone: (() -> Unit)? = null) {
        fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()
        var page = 0
        val layer = FrameLayout(act).apply { setBackgroundColor(Color.argb(170, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(32).toFloat(); setColor(0xF21C1C1E.toInt()); setStroke(maxOf(1, dp(1)), 0x33FFFFFF)
            }
            elevation = dp(16).toFloat()
        }
        val head = TextView(act).apply {
            text = "What you can do"; textSize = 13f; setTextColor(0x99FFFFFF.toInt()); letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val emoji = TextView(act).apply { textSize = 54f; gravity = Gravity.CENTER }
        val title = TextView(act).apply {
            textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val body = TextView(act).apply {
            textSize = 15.5f; setTextColor(0xD9FFFFFF.toInt()); gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f)
        }
        val dots = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val next = TextView(act).apply {
            textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF0A84FF.toInt()) }
        }
        val skip = TextView(act).apply {
            text = "Skip"; textSize = 15f; setTextColor(0x99FFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(2))
        }
        card.addView(head)
        card.addView(emoji, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        card.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        card.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        card.addView(dots, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
        card.addView(next, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply { topMargin = dp(18) })
        card.addView(skip, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        fun bind(animate: Boolean) {
            val (e, t, b) = features[page]
            val apply = {
                emoji.text = e; title.text = t; body.text = b
                next.text = if (page == features.lastIndex) "Get Started" else "Next"
                dots.removeAllViews()
                for (i in features.indices) dots.addView(View(act).apply {
                    background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(if (i == page) Color.WHITE else 0x44FFFFFF) }
                }, LinearLayout.LayoutParams(if (i == page) dp(18) else dp(7), dp(7)).apply { marginStart = dp(3); marginEnd = dp(3) })
            }
            if (!animate) { apply(); return }
            for (v in listOf(emoji, title, body)) v.animate().alpha(0f).translationX(-dp(24).toFloat()).setDuration(130).start()
            emoji.postDelayed({
                apply()
                for ((i, v) in listOf(emoji, title, body).withIndex()) {
                    v.translationX = dp(28).toFloat()
                    v.animate().alpha(1f).translationX(0f).setStartDelay(i * 40L).setDuration(260).start()
                }
                emoji.scaleX = 0.6f; emoji.scaleY = 0.6f; Motion.scaleTo(emoji, 1f, Motion.BOUNCY)
            }, 140)
        }
        lateinit var close: () -> Unit
        next.setOnClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            if (page < features.lastIndex) { page++; bind(true); SoundFX.play(act, "tick") } else { SoundFX.play(act, "success"); close() }
        }
        skip.setOnClickListener { close() }
        layer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { leftMargin = dp(20); rightMargin = dp(20) })
        close = {
            card.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(200).start()
            layer.animate().alpha(0f).setDuration(240).withEndAction { root.removeView(layer); onDone?.invoke() }.start()
        }
        bind(false)
        root.addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        layer.alpha = 0f; layer.animate().alpha(1f).setDuration(260).start()
        card.scaleX = 0.88f; card.scaleY = 0.88f; card.alpha = 0f; card.translationY = dp(30).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(280).start()
        Motion.scaleTo(card, 1f, Motion.BOUNCY)
    }

    /** This build's launcher number (e.g. 85). */
    fun current(act: Activity): Int = runCatching {
        act.packageManager.getPackageInfo(act.packageName, 0).versionName?.toInt()
    }.getOrNull() ?: 0
}
