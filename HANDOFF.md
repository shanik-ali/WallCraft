# HANDOFF: everything needed to continue this project in a new chat

Last updated: end of the long build chat (late Nov / 1 Dec 2026). Read this first, then README.md.

## 1. The project and the person
- **What:** an Android wallpaper studio ("Wallcraft", a WORKING NAME the user never chose) that turns a photo into a layered live wallpaper:
  cut out subjects as layers, put a fully customisable clock (digital or analog) between the layers for a depth effect, save projects in a library.
- **User:** "PRO MAXx" (first-year CSE student, Kerala, India; learning Kotlin; uses Android Studio; tests on real phones incl. a Redmi Note 9 Pro Max and one other phone).
  Wants to publish on GitHub (open source) and the Play Store, "if possible".
- **How the user works:** sends screenshots / screen recordings / pasted build logs; messages are short and often voice-dictated or typo-ridden
  ("different font" most likely meant "different phone"; I assumed so, never confirmed). Prefers concise, direct answers, no heavy caveats.
  Wants things tested on their phone BEFORE integrating risky parts (the parked Steam Workshop downloader). Build happens on the user's PC in Android Studio.
- **One question the user never answered:** "not ai" (from an early message). I asked twice; unresolved. Probably means they don't want the cutout to rely only on the AI model;
  the app now has solid-colour removal (no AI), a real brush, and paint-to-narrow-the-search, which covers it.

## 2. Hard environment facts (important)
- The assistant's sandbox has NO Android SDK and cannot reach Maven/Google servers, so **it cannot build an APK or run the app**. Say so plainly; never imply it was built.
- What CAN be checked in the sandbox (run all three after edits, with `bash`):
  `bash tools/jvm-tests/run-tests.sh` (112 pure-logic checks, all passing), `bash tools/jvm-tests/check-syntax.sh` (no syntax-level errors), and
  `bash tools/typecheck/check-types.sh` (real type check against an API 34 `android.jar` fetched from GitHub + stubs; 0 errors; skips `SubjectSegmenter.kt`).
  First run downloads kotlinc 2.3.21 and the jar from GitHub (api.github.com is rate-limited; raw/github.com downloads work; Maven does not). The files have no execute bit, so use `bash`.
- Everything beyond types (Gradle resolution, resources, manifest, real androidx/MediaPipe, drawing, touch, how it looks) is UNVERIFIED until the user builds and runs it.
- Present files with a zip; the user downloads it. Keep replies short; one question at most.

## 3. Stack
- Package `com.promaxx.wallpaper`, minSdk 26, compile/targetSdk 35, AGP 8.7.3, Gradle 8.9 (no wrapper jar; Android Studio downloads it), Kotlin 2.3.21, Java 17, core library desugaring.
- One product flavor, **`wallpaper`** (kept so the variant is still `wallpaperDebug`). The `withsteam` flavor was removed on request; see section 7.
- Dependencies: androidx core-ktx/appcompat/lifecycle-runtime-ktx, kotlinx-coroutines-android 1.10.2, MediaPipe `tasks-vision:0.10.29` (subject segmentation, model in `assets/segmenter.tflite` = DeepLab V3),
- Assets: 15 bundled OFL fonts (`assets/fonts`, licences in `assets/font-licenses`).

