package androidx.appcompat.app
import android.content.Context
import android.content.DialogInterface
import android.view.View
import android.widget.ListAdapter
open class AppCompatActivity : android.app.Activity() {
    val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
    fun <I, O> registerForActivityResult(c: androidx.activity.result.contract.ActivityResultContract<I, O>, cb: (O) -> Unit): androidx.activity.result.ActivityResultLauncher<I> = throw NotImplementedError()
}
class AlertDialog {
    class Builder(c: Context) {
        fun setTitle(t: CharSequence?): Builder = this
        fun setMessage(t: CharSequence?): Builder = this
        fun setView(v: View?): Builder = this
        fun setPositiveButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder = this
        fun setNegativeButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder = this
        fun setNeutralButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder = this
        fun setAdapter(a: ListAdapter?, l: DialogInterface.OnClickListener?): Builder = this
        fun setItems(items: Array<CharSequence>?, l: DialogInterface.OnClickListener?): Builder = this
        fun setMultiChoiceItems(items: Array<CharSequence>?, checked: BooleanArray?, l: DialogInterface.OnMultiChoiceClickListener?): Builder = this
        fun show(): AlertDialog = AlertDialog()
        fun create(): AlertDialog = AlertDialog()
    }
    fun show() {}
    fun dismiss() {}
}
