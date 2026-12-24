package androidx.activity.result.contract
abstract class ActivityResultContract<I, O>
object ActivityResultContracts {
    class OpenDocument : ActivityResultContract<Array<String>, android.net.Uri?>()
    class CreateDocument(mime: String) : ActivityResultContract<String, android.net.Uri?>()
}
