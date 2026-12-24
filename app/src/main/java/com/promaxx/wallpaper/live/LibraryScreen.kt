package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** Full-screen library of saved projects (wallpapers you imported or created). */
class LibraryScreen(context: Context, private val cb: Callbacks) : LinearLayout(context) {
    class Callbacks(
        val onClose: () -> Unit,
        val onSaveCurrent: () -> Unit,
        val onNew: () -> Unit,
        val onExport: () -> Unit,
        val onImport: () -> Unit,
        val onShare: (ProjectMeta) -> Unit,
        val onExportFile: (ProjectMeta) -> Unit,
        val onOpen: (ProjectMeta) -> Unit,
        val onSetWallpaper: (ProjectMeta) -> Unit,
        val onRename: (ProjectMeta) -> Unit,
        val onDuplicate: (ProjectMeta) -> Unit,
        val onDelete: (ProjectMeta) -> Unit,
    )

    private val grid = LinearLayout(context).apply { orientation = VERTICAL }
    private val dp = { v: Int -> Ui.dpi(context, v) }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        isClickable = true                                   // swallow touches so the editor behind stays still

        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
            // The library is the home screen; the editor is reached from here (open or start a project, or this button).
            addView(Ui.title(context, "Library"), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.button(context, "Editor") { cb.onClose() }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(bar)

        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dp(16), dp(4), dp(16), dp(10))
            addView(Ui.button(context, "Save current project", true) { cb.onSaveCurrent() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.5f))
            addView(Ui.button(context, "New") { cb.onNew() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.7f).apply { setMargins(dp(8), 0, 0, 0) })
        }
        addView(actions)
        // Second row: bring in a project someone sent you, or save the current picture as a PNG.
        val more = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dp(16), 0, dp(16), dp(10))
            addView(Ui.button(context, "Import project") { cb.onImport() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.button(context, "Export PNG") { cb.onExport() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(8), 0, 0, 0) })
        }
        addView(more)

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(grid) }
        grid.setPadding(dp(16), 0, dp(16), dp(28))
        addView(scroll, LayoutParams(-1, 0, 1f))
        refresh()
    }

    private fun iconButton(icon: Icon, onClick: () -> Unit) = FrameLayout(context).apply {
        addView(LineIcon(context, icon, Ui.TEXT), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        layoutParams = LayoutParams(dp(44), dp(44))
        setOnClickListener { Ui.haptic(this); onClick() }
        Ui.press(this)
    }

    /** Rebuilds the grid from storage. */
    fun refresh() {
        grid.removeAllViews()
        val projects = ProjectStore.list(context)
        if (projects.isEmpty()) {
            grid.addView(Ui.text(context, "Nothing saved yet.\nTap “New” to start with a photo, or “Import project” to open one a friend sent. Everything you save appears here.", 13f, Ui.TEXT2)
                .apply { setPadding(dp(4), dp(24), dp(4), 0) })
            return
        }
        val current = AppSettings.currentProject(context)
        var i = 0
        while (i < projects.size) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (k in 0 until 2) {
                val p = projects.getOrNull(i + k)
                val slot = if (p != null) card(p, p.id == current) else View(context)
                row.addView(slot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(if (k == 0) 0 else dp(6), 0, if (k == 0) dp(6) else 0, dp(12)) })
            }
            grid.addView(row)
            i += 2
        }
    }

    private fun card(p: ProjectMeta, isCurrent: Boolean): View {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = Ui.glass(context, 18f)
            setPadding(dp(8), dp(8), dp(8), dp(10))
            setOnClickListener { Ui.haptic(this); cb.onOpen(p) }
            Ui.press(this)
        }
        val thumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Ui.SURFACE3)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, Ui.dp(context, 12f)) }
            }
            // Decoded on a background thread: with many projects, decoding on the UI thread made the library stutter.
            val f = ProjectStore.thumbFile(context, p.id)
            if (f.exists()) {
                val iv = this
                loader.execute {
                    val bmp = try {
                        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 })
                    } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
                    if (bmp != null) iv.post { iv.setImageBitmap(bmp) }
                }
            }
        }
        val frame = FrameLayout(context)
        frame.addView(thumb, FrameLayout.LayoutParams(-1, -1))
        val more = Ui.text(context, "⋯", 20f, Ui.TEXT).apply {
            background = Ui.round(context, 0x99000000.toInt(), 14f)
            gravity = Gravity.CENTER
            setOnClickListener { menu(this, p) }
        }
        frame.addView(more, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        if (isCurrent) {
            frame.addView(Ui.text(context, "CURRENT", 9f, Color_WHITE, true, 0.12f).apply {
                background = Ui.gradientGloss(context, 10f)
                setPadding(dp(8), dp(3), dp(8), dp(3))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(6), 0, 0, dp(6)) })
        }
        card.addView(frame, LayoutParams(-1, 0).also { it.height = dp(190) })
        card.addView(Ui.text(context, p.name, 14f, Ui.TEXT, true).apply { setPadding(dp(4), dp(8), dp(4), 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        card.addView(Ui.text(context, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(p.modified)), 11f, Ui.TEXT2).apply { setPadding(dp(4), dp(2), dp(4), 0) })
        return card
    }

    private fun menu(anchor: View, p: ProjectMeta) {
        val m = PopupMenu(context, anchor)
        m.menu.add(0, 1, 0, "Open")
        m.menu.add(0, 7, 1, "Set as wallpaper…")
        m.menu.add(0, 2, 2, "Rename")
        m.menu.add(0, 3, 3, "Duplicate")
        m.menu.add(0, 5, 4, "Share…")
        m.menu.add(0, 6, 5, "Export to file…")
        m.menu.add(0, 4, 6, "Delete")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> cb.onOpen(p); 2 -> cb.onRename(p); 3 -> cb.onDuplicate(p); 4 -> cb.onDelete(p)
                5 -> cb.onShare(p); 6 -> cb.onExportFile(p); 7 -> cb.onSetWallpaper(p)
            }
            true
        }
        m.show()
    }

    private companion object {
        const val Color_WHITE = 0xFFFFFFFF.toInt()
        val loader: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newFixedThreadPool(2)
    }
}
