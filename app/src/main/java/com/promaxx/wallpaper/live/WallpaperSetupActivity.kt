package com.promaxx.wallpaper.live

// The app's main screen: header, a live framed preview, and a draggable floating panel with five editing tabs.
// The panel has three heights: collapsed (only the tabs), half (the main controls) and full (all advanced settings).
// Everything is built in code with the helpers in Ui.kt.

import android.animation.ValueAnimator
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.net.Uri
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private const val APP_NAME = "Wallcraft"

private enum class Tab(val label: String, val icon: Icon) {
    PHOTO("Photo", Icon.PHOTO), SUBJECT("Subject", Icon.SUBJECT), CLOCK("Clock", Icon.CLOCK),
    COLOUR("Colour", Icon.COLOUR), LAYERS("Layers", Icon.LAYERS)
}

private enum class Sheet { COLLAPSED, HALF, FULL }

/** The little logo: three stacked cards (layers) on a gradient tile. */
private class LogoView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        r.set(0f, 0f, w, w)
        p.shader = LinearGradient(0f, 0f, w, w, Ui.ACCENT, Ui.ACCENT2, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, w * 0.3f, w * 0.3f, p)
        p.shader = null
        p.color = Color.WHITE
        for (i in 0 until 3) {
            p.alpha = 90 + i * 80
            val top = w * (0.26f + i * 0.17f)
            r.set(w * (0.24f + i * 0.05f), top, w - w * (0.24f + (2 - i) * 0.05f), top + w * 0.13f)
            c.drawRoundRect(r, w * 0.06f, w * 0.06f, p)
        }
    }
}

class WallpaperSetupActivity : AppCompatActivity() {
    // ---- core views ----
    private lateinit var editor: EditorView
    private lateinit var root: FrameLayout
    private lateinit var previewHolder: FrameLayout
    private lateinit var headerView: View
    private var brandView: View? = null
    private var libraryBtn: View? = null
    private var handleView: View? = null
    private var tutorial: TutorialOverlay? = null
    private lateinit var sheet: LinearLayout
    private lateinit var scrollHolder: FrameLayout
    private lateinit var statusView: TextView
    private lateinit var setBtn: TextView
    private lateinit var zoomChip: TextView
    private lateinit var focusChip: TextView
    private val tabViews = HashMap<Tab, View>()
    private val tabIcons = HashMap<Tab, LineIcon>()
    private val tabLabels = HashMap<Tab, TextView>()
    private val tabButtons = HashMap<Tab, View>()
    private val advancedBoxes = ArrayList<View>()
    private val advancedHints = ArrayList<View>()
    private var tab = Tab.PHOTO
    private var sheetState = Sheet.HALF
    private var availH = 0
    private var sheetReady = false
    private var currentMargin = 0
    private var sheetAnim: ValueAnimator? = null
    private var library: LibraryScreen? = null
    private var settingsScreen: SettingsScreen? = null
    private var editLoadJob: Job? = null

    // ---- Undo / Redo (see UndoStore). The "shadow" values are the settings and alignment as they were before the change being made now. ----
    private lateinit var undoStore: UndoStore
    private lateinit var shadowSettings: ClockSettings
    private var shadowFit = ImageFit()
    private lateinit var savedChip: TextView
    private lateinit var undoBtn: View
    private lateinit var redoBtn: View

    // A scene's pictures must not be recycled while a background job (export, brush commit) is still reading them.
    // loadScene() hands the old scene to retire(); it is only recycled once nothing has it pinned.
    private var scenePins = 0
    private val retiredScenes = ArrayList<Scene>()
    private fun pinScene() { scenePins++ }
    private fun unpinScene() {
        scenePins = maxOf(0, scenePins - 1)
        if (scenePins == 0) { retiredScenes.forEach { it.recycle() }; retiredScenes.clear() }
    }
    private fun retire(sc: Scene?) {
        if (sc == null) return
        if (scenePins == 0) sc.recycle() else retiredScenes.add(sc)
    }

    // ---- data ----
    private var scene: Scene? = null
    private var selectedId: String? = null
    private var palette: List<Int> = emptyList()
    private var tolerance = 0.35f
    private var preferAi = false
    private var busy = false
    private var syncing = false
    private var focusMode = false
    private var aligning = false

    // ---- photo tab ----
    private lateinit var tolSlider: Ui.Slider
    private lateinit var aiSwitch: Ui.SwitchRow
    private lateinit var alignBtn: TextView

    // ---- subject tab ----
    private lateinit var layerChipRow: LinearLayout
    private val toolChips = HashMap<Tool, Ui.Chip>()
    private lateinit var brushSlider: Ui.Slider
    private lateinit var featherSlider: Ui.Slider
    private lateinit var zoomLabel: TextView
    private lateinit var subjectHint: TextView
    private lateinit var applyBtn: TextView
    private lateinit var discardBtn: TextView
    private lateinit var cutoutSwitch: Ui.SwitchRow
    private var subjectTool = Tool.MARK

    // ---- clock tab ----
    private val styleCards = ArrayList<StyleCard>()
    private val modeChips = HashMap<Tool, Ui.Chip>()
    private val numeralChips = HashMap<Numerals, Ui.Chip>()
    private val dateChips = HashMap<String, Ui.Chip>()
    private lateinit var wholeFontBtn: TextView
    private lateinit var sxSlider: Ui.Slider
    private lateinit var sySlider: Ui.Slider
    private lateinit var sizeSlider: Ui.Slider
    private lateinit var spacingSlider: Ui.Slider
    private lateinit var partChipRow: LinearLayout
    private val partChips = HashMap<ClockPart, Ui.Chip>()
    private lateinit var partShow: Ui.SwitchRow
    private lateinit var partFontBtn: TextView
    private lateinit var partScale: Ui.Slider
    private lateinit var partDx: Ui.Slider
    private lateinit var partDy: Ui.Slider
    private lateinit var partRot: Ui.Slider
    private lateinit var partSpacing: Ui.Slider
    private lateinit var partOutline: Ui.SwitchRow
    private lateinit var captionEdit: EditText
    private lateinit var addCaptionBtn: TextView
    private lateinit var removeCaptionBtn: TextView
    private var clockMode = Tool.CLOCK
    private var part = ClockPart.HOUR
    private var chipsForStyle = ""

    // ---- colour tab ----
    private lateinit var targetChipRow: LinearLayout
    private val targetChips = HashMap<ClockPart?, Ui.Chip>()
    private var target: ClockPart? = null          // null = every part
    private lateinit var swatchView: View
    private lateinit var hexText: TextView
    private lateinit var pickBtn: TextView
    private lateinit var paletteRow: LinearLayout
    private lateinit var hueS: Ui.Slider
    private lateinit var satS: Ui.Slider
    private lateinit var lightS: Ui.Slider
    private lateinit var opacityS: Ui.Slider
    private var colourReady = false
    private val effectChips = HashMap<Effect, Ui.Chip>()
    private lateinit var strengthS: Ui.Slider
    private lateinit var slotRow: LinearLayout
    private lateinit var mainSlotChip: Ui.Chip
    private lateinit var secondSlotChip: Ui.Chip
    private var editSecond = false                  // the colour controls edit the second colour (gradient / blast)
    private var returnTool: Tool? = null

    // ---- layers tab ----
    private lateinit var layersBox: LinearLayout

