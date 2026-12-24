// Throw-away stubs (NOT part of the project): just enough of androidx / coroutines / MediaPipe for kotlinc to type-check the code.
package kotlinx.coroutines
import kotlin.coroutines.CoroutineContext
interface CoroutineScope
abstract class CoroutineDispatcher
object Dispatchers { val IO: CoroutineDispatcher = object : CoroutineDispatcher() {}; val Default: CoroutineDispatcher = object : CoroutineDispatcher() {}; val Main: CoroutineDispatcher = object : CoroutineDispatcher() {} }
interface Job { fun cancel() }
fun CoroutineScope.launch(context: CoroutineContext? = null, block: suspend CoroutineScope.() -> Unit): Job = throw NotImplementedError()
suspend fun <T> withContext(context: CoroutineDispatcher, block: suspend CoroutineScope.() -> T): T = throw NotImplementedError()
suspend fun delay(ms: Long) { throw NotImplementedError() }
