package com.promaxx.wallpaper.live

/** Pure (no Android classes): the words of the tutorial and the maths of where its pieces go. */
object TutorialContent {
    class Step(val id: String, val title: String, val body: String)

    /** {app} is replaced by the app's name. */
    val steps: List<Step> = listOf(
        Step("welcome", "Welcome to {app}", "Turn a photo into a live wallpaper with depth: the clock sits between layers, so part of your subject can pass in front of it. This tour points at every tool. Tap Next, or Skip any time. You can replay it from Settings."),
        Step("preview", "The live preview", "This is your wallpaper at your phone's shape. Drag the clock with one finger. Use two fingers to resize and rotate it: the rotation pauses with a tick at 0°, 45°, 90° and so on. “Hide panels” gives you a clear view."),
        Step("undo", "Undo and redo", "Step back and forward through everything: clock look and position, colours, effects, photo alignment and layer changes (even a replaced photo). Brush strokes you have not applied yet are discarded first."),
        Step("logo", "Settings", "Tap the logo for Settings: full screen, the alignment grid, haptics, auto-save, the default brush size, the panel height the app opens with, deleting the library, and this tutorial."),
        Step("library", "The Library", "Your saved projects live here, and the app opens here. Open, rename, duplicate or delete them. The three-dot menu on a project can Share it or export a .wallcraft file; Import opens one a friend sent. Export PNG saves the current wallpaper as a picture."),
        Step("set", "Set wallpaper", "Choose Home screen, Lock screen, both, or a different project on each. Once it is set the button reads Update wallpaper and pushes your latest changes to it."),
        Step("handle", "The panel", "Drag this handle up or down, or tap it, to change the panel height: collapsed, half or full. Half and full show the detailed controls."),
        Step("tabs", "Five tabs", "All the tools are in five tabs: Photo, Subject, Clock, Colour and Layers. Let's go through them."),
        Step("photo", "Photo", "Choose photo loads a picture and finds the subject for you. Background removal and the other photo tools are below."),
        Step("align", "Align the photo", "If the photo is a different shape from your screen, use Align to move and zoom it into place. Reset alignment puts it back."),
        Step("tolerance", "Background removal", "For photos with a plain background, the tolerance slider sets how much colour counts as background. The switch below uses the AI model instead. “Find the subject again” makes a new layer."),
        Step("subject", "Subject", "A subject is a cut-out layer of your photo. Pick a layer, then a tool to improve it."),
        Step("tools", "Subject tools", "Mark area paints a rough hint of what you want; Erase mark removes hints. Brush + adds to the layer and Brush − takes away. Move view pans and zooms (up to 12×) so you can work on small details."),
        Step("softness", "Edge softness and apply", "Edge softness fades the edge of a layer so it blends in. “New layer from mark” and “Re-detect layer” run the detection. Apply brush edits keeps your strokes; Discard drops them."),
        Step("clock", "Clock", "Choose how the time looks, then adjust it."),
        Step("styles", "Clock styles", "Seven digital styles and eleven analog dials: bars, sport, skeleton, arrow, quarters, vintage and more. Tap one to try it; the cards show the style as it will look. Number format switches the time and date to Arabic, Persian, Hindi, Bengali, Malayalam or Roman numerals, or to words."),
        Step("font", "Font and size", "Pick a font (grouped by script, with Arabic, Malayalam and Roman choices), add your own .ttf or .otf, and set the size, stretch and letter spacing of the whole clock."),
        Step("elements", "Elements and captions", "Choose Hour, Minute, Date, a caption (or a dial's hands and face) to change just that piece: show or hide it, give it its own font, size, position, rotation, spacing or outline. + Add caption adds up to five captions, each with its own words and look."),
        Step("colour", "Colour", "Choose what the colour applies to (everything or one element), then set hue, saturation, lightness and opacity. Presets, colours taken from your photo and an eyedropper are here too."),
        Step("effects", "Effects", "Solid, Matte, Metallic (glossy car paint), Gradient, Fluorescent, Pearl, Liquid, Liquid glass, 3D and Blast. Fluorescent and Blast glow best on dark photos."),
        Step("strength", "Effect strength", "Sets how strong the effect is. Gradient and Blast also have a Second colour: switch between Main and Second colour to edit each."),
        Step("layers", "Layers: the depth", "Layers run from front (top) to back. Move the clock's pieces between your subject layers: a layer above a clock piece passes in front of it. Show or hide rows, reorder them with the arrows, and merge subject layers."),
        Step("snaps", "Smart pauses", "Sliders stop with a small tick at key values such as 0, 50% and 100%. Turning something with two fingers pauses at 0°, 45°, 90°, 135° and 180°. Keep moving past a pause to carry on."),
        Step("autosave", "Auto-save", "Your project is saved to the Library every 30 seconds while you work, and when you leave the app. A small “Auto-saved” note appears. You can turn this off in Settings."),
        Step("done", "You're ready", "Choose a photo, place the clock between the layers, then tap Set wallpaper. Replay this tour any time from Settings > Start the tutorial."),
    )

    class Rect(val l: Float, val t: Float, val r: Float, val b: Float) {
        val cx: Float get() = (l + r) / 2f
        val cy: Float get() = (t + b) / 2f
    }

    /** The spotlight: the target grown by [pad] on every side, kept inside the screen. */
    fun spotlight(target: Rect, pad: Float, w: Float, h: Float): Rect =
        Rect((target.l - pad).coerceAtLeast(0f), (target.t - pad).coerceAtLeast(0f), (target.r + pad).coerceAtMost(w), (target.b + pad).coerceAtMost(h))

    /** True when the text card should sit at the top (the target is in the lower half), so it never covers the target. */
    fun cardOnTop(target: Rect?, screenH: Float): Boolean = target != null && target.cy > screenH * 0.5f
}
