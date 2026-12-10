# Wallcraft

Android wallpaper studio: turn a photo into a layered live wallpaper, with a fully customisable clock that can sit between the layers (depth effect). "Wallcraft" is a working name; change it in `res/values/strings.xml` and the `APP_NAME` constant in `WallpaperSetupActivity.kt`.

## Open and run
1. Unzip, then Android Studio: File > Open > select the `DepthClockWallpaper` folder. Let Gradle sync (needs internet, first sync is slow).
2. Open the **Build Variants** panel and choose **wallpaperDebug** (the only variant).
3. Run on your phone or an emulator. Tap "Pick image", then place the clock with your fingers: drag to move, pinch to resize, twist to rotate. "Reset clock" puts it back. Then "Set wallpaper".
   The clock's depth is set in the **Layers** list (see below): move the Clock row behind or in front of a subject with the arrows.

## What is in the app
**Look:** pure AMOLED black, a violet-to-indigo gradient, glass surfaces with a thin gradient border and a soft sheen, minimal line icons above the tab labels,
thin elegant sliders, and a serif display face for titles. The preview has a glass-like border and a small pulsing **LIVE** badge.

**Draggable panel (3 heights):** drag the handle, flick, or tap it.
- *Collapsed:* only the editing tabs. *Half* and *Full:* every control, including the advanced ones (Full is just taller). The panel handle also cycles the three heights.
- The panel swallows touches, so nothing behind it (the preview) can be changed by touching the panel.
- The settings scroll above the tab bar. Back closes things step by step. Safe areas (status bar, notch, navigation bar, keyboard) are respected.

**The app opens in the Library** (Back, New or opening a project leads on to the editor). **Tabs:** Photo, Subject, Clock, Colour, Layers. **Header:** the Wallcraft logo (**tap = Settings**; there is no separate settings button), Library, and the **Set wallpaper** button (it reads **Update wallpaper** once Wallcraft is your wallpaper).

**The real wallpaper only changes when you tap Set / Update wallpaper.** The app edits a working copy; the wallpaper service draws a separate published copy, so editing costs no battery in the background and never changes the wallpaper by surprise.

**Settings window:** full screen, alignment grid, haptics, default brush size, panel height on launch, default cutout settings, skip intro, reset, delete library.

**Library:** save the current project (photo, layers with their paint, clock settings, alignment) with a thumbnail; open, rename, duplicate or delete saved projects;
start a new project; export the current wallpaper as a PNG (it asks where to save).

**Screen:** full screen (edge to edge), a **Hide panels** chip to show only the preview, and **Align the photo** (Photo tab) to move and zoom the photo inside the frame.
The preview uses the real screen shape. All photo-to-screen mapping goes through one tested piece of maths (`ViewMath.kt`).

## Subjects
- **Solid-colour background (no AI):** if the photo's edge is mostly one colour, that colour is grown inward and what it cannot reach is the subject.
  Keeps thin parts, soft edges. The AI model is used otherwise (or if you switch it on); its edge is sharpened using the photo's colours.
- **Mark area:** only tells the detector where to look. **Brush + / Brush −:** a real brush that adds to or cuts away from the layer, pixel by pixel.
  **Pinch to zoom up to 12x**, two fingers pan; zooming in makes the brush finer.
