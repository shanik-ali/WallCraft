package androidx.activity
open class OnBackPressedCallback(enabled: Boolean) { open fun handleOnBackPressed() {} }
class OnBackPressedDispatcher { fun addCallback(owner: Any, cb: OnBackPressedCallback) {} }