    // ======================================================================== pickers
    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        // A new photo replaces every layer, so it must not start while a brush commit or a detection is still running.
        if (busy) { setStatus("Please wait: another task is still running."); return@registerForActivityResult }
        busy = true
        recordUndo("layers")
        setStatus("Processing…")
        lifecycleScope.launch {
            try {
                when (val r = importImage(this@WallpaperSetupActivity, uri, tolerance, preferAi)) {
                    is ImportResult.Failed -> setStatus(r.message)
                    is ImportResult.Ok -> {
                        selectedId = r.layerId
                        editor.discardEdit()
                        editor.fit = ImageFit()
                        setStatus(describe(r))
                        loadScene(resetMarks = true)
                        editor.resetZoom()
                        showTab(Tab.SUBJECT)
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    private lateinit var removeAnimBtn: View
    private lateinit var plainSwitch: Ui.SwitchRow

    /** A GIF, animated WebP or short video as the animated background (its first frame becomes the photo). */
    private val pickAnimated = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        if (busy) { setStatus("Please wait: another task is still running."); return@registerForActivityResult }
        busy = true
        recordUndo("layers")
        setStatus("Checking the file…")
        lifecycleScope.launch {
            try {
                val o = MediaImport.import(this@WallpaperSetupActivity, uri, tolerance, preferAi)
                val r = o.image
                if (o.failed != null || r == null) { setStatus(o.failed ?: "Couldn't add that file."); return@launch }
                selectedId = r.layerId
                editor.discardEdit()
                editor.fit = ImageFit()
                loadScene(resetMarks = true)
                editor.resetZoom()
                val video = o.kind?.isVideo == true
                // For now a video plays on its own (no clock or cut-outs over it), so that is switched on; a GIF can have both on top.
                if (video && !editor.settings.plainBackground) updateSettings(editor.settings.copy(plainBackground = true))
                setStatus(if (video) "Video added. It plays as the wallpaper with the clock and cut-outs hidden. ${describe(r)}" else "Animation added. ${describe(r)}")
                showTab(Tab.SUBJECT)
            } finally {
                busy = false
            }
        }
    }

    private val pickFont = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        setStatus("Adding the font…")
        // Copying a font can be slow (cloud files), so it runs off the main thread.
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { FontStore.importFont(this@WallpaperSetupActivity, uri) }
            val key = r.key
            if (key == null) setStatus(r.message ?: "That file isn't a usable font (.ttf or .otf).")
            else { setStatus("Font added."); updateSettings(editor.settings.copy(font = key)) }
        }
    }

    // ---- sharing projects (see ProjectPackage / ShareOps) ----
    private var pendingExport: ProjectMeta? = null

    private fun toast(msg: String) { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show() }

    private val exportProject = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val meta = pendingExport
        pendingExport = null
        if (uri == null || meta == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try { contentResolver.openOutputStream(uri)?.use { ProjectPackage.write(this@WallpaperSetupActivity, meta.id, it) } ?: false } catch (e: Exception) { false }
            }
            toast(if (ok) "Saved “${meta.name}” as a project file." else "Couldn't export that project.")
        }
    }

    private val importProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFromUri(uri)
    }

    /** Imports a .wallcraft file the person picked, or opened from another app (Files, WhatsApp ...). Safe against damaged or hostile files: see ProjectPackage. */
    private fun importFromUri(uri: android.net.Uri) {
        toast("Opening the project file…")
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(uri)?.use { ProjectPackage.import(this@WallpaperSetupActivity, it) }
                        ?: ProjectPackage.Imported.Failed("Couldn't open that file.")
                } catch (e: Exception) { ProjectPackage.Imported.Failed("Couldn't read that file.") }
            }
            when (r) {
                is ProjectPackage.Imported.Failed ->
                    AlertDialog.Builder(this@WallpaperSetupActivity).setTitle("Couldn't import").setMessage(r.message).setPositiveButton("OK", null).show()
                is ProjectPackage.Imported.Ok -> {
                    library?.refresh()
                    if (r.note != null) {
                        AlertDialog.Builder(this@WallpaperSetupActivity).setTitle("Imported “${r.name}”").setMessage(r.note + "\n\nTap it in the library to open it.")
                            .setPositiveButton("OK", null).show()
                    } else toast("Imported “${r.name}”. Tap it to open.")
                }
            }
        }
    }

    /** A file opened with Wallcraft from another app arrives as a VIEW intent. Handled once: the data is cleared afterwards. */
    private fun handleViewIntent(i: Intent?) {
        val uri = i?.data ?: return
        if (i.action != Intent.ACTION_VIEW) return
        i.data = null
        importFromUri(uri)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    /** Opens the system share sheet with the project as a .wallcraft file. */
    private fun shareProject(meta: ProjectMeta) {
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { try { ProjectPackage.writeToCache(this@WallpaperSetupActivity, meta.id) } catch (e: Exception) { null } }
            if (file == null) { toast("Couldn't prepare that project for sharing."); return@launch }
            try {
                val uri = androidx.core.content.FileProvider.getUriForFile(this@WallpaperSetupActivity, "$packageName.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, meta.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, "Share “${meta.name}”"))
            } catch (e: Exception) {
                toast("Couldn't open the share sheet. Use “Export to file…” instead.")
            }
        }
    }

    private val exportPng = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val bmp = renderBitmap(resources.displayMetrics.widthPixels)
            if (bmp == null) { setStatus("Nothing to export yet. Choose a photo first."); return@launch }
            val ok = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
                } catch (e: Exception) { false }
            }
            bmp.recycle()
            setStatus(if (ok) "Exported as a PNG." else "Couldn't write the file.")
        }
    }

    // ======================================================================== setup
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) window.decorView.post { handleViewIntent(intent) }   // after the screen is built
        // Full screen, edge to edge. Our content is placed clear of the notch and the bars by the insets listener below.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        tolerance = WallpaperStore.tolerance(this)
        preferAi = WallpaperStore.preferAi(this)

        editor = EditorView(this)
        undoStore = UndoStore(this)
        shadowSettings = editor.settings
        shadowFit = editor.fit
        editor.onChange = { s ->
            recordUndo("settings")                     // the editor has already changed its settings: the shadow still holds the old ones
            shadowSettings = s
            WallpaperStore.save(this, s)
        }
        editor.onGestureEnd = { syncClock(); syncColour() }
        editor.onPartSelected = { p -> selectPart(p) }
        editor.onZoomChanged = { z -> onZoom(z) }
        editor.onEdited = { refreshSubjectButtons(); refreshUndoButtons() }
        editor.onFitChanged = { f ->
            recordUndo("fit")
            shadowFit = f
            WallpaperStore.saveFit(this, f)
        }

        statusView = Ui.text(this, "Choose a photo to begin.", 12.5f, Ui.TEXT2).apply { maxLines = 2; setPadding(dp(22), 0, dp(22), dp(2)) }

        tabViews[Tab.PHOTO] = scroll(buildPhotoTab())
        tabViews[Tab.SUBJECT] = scroll(buildSubjectTab())
        tabViews[Tab.CLOCK] = scroll(buildClockTab())
        tabViews[Tab.COLOUR] = scroll(buildColourTab())
        tabViews[Tab.LAYERS] = scroll(buildLayersTab())

        root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        headerView = buildHeader()
        previewHolder = buildPreviewHolder()
        refreshUndoButtons()
        sheet = buildSheet()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(headerView)
            addView(previewHolder, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        root.addView(sheet, FrameLayout.LayoutParams(-1, dp(300), Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), dp(6)) })
        setContentView(root)

        // Safe areas: keep everything clear of the status bar, notch, navigation bar and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        applyFullscreen()
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            availH = bottom - top - root.paddingTop - root.paddingBottom
            if (!sheetReady && availH > 0) {
                sheetReady = true
                // setSheet asks for a new layout, which must not happen inside a layout pass: do it right after.
                root.post { setSheet(Sheet.values()[AppSettings.sheetStart(this).coerceIn(0, 2)], animate = false) }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    tutorial != null -> tutorial?.skip()
                    settingsScreen != null -> closeOverlay(settingsScreen).also { settingsScreen = null }
                    library != null -> finish()                         // the library is the home screen: Back from it leaves the app
                    sheetState == Sheet.FULL -> setSheet(Sheet.HALF)
                    focusMode -> setFocusMode(false)
                    else -> openLibrary()                               // the editor is the second screen: Back goes home to the library
                }
            }
        })

        // The app opens in the Library. Back (or opening / starting a project) leads on to the editor.
        // The very first time, the guided tour comes first (it points at the editor), then the Library.
        if (savedInstanceState == null) {
            AppSettings.noteLaunch(this)
            if (AppSettings.tutorialSeen(this)) {
                openLibrary()
                root.postDelayed({ startupPrompts() }, 2500)          // after the screen has settled
            } else root.post { startTutorial() }
        }

        if (savedInstanceState == null && !AppSettings.skipIntro(this)) {
            var splash: SplashView? = null
            splash = SplashView(this, APP_NAME, "Make every screen yours") {
                splash?.let { s -> s.animate().alpha(0f).setDuration(320).withEndAction { root.removeView(s) }.start() }
            }
            root.addView(splash, FrameLayout.LayoutParams(-1, -1))
            splash.start()
        }

        syncClock(); syncColour()
        showTab(Tab.PHOTO)
        lifecycleScope.launch { loadScene(resetMarks = true) }
    }

    // ======================================================================== layout pieces
    private fun dp(v: Int) = Ui.dpi(this, v)
    private fun setStatus(s: String) { statusView.text = s }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(2), dp(18), dp(20)) }
    private fun scroll(content: View) = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) }
    private fun wide() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, 0) }
    private fun hrow(row: LinearLayout) = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    private fun chipRow() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun half(b: View) = b.also { it.layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(6), dp(3), 0) } }

    private fun iconButton(icon: Icon, onClick: () -> Unit) = FrameLayout(this).apply {
        addView(LineIcon(context, icon, Ui.TEXT), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        background = Ui.round(context, Ui.SURFACE2, 20f, Ui.STROKE, 1f)
        setOnClickListener { Ui.haptic(this); onClick() }
        Ui.press(this)
    }

    private fun buildHeader(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(8), dp(14), dp(14))        // extra room below, before the preview
        // Tapping the logo opens Settings (there is no separate settings button). The panel's handle still cycles its three heights.
        val brand = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LogoView(context), LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(Ui.text(context, APP_NAME, 19f, Ui.TEXT).apply { typeface = Ui.serif(context); setPadding(dp(10), 0, 0, 0) },
                LinearLayout.LayoutParams(-2, -2))
            setOnClickListener { Ui.haptic(this); openSettings() }
            Ui.press(this)
        }
        brandView = brand
        addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        libraryBtn = iconButton(Icon.LIBRARY) { openLibrary() }
        addView(libraryBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(0, 0, dp(10), 0) })
        setBtn = Ui.button(context, "Set wallpaper", true) { commitThen { applyWallpaper() } }
        addView(setBtn)
    }

    private fun buildPreviewHolder(): FrameLayout {
        zoomChip = Ui.text(this, "", 11.5f, Ui.TEXT, true).apply {
            background = Ui.round(this@WallpaperSetupActivity, 0xB0000000.toInt(), 14f, Ui.STROKE, 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
            setOnClickListener { editor.resetZoom() }
        }
        focusChip = Ui.text(this, "Hide panels", 11.5f, Ui.TEXT, true).apply {
            background = Ui.round(this@WallpaperSetupActivity, 0xB0000000.toInt(), 14f, Ui.STROKE, 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { setFocusMode(!focusMode) }
            Ui.press(this)
        }
        savedChip = Ui.text(this, "Auto-saved", 11.5f, Ui.TEXT, true).apply {
            background = Ui.round(this@WallpaperSetupActivity, 0xB0000000.toInt(), 14f, Ui.STROKE, 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
        }
        undoBtn = FrameLayout(this).apply {
            addView(LineIcon(context, Icon.UNDO, Ui.TEXT), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            background = Ui.round(context, 0xB0000000.toInt(), 20f, Ui.STROKE, 1f)
            contentDescription = "Undo"
            setOnClickListener { Ui.haptic(this); stepHistory(redo = false) }
            Ui.press(this)
        }
        redoBtn = FrameLayout(this).apply {
            addView(LineIcon(context, Icon.REDO, Ui.TEXT), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            background = Ui.round(context, 0xB0000000.toInt(), 20f, Ui.STROKE, 1f)
            contentDescription = "Redo"
            setOnClickListener { Ui.haptic(this); stepHistory(redo = true) }
            Ui.press(this)
        }
        return FrameLayout(this).apply {
            setPadding(dp(12), 0, dp(12), 0)
            addView(editor, FrameLayout.LayoutParams(-1, -1))
            addView(focusChip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
            addView(zoomChip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
            // Undo / Redo sit at the bottom-left of the preview, just above the panel.
            val pair = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(undoBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(redoBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(8), 0, 0, 0) })
            }
            addView(pair, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(8), 0, 0, dp(8)) })
            addView(savedChip, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
        }
    }

    /** The floating glass panel: a drag handle, the status line, the scrolling tab content, and the tab bar. */
    private fun buildSheet(): LinearLayout {
        val handle = FrameLayout(this).apply {
            addView(View(context).apply { background = Ui.round(context, 0x44FFFFFF, 3f) },
                FrameLayout.LayoutParams(dp(38), dp(4), Gravity.CENTER))
        }
        handleView = handle
        installDrag(handle)
        scrollHolder = FrameLayout(this)

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(2), dp(6), dp(8))
            for (t in Tab.values()) {
                val icon = LineIcon(context, t.icon, Ui.TEXT2)
                val label = Ui.text(context, t.label, 10.5f, Ui.TEXT2, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) }
                val b = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(7), 0, dp(7))
                    addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
                    addView(label, LinearLayout.LayoutParams(-1, -2))
                    setOnClickListener { Ui.haptic(this); commitThen { showTab(t); if (sheetState == Sheet.COLLAPSED) setSheet(Sheet.HALF) } }
                    Ui.press(this)
                }
                tabIcons[t] = icon; tabLabels[t] = label; tabButtons[t] = b
                addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(context, 26f)
            isClickable = true                      // swallow touches so the preview behind the panel never receives them
            addView(handle, LinearLayout.LayoutParams(-1, dp(24)))
            addView(statusView)
            addView(scrollHolder, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(tabBar)
        }
    }

    // ---- the three panel heights ----
    private fun collapsedH() = dp(24) + dp(66)
    private fun halfH() = maxOf(collapsedH() + dp(170), (availH * 0.44f).toInt())
    private fun fullH() = maxOf(halfH() + dp(90), (availH * 0.82f).toInt())
    private fun heightFor(s: Sheet) = when (s) { Sheet.COLLAPSED -> collapsedH(); Sheet.HALF -> halfH(); Sheet.FULL -> fullH() }
    private fun nearest(h: Int) = Sheet.values().minByOrNull { abs(heightFor(it) - h) } ?: Sheet.HALF

    private fun setPreviewMargin(px: Int) {
        currentMargin = px
        (previewHolder.layoutParams as LinearLayout.LayoutParams).bottomMargin = px
        previewHolder.requestLayout()
    }

    /** What shows at each height: collapsed = tabs only; half and full = every control (full is just taller). */
    private fun updateSheetContent(s: Sheet) {
        val open = s != Sheet.COLLAPSED
        scrollHolder.visibility = if (open) View.VISIBLE else View.GONE
        statusView.visibility = if (open) View.VISIBLE else View.GONE
        for (b in advancedBoxes) b.visibility = if (open) View.VISIBLE else View.GONE
        for (h in advancedHints) h.visibility = View.GONE
    }

    private fun setSheet(s: Sheet, animate: Boolean = true) {
        sheetState = s
        updateSheetContent(s)
        val lp = sheet.layoutParams
        val target = heightFor(s)
        val marginTarget = (if (s == Sheet.COLLAPSED) collapsedH() else halfH()) + dp(10)
        sheetAnim?.cancel()
        if (!animate) {
            lp.height = target; sheet.layoutParams = lp; setPreviewMargin(marginTarget)
            return
        }
        val from = lp.height
        val m0 = currentMargin
        sheetAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                lp.height = (from + (target - from) * f).toInt()
                sheet.layoutParams = lp
                setPreviewMargin((m0 + (marginTarget - m0) * f).toInt())
            }
            start()
        }
    }

    private fun installDrag(handle: View) {
        var startY = 0f
        var startH = 0
        var moved = false
        var vt: VelocityTracker? = null
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sheetAnim?.cancel()
                    startY = e.rawY; startH = sheet.layoutParams.height; moved = false
                    vt = VelocityTracker.obtain().also { it.addMovement(e) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = startY - e.rawY
                    if (abs(dy) > dp(6)) moved = true
                    val h = (startH + dy).toInt().coerceIn(collapsedH(), fullH())
                    val lp = sheet.layoutParams
                    lp.height = h; sheet.layoutParams = lp
                    val open = h > collapsedH() + dp(30)
                    scrollHolder.visibility = if (open) View.VISIBLE else View.GONE
                    statusView.visibility = if (open) View.VISIBLE else View.GONE
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.computeCurrentVelocity(1000)
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle(); vt = null
                    val near = nearest(sheet.layoutParams.height)
                    val next = when {
                        !moved -> when (sheetState) { Sheet.COLLAPSED -> Sheet.HALF; Sheet.HALF -> Sheet.FULL; Sheet.FULL -> Sheet.HALF }
                        vy < -900f -> Sheet.values()[minOf(near.ordinal + 1, 2)]       // flicked up
                        vy > 900f -> Sheet.values()[maxOf(near.ordinal - 1, 0)]        // flicked down
                        else -> near
                    }
                    setSheet(next)
                    true
                }
                else -> true
            }
        }
    }

    private fun selectTabUi(t: Tab) {
        for (x in Tab.values()) {
            val on = x == t
            tabIcons.getValue(x).setTint(if (on) Ui.ACCENT else Ui.TEXT2)
            tabLabels.getValue(x).setTextColor(if (on) Ui.TEXT else Ui.TEXT2)
            tabButtons.getValue(x).background = if (on) Ui.round(this, Ui.SURFACE3, 14f, Ui.STROKE, 1f) else null
        }
    }

    private fun showTab(t: Tab) {
        tab = t
        selectTabUi(t)
        val view = tabViews.getValue(t)
        scrollHolder.removeAllViews()
        view.alpha = 0f
        scrollHolder.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.animate().alpha(1f).setDuration(180).start()
        if (t != Tab.PHOTO && aligning) { aligning = false; alignBtn.text = "Move and zoom the photo" }
        editor.tool = when (t) {
            Tab.SUBJECT -> subjectTool
            Tab.CLOCK -> clockMode
            Tab.PHOTO -> if (aligning) Tool.FIT else Tool.VIEW
            else -> Tool.VIEW
        }
        returnTool = null
        if (t == Tab.SUBJECT) { ensureEditSession(); updateSubjectUi() }
        if (t == Tab.COLOUR) pickBtn.text = "Pick from photo"
        syncClock(); syncColour()
    }

    private fun onZoom(z: Float) {
        zoomChip.visibility = if (z > 1.02f) View.VISIBLE else View.GONE
        zoomChip.text = "Fit  ·  ${"%.1f".format(z)}×"
        if (::zoomLabel.isInitialized) zoomLabel.text = "Zoom ${"%.1f".format(z)}×"
    }

    /** Hides the header and the panel so only the preview is left; the chip stays to bring them back. */
    private fun setFocusMode(on: Boolean) {
        focusMode = on
        headerView.visibility = if (on) View.GONE else View.VISIBLE
        sheet.visibility = if (on) View.GONE else View.VISIBLE
        (previewHolder.layoutParams as LinearLayout.LayoutParams).bottomMargin = if (on) dp(10) else currentMargin
        previewHolder.requestLayout()
        focusChip.text = if (on) "Show panels" else "Hide panels"
    }

    // ---- full screen ----
    private fun applyFullscreen() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (AppSettings.fullscreen(this)) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullscreen()
    }

    /** Group of controls that only show when the panel is fully expanded, with a hint shown below that. */
    private fun advancedBox(col: LinearLayout): LinearLayout {
        val hint = Ui.text(this, "Pull the panel up for advanced settings", 11.5f, Ui.TEXT2).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(10))
        }
        advancedHints.add(hint); col.addView(hint)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        advancedBoxes.add(box); col.addView(box)
        return box
    }

    // ======================================================================== scene
    private suspend fun loadScene(resetMarks: Boolean) {
        if (::removeAnimBtn.isInitialized) removeAnimBtn.visibility = if (WallpaperStore.mediaFile(this) != null) View.VISIBLE else View.GONE
        val (s, pal) = withContext(Dispatchers.IO) {
            val sc = WallpaperStore.loadScene(this@WallpaperSetupActivity)
            val colours = sc.bg?.let { b ->
                val f = 96f / maxOf(b.width, b.height)
                val small = Bitmap.createScaledBitmap(b, (b.width * f).roundToInt().coerceAtLeast(1), (b.height * f).roundToInt().coerceAtLeast(1), true)
                val px = IntArray(small.width * small.height)
                small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
                small.recycle()
                PaletteOps.dominant(px, 8)
            } ?: emptyList()
            sc to colours
        }
        val old = scene
        scene = s
        palette = pal
        if (selectedId != null && s.state.layers.none { it.id == selectedId }) selectedId = null
        editor.bg = s.bg
        editor.items = s.items()
        editor.highlight = selectedId?.let { s.subject(it) }
        if (resetMarks) editor.resetMarks()
        editor.invalidate()
        rebuildLayers(); rebuildPalette()
        retire(old)
    }

    /** Runs a change to the saved layers off the main thread, then refreshes. */
    private fun mutate(block: () -> Unit) {
        recordUndo("layers")
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { block() }
            loadScene(false)
        }
    }

    private fun describe(r: ImportResult.Ok): String {
        val c = r.coverage
        if (!r.depth || c == null) return (r.note ?: "Done.") + " Use the Subject tab to mark or brush a subject."
        val pct = (c * 100).roundToInt()
        return "Layer saved with ${r.method}: $pct% of the photo." +
            if (pct > 85) " That's almost everything. Mark the part you want, or change the tolerance." else ""
    }

    // ======================================================================== PHOTO tab
    private fun buildPhotoTab(): View {
        val col = column()
        col.addView(Ui.title(this, "Your photo"))
        col.addView(Ui.text(this, "Pick a photo and the subject is found for you. Then place the clock between the layers.", 12.5f, Ui.TEXT2))
        col.addView(Ui.button(this, "Choose photo", true) { commitThen { pickImage.launch(arrayOf("image/*")) } }, wide().apply { setMargins(0, dp(12), 0, 0) })
        col.addView(Ui.button(this, "Animated background: GIF or video") { commitThen { pickAnimated.launch(arrayOf("image/gif", "image/webp", "video/*")) } }, wide().apply { setMargins(0, dp(8), 0, 0) })
        col.addView(Ui.text(this, "Videos: up to 30 seconds and 60 MB, they loop without sound. The first frame is used for the subject cut-out; nothing is cut out frame by frame. Shared .wallcraft files do not include the animation.", 11.5f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, 0) })
        removeAnimBtn = Ui.button(this, "Remove the animation (keep the picture)") {
            recordUndo("layers")
            WallpaperStore.clearMedia(this)
            removeAnimBtn.visibility = View.GONE
            setStatus("Animation removed.")
        }.also { it.visibility = View.GONE }
        col.addView(removeAnimBtn, wide().apply { setMargins(0, dp(8), 0, 0) })
        plainSwitch = Ui.SwitchRow(this, "Show only the background", "Hides the clock and the cut-outs on the real wallpaper. Videos need this for now.") {
            if (!syncing) updateSettings(editor.settings.copy(plainBackground = it))
        }
        col.addView(plainSwitch, wide().apply { setMargins(0, dp(12), 0, 0) })

        col.addView(Ui.section(this, "Align"))
        val align = Ui.card(this)
        align.addView(Ui.text(this, "If the photo is a different shape from your screen, move and zoom it to choose what shows. The layers move with it.", 12.5f, Ui.TEXT2))
        alignBtn = Ui.button(this, "Move and zoom the photo") { toggleAlign() }
        align.addView(alignBtn, wide())
        align.addView(Ui.button(this, "Reset alignment") { editor.resetFit(); setStatus("Alignment reset.") }, wide())
        col.addView(align)

        val adv = advancedBox(col)
        adv.addView(Ui.section(this, "Background removal"))
        val card = Ui.card(this)
        tolSlider = Ui.Slider(this, "Solid background tolerance", 0f, 1f, { "${(it * 100).roundToInt()}%" }) { v -> tolerance = v }.snapTo(0f, 0.5f, 1f)
        tolSlider.onStop = { saveDetection(); if (selectedId != null) runDetection(newLayer = false) }
        tolSlider.set(tolerance)
        card.addView(tolSlider.view)
        aiSwitch = Ui.SwitchRow(this, "Use AI instead of solid-colour removal", "Better for busy backgrounds") { on ->
            preferAi = on; saveDetection(); if (selectedId != null) runDetection(newLayer = false)
        }
        aiSwitch.set(preferAi)
        card.addView(aiSwitch)
        card.addView(Ui.button(this, "Find the subject again (new layer)") { autoDetect() }, wide())
        adv.addView(card)
        adv.addView(Ui.text(this, "Tip: photos with a plain background cut out best. For anything else, mark the subject in the Subject tab and the app will look there.", 12f, Ui.TEXT2))
        return col
    }

    private fun saveDetection() = WallpaperStore.saveDetection(this, tolerance, preferAi)

    private fun toggleAlign() {
        if (editor.bg == null) { setStatus("Choose a photo first."); return }
        aligning = !aligning
        editor.tool = if (aligning) Tool.FIT else Tool.VIEW
        alignBtn.text = if (aligning) "Done aligning" else "Move and zoom the photo"
        setStatus(if (aligning) "Drag the photo to reposition it. Pinch to zoom." else "Alignment saved.")
    }

    // ======================================================================== SUBJECT tab
    private fun buildSubjectTab(): View {
        val col = column()
        col.addView(Ui.title(this, "Subject"))
        col.addView(Ui.section(this, "Layer"))
        layerChipRow = chipRow()
        col.addView(hrow(layerChipRow))

        col.addView(Ui.section(this, "Tool"))
        val tools = chipRow()
        val toolDefs = listOf(Tool.MARK to "Mark area", Tool.REFINE_ADD to "Brush +", Tool.REFINE_ERASE to "Brush −", Tool.MARK_ERASE to "Erase mark", Tool.VIEW to "Move view")
        for ((t, label) in toolDefs) {
            val chip = Ui.Chip(this, label) { selectSubjectTool(t) }
            toolChips[t] = chip
            tools.addView(chip, Ui.chipRowParams(this))
        }
        col.addView(hrow(tools))
        subjectHint = Ui.text(this, "", 11.5f, Ui.TEXT2).apply { setPadding(dp(2), dp(8), 0, 0) }
        col.addView(subjectHint)

        val card = Ui.card(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10) }
        brushSlider = Ui.Slider(this, "Brush size", 6f, 90f, { "${it.roundToInt()} dp" }) { v -> editor.brushDp = v }
        brushSlider.set(editor.brushDp)
        card.addView(brushSlider.view)
        featherSlider = Ui.Slider(this, "Edge softness (fade at the edge of the layer)", 0f, 1f, { "${(it * 100).roundToInt()}%" }) { }.snapTo(0f, 0.5f, 1f)
        featherSlider.onStop = {
            val id = selectedId
            if (id != null) { val v = featherSlider.seek.progress / 1000f; mutate { LayerStore.setFeather(this, id, v) } }
        }
        featherSlider.set(0.12f)
        card.addView(featherSlider.view)
        col.addView(card)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(half(Ui.button(this, "New layer from mark", true) { runDetection(newLayer = true) }))
        actions.addView(half(Ui.button(this, "Re-detect layer") { runDetection(newLayer = false) }))
        col.addView(actions)
        val actions2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        applyBtn = half(Ui.button(this, "Apply brush edits", true) { commitThen { ensureEditSession() } }) as TextView
        discardBtn = half(Ui.button(this, "Discard edits") { editor.discardEdit(); ensureEditSession(); refreshSubjectButtons() }) as TextView
        actions2.addView(applyBtn); actions2.addView(discardBtn)
        col.addView(actions2)

        val adv = advancedBox(col)
        adv.addView(Ui.section(this, "View"))
        val view = Ui.card(this)
        val zoomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        zoomLabel = Ui.text(this, "Zoom 1.0×", 13f, Ui.TEXT)
        zoomRow.addView(zoomLabel, LinearLayout.LayoutParams(0, -2, 1f))
        zoomRow.addView(Ui.button(this, "−") { editor.zoomBy(1f / 1.6f) }, LinearLayout.LayoutParams(dp(52), -2).apply { setMargins(0, 0, dp(6), 0) })
        zoomRow.addView(Ui.button(this, "+") { editor.zoomBy(1.6f) }, LinearLayout.LayoutParams(dp(52), -2).apply { setMargins(0, 0, dp(6), 0) })
        zoomRow.addView(Ui.button(this, "Fit") { editor.resetZoom() }, LinearLayout.LayoutParams(dp(64), -2))
        view.addView(zoomRow)
        view.addView(Ui.text(this, "Pinch to zoom up to 12×, two fingers to pan. Zooming in makes the brush finer, so edges can be done pixel by pixel.", 11.5f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, 0) })
        adv.addView(view)
        cutoutSwitch = Ui.SwitchRow(this, "Show the selected layer in colour", "Helps to check what a layer contains") { on ->
            editor.showCutout = on; editor.invalidate()
        }
        adv.addView(cutoutSwitch)
        adv.addView(Ui.button(this, "Clear mark") { editor.clearMarks() }, wide())
        refreshSubjectButtons()
        return col
    }

    private fun updateSubjectUi() {
        for ((t, chip) in toolChips) chip.setOn(t == subjectTool)
        subjectHint.text = when (subjectTool) {
            Tool.MARK -> "Paint roughly over the part you want, then tap “New layer from mark”. The mark only tells the detector where to look."
            Tool.REFINE_ADD -> "Paint to ADD to the selected layer (or build a new layer by hand). Zoom in for fine edges."
            Tool.REFINE_ERASE -> "Paint to CUT AWAY from the selected layer. Zoom in for fine edges."
            Tool.MARK_ERASE -> "Rub over the green mark to remove it."
            else -> "Drag to pan, pinch to zoom. Nothing is changed in this mode."
        }
        refreshSubjectButtons()
    }

    private fun refreshSubjectButtons() {
        if (!::applyBtn.isInitialized) return
        val dirty = editor.editDirty
        applyBtn.visibility = if (dirty) View.VISIBLE else View.GONE
        discardBtn.visibility = if (dirty) View.VISIBLE else View.GONE
        refreshUndoButtons()
    }

    private fun isRefine(t: Tool) = t == Tool.REFINE_ADD || t == Tool.REFINE_ERASE

    private fun selectSubjectTool(t: Tool) {
        val leaving = isRefine(subjectTool) && !isRefine(t)
        val go = {
            subjectTool = t
            editor.tool = t
            if (isRefine(t)) ensureEditSession()
            updateSubjectUi()
        }
        if (leaving) commitThen(go) else go()
    }

    /** Refine tools edit a copy of the selected layer as it was saved (sharp edge), or an empty one for a new layer. */
    private fun ensureEditSession() {
        if (tab != Tab.SUBJECT || !isRefine(subjectTool)) return
        if (editor.editMask != null && editor.editTargetId == selectedId) return
        editLoadJob?.cancel()                                  // a slower earlier load must not land after this one
        val id = selectedId
        if (id == null) { editor.beginEdit(null, null); return }
        val layer = scene?.state?.layers?.firstOrNull { it.id == id } ?: return
        editLoadJob = lifecycleScope.launch {
            var raw: Bitmap? = null
            try {
                raw = withContext(Dispatchers.IO) { LayerStore.loadRaw(this@WallpaperSetupActivity, id) }
                // Only start editing if the person is still looking at this layer with a brush tool.
                if (raw != null && selectedId == id && tab == Tab.SUBJECT && isRefine(subjectTool)) {
                    editor.beginEdit(StackItem.Subject(raw, layer.x, layer.y), id)
                }
            } finally {
                raw?.recycle()
            }
        }
    }

    /** Applies pending brush edits (if any), reloads, then continues. */
    private fun commitThen(next: () -> Unit) {
        if (!editor.editDirty) { next(); return }
        val edit = editor.exportEdit()
        val bg = scene?.bg
        if (edit == null || bg == null) { editor.discardEdit(); next(); return }
        if (busy) { setStatus("One moment, still working…"); return }
        busy = true
        recordUndo("layers")
        pinScene()
        setStatus("Applying brush edits…")
        lifecycleScope.launch {
            val r = try { applyEditedMask(this@WallpaperSetupActivity, bg, edit) } finally { unpinScene(); busy = false }
            busy = false
            editor.discardEdit()
            when (r) {
                is ImportResult.Failed -> setStatus(r.message)
                is ImportResult.Ok -> { selectedId = r.layerId; setStatus("Brush edits applied.") }
            }
            loadScene(false)
            next()
        }
    }

    private fun selectLayer(id: String?) {
        commitThen {
            selectedId = id
            editor.highlight = id?.let { scene?.subject(it) }
            editor.discardEdit()
            ensureEditSession()
            rebuildLayers()
            editor.invalidate()
        }
    }

    /** New layer from the marked area, or re-detect the selected layer (with the new mark, or the one saved with it). */
    private fun runDetection(newLayer: Boolean) {
        if (editor.bg == null) { setStatus("Choose a photo first."); return }
        if (busy) return
        val targetId = if (newLayer) null else selectedId
        if (!newLayer && targetId == null) { setStatus("Select a subject layer first, or use “New layer from mark”."); return }
        val marked = editor.hasMarks
        if (newLayer && !marked) { setStatus("Use Mark area and paint roughly over the part you want first."); return }
        busy = true
        recordUndo("layers")
        setStatus("Detecting…")
        val marks = if (marked) editor.marks?.copy(Bitmap.Config.ARGB_8888, false) else null
        lifecycleScope.launch {
            val r = detectSubject(this@WallpaperSetupActivity, marks, tolerance, preferAi, targetId)
            marks?.recycle()
            busy = false
            when (r) {
                is ImportResult.Failed -> setStatus(r.message)
                is ImportResult.Ok -> {
                    selectedId = r.layerId
                    setStatus(describe(r))
                    editor.clearMarks()
                    editor.discardEdit()
                    loadScene(false)
                    ensureEditSession()
                }
            }
        }
    }

    private fun autoDetect() {
        if (editor.bg == null) { setStatus("Choose a photo first."); return }
        if (busy) return
        busy = true
        recordUndo("layers")
        setStatus("Detecting…")
        lifecycleScope.launch {
            val r = detectSubject(this@WallpaperSetupActivity, null, tolerance, preferAi, null)
            busy = false
            when (r) {
                is ImportResult.Failed -> setStatus(r.message)
                is ImportResult.Ok -> { selectedId = r.layerId; setStatus(describe(r)); loadScene(false) }
            }
        }
    }

    // ======================================================================== CLOCK tab
    private fun buildClockTab(): View {
        val col = column()
        col.addView(Ui.title(this, "Clock"))
        col.addView(Ui.button(this, "Remix: a random look") {
            updateSettings(RemixOps.remix(editor.settings, java.util.Random()))
            setStatus("Remixed. Undo brings the old look back.")
        })

        col.addView(Ui.section(this, "Digital"))
        val digital = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val analog = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (st in ClockStyles.all) {
            val card = StyleCard(this, st, { editor.settings }, editor.renderer)
            card.setOnClickListener { Ui.haptic(card); updateSettings(ClockStyles.apply(editor.settings, st)) }
            styleCards.add(card)
            (if (st.analog == null) digital else analog).addView(card, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(8), 0) })
        }
        col.addView(hrow(digital))
        col.addView(Ui.section(this, "Analog"))
        col.addView(hrow(analog))

        col.addView(Ui.section(this, "Number format"))
        val nums = chipRow()
        for (n in Numerals.values()) {
            val chip = Ui.Chip(this, n.label) {
                // Pick a bundled font that has the glyphs for this script (Arabic, Devanagari, Malayalam, Roman ...).
                updateSettings(editor.settings.copy(numerals = n, font = n.suggestedFont ?: editor.settings.font))
            }
            numeralChips[n] = chip
            nums.addView(chip, Ui.chipRowParams(this))
        }
        col.addView(hrow(nums))

        col.addView(Ui.section(this, "Date format"))
        val dates = chipRow()
        for (o in DateFormats.all) {
            val chip = Ui.Chip(this, o.label) { updateSettings(editor.settings.copy(dateFormat = o.id)) }
            dateChips[o.id] = chip
            dates.addView(chip, Ui.chipRowParams(this))
        }
        col.addView(hrow(dates))

        col.addView(Ui.section(this, "Font and size"))
        val font = Ui.card(this)
        wholeFontBtn = Ui.button(this, "") { showFontPicker(inherit = false) { k -> if (k != null) updateSettings(editor.settings.copy(font = k)) } }
        font.addView(wholeFontBtn)
        sizeSlider = Ui.Slider(this, "Size", 0.03f, 0.4f, { "${(it / 0.12f * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.copy(size = v)) }.snapTo(0.12f)
        font.addView(sizeSlider.view)
        col.addView(font)

        col.addView(Ui.section(this, "Drag on the preview to"))
        val modes = chipRow()
        for ((t, label) in listOf(Tool.CLOCK to "Move the whole clock", Tool.PART to "Move one element")) {
            val chip = Ui.Chip(this, label) { clockMode = t; editor.tool = t; syncClock() }
            modeChips[t] = chip
            modes.addView(chip, Ui.chipRowParams(this))
        }
        col.addView(hrow(modes))

        col.addView(Ui.section(this, "Element"))
        partChipRow = chipRow()
        col.addView(hrow(partChipRow))
        val show = Ui.card(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) }
        partShow = Ui.SwitchRow(this, "Show in the wallpaper", "Hide it without losing its settings") { on ->
            updateSettings(editor.settings.withPart(part) { it.copy(visible = on) }); rebuildLayers()
        }
        show.addView(partShow)
        captionEdit = EditText(this).apply {
            hint = "Caption text"
            setHintTextColor(Ui.TEXT2); setTextColor(Ui.TEXT); setSingleLine()
            background = Ui.round(context, Ui.SURFACE3, 12f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!syncing && part.isCaption) updateSettings(editor.settings.withCaptionText(part, s?.toString() ?: ""))
                }
            })
        }
        show.addView(captionEdit, wide())
        val capRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addCaptionBtn = half(Ui.button(this, "+ Add caption") { addCaption() }) as TextView
        removeCaptionBtn = half(Ui.button(this, "Remove this caption") { removeCaption() }) as TextView
        capRow.addView(addCaptionBtn); capRow.addView(removeCaptionBtn)
        show.addView(capRow)
        col.addView(show)

        val adv = advancedBox(col)
        adv.addView(Ui.section(this, "Whole clock"))
        val whole = Ui.card(this)
        sxSlider = Ui.Slider(this, "Stretch width", 0.3f, 3f, { "${(it * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.copy(stretchX = v)) }.snapTo(1f)
        sySlider = Ui.Slider(this, "Stretch height", 0.3f, 3f, { "${(it * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.copy(stretchY = v)) }.snapTo(1f)
        spacingSlider = Ui.Slider(this, "Letter spacing", -0.1f, 0.5f, { "${(it * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.copy(spacing = v)) }.snapTo(0f)
        whole.addView(sxSlider.view); whole.addView(sySlider.view); whole.addView(spacingSlider.view)
        whole.addView(Ui.button(this, "Add your own font…") {
            pickFont.launch(arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"))
        }, wide())
        whole.addView(Ui.button(this, "Reset position and size") {
            updateSettings(editor.settings.copy(x = 0.5f, y = 0.26f, size = 0.12f, rotation = 0f))
        }, wide())
        adv.addView(whole)

        adv.addView(Ui.section(this, "Element details"))
        val el = Ui.card(this)
        partFontBtn = Ui.button(this, "") { showFontPicker(inherit = true) { k -> updateSettings(editor.settings.withPart(part) { it.copy(font = k) }) } }
        el.addView(Ui.text(this, "Font", 12.5f, Ui.TEXT))
        el.addView(partFontBtn, wide())
        partScale = Ui.Slider(this, "Size", 0.2f, 4f, { "${(it * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.withPart(part) { it.copy(scale = v) }) }.snapTo(1f)
        partDx = Ui.Slider(this, "Move left / right", -3f, 3f, { "${(it * 100f).roundToInt()}" }) { v -> updateSettings(editor.settings.withPart(part) { it.copy(dx = v) }) }.snapTo(0f)
        partDy = Ui.Slider(this, "Move up / down", -3f, 3f, { "${(it * 100f).roundToInt()}" }) { v -> updateSettings(editor.settings.withPart(part) { it.copy(dy = v) }) }.snapTo(0f)
        partRot = Ui.Slider(this, "Rotate", -180f, 180f, { "${it.roundToInt()}°" }) { v -> updateSettings(editor.settings.withPart(part) { it.copy(rot = v) }) }.snapTo(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f)
        partSpacing = Ui.Slider(this, "Letter spacing", -0.1f, 0.6f, { "${(it * 100f).roundToInt()}%" }) { v -> updateSettings(editor.settings.withPart(part) { it.copy(spacing = v) }) }.snapTo(0f)
        el.addView(partScale.view); el.addView(partDx.view); el.addView(partDy.view); el.addView(partRot.view); el.addView(partSpacing.view)
        partOutline = Ui.SwitchRow(this, "Outline only") { on -> updateSettings(editor.settings.withPart(part) { it.copy(outline = on) }) }
        el.addView(partOutline)
        el.addView(Ui.button(this, "Reset this element") {
            updateSettings(editor.settings.withPart(part) { it.copy(font = null, scale = 1f, dx = 0f, dy = 0f, rot = 0f, spacing = 0f) })
        }, wide())
        adv.addView(el)
        return col
    }

    private fun partLabel(p: ClockPart, analog: Boolean): String = when {
        analog && p == ClockPart.HOUR -> "Hour hand"
        analog && p == ClockPart.MINUTE -> "Minute hand"
        p.isCaption -> if (editor.settings.captionCount > 1) "Caption ${p.captionIndex + 1}" else "Caption"
        else -> p.label
    }

    /** The element and layer rows change when the style changes or a caption is added or removed. */
    private fun chipKey(s: ClockSettings) = s.style + "#" + s.captionCount

    private fun addCaption() {
        val s = editor.settings.addCaption()
        val p = ClockPart.caption(s.captionCount - 1)
        if (s.captionCount == editor.settings.captionCount || p == null) { setStatus("A clock can have up to $MAX_CAPTIONS captions."); return }
        part = p; target = p; editor.selectedPart = p
        updateSettings(s)
        setStatus("Caption added. Type its words above, then drag it on the preview.")
    }

    private fun removeCaption() {
        if (!part.isCaption || editor.settings.captionCount <= 1) return
        val s = editor.settings.removeCaption(part)
        part = ClockPart.CAPTION
        if (target != null) target = part
        editor.selectedPart = part
        updateSettings(s)
        setStatus("Caption removed.")
    }

    /** The element and colour-target chips only list the parts the current style really has. */
    private fun rebuildPartChips() {
        val st = ClockStyles.byId(editor.settings.style)
        chipsForStyle = chipKey(editor.settings)
        val analog = st.analog != null
        val parts = st.partsFor(editor.settings)
        if (part !in parts) { part = ClockPart.HOUR; editor.selectedPart = part }
        if (target != null && target !in parts) target = null
        partChipRow.removeAllViews(); partChips.clear()
        targetChipRow.removeAllViews(); targetChips.clear()
        val all = Ui.Chip(this, "All") { target = null; syncColour() }
        targetChips[null] = all
        targetChipRow.addView(all, Ui.chipRowParams(this))
        for (p in parts) {
            val chip = Ui.Chip(this, partLabel(p, analog)) { selectPart(p) }
            partChips[p] = chip
            partChipRow.addView(chip, Ui.chipRowParams(this))
            val tc = Ui.Chip(this, partLabel(p, analog)) { target = p; part = p; editor.selectedPart = p; syncClock(); syncColour() }
            targetChips[p] = tc
            targetChipRow.addView(tc, Ui.chipRowParams(this))
        }
    }

    private fun selectPart(p: ClockPart) {
        part = p
        target = p
        editor.selectedPart = p
        syncClock(); syncColour()
    }

    private fun fontLabel(key: String?): String =
        if (key == null) "Same as clock" else FontStore.options(this).firstOrNull { it.first == key }?.second ?: key.substringAfter(':')

    /** A row in the font list: a heading (key = HEADER) or a font. */
    private class FontRow(val key: String?, val label: String, val group: String?, val header: Boolean)

    private fun showFontPicker(inherit: Boolean, onPick: (String?) -> Unit) {
        val rows = ArrayList<FontRow>()
        if (inherit) rows.add(FontRow(null, "Same as clock", null, false))
        for ((group, fonts) in FontStore.grouped(this)) {
            rows.add(FontRow(null, group, null, true))
            for ((k, l) in fonts) rows.add(FontRow(k, l, group, false))
        }
        val adapter = object : ArrayAdapter<FontRow>(this, android.R.layout.simple_list_item_1, rows) {
            override fun isEnabled(position: Int) = !rows[position].header
            override fun areAllItemsEnabled() = false
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                val r = rows[position]
                if (r.header) {
                    v.text = r.label.uppercase()
                    v.textSize = 11f
                    v.typeface = Typeface.DEFAULT_BOLD
                    v.setTextColor(Ui.TEXT2)
                    v.setPadding(dp(16), dp(14), dp(16), dp(2))
                } else {
                    val sample = r.group?.let { FontStore.sample(it) }
                    // Arabic, Malayalam and Roman fonts show a sample in their own script, so you can judge their numbers.
                    v.text = if (sample != null && r.group != FontStore.GROUP_ROMAN) "${r.label}    $sample" else r.label
                    v.textSize = 20f
                    v.typeface = if (r.key != null) FontStore.typeface(context, r.key) else Typeface.DEFAULT
                    v.setTextColor(Ui.TEXT)
                    v.setPadding(dp(16), dp(10), dp(16), dp(10))
                }
                return v
            }
        }
        AlertDialog.Builder(this).setTitle("Choose a font").setAdapter(adapter) { d, which ->
            val r = rows[which]
            if (!r.header) { onPick(r.key); d.dismiss() }
        }.show()
    }

    // ---------- Undo / Redo ----------
    /** Call BEFORE a change. Quick successive changes of one kind (a slider drag) count as one step; picture changes are always a step. */
    private fun recordUndo(kind: String) {
        if (!::undoStore.isInitialized || !::shadowSettings.isInitialized) return
        undoStore.record(kind, shadowSettings.toJson(), WallpaperStore.fitToString(shadowFit), System.currentTimeMillis())
        refreshUndoButtons()
    }

    private fun refreshUndoButtons() {
        if (!::undoBtn.isInitialized || !::undoStore.isInitialized || !::editor.isInitialized) return
        undoBtn.alpha = if (undoStore.canUndo || editor.canUndoStroke) 1f else 0.35f
        redoBtn.alpha = if (undoStore.canRedo || editor.canRedoStroke) 1f else 0.35f
    }

    /** Forget the history (a different project was opened or started). */
    private fun resetUndo() {
        if (!::undoStore.isInitialized) return
        undoStore.clear()
        shadowSettings = editor.settings
        shadowFit = editor.fit
        refreshUndoButtons()
    }

    private fun stepHistory(redo: Boolean) {
        if (busy) { setStatus("Please wait: another task is still running."); return }
        // Brush strokes that are not applied yet come first: Undo / Redo move ONE stroke at a time.
        if (!redo && editor.canUndoStroke) { editor.undoStroke(); refreshSubjectButtons(); refreshUndoButtons(); setStatus("Last brush stroke undone."); return }
        if (redo && editor.canRedoStroke) { editor.redoStroke(); refreshSubjectButtons(); refreshUndoButtons(); setStatus("Brush stroke redone."); return }
        if (editor.editDirty && !redo) {                        // strokes that could not be saved for Undo (very low memory): throw them all away
            editor.discardEdit()
            refreshSubjectButtons(); refreshUndoButtons()
            setStatus("Brush strokes discarded.")
            return
        }
        val json = editor.settings.toJson()
        val fit = WallpaperStore.fitToString(editor.fit)
        val snap = (if (redo) undoStore.redo(json, fit) else undoStore.undo(json, fit))
        if (snap == null) { setStatus(if (redo) "Nothing to redo." else "Nothing to undo."); refreshUndoButtons(); return }
        busy = true
        lifecycleScope.launch {
            try {
                val filesChanged = withContext(Dispatchers.IO) { undoStore.restoreFiles(snap) }
                val s = ClockSettings.fromJson(snap.settingsJson)
                val f = WallpaperStore.parseFit(snap.fit)
                editor.settings = s; editor.fit = f
                WallpaperStore.save(this@WallpaperSetupActivity, s)
                WallpaperStore.saveFit(this@WallpaperSetupActivity, f)
                shadowSettings = s; shadowFit = f
                if (filesChanged) {
                    editor.discardEdit()
                    val keep = selectedId
                    loadScene(false)
                    if (keep != null && scene?.state?.layers?.none { it.id == keep } != false) selectedId = null
                }
                for (c in styleCards) c.invalidate()
                editor.invalidate()
                syncClock(); syncColour(); rebuildLayers()
                setStatus(if (redo) "Redone." else "Undone.")
            } finally {
                undoStore.release(snap)
                busy = false
                refreshUndoButtons()
            }
        }
    }

    private fun updateSettings(s: ClockSettings) {
        val styleChanged = s.style != editor.settings.style || s.captionCount != editor.settings.captionCount
        if (s != editor.settings) { recordUndo("settings"); shadowSettings = s }
        editor.settings = s
        WallpaperStore.save(this, s)
        editor.invalidate()
        for (c in styleCards) c.invalidate()
        syncClock(); syncColour()
        if (styleChanged) rebuildLayers()
    }

    /** Puts the clock controls back in line with the current settings. */
    private fun syncClock() {
        if (!::captionEdit.isInitialized || !::targetChipRow.isInitialized) return
        val s = editor.settings
        if (chipKey(s) != chipsForStyle) rebuildPartChips()
        val ps = s.part(part)
        syncing = true
        wholeFontBtn.text = "Font:  " + fontLabel(s.font)
        sizeSlider.set(s.size); sxSlider.set(s.stretchX); sySlider.set(s.stretchY); spacingSlider.set(s.spacing)
        for ((p, chip) in partChips) chip.setOn(p == part)
        partShow.set(ps.visible)
        partFontBtn.text = fontLabel(ps.font)
        partScale.set(ps.scale); partDx.set(ps.dx); partDy.set(ps.dy); partRot.set(ps.rot); partSpacing.set(ps.spacing)
        partOutline.set(ps.outline)
        val isCaption = part.isCaption
        val words = s.captionText(part)
        if (isCaption && captionEdit.text.toString() != words) captionEdit.setText(words)
        captionEdit.visibility = if (isCaption) View.VISIBLE else View.GONE
        addCaptionBtn.visibility = if (s.captionCount < MAX_CAPTIONS) View.VISIBLE else View.GONE
        removeCaptionBtn.visibility = if (isCaption && s.captionCount > 1) View.VISIBLE else View.GONE
        for ((n, chip) in numeralChips) chip.setOn(n == s.numerals)
        for ((id, chip) in dateChips) chip.setOn(id == s.dateFormat)
        if (::plainSwitch.isInitialized) plainSwitch.set(s.plainBackground)
        for ((t, chip) in modeChips) chip.setOn(t == clockMode)
        for (c in styleCards) { c.chosen = c.style.id == s.style; c.invalidate() }
        syncing = false
    }

    // ======================================================================== COLOUR tab
    private fun buildColourTab(): View {
        val col = column()
        col.addView(Ui.title(this, "Colour"))

        col.addView(Ui.section(this, "Applies to"))
        targetChipRow = chipRow()
        col.addView(hrow(targetChipRow))

        val card = Ui.card(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10) }
        // Gradient and Blast use a second colour: these two chips (shown only then) choose which colour the controls below edit.
        slotRow = chipRow().apply { setPadding(0, 0, 0, dp(10)); visibility = View.GONE }
        mainSlotChip = Ui.Chip(this, "Main colour") { editSecond = false; syncColour() }
        secondSlotChip = Ui.Chip(this, "Second colour") { editSecond = true; syncColour() }
        slotRow.addView(mainSlotChip, Ui.chipRowParams(this)); slotRow.addView(secondSlotChip, Ui.chipRowParams(this))
        card.addView(slotRow)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        swatchView = View(this)
        top.addView(swatchView, LinearLayout.LayoutParams(dp(48), dp(48)))
        hexText = Ui.text(this, "", 15f, Ui.TEXT, true, 0.04f).apply { setPadding(dp(14), 0, 0, 0) }
        top.addView(hexText, LinearLayout.LayoutParams(0, -2, 1f))
        pickBtn = Ui.button(this, "Pick from photo") { toggleEyedropper() }
        top.addView(pickBtn)
        card.addView(top)
        hueS = Ui.Slider(this, "Hue", 0f, 360f, { "${it.roundToInt()}°" }) { v -> onHue(v) }.snapTo(0f, 60f, 120f, 180f, 240f, 300f, 360f)
        hueS.gradientTrack(intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED))
        lightS = Ui.Slider(this, "Lightness", 0f, 1f, { "${(it * 100f).roundToInt()}%" }) { v -> setHsl(l = v) }.snapTo(0f, 0.5f, 1f)
        card.addView(Ui.space(this, 6))
        card.addView(hueS.view); card.addView(lightS.view)
        col.addView(card)

        col.addView(Ui.section(this, "Effect"))
        val effects = chipRow()
        for (e in Effect.values()) {
            val chip = Ui.Chip(this, e.label) { applyToTarget { it.copy(effect = e) }; if (!e.usesSecond) editSecond = false; syncColour() }
            effectChips[e] = chip
            effects.addView(chip, Ui.chipRowParams(this))
        }
        col.addView(hrow(effects))
        val fxCard = Ui.card(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) }
        strengthS = Ui.Slider(this, "Effect strength", 0f, 1f, { "${(it * 100f).roundToInt()}%" }) { v -> applyToTarget { it.copy(strength = v) } }.snapTo(0f, 0.5f, 1f)
        fxCard.addView(strengthS.view)
        fxCard.addView(Ui.text(this, "Solid keeps the plain colour. Metallic, Pearl and Liquid add shine; Fluorescent and Blast glow, so they look best on dark photos.", 11.5f, Ui.TEXT2).apply { setPadding(0, dp(4), 0, 0) })
        col.addView(fxCard)

        col.addView(Ui.section(this, "From your photo"))
        paletteRow = chipRow()
        col.addView(hrow(paletteRow))

        val adv = advancedBox(col)
        satS = Ui.Slider(this, "Saturation", 0f, 1f, { "${(it * 100f).roundToInt()}%" }) { v -> setHsl(s = v) }.snapTo(0f, 0.5f, 1f)
        opacityS = Ui.Slider(this, "Opacity", 10f, 100f, { "${it.roundToInt()}%" }) { v ->
            val a = (v / 100f * 255f).roundToInt().coerceIn(0, 255)
            applyToTarget { it.copy(color = (it.color and 0x00FFFFFF) or (a shl 24)) }
        }.snapTo(50f, 100f)
        val fine = Ui.card(this)
        fine.addView(satS.view); fine.addView(opacityS.view)
        adv.addView(Ui.section(this, "Fine tuning"))
        adv.addView(fine)
        adv.addView(Ui.section(this, "Presets"))
        val presets = chipRow()
        val colours = intArrayOf(Color.WHITE, Color.BLACK, 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF34C759.toInt(),
            0xFF00C7BE.toInt(), 0xFF0A84FF.toInt(), 0xFFAF52DE.toInt(), 0xFFFF2D92.toInt(), 0xFFD7D7D7.toInt(), 0xFF8E8E93.toInt())
        for (c in colours) presets.addView(dot(c), LinearLayout.LayoutParams(dp(38), dp(38)).apply { setMargins(0, 0, dp(8), 0) })
        adv.addView(hrow(presets))
        colourReady = true
        return col
    }

    private fun dot(c: Int) = View(this).apply {
        background = Ui.round(this@WallpaperSetupActivity, c, 19f, 0x44FFFFFF, 1f)
        setOnClickListener { Ui.haptic(this); setRgb(c) }
        Ui.press(this)
    }

    private fun rebuildPalette() {
        if (!::paletteRow.isInitialized) return
        paletteRow.removeAllViews()
        if (palette.isEmpty()) {
            paletteRow.addView(Ui.text(this, "Choose a photo to see its colours here.", 12f, Ui.TEXT2))
            return
        }
        for (c in palette) paletteRow.addView(dot(c), LinearLayout.LayoutParams(dp(38), dp(38)).apply { setMargins(0, 0, dp(8), 0) })
    }

    /** The element the colour controls are showing: the chosen one, or (for "All") the selected element. */
    private fun refPart(): PartStyle = editor.settings.part(target ?: part.let { if (it in ClockStyles.byId(editor.settings.style).partsFor(editor.settings)) it else ClockPart.HOUR })

    private fun refColour(): Int = refPart().let { if (editSecond && it.effect.usesSecond) it.color2 else it.color }

    private fun applyToTarget(f: (PartStyle) -> PartStyle) {
        var s = editor.settings
        val parts = ClockStyles.byId(s.style).partsFor(s)
        for (p in ClockPart.values()) if ((target == null && p in parts) || target == p) s = s.withPart(p, f)
        updateSettings(s)
    }

    private fun setRgb(rgb: Int) {
        val second = editSecond && refPart().effect.usesSecond
        applyToTarget {
            if (second) it.copy(color2 = Color.argb(255, Color.red(rgb), Color.green(rgb), Color.blue(rgb)))
            else it.copy(color = Color.argb(Color.alpha(it.color), Color.red(rgb), Color.green(rgb), Color.blue(rgb)))
        }
    }

    private fun hsl(color: Int): FloatArray { val a = FloatArray(3); ColorUtils.colorToHSL(color, a); return a }

    private fun onHue(h: Float) {
        val a = hsl(refColour())
        if (a[1] < 0.05f) a[1] = 0.85f                       // a grey has no hue to move: make it colourful first
        if (a[2] < 0.08f || a[2] > 0.92f) a[2] = 0.5f
        setHsl(h = h, s = a[1], l = a[2])
    }

    private fun setHsl(h: Float? = null, s: Float? = null, l: Float? = null) {
        val a = hsl(refColour())
        setRgb(ColorUtils.HSLToColor(floatArrayOf(h ?: a[0], s ?: a[1], l ?: a[2])))
    }

    private fun syncColour() {
        if (!colourReady || !::targetChipRow.isInitialized) return
        val c = refColour()
        val a = hsl(c)
        syncing = true
        hueS.set(a[0]); satS.set(a[1]); lightS.set(a[2]); opacityS.set(Color.alpha(c) / 255f * 100f)
        satS.gradientTrack(intArrayOf(ColorUtils.HSLToColor(floatArrayOf(a[0], 0f, a[2])), ColorUtils.HSLToColor(floatArrayOf(a[0], 1f, a[2]))))
        lightS.gradientTrack(intArrayOf(Color.BLACK, ColorUtils.HSLToColor(floatArrayOf(a[0], a[1], 0.5f)), Color.WHITE))
        swatchView.background = Ui.round(this, c or 0xFF000000.toInt(), 14f, 0x55FFFFFF, 1.5f)
        hexText.text = "#%06X".format(c and 0xFFFFFF)
        for ((p, chip) in targetChips) chip.setOn(p == target)
        val ps = refPart()
        for ((e, chip) in effectChips) chip.setOn(e == ps.effect)
        strengthS.view.visibility = if (ps.effect.usesStrength) View.VISIBLE else View.GONE
        strengthS.set(ps.strength)
        if (!ps.effect.usesSecond) editSecond = false
        slotRow.visibility = if (ps.effect.usesSecond) View.VISIBLE else View.GONE
        mainSlotChip.setOn(!editSecond); secondSlotChip.setOn(editSecond)
        syncing = false
    }

    /** Tap, then touch the photo to take a colour from it (a magnifier shows the exact pixel). */
    private fun toggleEyedropper() {
        if (editor.tool == Tool.PICK) { stopEyedropper(); return }
        if (editor.bg == null) { setStatus("Choose a photo first."); return }
        returnTool = editor.tool
        editor.tool = Tool.PICK
        pickBtn.text = "Cancel"
        setStatus("Touch the photo to pick a colour. Pinch to zoom for a precise pixel.")
        editor.onPicked = { colour, final ->
            setRgb(colour)
            if (final) { stopEyedropper(); setStatus("Colour picked.") }
        }
    }

    private fun stopEyedropper() {
        editor.tool = returnTool ?: Tool.VIEW
        returnTool = null
        editor.onPicked = null
        pickBtn.text = "Pick from photo"
    }

    // ======================================================================== LAYERS tab
    private fun buildLayersTab(): View {
        val col = column()
        col.addView(Ui.title(this, "Layers"))
        col.addView(Ui.text(this, "Front is at the top. Hide anything you don't want in the final wallpaper; hidden items keep all their settings.", 12.5f, Ui.TEXT2))
        layersBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        col.addView(layersBox)
        col.addView(Ui.button(this, "Merge subject layers…") { commitThen { showMergeDialog() } }, wide())
        return col
    }

    private fun rebuildLayers() {
        if (!::layersBox.isInitialized) return
        val st = scene?.state ?: return
        val style = ClockStyles.byId(editor.settings.style)
        val analog = style.analog != null
        val activeParts = style.partsFor(editor.settings)
        val unused = ClockPart.values().filter { it !in activeParts }.map { it.id }.toSet()      // no row, so a move steps over them

        layersBox.removeAllViews()
        for (id in st.order.reversed()) {
            val p = ClockPart.fromId(id)
            if (p != null && p !in activeParts) continue              // a digital clock has no dial row
            val layer = st.layers.firstOrNull { it.id == id }
            if (p == null && layer == null) continue
            val shown = if (p != null) editor.settings.part(p).visible else layer!!.visible
            val selected = id == selectedId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.round(context, Ui.SURFACE2, 16f, if (selected) Ui.ACCENT else Ui.STROKE, if (selected) 1.4f else 1f)
                setPadding(dp(14), dp(6), dp(6), dp(6))
                alpha = if (shown) 1f else 0.5f
            }
            val name = Ui.text(this, if (p != null) "Clock · ${partLabel(p, analog)}" else layer!!.name, 14f, Ui.TEXT, true)
            if (p == null) name.setOnClickListener { selectLayer(id); showTab(Tab.SUBJECT) }
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            val vis = Ui.Chip(this, if (shown) "Shown" else "Hidden") {
                if (p != null) { updateSettings(editor.settings.withPart(p) { it.copy(visible = !shown) }); rebuildLayers() }
                else mutate { LayerStore.setVisible(this@WallpaperSetupActivity, id, !shown) }
            }
            vis.setOn(shown)
            row.addView(vis, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(2), 0) })
            row.addView(arrow("▲") { mutate { LayerStore.move(this@WallpaperSetupActivity, id, +1, unused) } })
            row.addView(arrow("▼") { mutate { LayerStore.move(this@WallpaperSetupActivity, id, -1, unused) } })
            if (p == null) row.addView(arrow("✎") { promptText("Rename layer", layer!!.name) { n -> mutate { LayerStore.rename(this@WallpaperSetupActivity, id, n) } } })
            if (p == null) row.addView(arrow("✕", Ui.DANGER) { confirmDelete(id, layer!!.name) })
            layersBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(7)) })
        }
        layersBox.addView(Ui.text(this, "Background · always at the back", 12f, Ui.TEXT2).apply { setPadding(dp(14), dp(6), 0, 0) })

        if (::layerChipRow.isInitialized) {
            layerChipRow.removeAllViews()
            for (l in st.layers) {
                val chip = Ui.Chip(this, l.name) { selectLayer(l.id) }
                chip.setOn(l.id == selectedId)
                layerChipRow.addView(chip, Ui.chipRowParams(this))
            }
            val newChip = Ui.Chip(this, "+ New by hand") { selectLayer(null) }
            newChip.setOn(selectedId == null)
            layerChipRow.addView(newChip, Ui.chipRowParams(this))
        }
        if (::featherSlider.isInitialized) featherSlider.set(st.layers.firstOrNull { it.id == selectedId }?.feather ?: 0.12f)
    }

    private fun arrow(glyph: String, color: Int = Ui.TEXT2, action: () -> Unit) = Ui.text(this, glyph, 17f, color).apply {
        setPadding(dp(11), dp(8), dp(11), dp(8))
        setOnClickListener { Ui.haptic(this); action() }
        Ui.press(this)
    }

    private fun showMergeDialog() {
        val layers = scene?.state?.layers ?: return
        if (layers.size < 2) { setStatus("You need at least two subject layers to merge."); return }
        val checked = BooleanArray(layers.size)
        AlertDialog.Builder(this)
            .setTitle("Merge which layers?")
            .setMultiChoiceItems(layers.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Merge") { _, _ ->
                val ids = layers.filterIndexed { i, _ -> checked[i] }.map { it.id }
                if (ids.size < 2) { setStatus("Pick at least two layers to merge."); return@setPositiveButton }
                lifecycleScope.launch {
                    val newId = withContext(Dispatchers.IO) { LayerStore.merge(this@WallpaperSetupActivity, ids) }
                    editor.discardEdit()
                    if (newId == null) setStatus("Couldn't merge those layers.") else { selectedId = newId; setStatus("Merged ${ids.size} layers into one.") }
                    loadScene(false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDelete(id: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle("Delete $name?")
            .setMessage("This removes the layer for good. To keep it but leave it out of the wallpaper, hide it instead.")
            .setPositiveButton("Delete") { _, _ -> mutate { LayerStore.remove(this@WallpaperSetupActivity, id) } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ======================================================================== Library and Settings
    private fun overlay(v: View) {
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.alpha = 0f
        v.translationY = dp(24).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    private fun closeOverlay(v: View?) {
        if (v == null) return
        v.animate().alpha(0f).setDuration(160).withEndAction { root.removeView(v) }.start()
    }

    private fun hasWork() = scene?.bg != null

    // ---------- updates and the GitHub star ----------
    private fun currentVersion(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "0" } catch (e: Exception) { "0" }

    /** Opens a page of our GitHub repository in the browser. Does nothing useful until [AppLinks.GITHUB_REPO] is set. */
    private fun openGithub(url: String) {
        if (!AppLinks.configured) { toast("The GitHub address is not set yet. Edit GITHUB_REPO in AppLinks (UpdateOps.kt)."); return }
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: ActivityNotFoundException) { toast("No web browser found.") }
    }

    /** A check once a day (if allowed), then at most one polite question about starring the project. */
    private fun startupPrompts() {
        if (tutorial != null || !AppLinks.configured) return
        if (AppSettings.updateCheck(this) && UpdateOps.shouldCheck(AppSettings.lastUpdateCheck(this), System.currentTimeMillis())) {
            checkForUpdates(manual = false) { shown -> if (!shown) maybeAskForStar() }
        } else maybeAskForStar()
    }

    /** [onDone] is told whether a dialog was shown. */
    private fun checkForUpdates(manual: Boolean, onDone: (Boolean) -> Unit = {}) {
        if (!AppLinks.configured) { if (manual) toast("The GitHub address is not set yet. Edit GITHUB_REPO in AppLinks (UpdateOps.kt)."); onDone(false); return }
        if (manual) toast("Checking for updates…")
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { UpdateChecker.fetchLatest(AppLinks.GITHUB_REPO) }
            if (r !is UpdateChecker.Result.Failed) AppSettings.setLastUpdateCheck(this@WallpaperSetupActivity, System.currentTimeMillis())
            val current = currentVersion()
            when {
                r is UpdateChecker.Result.Found && UpdateOps.isNewer(r.latest.tag, current) &&
                    (manual || AppSettings.skippedVersion(this@WallpaperSetupActivity) != r.latest.tag) -> { showUpdateDialog(r.latest, current); onDone(true) }
                else -> {
                    if (manual) toast(when (r) {
                        is UpdateChecker.Result.Found -> "You have the latest version ($current)."
                        UpdateChecker.Result.NoReleases -> "No release has been published yet."
                        UpdateChecker.Result.Failed -> "Couldn't reach GitHub. Check your connection and try again."
                    })
                    onDone(false)
                }
            }
        }
    }

    private fun showUpdateDialog(l: UpdateChecker.Latest, current: String) {
        val notes = if (l.notes.isNotBlank()) "\n\n" + l.notes else ""
        AlertDialog.Builder(this).setTitle("Update available")
            .setMessage("$APP_NAME ${l.tag} is out (you have $current).$notes")
            .setPositiveButton("Download") { _, _ -> openGithub(l.url) }
            .setNegativeButton("Later", null)
            .setNeutralButton("Skip this version") { _, _ -> AppSettings.setSkippedVersion(this, l.tag) }
            .show()
    }

    /** GitHub has no star ratings; a star is the way to say thanks. Asked rarely, and never again if declined. */
    private fun maybeAskForStar() {
        val launches = AppSettings.launchCount(this)
        if (!UpdateOps.shouldAskForStar(launches, AppSettings.firstLaunch(this), System.currentTimeMillis(), AppSettings.starSnoozeUntil(this), AppSettings.starNever(this))) return
        AlertDialog.Builder(this).setTitle("Enjoying $APP_NAME?")
            .setMessage("GitHub has no star ratings, but a star helps other people find the project. It takes two taps.")
            .setPositiveButton("Open on GitHub") { _, _ -> AppSettings.setStarSnoozeUntil(this, Int.MAX_VALUE); openGithub(AppLinks.repoUrl()) }
            .setNegativeButton("Maybe later") { _, _ -> AppSettings.setStarSnoozeUntil(this, launches + 15) }
            .setNeutralButton("Don't ask again") { _, _ -> AppSettings.setStarNever(this, true) }
            .show()
    }

    // ---------- the guided tour ----------
    private fun startTutorial() {
        if (tutorial != null) return
        closeOverlay(library); library = null
        val t = TutorialOverlay(this, APP_NAME, targetFor = { tutorialTarget(it) }, prepare = { tutorialPrepare(it) }, onFinish = { finishTutorial() })
        tutorial = t
        root.addView(t, FrameLayout.LayoutParams(-1, -1))
    }

    private fun finishTutorial() {
        val t = tutorial ?: return
        tutorial = null
        AppSettings.setTutorialSeen(this, true)
        t.animate().alpha(0f).setDuration(180).withEndAction { root.removeView(t) }.start()
        setSheet(Sheet.values()[AppSettings.sheetStart(this).coerceIn(0, 2)])
        showTab(Tab.PHOTO)
        if (library == null) openLibrary()
    }

    /** Gets the screen ready for a step: the right tab, and the panel open enough to show its controls. */
    private fun tutorialPrepare(id: String) {
        val tab = when (id) {
            "photo", "align", "tolerance" -> Tab.PHOTO
            "subject", "tools", "softness" -> Tab.SUBJECT
            "clock", "styles", "font", "elements" -> Tab.CLOCK
            "colour", "effects", "strength", "snaps" -> Tab.COLOUR
            "layers" -> Tab.LAYERS
            else -> null
        }
        if (tab != null) {
            if (sheetState == Sheet.COLLAPSED) setSheet(Sheet.HALF)
            showTab(tab)
        }
    }

    private fun tutorialTarget(id: String): View? = when (id) {
        "preview" -> previewHolder
        "undo" -> undoBtn.parent as? View
        "logo" -> brandView
        "library" -> libraryBtn
        "set" -> setBtn
        "handle" -> handleView
        "tabs" -> tabButtons[Tab.PHOTO]?.parent as? View
        "photo" -> tabButtons[Tab.PHOTO]
        "align" -> alignBtn
        "tolerance" -> tolSlider.view
        "subject" -> tabButtons[Tab.SUBJECT]
        "tools" -> toolChips[Tool.MARK]?.parent as? View
        "softness" -> featherSlider.view
        "clock" -> tabButtons[Tab.CLOCK]
        "styles" -> styleCards.firstOrNull()?.parent as? View
        "font" -> wholeFontBtn
        "elements" -> partChipRow
        "colour" -> targetChipRow
        "effects" -> effectChips[Effect.SOLID]?.parent as? View
        "strength" -> strengthS.view
        "layers" -> tabButtons[Tab.LAYERS]
        "snaps" -> hueSnapTarget()
        "autosave" -> statusView
        else -> null
    }

    private fun hueSnapTarget(): View? = if (::hueS.isInitialized) hueS.view else null

    private fun openSettings() {
        if (settingsScreen != null) return
        val s = SettingsScreen(this,
            onClose = { closeOverlay(settingsScreen); settingsScreen = null },
            onChanged = { applySettingsToUi() },
            onTutorial = { closeOverlay(settingsScreen); settingsScreen = null; startTutorial() },
            onCheckUpdates = { checkForUpdates(manual = true) },
            onStar = { openGithub(AppLinks.repoUrl()) },
            onReport = { openGithub(AppLinks.issuesUrl()) },
            versionName = currentVersion(),
            onDeleteLibrary = {
                AlertDialog.Builder(this).setTitle("Delete every saved project?").setMessage("This cannot be undone.")
                    .setPositiveButton("Delete all") { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { ProjectStore.deleteAll(this@WallpaperSetupActivity) }
                            AppSettings.setCurrentProject(this@WallpaperSetupActivity, null)
                            setStatus("Library emptied.")
                        }
                    }.setNegativeButton("Cancel", null).show()
            })
        settingsScreen = s
        overlay(s)
    }

    /** Re-reads the Settings window's choices and applies them. */
    private fun applySettingsToUi() {
        applyFullscreen()
        editor.brushDp = AppSettings.brushDp(this)
        if (::brushSlider.isInitialized) brushSlider.set(editor.brushDp)
        tolerance = WallpaperStore.tolerance(this)
        preferAi = WallpaperStore.preferAi(this)
        if (::tolSlider.isInitialized) { tolSlider.set(tolerance); aiSwitch.set(preferAi) }
        editor.invalidate()
    }

    private fun openLibrary() {
        if (library != null) return
        val l = LibraryScreen(this, LibraryScreen.Callbacks(
            onClose = { closeOverlay(library); library = null },
            onSaveCurrent = { saveToLibrary(asNew = false) },
            onNew = { newProject() },
            onExport = { exportPng.launch("wallcraft-wallpaper.png") },
            onImport = { importProject.launch(arrayOf("*/*")) },
            onShare = { shareProject(it) },
            onExportFile = { m -> pendingExport = m; exportProject.launch(ShareOps.fileNameFor(m.name)) },
            onOpen = { openProject(it) },
            onSetWallpaper = { chooseWallpaperTarget(it) },
            onRename = { m -> promptText("Rename", m.name) { n -> ProjectStore.rename(this, m.id, n); library?.refresh() } },
            onDuplicate = { m -> ProjectStore.duplicate(this, m.id); library?.refresh() },
            onDelete = { m ->
                AlertDialog.Builder(this).setTitle("Delete “${m.name}”?").setMessage("This removes it from the library.")
                    .setPositiveButton("Delete") { _, _ ->
                        ProjectStore.delete(this, m.id)
                        if (AppSettings.currentProject(this) == m.id) AppSettings.setCurrentProject(this, null)
                        library?.refresh()
                    }.setNegativeButton("Cancel", null).show()
            },
        ))
        library = l
        overlay(l)
    }

    private fun promptText(title: String, initial: String, onOk: (String) -> Unit) {
        val et = EditText(this).apply {
            setText(initial); setSelectAllOnFocus(true); setSingleLine()
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT2)
        }
        val box = FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(et, FrameLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Save") { _, _ -> onOk(et.text.toString().trim().ifEmpty { initial }) }
            .setNegativeButton("Cancel", null).show()
    }

    /** Saves the current work (photo, layers, clock, alignment) to the library. */
    private fun saveToLibrary(asNew: Boolean, then: (() -> Unit)? = null) {
        val existing = if (asNew) null else AppSettings.currentProject(this)
        if (!hasWork()) { setStatus("Choose a photo first, then save it to the library."); return }
        val def = existing?.let { ProjectStore.name(this, it) } ?: "Project ${ProjectStore.list(this).size + 1}"
        promptText("Save to library", def) { name ->
            commitThen {
                lifecycleScope.launch {
                    val thumb = renderBitmap(360)
                    val id = withContext(Dispatchers.IO) { ProjectStore.save(this@WallpaperSetupActivity, name, existing, thumb) }
                    thumb?.recycle()
                    AppSettings.setCurrentProject(this@WallpaperSetupActivity, id)
                    setStatus("Saved “$name” to the library.")
                    library?.refresh()
                    then?.invoke()
                }
            }
        }
    }

    private fun openProject(meta: ProjectMeta) {
        val go: () -> Unit = go@{
            if (busy) { setStatus("Please wait: another task is still running."); return@go }
            busy = true
            lifecycleScope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) { ProjectStore.open(this@WallpaperSetupActivity, meta.id) }
                    if (!ok) { setStatus("That project is missing its photo."); return@launch }
                    AppSettings.setCurrentProject(this@WallpaperSetupActivity, meta.id)
                    editor.discardEdit(); selectedId = null
                    editor.settings = WallpaperStore.settings(this@WallpaperSetupActivity)
                    editor.fit = WallpaperStore.fit(this@WallpaperSetupActivity)
                    for (c in styleCards) c.invalidate()
                    loadScene(true)
                    editor.resetZoom()
                    syncClock(); syncColour(); rebuildLayers()
                    resetUndo()
                    closeOverlay(library); library = null
                    setStatus("Opened “${meta.name}”.")
                } finally {
                    busy = false
                }
            }
        }
        if (AppSettings.currentProject(this) != meta.id && hasWork()) {
            AlertDialog.Builder(this).setTitle("Save the current project first?")
                .setPositiveButton("Save") { _, _ -> saveToLibrary(false) { go() } }
                .setNegativeButton("Don't save") { _, _ -> go() }
                .setNeutralButton("Cancel", null).show()
        } else go()
    }

    private fun newProject() {
        val go: () -> Unit = go@{
            if (busy) { setStatus("Please wait: another task is still running."); return@go }
            busy = true
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { ProjectStore.startBlank(this@WallpaperSetupActivity) }
                    AppSettings.setCurrentProject(this@WallpaperSetupActivity, null)
                    selectedId = null; editor.discardEdit(); editor.fit = ImageFit()
                    loadScene(true); editor.resetZoom()
                    resetUndo()
                    closeOverlay(library); library = null
                    setStatus("New project. Choose a photo to begin.")
                    showTab(Tab.PHOTO)
                } finally {
                    busy = false
                }
            }
        }
        if (hasWork()) {
            AlertDialog.Builder(this).setTitle("Start a new project?").setMessage("Save the current one to the library first if you want to keep it.")
                .setPositiveButton("Save first") { _, _ -> saveToLibrary(false) { go() } }
                .setNegativeButton("Discard") { _, _ -> go() }
                .setNeutralButton("Cancel", null).show()
        } else go()
    }

    /** Draws the finished wallpaper into a bitmap [widthPx] wide, in the real screen shape. Null if there is no photo yet. */
    private suspend fun renderBitmap(widthPx: Int): Bitmap? {
        val sc = scene ?: return null
        val bg = sc.bg ?: return null
        val items = sc.items()
        val settings = editor.settings
        val fit = editor.fit
        val t = ClockFormatter.now(this)
        val aspect = ScreenInfo.aspect(this)
        // The pictures are drawn on a background thread: keep the scene from being recycled until that is finished.
        pinScene()
        try {
            return withContext(Dispatchers.Default) {
                try {
                    val w = widthPx
                    val h = (w * aspect).roundToInt()
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    DepthClockRenderer { k -> FontStore.typeface(this@WallpaperSetupActivity, k) }
                        .draw(Canvas(bmp), w, h, bg, items, settings, t, fit = fit)
                    bmp
                } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            }
        } finally {
            unpinScene()
        }
    }

    // ======================================================================== wallpaper
    /** Asks where the wallpaper should go, then copies the look to the real wallpaper. The wallpaper never changes before this. */
    private fun applyWallpaper() {
        val items = arrayOf<CharSequence>("Home screen only", "Lock screen only", "Home and lock screen")
        AlertDialog.Builder(this)
            .setTitle("Set wallpaper on")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> applyTo(null, WallpaperTarget.HOME)
                    1 -> applyTo(null, WallpaperTarget.LOCK)
                    else -> applyTo(null, WallpaperTarget.BOTH)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private enum class WallpaperTarget { HOME, LOCK, BOTH, NIGHT_HOME, NIGHT_LOCK }

    /** Library menu: set a saved project as the wallpaper of a screen, or as that screen's night wallpaper. */
    private fun chooseWallpaperTarget(m: ProjectMeta) {
        val labels = ArrayList<CharSequence>(listOf("Home screen only", "Lock screen only", "Home and lock screen", "Night wallpaper: home screen"))
        val targets = ArrayList(listOf(WallpaperTarget.HOME, WallpaperTarget.LOCK, WallpaperTarget.BOTH, WallpaperTarget.NIGHT_HOME))
        if (Build.VERSION.SDK_INT >= 34) { labels.add("Night wallpaper: lock screen"); targets.add(WallpaperTarget.NIGHT_LOCK) }   // older Android cannot switch the lock screen by itself
        AlertDialog.Builder(this).setTitle("Set “${m.name}” as")
            .setItems(labels.toTypedArray()) { _, i -> applyTo(m, targets[i]) }
            .setNegativeButton("Cancel", null).show()
    }

    /**
     * Copies a project to the chosen screen(s) and makes sure Wallcraft is the wallpaper there. [m] = a saved project, or null for the one in the editor.
     * The project open in the editor is published as edited now (not as last saved).
     */
    private fun applyTo(m: ProjectMeta?, target: WallpaperTarget) {
        val working = m == null || (m.id == AppSettings.currentProject(this) && hasWork())
        val slots = when (target) {
            WallpaperTarget.HOME -> listOf(LiveSlot.HOME)
            WallpaperTarget.LOCK -> listOf(LiveSlot.LOCK)
            WallpaperTarget.BOTH -> listOf(LiveSlot.HOME, LiveSlot.LOCK)
            WallpaperTarget.NIGHT_HOME -> listOf(LiveSlot.HOME_NIGHT)
            WallpaperTarget.NIGHT_LOCK -> listOf(LiveSlot.LOCK_NIGHT)
        }
        setStatus("Updating the wallpaper…")
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val c = this@WallpaperSetupActivity
                fun put(slot: LiveSlot): Boolean = if (working) { WallpaperStore.publish(c, slot); true } else WallpaperStore.publishProject(c, m!!.id, slot)
                var all = true
                for (sl in slots) all = put(sl) && all
                // A night wallpaper needs a day wallpaper to alternate with: if that screen has none yet, it gets the same project.
                for (sl in slots) if (sl.isNight && !WallpaperStore.hasPublished(c, sl.dayVariant)) all = put(sl.dayVariant) && all
                all
            }
            if (!ok) { setStatus("Couldn't read that project."); return@launch }
            when (target) {
                WallpaperTarget.NIGHT_HOME, WallpaperTarget.NIGHT_LOCK -> {
                    if (!WallpaperStore.scheduleEnabled(this@WallpaperSetupActivity)) WallpaperStore.setSchedule(this@WallpaperSetupActivity, true)
                    val base = if (target == WallpaperTarget.NIGHT_LOCK) LiveSlot.LOCK else LiveSlot.HOME
                    val is24 = android.text.format.DateFormat.is24HourFormat(this@WallpaperSetupActivity)
                    val hours = ScheduleOps.label(WallpaperStore.nightStart(this@WallpaperSetupActivity), is24) + " to " + ScheduleOps.label(WallpaperStore.nightEnd(this@WallpaperSetupActivity), is24)
                    if (isActive(base)) setStatus("Night wallpaper set ($hours). Change the hours in Settings.")
                    else { setStatus("Night wallpaper set ($hours)."); openWallpaperPicker(base) }
                }
                WallpaperTarget.LOCK ->
                    if (Build.VERSION.SDK_INT < 34) setLockStill()
                    else if (isActive(LiveSlot.LOCK)) setStatus("Wallpaper updated.") else openWallpaperPicker(LiveSlot.LOCK)
                WallpaperTarget.HOME ->
                    if (isActive(LiveSlot.HOME)) setStatus("Wallpaper updated.") else openWallpaperPicker(LiveSlot.HOME)
                WallpaperTarget.BOTH ->
                    if (isActive(LiveSlot.HOME) && (Build.VERSION.SDK_INT < 34 || isActive(LiveSlot.LOCK))) setStatus("Wallpaper updated.")
                    else openWallpaperPicker(LiveSlot.HOME)
            }
            refreshSetButton()
        }
    }

    /** Android 13 and older: the lock screen gets a still picture of the project (see [LockStill]). */
    private fun setLockStill() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { LockStill.apply(this@WallpaperSetupActivity) }
            setStatus(if (ok) "Lock screen set to a still picture. This Android version can't run a different live wallpaper there, and a still can't show the clock."
                      else "Couldn't set the lock screen picture.")
        }
    }

    private fun infoFor(which: Int): android.app.WallpaperInfo? = try {
        val wm = WallpaperManager.getInstance(this)
        // Asking about the lock screen separately only exists from Android 14; before that we cannot tell, so we just open the picker.
        if (Build.VERSION.SDK_INT >= 34) wm.getWallpaperInfo(which) else if (which == WallpaperManager.FLAG_SYSTEM) wm.wallpaperInfo else null
    } catch (e: Exception) { null }

    private fun isOurs(info: android.app.WallpaperInfo?, service: Class<*>): Boolean =
        info != null && info.packageName == packageName && info.serviceName == service.name

    /** True when Wallcraft's service for [slot] is the live wallpaper of that screen. */
    private fun isActive(slot: LiveSlot): Boolean =
        if (slot.isLock) isOurs(infoFor(WallpaperManager.FLAG_LOCK), LockClockWallpaperService::class.java) || isHomeServiceOnLock()
        else isOurs(infoFor(WallpaperManager.FLAG_SYSTEM), DepthClockWallpaperService::class.java) || isLockServiceOnHome()

    /** Some phones apply whichever Wallcraft service was picked to both screens; either service then shows the right copy on Android 14+. */
    private fun isLockServiceOnHome(): Boolean = Build.VERSION.SDK_INT >= 34 && isOurs(infoFor(WallpaperManager.FLAG_SYSTEM), LockClockWallpaperService::class.java)

    private fun isHomeServiceOnLock(): Boolean = isOurs(infoFor(WallpaperManager.FLAG_LOCK), DepthClockWallpaperService::class.java)

    private fun refreshSetButton() {
        if (::setBtn.isInitialized) setBtn.text = if (isActive(LiveSlot.HOME) || isActive(LiveSlot.LOCK) || isHomeServiceOnLock()) "Update wallpaper" else "Set wallpaper"
    }

    override fun onResume() {
        super.onResume()
        refreshSetButton()
        // Auto-save: every 30 seconds, if something changed since the last save.
        autosaveJob?.cancel()
        autosaveJob = lifecycleScope.launch { while (true) { delay(30_000); autoSave() } }
    }

    override fun onPause() {
        super.onPause()
        autosaveJob?.cancel()
        autoSave()                                   // do not lose the last few changes when leaving the app
    }

    private var autosaveJob: Job? = null
    private var lastSavedSig: String? = null

    /** Changes whenever the settings, the alignment or any picture changes. */
    private fun workSignature(): String =
        (editor.settings.toJson() + "|" + WallpaperStore.fitToString(editor.fit) + "|" + LayerStore.fingerprint(this)).hashCode().toString()

    private fun autoSave() {
        if (!AppSettings.autoSave(this) || !hasWork() || busy) return
        val sig = workSignature()
        if (sig == lastSavedSig) return
        busy = true
        lifecycleScope.launch {
            try {
                val existing = AppSettings.currentProject(this@WallpaperSetupActivity)
                val name = existing?.let { ProjectStore.name(this@WallpaperSetupActivity, it) } ?: "Untitled ${ProjectStore.list(this@WallpaperSetupActivity).size + 1}"
                val thumb = renderBitmap(360)
                val id = withContext(Dispatchers.IO) { ProjectStore.save(this@WallpaperSetupActivity, name, existing, thumb) }
                thumb?.recycle()
                AppSettings.setCurrentProject(this@WallpaperSetupActivity, id)
                lastSavedSig = sig
                library?.refresh()
                flashSaved()
            } catch (e: Exception) {
                // it will simply be tried again next time
            } finally {
                busy = false
            }
        }
    }

    private fun flashSaved() {
        if (!::savedChip.isInitialized) return
        savedChip.animate().cancel()
        savedChip.visibility = View.VISIBLE
        savedChip.alpha = 0f
        savedChip.animate().alpha(1f).setDuration(160).withEndAction {
            savedChip.postDelayed({ savedChip.animate().alpha(0f).setDuration(400).withEndAction { savedChip.visibility = View.GONE }.start() }, 1200)
        }.start()
    }

    /** Opens the system preview for Wallcraft. The system, not the app, asks which screen to apply it to, so we say which one to pick. */
    private fun openWallpaperPicker(slot: LiveSlot) {
        val service = if (slot == LiveSlot.LOCK) LockClockWallpaperService::class.java else DepthClockWallpaperService::class.java
        val component = ComponentName(this, service)
        android.widget.Toast.makeText(this,
            if (slot == LiveSlot.LOCK) "Tap Set wallpaper, then choose “Lock screen”. Android’s own lock-screen clock and widgets belong to the system and stay; turn them off in your phone’s lock screen settings if you want only Wallcraft’s clock." else "Tap Set wallpaper, then choose “Home screen” (or both).",
            android.widget.Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component))
        } catch (e: ActivityNotFoundException) {
            // Some devices don't handle the direct intent: fall back to the system chooser ...
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (e2: ActivityNotFoundException) {
                // ... and some (restricted profiles, unusual ROMs) have neither.
                setStatus("This phone can't open the wallpaper chooser. Set “Wallcraft” from Settings > Wallpaper instead.")
            }
        }
    }
}
