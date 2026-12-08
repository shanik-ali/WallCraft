package androidx.lifecycle
import kotlinx.coroutines.CoroutineScope
val android.app.Activity.lifecycleScope: CoroutineScope get() = throw NotImplementedError()
