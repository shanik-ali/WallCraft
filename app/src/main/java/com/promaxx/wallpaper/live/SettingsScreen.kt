package com.promaxx.wallpaper.live

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.roundToInt

/** Full-screen settings window for the app's advanced options. [onChanged] is called after any change so the editor can apply it. */
class SettingsScreen(
    context: Context,
    private val onClose: () -> Unit,
    private val onChanged: () -> Unit,
    private val onDeleteLibrary: () -> Unit,
    private val onTutorial: () -> Unit,
    private val onCheckUpdates: () -> Unit,
    private val onStar: () -> Unit,
    private val onReport: () -> Unit,
    private val versionName: String,
) : LinearLayout(context) {
    private val dp = { v: Int -> Ui.dpi(context, v) }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        isClickable = true

        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(16), dp(6))
            addView(FrameLayout(context).apply {
                addView(LineIcon(context, Icon.BACK, Ui.TEXT), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                layoutParams = LayoutParams(dp(44), dp(44))
                setOnClickListener { Ui.haptic(this); onClose() }
                Ui.press(this)
            })
            addView(Ui.title(context, "Settings").apply { setPadding(dp(4), 0, 0, 0) })
        }
        addView(bar)

        val col = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(16), 0, dp(16), dp(32)) }

        col.addView(Ui.section(context, "Display"))
        val display = Ui.card(context)
        display.addView(Ui.SwitchRow(context, "Full screen", "Hide the status and navigation bars. Swipe from the edge to show them.") {
            AppSettings.setFullscreen(context, it); onChanged()
        }.also { it.set(AppSettings.fullscreen(context)) })
        display.addView(Ui.SwitchRow(context, "Alignment grid", "Show a thirds grid while moving the photo.") {
            AppSettings.setGrid(context, it); onChanged()
        }.also { it.set(AppSettings.grid(context)) })
        col.addView(display)

        col.addView(Ui.section(context, "Editing"))
        val editing = Ui.card(context)
        editing.addView(Ui.SwitchRow(context, "Auto-save", "Saves your project to the library every 30 seconds while you work, and when you leave the app.") {
            AppSettings.setAutoSave(context, it); onChanged()
        }.also { it.set(AppSettings.autoSave(context)) })
        editing.addView(Ui.SwitchRow(context, "Haptic feedback", "A light tick on taps, switches and when a slider or rotation pauses on a key value.") {
            AppSettings.setHaptics(context, it); onChanged()
        }.also { it.set(AppSettings.haptics(context)) })
        val brush = Ui.Slider(context, "Default brush size", 6f, 90f, { "${it.roundToInt()} dp" }) { v -> AppSettings.setBrushDp(context, v); onChanged() }
        brush.set(AppSettings.brushDp(context))
        editing.addView(brush.view)
        editing.addView(Ui.text(context, "Panel when the app opens", 12.5f, Ui.TEXT).apply { setPadding(0, dp(8), 0, dp(6)) })
        val chips = LinearLayout(context).apply { orientation = HORIZONTAL }
        val chipList = ArrayList<Ui.Chip>()
        for ((i, label) in listOf("Collapsed", "Half", "Full").withIndex()) {
            val chip = Ui.Chip(context, label) {
                AppSettings.setSheetStart(context, i)
                chipList.forEachIndexed { k, c -> c.setOn(k == i) }
            }
            chip.setOn(AppSettings.sheetStart(context) == i)
            chipList.add(chip)
            chips.addView(chip, Ui.chipRowParams(context))
        }
        editing.addView(chips)
        col.addView(editing)

        col.addView(Ui.section(context, "Wallpaper"))
        val wall = Ui.card(context)
        val is24 = android.text.format.DateFormat.is24HourFormat(context)
        val startBtn = Ui.button(context, "") { }
        val endBtn = Ui.button(context, "") { }
        fun refreshTimes() {
            (startBtn as android.widget.TextView).text = "Night starts: " + ScheduleOps.label(WallpaperStore.nightStart(context), is24)
            (endBtn as android.widget.TextView).text = "Night ends: " + ScheduleOps.label(WallpaperStore.nightEnd(context), is24)
        }
        fun pickTime(current: Int, onPicked: (Int) -> Unit) {
            android.app.TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m); refreshTimes() }, current / 60, current % 60, is24).show()
        }
        startBtn.setOnClickListener { pickTime(WallpaperStore.nightStart(context)) { WallpaperStore.setSchedule(context, WallpaperStore.scheduleEnabled(context), start = it) } }
        endBtn.setOnClickListener { pickTime(WallpaperStore.nightEnd(context)) { WallpaperStore.setSchedule(context, WallpaperStore.scheduleEnabled(context), end = it) } }
        refreshTimes()
        wall.addView(Ui.SwitchRow(context, "Night wallpaper", "At night each screen shows its night project instead. Choose it in the Library: project menu > Set as wallpaper > Night wallpaper.") {
            WallpaperStore.setSchedule(context, it)
        }.also { it.set(WallpaperStore.scheduleEnabled(context)) })
        val times = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        times.addView(startBtn, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        times.addView(endBtn, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(8), 0, 0, 0) })
        wall.addView(times)
        wall.addView(Ui.SwitchRow(context, "Battery saver for animations", "Pauses GIF and video wallpapers (the still picture shows) while the phone's battery saver is on, or the charge is 20% or lower and it is not charging.") {
            AppSettings.setBatterySaver(context, it)
        }.also { it.set(AppSettings.batterySaver(context)) }.apply { setPadding(0, dp(12), 0, 0) })
        wall.addView(Ui.text(context, "Weather for captions: write {weather} (or {battery}) in a caption's text. Pick a city once; only its name and position are sent to open-meteo.com, at most once an hour and only while a caption uses {weather}.", 12f, Ui.TEXT2)
            .apply { setPadding(0, dp(12), 0, dp(6)) })
        val cityBtn = Ui.button(context, "") { }
        fun refreshCity() { (cityBtn as android.widget.TextView).text = if (WeatherStore.hasPlace(context)) "City: " + WeatherStore.placeName(context) + " (change)" else "Choose a city for {weather}" }
        cityBtn.setOnClickListener { chooseCity { refreshCity(); onChanged() } }
        refreshCity()
        wall.addView(cityBtn)
        col.addView(wall)

        col.addView(Ui.section(context, "Help"))
        val help = Ui.card(context)
        help.addView(Ui.text(context, "A guided tour of every tool, pointing at each button. You can replay it any time.", 12.5f, Ui.TEXT2).apply { setPadding(0, 0, 0, dp(10)) })
        help.addView(Ui.button(context, "Start the tutorial") { onTutorial() })
        col.addView(help)

        col.addView(Ui.section(context, "About and updates"))
        val about2 = Ui.card(context)
        about2.addView(Ui.text(context, "Version $versionName", 13.5f, Ui.TEXT, true))
        about2.addView(Ui.SwitchRow(context, "Check for updates", "Once a day when you open the app, it asks github.com whether a newer version exists. Nothing about you is sent.") {
            AppSettings.setUpdateCheck(context, it)
        }.also { it.set(AppSettings.updateCheck(context)) })
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        row.addView(Ui.button(context, "Check now") { onCheckUpdates() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.button(context, "Star on GitHub", true) { onStar() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(8), 0, 0, 0) })
        about2.addView(row)
        about2.addView(Ui.button(context, "Report a problem or suggest something") { onReport() }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        col.addView(about2)

        col.addView(Ui.section(context, "Cutting out"))
        val detect = Ui.card(context)
        val tol = Ui.Slider(context, "Default solid-background tolerance", 0f, 1f, { "${(it * 100).roundToInt()}%" }) { v ->
            WallpaperStore.saveDetection(context, v, WallpaperStore.preferAi(context)); onChanged()
        }
        tol.set(WallpaperStore.tolerance(context))
        detect.addView(tol.view)
        detect.addView(Ui.SwitchRow(context, "Use the AI model by default", "Better for busy backgrounds; solid-colour removal is sharper on plain ones.") {
            WallpaperStore.saveDetection(context, WallpaperStore.tolerance(context), it); onChanged()
        }.also { it.set(WallpaperStore.preferAi(context)) })
        col.addView(detect)

        col.addView(Ui.section(context, "Startup"))
        val startup = Ui.card(context)
        startup.addView(Ui.SwitchRow(context, "Skip the opening animation") { AppSettings.setSkipIntro(context, it) }
            .also { it.set(AppSettings.skipIntro(context)) })
        col.addView(startup)

        col.addView(Ui.section(context, "Data"))
        val data = Ui.card(context)
        data.addView(Ui.button(context, "Reset these settings") { AppSettings.reset(context); onChanged(); onClose() })
        data.addView(Ui.button(context, "Delete every saved project") { onDeleteLibrary() }.apply {
            setTextColor(Ui.DANGER)
            (layoutParams as? LayoutParams ?: LayoutParams(-1, -2)).also { it.setMargins(0, dp(8), 0, 0); layoutParams = it }
        })
        col.addView(data)

        col.addView(Ui.section(context, "About"))
        val about = Ui.card(context)
        about.addView(Ui.text(context, "Wallcraft", 15f, Ui.TEXT, true))
        about.addView(Ui.text(context, "A wallpaper studio with layered depth. All bundled fonts (for example Cairo, Tajawal, Lateef, Noto Naskh and Kufi Arabic, " +
            "Noto Sans and Serif Malayalam, Manjari, Chilanka, Gayathri, Cinzel, Marcellus, Forum, Playfair Display, Anton, Bebas Neue, Pacifico and more) " +
            "are used under the SIL Open Font License; each licence text is in the app's assets/font-licenses folder.", 12f, Ui.TEXT2)
            .apply { setPadding(0, dp(6), 0, 0) })
        col.addView(about)

        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(col) }, LayoutParams(-1, 0, 1f))
    }

    /** Asks for a city name, searches Open-Meteo (off the main thread) and stores the chosen result. */
    private fun chooseCity(done: () -> Unit) {
        val et = android.widget.EditText(context).apply { hint = "City name"; setSingleLine(); setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT2) }
        val box = FrameLayout(context).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(et, FrameLayout.LayoutParams(-1, -2)) }
        val b = android.app.AlertDialog.Builder(context).setTitle("Weather city").setView(box)
            .setPositiveButton("Search") { _, _ ->
                val q = et.text.toString()
                val ui = android.os.Handler(android.os.Looper.getMainLooper())
                Thread {
                    val found = WeatherStore.search(q)
                    ui.post {
                        if (found.isEmpty()) {
                            android.widget.Toast.makeText(context, "No city found (or no internet).", android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            android.app.AlertDialog.Builder(context).setTitle("Which one?")
                                .setItems(found.map<WeatherStore.Place, CharSequence> { it.name }.toTypedArray()) { _, i -> WeatherStore.setPlace(context, found[i]); done() }
                                .setNegativeButton("Cancel", null).show()
                        }
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
        if (WeatherStore.hasPlace(context)) b.setNeutralButton("Remove city") { _, _ -> WeatherStore.clearPlace(context); done() }
        b.show()
    }
}
