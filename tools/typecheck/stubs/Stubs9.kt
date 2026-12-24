package androidx.core.view
import android.view.View
import android.view.Window
class Insets4(val left: Int, val top: Int, val right: Int, val bottom: Int)
class WindowInsetsCompat {
    fun getInsets(types: Int): Insets4 = Insets4(0, 0, 0, 0)
    object Type { fun systemBars() = 1; fun displayCutout() = 2; fun ime() = 3 }
    companion object { val CONSUMED: WindowInsetsCompat = WindowInsetsCompat() }
}
class WindowInsetsControllerCompat {
    var systemBarsBehavior: Int = 0
    fun hide(types: Int) {}
    fun show(types: Int) {}
    companion object { const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2 }
}
object WindowCompat {
    fun setDecorFitsSystemWindows(w: Window, b: Boolean) {}
    fun getInsetsController(w: Window, v: View): WindowInsetsControllerCompat = WindowInsetsControllerCompat()
}
object ViewCompat {
    fun setOnApplyWindowInsetsListener(v: View, l: (View, WindowInsetsCompat) -> WindowInsetsCompat) {}
}