- **Edge softness:** every layer has a slider that fades its opacity toward the edge (a smooth transition into the photo). The saved cutout stays sharp, so you can change it any time.
- Layers: up to 8. Each can be shown/hidden, moved forward/back, renamed (✎), deleted, or **merged** (Layers tab, "Merge subject layers…": tick two or more; they become one layer at the frontmost one's place). Hidden things keep their settings.

## Clock
- **Digital styles (7):** Stacked, Big, Tall + date, Poster, Spaced, Magazine, Badge.
  **Analog dials (11):** Classic, Minimal, Modern, Numbers, Bars, Sport, Skeleton, Arrow, Quarters, Vintage, Bold numbers. Dials differ in tick style (lines, dots, bars, quarters), hand shape (bar, taper, sword, arrow), an optional inner ring, and which numbers show. The Numbers dial uses whatever Number format is chosen (no separate Roman / Arabic dials). Dials have a Dial layer and the Hour and Minute are hands.
  Old saved settings that used a removed style fall back to Stacked (the removed Roman / Arabic dials become the Numbers dial).
- **Number formats:** 1 2 3, Arabic-Indic ١٢٣, Persian ۱۲۳, Devanagari १२३, Bengali ১২৩, Malayalam ൧൨൩, Roman numerals I II III, and spelled-out words.
  Choosing one also switches to a bundled font that has the glyphs, and the date follows the language.
- **Per element** (hour, minute, date, caption, or dial/hands): own font, size, offset, rotation, letter spacing, outline, colour and show/hide.
  On the preview, "Move one element" lets you tap an element and drag / pinch / twist just that one.
- **Captions:** a clock can have up to 5 captions. Clock tab: **+ Add caption** (it starts below the last one), pick a caption chip to edit its words, look and position; **Remove this caption** deletes it. Each caption is its own row in the Layers list.
- Each element is also its own row in the Layers list, so the hours can be in front of a subject and the minutes behind it.

## Colour and effects
Hue, saturation, **lightness**, opacity, presets, colours taken from your photo, and an **eyedropper** with a magnifier.

**Effects** (Colour tab, per element or for all): *Solid, Matte, Metallic, Gradient, Fluorescent, Pearl, Liquid, Liquid glass, 3D, Blast.* Metallic is glossy car paint (a dark lip, sky and ground reflections, a bright streak and a clear-coat gloss). Liquid glass is a translucent frosted body with a light rim, so the photo shows through. 3D pushes the letters back as a darker side wall. Each has a **strength** slider; Gradient and Blast also use a **second colour** (choose "Second colour" above the colour controls). They work on the clock text, dial, hands, rings and separators. Fluorescent and Blast glow, so they look best on a dark photo.

## Sharing projects (import and export)
In the Library, the **⋯** menu on a project has **Share…** (the system share sheet, so you can send it by chat, mail or Drive) and **Export to file…** (save a `.wallcraft` file anywhere). **Import project** at the top of the Library opens a `.wallcraft` file someone sent you; it is added as a new project and never touches your current work or your other projects.
A `.wallcraft` file is a zip with the photo, every layer and its paint, the clock settings and the alignment. Fonts you added yourself are not included (fonts have their own licences): the receiver sees a standard font instead and is told so. Bundled fonts travel by name.
Files from other people are treated as untrusted: only known file names are unpacked, sizes are counted while reading (zip bombs are stopped), pictures over 3200 px or 8.5 megapixels are refused, layer ids and numbers are re-checked, and the project is only added once everything passed.

## Editing helpers
- **Undo / Redo** (bottom-left of the preview): clock look and position, colours and effects, photo alignment and every layer change, including a replaced photo. Unapplied brush strokes are discarded first. History holds the last 25 steps, is kept in the cache folder (pictures are hard-linked, so it costs almost no space) and starts empty when the app starts or another project is opened.
- **Auto-save:** every 30 seconds, and when you leave the app, the project is saved to the Library if anything changed (a new project is called "Untitled N"). A small "Auto-saved" note appears. Switch it off in Settings.
- **Smart pauses:** sliders stop with a tick at key values (0, 50%, 100%; 100% size; 0 for position and spacing); two-finger rotation sticks to 0, 45, 90, 135 and 180 degrees until you twist clearly past it. Haptics must be on for the tick.
- **Tutorial:** a guided tour that spotlights every tool (25 steps). It runs the first time the app opens, then the Library. Replay it from Settings > Start the tutorial.

## Updates and GitHub
- **Update notice:** once a day when the app opens (and on **Settings > About and updates > Check now**), the app asks `api.github.com` for the newest release of your repository. If its tag is newer than the app's `versionName`, a dialog offers **Download** (opens that release page in the browser), **Later** or **Skip this version**. The app never downloads or installs anything itself. This is the only thing that uses the internet, which is why the app now declares the `INTERNET` permission; the switch in Settings turns the automatic check off. Only a plain HTTPS request is sent (no account, no ids); the answer is size-limited and the link is only opened if it points into your own repository.
- **Star on GitHub:** GitHub has no star ratings, so the app has a **Star on GitHub** button in Settings (opens the repository page) and one polite question after the 8th launch and 3 days ("Open on GitHub", "Maybe later" waits 15 more launches, "Don't ask again" is final). **Report a problem or suggest something** opens the repository's Issues page.
- **Where it points:** `GITHUB_REPO` in `app/src/main/java/com/promaxx/wallpaper/live/UpdateOps.kt` is set to `shanik-ali/WallCraft`. Change that one line if the repository moves.
- **Version numbers matter:** the repository already has a release tagged `V1.1`, so this build is `versionName 1.2.0` (`versionCode 10200`); with the old `0.1.0` every install would have been told that `V1.1` is an update. Always make the next tag higher than the `versionName` of the build you ship (for example `v1.3.0`).
- **Publishing an update:** raise `versionName` and `versionCode` in `app/build.gradle.kts` (the code must be higher than the installed one or Android refuses the update), build the APK, then on GitHub create a **Release** whose tag matches, for example `v0.2.0`, attach the APK, and write the release notes (they appear in the dialog). Only "published" releases count: drafts and pre-releases are ignored by GitHub's "latest release" endpoint.

## Opening animation
Wallpaper cards fan out behind a phone that paints itself a sunrise, with a cute blinking cloud. Tap to skip, or turn it off in Settings.

## Fonts bundled (SIL Open Font License; licence files are in `app/src/main/assets/font-licenses`)
**Roman / Latin:** Playfair Display, DM Serif Display, Cinzel, Cinzel Decorative, Marcellus, Forum, Abril Fatface, Limelight, Poiret One, Gloock, Bellefair.
**Display:** Anton, Bebas Neue, Bungee, Orbitron, Oswald, Pacifico, Righteous, Staatliches.
**Arabic:** Amiri, Reem Kufi, Aref Ruqaa, Cairo, Tajawal, Lateef, Noto Naskh Arabic, Noto Kufi Arabic, Lalezar, El Messiri, Rakkas, Katibeh, Scheherazade New.
**Malayalam:** Manjari, Noto Sans Malayalam, Noto Serif Malayalam, Chilanka, Gayathri, Baloo Chettan 2.   **Devanagari:** Yatra One.
About 7.6 MB in total. The font picker groups them by script and shows a sample in the script. Several are variable fonts; Android uses their regular (400) weight. Tajawal has no Persian digits (they fall back to another font).

## Versions used
| Part | Version |
|---|---|
| Android Gradle Plugin / Gradle | 8.7.3 / 8.9 |
| Kotlin | 2.3.21 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 |
| MediaPipe tasks-vision | 0.10.29 |

## Things I could not verify (expect to adjust)
- No Gradle wrapper script/jar is included. Android Studio uses the Gradle 8.9 download from `gradle-wrapper.properties`.
  If it complains, set Gradle to 8.9 in Settings > Build > Gradle, or run `gradle wrapper` once.
- Android Studio may offer to upgrade the Android Gradle Plugin. Say "Remind me later" until the first test passes.
- I could not confirm that every version number in `app/build.gradle.kts` resolves. If sync fails, the error names the exact line.
- The Kotlin type-checks against a real Android API jar (`tools/typecheck/check-types.sh`), but the app has not been built by Gradle or run on a device. The effects (shaders, glows) and the new dials have only ever been drawn by the JVM-free maths tests, never on a screen. Shape glows (hands, rings) in the editor preview may not show on Android 8.x because its hardware canvas only supports text shadows; the wallpaper itself draws in software and is not affected.

## Test checklist (wallpaper)
Portrait photo, pet photo, landscape, PNG, WebP, photo with no clear subject. Drag the clock until it overlaps the subject.
Set as wallpaper, check home and lock screen, wait for the minute to change, rotate, turn the screen off and on.

## Credits
- MediaPipe (Google), Apache License 2.0: https://github.com/google-ai-edge/mediapipe
- Subject detection uses the DeepLab-v3 image segmentation model from Google's
  MediaPipe model collection:
  https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter
- Fonts: SIL Open Font License; the licence texts are in
  app/src/main/assets/font-licenses
