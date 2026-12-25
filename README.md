# Wallcraft
[![Downloads](https://img.shields.io/github/downloads/shanik-ali/wallcraft/total?label=Downloads)](https://github.com/shanik-ali/wallcraft/releases) ![Views](https://visitor-badge.laobi.icu/badge?page_id=shanik-ali.wallcraft&left_text=Views)

Turn a photo into a layered live wallpaper with a clock that sits **between** the layers: part of the clock can be behind your subject, part in front.

## What it does
- **Subject cut-outs:** pick a photo; Wallcraft finds the subject and makes it a layer (automatic, or paint with the brush to fix the edges). Up to 8 layers.
- **A clock you design:** digital and analog styles, many fonts (Latin, Arabic, Malayalam, Devanagari), number systems, date formats, colours and effects (metallic, glass, 3D and more), up to 5 captions, and a **Remix** button for a random look.
- **Home screen, lock screen or both:** each can show a different project, and each can have a night wallpaper.
- **Animated backgrounds:** a GIF, an animated WebP or a short video as the background.
- **Easy on the battery:** nothing runs while the screen is off, and a still-image wallpaper only wakes once a minute to update the clock.
- **Library:** save, rename, duplicate and share projects as `.wallcraft` files.
- Captions can show `{battery}` and `{weather}`.

## Install
Download the APK from [Releases](https://github.com/shanik-ali/WallCraft/releases) and open it (allow installs from your browser or file manager when Android asks). Needs **Android 11 or newer**.

If Android says "package conflicts with an existing package", you have a version older than 1.3 installed. Share your projects from the old app, uninstall it, install the new one and import them.

## Using it
1. Open the Library and start a project, or open a saved one.
2. Choose a photo, check the subject, place the clock, and move it behind or in front of a layer in **Layers**.
3. Tap **Set wallpaper** and choose home, lock or both. Android then asks you to confirm.

## Limits
- Android does not let any app hide the lock screen's own clock, widgets or notifications.
- On Android 11 to 13 a live wallpaper cannot differ per screen, so "Lock screen only" sets a still picture (without the clock).
- A video background plays on its own; the clock and cut-outs over a video are not supported yet.

## Privacy
No account, no ads, no analytics. Your photos and projects stay on your phone. The app uses the internet only to check GitHub for a newer version and, if you choose a city for `{weather}`, to fetch the weather from [Open-Meteo](https://open-meteo.com) (only the city name and its position are sent).

## Build from source
Android Studio (recent) with the Android 16 (API 36) SDK platform. Open the folder, choose the `wallpaper` variant, and run. For a release, use Build > Generate Signed App Bundle / APK with your own key. Kotlin 2.3, Android Gradle Plugin 8.13, minSdk 30.

## Credits and licences
- Code: [MIT](LICENSE).
- [MediaPipe](https://ai.google.dev/edge/mediapipe) Tasks Vision (Apache 2.0) and the DeepLab-v3 image segmentation model from Google's MediaPipe models page, used for subject detection.
- Fonts: SIL Open Font License; the licence texts are in `app/src/main/assets/font-licenses`.
- Weather data by [Open-Meteo.com](https://open-meteo.com).



## Updates are Coming
