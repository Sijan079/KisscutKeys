package app.kisscut.keys.debug

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Debug-only login screen for the password chip tests (docs/TESTING.md, Keyboard): a username and a password field
 * marked for autofill, and a notes field autofill leaves alone, to move away from the login.
 */
class LoginTestActivity : Activity() {
    lateinit var username: EditText
        private set
    lateinit var password: EditText
        private set
    lateinit var notes: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        username = EditText(this).apply {
            tag = FIELD_USERNAME
            hint = FIELD_USERNAME
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setAutofillHints(View.AUTOFILL_HINT_USERNAME)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }
        password = EditText(this).apply {
            tag = FIELD_PASSWORD
            hint = FIELD_PASSWORD
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }
        notes = EditText(this).apply {
            tag = FIELD_NOTES
            hint = FIELD_NOTES
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(32, 96, 32, 32)
                listOf(username, password, notes).forEach { addView(it) }
            },
        )
    }

    companion object {
        const val FIELD_USERNAME = "username"
        const val FIELD_PASSWORD = "password"
        const val FIELD_NOTES = "notes"
    }
}
