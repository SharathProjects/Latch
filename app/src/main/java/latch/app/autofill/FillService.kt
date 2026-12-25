package latch.app.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.*
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import latch.app.R
import latch.app.Session

/** What the person typed, held only in memory until they decide whether to save it. */
object PendingSave { var data: Triple<Caller, String, String>? = null }

/**
 * Offers one entry, "Fill with Latch", and nothing else. Which logins exist is only worked out
 * after unlocking, in [FillActivity].
 */
class FillService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancel: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.last().structure
        val packageName = structure.activityComponent.packageName
        val form = if (packageName == this.packageName || !Session.exists()) null else FormParser.parse(structure)
        if (form == null) return callback.onSuccess(null)

        val view = RemoteViews(this.packageName, R.layout.suggestion).apply { setTextViewText(R.id.text, "Fill with Latch") }
        val intent = FillActivity.intent(this, form, packageName)
        // Android adds its own extras to this intent, so it has to be mutable. It names our own private activity.
        val pending = PendingIntent.getActivity(this, form.hashCode(), intent, PendingIntent.FLAG_CANCEL_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        @Suppress("DEPRECATION")
        val dataset = Dataset.Builder(view).setAuthentication(pending.intentSender).apply { form.ids.forEach { setValue(it, null) } }.build()
        val response = FillResponse.Builder().addDataset(dataset)
        form.password?.id?.let { id ->
            response.setSaveInfo(SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD, arrayOf(id))
                .apply { form.username?.id?.let { setOptionalIds(arrayOf<AutofillId>(it)) } }
                .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE).build())
        }
        callback.onSuccess(response.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // A two-step sign-in spreads the username and password over several screens.
        val structures = request.fillContexts.map { it.structure }
        val forms = structures.mapNotNull(FormParser::parse)
        val password = forms.mapNotNull { it.password?.value }.lastOrNull { it.isNotEmpty() } ?: return callback.onSuccess()
        val last = forms.last { it.password?.value == password }
        val username = forms.filter { it.site == last.site }.mapNotNull { it.username?.value }.lastOrNull { it.isNotEmpty() }.orEmpty()
        PendingSave.data = Triple(Callers.identify(this, structures.last().activityComponent.packageName, last.site), username, password)
        val intent = Intent(this, SaveActivity::class.java)
        callback.onSuccess(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE).intentSender)
    }
}
