package app.kisscut.keys.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.kisscut.keys.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only. Fills the library for screenshots:
 * `adb shell am broadcast -n app.kisscut.keys/.debug.SeedReceiver --ez clear true`
 * Add `--ez seed false` to only clear. Real folders import through the app: Add > Folder.
 */
class SeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val container = (context.applicationContext as App).container
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.getBooleanExtra("clear", false)) SeedData.clear(container)
                if (intent.getBooleanExtra("seed", true)) {
                    Log.i(TAG, "seeded ${SeedData.seed(container)} stickers")
                }
            } catch (e: Exception) {
                Log.e(TAG, "seed failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "SeedData"
    }
}