## 4. File map (`app/src/main/java/com/promaxx/wallpaper/live/`)
| File | Role |
|---|---|
| `WallpaperSetupActivity.kt` | The whole main screen: header, framed preview, draggable 3-state glass panel, tabs (Photo, Subject, Clock, Colour, Layers), Library and Settings overlays. ~1400 lines |
| `EditorView.kt` | The preview/editing surface: tools CLOCK, PART, MARK, MARK_ERASE, REFINE_ADD/ERASE (real brush), VIEW, PICK (eyedropper), FIT (move/zoom the photo); zoom/pan; `StyleCard` |
| `DepthClockRenderer.kt` | Draws background, layers and clock parts back to front (shared by wallpaper, editor, thumbnails, cards). Analog dials, numerals, per-part transforms |
| `DepthClockWallpaperService.kt` | The live wallpaper (Canvas, redraws once a minute). Reads ONLY the published copy (`WallpaperStore.livePrefs`, folder `wallpaper_live`), reloaded when the live pref `version` changes |
| `ClockStyles.kt` | Clock styles (7 digital, 11 analog; Numbers/Vintage/Bold dials follow the Number format), `ClockPart` (FACE, HOUR, MINUTE, DATE, CAPTION..CAPTION5), `AnalogSpec` (+`HandStyle`, `Ticks.BARS/QUARTERS`, `innerRing`), `partsFor(settings)` = parts incl. added captions |
| `ClockModel.kt` / `ClockJson.kt` | PURE `PartStyle` (+ effect, color2, strength), `Caption`, `ClockSettings` (caption 1 = `caption`+`captionText`, captions 2..5 = `moreCaptions`; `addCaption/removeCaption/withCaptionText`). JSON (prefs key `clock`) lives in `ClockJson.kt` as extension functions and is NaN-safe + range-clamped |
| `Effects.kt` | PURE `Effect` enum (SOLID, MATTE, METALLIC, GRADIENT, NEON, PEARL, LIQUID, BLAST) and `EffectOps` (colour ramps, glow radius ...). The renderer turns them into shaders/shadow layers (`fxShader`, `fxBegin/fxEnd` for shapes, `drawFx` for text) |
| `WallpaperStore.kt` | `Scene`, photo alignment (`fit`), loading layers (applies edge softness in bands, OOM-safe). Two copies: WORKING (editor) and LIVE (wallpaper); `publish()` copies working -> live |
| `Layers.kt` | `LayerStore` (+ `rename`, `merge`): each subject is its own PNG; `layers.json` holds order, visibility, x/y, feather; the clock parts are rows in the same stack |
| `ImageImporter.kt` | Import a photo, detect (solid colour first, AI fallback), save layers, apply brush edits |
| `CutoutOps.kt`, `SolidBackground.kt`, `SubjectSegmenter.kt`, `CutoutCompose.kt` | Cutout maths (pure `CutoutOps`), solid-colour removal, MediaPipe path, building the layer bitmap |
| `ViewMath.kt` | THE single photo<->screen mapping (drawing, overlays and every touch use it); tested |
| `UpdateOps.kt`, `UpdateChecker.kt` | Update notice + GitHub star. `AppLinks.GITHUB_REPO` (placeholder `YOUR-USER/wallcraft`, MUST be edited once the repo exists; until then everything is off). `UpdateOps` is PURE and tested (version compare, `safeReleaseUrl` only trusts https://github.com/<repo>/releases..., check once a day, star prompt timing). `UpdateChecker` does one HTTPS GET of `releases/latest` (size-limited). The activity shows the dialog (`checkForUpdates`, `showUpdateDialog`, `maybeAskForStar`, `openGithub`); Settings > About and updates has Check now / Star / Report. The app now has the INTERNET permission for this |
| `UndoOps.kt`, `UndoStore.kt` | Undo/Redo. `History<T>` + `Coalescer` + `FileOps.writeAtomically` are PURE and tested. `UndoStore` keeps snapshots = settings JSON + alignment + a folder of HARD LINKS to the work files (`LayerStore.linkAllTo/restoreFrom/fingerprint`). Pictures must never be written in place (LayerStore.writePng and the photo use `writeAtomically`), or old snapshots would change. The activity keeps "shadow" copies of settings/fit (the state before the current change) and calls `recordUndo(kind)` BEFORE: settings/fit gestures (coalesced), `mutate`, pickImage, brush commit, detections. Opening/new project clears the history |
| `SnapOps.kt` | PURE detents: `snapAngle` (45 deg steps, 4 deg tolerance), `snapValue`, `Ui.Slider.snapTo(...)`; EditorView accumulates the raw twist in `rawRot` so the shown angle sticks |
| `TutorialContent.kt`, `TutorialOverlay.kt` | The tour: pure text + placement maths (tested, checks every feature is mentioned) and the spotlight overlay. The activity maps step ids to views in `tutorialTarget` and prepares the screen in `tutorialPrepare`. Shown on first run, replayable from Settings |
| `ShareOps.kt`, `ProjectPackage.kt` | Project sharing as a `.wallcraft` zip. `ShareOps` is PURE (allow-listed entry names, `unpack` with size/entry budgets, layer/fit/name cleaning, `stripUserFonts`) and tested with real hostile zips; `ProjectPackage` is the Android side (`write`, `writeToCache` for the share sheet via FileProvider, `import` = unpack -> check pictures -> rebuild layers/clock/fit -> `ProjectStore.adopt`). Manifest has a `FileProvider` (authority `${applicationId}.fileprovider`, `res/xml/file_paths.xml`, cache/shared only) |
| `MergeOps.kt`, `StyleIds.kt`, `OrderOps.kt`, `PathSafe.kt` | Pure: layer-merge geometry/order/name cleaning; migration of removed style ids; stacking-order normalise + skip-aware move; path safety, font header check, project ids, download progress; all tested |
| `Numerals.kt`, `FeatherOps.kt`, `PaletteOps.kt` | Pure maths: number systems (Arabic-Indic, Persian, Devanagari, Bengali, Malayalam, Roman, words), edge fade, photo colours; tested |
| `ProjectStore.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `AppSettings.kt` | Library of saved projects; settings window; app prefs |
| `Ui.kt`, `SplashView.kt`, `FontStore.kt`, `ScreenInfo.kt` | Design system + line icons; sunrise intro animation; fonts (system, bundled, user-added); real screen aspect |

## 5. Design decisions and bugs already found (do not reintroduce)
- Layer order: one stack back to front: background, subject layers, clock parts. Hiding something never deletes it. The clock's parts are separate rows so hour and minute can be at different depths.
- Cutout: solid-colour removal first (edge median colour, flood fill, soft 1-px alpha, keeps thin parts); AI (DeepLab, 21 classes) only if the edge is not one colour or the user forces it.
  The brush "Mark area" only NARROWS the search (never traces). "Brush +/-" is a real pixel brush on a copy of the layer.
- **Mask bug:** never use an ALPHA_8 bitmap as a `DST_IN` mask (Android only blends where the mask is set, so nothing was cut). Use an ARGB mask (`CutoutCompose`).
- **Brush offset bug (found from the user's screen recording):** `beginEdit` left a `canvas.scale` on the edit canvas, so strokes landed at about 2/3 of the finger position on photos > 1600 px. Fixed with save/restore. Keep every canvas transform balanced.
- **Android 15 / targetSdk 35 is edge-to-edge:** content draws under the status bar unless insets are applied (root padding from system bars + cutout + IME). Done.
- Preview shape must be the real screen shape (`ScreenInfo.aspect`, uses `maximumWindowMetrics`), not `Resources.displayMetrics` (can omit the nav bar).
- Edge softness: the saved layer PNG stays sharp; the fade is applied when loading (`FeatherOps`). Brush editing loads the RAW (`LayerStore.loadRaw`) so the fade is never baked in twice.
- Clock settings reset per-element tweaks when a style is chosen; colours and show/hide are kept. Analog dials: no second hand (the wallpaper redraws once a minute to save battery).
- `ClockStyles.apply` is also used by the style cards, so changing it changes the card previews too.
- **Working vs live copy:** the wallpaper service must never read the working store (it used to, so every edit redrew/reloaded the real wallpaper, a battery drain). Only `WallpaperStore.publish` (Set / Update wallpaper) writes the live copy. `ensureLive` copies once on first run after the update so an already-set wallpaper keeps its look.
- The panel (`sheet`) is `isClickable = true` so touches never fall through to the preview. Advanced controls show in Half and Full. The header logo opens Settings (no separate settings button); the app starts in the Library.
- Removed clock styles: Minimal, Serif, Digital, Neon, Vertical, Script, Kufi (assumed to be the "goofy" one in the request), Roman, Words, Roman dial, Arabic dial, old Numbered dial. Old ids are migrated in `ClockSettings.fromJson` via `StyleIds`.
- Shell note for the sandbox: `sh` has no brace expansion; run multi-file scripts with `bash`.

## 6. Status at handoff
- **Verified by the user on a phone (earlier builds):** photo import, solid-colour removal after the mask fix, layers, clock placement/gestures/colours/fonts, brush UI (but with the offset bug above), splash.
- **Round 2 (also never built or run):** publish/live split, tappable logo, panel touch fix, advanced in Half, style removal + Numbers dial, layer rename and merge. Round-2 JVM tests (`MergeStyleTest`) were written but could NOT be run in the sandbox (no network for kotlinc); `LayerStore.merge` bitmap code and all UI are untested.
- **NOT yet built or run by anyone (the latest big redesign):** the 3-state draggable panel, new header, icon tabs, thin sliders, Library, Settings window, analog dials, numeral systems and Arabic/Malayalam/Devanagari fonts,
  edge softness slider, per-element editor changes, FIT (move/zoom photo), full-screen/insets, and the brush-offset fix. Expect compile errors and visual bugs; ask for the Gradle error list / screenshots first.
- Tested on a JVM only (219 checks): ViewMath (round trip, covers the frame, zero-size/NaN safe), numerals, edge fade, palette, solid-colour cutout maths, colour refine and fallback, effect colour maths, caption add/remove/order, path safety, font header, project ids, progress scaling, stacking order and moves.

## 6c. Round 3 (5 Dec 2026): never built or run
Asked for: effects, more dials, multiple captions, start in Library + logo opens Settings, more Arabic/Roman/Malayalam fonts, and the expert audit fixed. All of it is written but NOT compiled by Gradle or run on a device. `bash tools/typecheck/check-types.sh` (new) type-checks every file in `app/src/main` (except `SubjectSegmenter.kt` and the `steam/` flavor) against a real API 34 `android.jar` plus small stubs for androidx/coroutines: 0 errors. That proves names, types and Android calls line up; it does NOT prove the Gradle build, resources, the manifest, the real androidx/MediaPipe/JavaSteam APIs, or any behaviour on a screen.
- Audit triage: valid and fixed: path-traversal hardening (font keys, project ids), font import off the main thread with a 15 MB cap and header check, token wipe only on permanent crypto errors, scene-recycle races (a pin/retire scheme in the activity + `busy` guards on pick/open/new), NaN/zero-size guards, feather memory (3 buffers, banded pixel IO, OOM caught), wallpaper-picker fallback, edit-session race, `LayerStore` @Synchronized + atomic write, notification ongoing flag, Steam connect off the main thread, progress normalised, surface/zero-size draw guards, pre-28 bitmap leak, project-id collisions, library thumbnails off the UI thread, `setSheet` posted. Judged low risk but cheap, so hardened anyway: the project/font path items (no import/share feature exists yet). Not changed: `allowBackup` was already false; the withsteam flavor stays a test flavor but `assembleWithsteamRelease` now fails unless `-PallowSteamRelease=true`. Unverified claim: whether JavaSteam reports depotPercentComplete as 0..1 or 0..100 (the code accepts both).
- New: `Effect` per element (Colour tab: chips, strength slider, "Second colour" toggle), 7 new dials, up to 5 captions, grouped font picker with script samples, 24 new bundled OFL fonts (licences in `assets/font-licenses`; Meera Inimai was dropped because it is a Tamil font).
- Sharing: Library `⋯` menu has Share… and Export to file…; the Library has Import project. Import is the only place untrusted data enters the app, so it goes through `ShareOps`. Not done: opening a `.wallcraft` by tapping it in another app (needs an intent filter and handling in `onNewIntent`); including custom fonts (licences).
- Things to look at first on a phone: do effects look right on text AND on dial hands; does the glow clip; are extra captions placed sensibly in each style; do Arabic/Malayalam numerals render in the new fonts; does the Library open on launch and the logo open Settings.
- Unverified external facts: the version numbers in `app/build.gradle.kts` resolving; MediaPipe import paths / `ByteBufferExtractor` (written from docs).

## 6d. Round 4 (6 Dec 2026): never built or run
Asked for: remove withsteam; Undo; liquid glass like iOS; metallic as glossy car paint; a 3D style; detents on rotation angles and sliders; a tutorial (and a button in Settings); auto-save every 30 s. All done, all type-checked (0 errors) but not built or run. New effects: `GLASS` ("Liquid glass"), `EXTRUDE` ("3D"); `METALLIC` was redrawn as car paint (8-stop ramp, dark lip, clear-coat gloss pass). Shape glass/3D (hands, rings) use a single pass and a hard shadow, so they look simpler than on text; the editor preview on Android 8.x cannot show shadows on shapes.
Things to look at first on a phone: glass legibility on light photos; 3D on small captions; whether Undo of a photo replacement restores layers correctly; whether the tour spotlights land on the right controls (positions are measured after a 420 ms settle) and scroll into view; auto-save creating "Untitled N" projects (it does so when work exists but no project is current).

## 6e. Update notice, GitHub star, LIVE pill removed
Asked for: a way to point users at new versions, a "rate on GitHub" nudge, and removal of the LIVE pill. Done (types OK, never run). The pill (class, setting, tutorial/README text) is gone and the zoom chip moved up to its place. GitHub has no ratings, so "rate" = star the repo. Needs the one-line `GITHUB_REPO` edit and a published GitHub Release (tag like `v0.2.0` > `versionName`) to be testable.

GitHub: `GITHUB_REPO = "shanik-ali/WallCraft"` (set 9 Dec 2026). That repository already has a published release tagged `V1.1` (capital V, name "v1.1.0", asset `WallCraft.apk`, published 8 Dec 2026), so `versionName` was raised from 0.1.0 to **1.2.0** and `versionCode` to **10200** to avoid a false "update available" on every install. If the user's published APK used a higher `versionCode`, Android will refuse to install over it: raise `versionCode` again.

## 7. Steam Workshop (parked OUTSIDE the project)
The `withsteam` flavor (QR login, JavaSteam download of Wallpaper Engine items, foreground service) was removed from the project on request, to be re-added after the wallpaper side works. It was never built successfully: its first build failed on `zstd-jni:1.5.7-26` (needs compileSdk 37) and duplicate protobuf classes (patches were written but never tried). It lives in `withsteam-parked.zip` (source, the exact Gradle pieces, `RESTORE.md`). Rules that still apply: the logged-in account must own Wallpaper Engine, nothing may work around that, only video/image/GIF/web items are usable on Android, and Play Store review may object to downloading third-party content.

## 8. Next steps (suggested order)
1. Ask the user to build `wallpaperDebug` and paste the Gradle errors / screenshots. Fix them. Round 3 added a lot of unbuilt code, so expect a short list of compile errors.
2. Confirm the brush now lands under the finger (record a short video), check the draggable panel, safe areas, Library save/open, analog clocks, Arabic/Malayalam numerals.
3. Polish what the screenshots show. Possible additions the user hinted at: video wallpapers with the clock on top, tilt/parallax depth, a per-project export, more styles.
4. Release prep: choose a licence for the code (MediaPipe Apache 2.0, fonts OFL), check the licence of the DeepLab model file, R8/minify rules (minify is off), a proper app name/icon, privacy text, Play Store data safety form.
5. Only then: restore the parked Steam Workshop flavor (see section 7) and connect it to the wallpaper.

## 9. How the next assistant should behave
- Lead with the answer; short; at most one question. Say plainly what is tested and what is not. Never claim an APK exists.
- Make the smallest change that solves the request; run `check-syntax.sh` and the JVM tests after edits; add a JVM test whenever new pure logic is added (keep pure maths free of Android classes).
- When the user reports a visual bug, ask for a screenshot or short video, measure from it, and look for a root cause before patching.
- Keep README.md in step with the app and re-zip the whole project after each round.
