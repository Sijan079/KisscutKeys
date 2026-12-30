package app.kisscut.keys.debug

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import app.kisscut.keys.R

/**
 * Debug-only stand-in for a password manager (docs/TESTING.md, Keyboard), so the password chip tests never touch the
 * phone's real one. For any screen with a username or password field (autofill hints) it offers [ACCOUNTS], made-up
 * logins, each as an inline chip (Android 11+) and a plain popup row. Never saves anything. The tests select it as the
 * autofill service and put the phone's own back afterwards.
 */
class FakeAutofillService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        val fields = structure?.let(::loginFields)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || fields == null) {
            callback.onSuccess(null)
            return
        }
        val answer = response(fields, request.inlineSuggestionsRequest)
        Handler(Looper.getMainLooper()).postDelayed({ callback.onSuccess(answer) }, answerDelayMs)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    private class LoginFields(val username: AutofillId?, val password: AutofillId?)

    /** The username and password fields on the screen, by their autofill hints; null when there are neither. */
    private fun loginFields(structure: AssistStructure): LoginFields? {
        var username: AutofillId? = null
        var password: AutofillId? = null
        fun visit(node: AssistStructure.ViewNode) {
            val hints = node.autofillHints.orEmpty()
            if (View.AUTOFILL_HINT_USERNAME in hints) username = node.autofillId
            if (View.AUTOFILL_HINT_PASSWORD in hints) password = node.autofillId
            for (i in 0 until node.childCount) visit(node.getChildAt(i))
        }
        for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode)
        return if (username == null && password == null) null else LoginFields(username, password)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun response(fields: LoginFields, inline: InlineSuggestionsRequest?): FillResponse {
        val response = FillResponse.Builder()
        ACCOUNTS.forEachIndexed { i, account ->
            val chip = inline?.takeIf { i < it.maxSuggestionCount }?.let { chip(it, i, account) }
            val dataset = Dataset.Builder()
            fields.username?.let { dataset.put(it, account.username, account, chip) }
            fields.password?.let { dataset.put(it, account.password, account, chip) }
            response.addDataset(dataset.build())
        }
        return response.build()
    }

    /** One field's value; the older calls are deprecated from Android 13 but are what Android 11 and 12 have. */
    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.R)
    private fun Dataset.Builder.put(id: AutofillId, value: String, account: Account, chip: InlinePresentation?) {
        val row = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, account.title)
        }
        if (chip != null) {
            setValue(id, AutofillValue.forText(value), row, chip)
        } else {
            setValue(id, AutofillValue.forText(value), row)
        }
    }

    /**
     * The account as an inline chip in the keyboard's style ([index] picks the keyboard's size for it).
     * RestrictedApi: `getSlice` is public on the content but inherited from a library-only base class (lint's mistake).
     */
    @SuppressLint("RestrictedApi")
    @RequiresApi(Build.VERSION_CODES.R)
    private fun chip(request: InlineSuggestionsRequest, index: Int, account: Account): InlinePresentation? {
        val specs = request.inlinePresentationSpecs
        val spec = specs.getOrNull(minOf(index, specs.lastIndex)) ?: return null
        if (UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(spec.style)) return null
        val attribution = PendingIntent.getActivity(
            this,
            index,
            Intent(this, LoginTestActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val content = InlineSuggestionUi.newContentBuilder(attribution)
            .setTitle(account.title)
            .setSubtitle(account.username)
            .setStartIcon(Icon.createWithResource(this, R.drawable.ic_kb_lock))
            .setContentDescription("${account.title}, ${account.username}")
            .build()
        return InlinePresentation(content.slice, spec, false)
    }

    /** A made-up login. */
    class Account(val title: String, val username: String, val password: String)

    companion object {
        /** How long an answer takes: a test sets it to be a slow password manager. */
        @Volatile
        var answerDelayMs = 0L

        /** The logins offered, in order: chip 0 is the first. */
        val ACCOUNTS = listOf(
            Account("Example", "test.user@example.com", "fake-pass-1"),
            Account("Example work", "work.user@example.com", "fake-pass-2"),
            Account("Example shop", "shopper@example.com", "fake-pass-3"),
        )
    }
}
