package com.kralnugames.filebyfile

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.kralnugames.filebyfile.ui.*

class MainActivity : ComponentActivity() {
    private val model get() = (application as App).model
    private val confirm = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { model.answered(it.resultCode == Activity.RESULT_OK) }

    private val remove = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.answered(it.resultCode == Activity.RESULT_OK) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.light(0, 0))
        val nav = ViewModelNav.nav
        setContent { CompositionLocalProvider(LocalModel provides model, LocalNav provides nav) {
            BackHandler(nav.deep) { nav.back() }
            Screens(nav.now)
        } }
    }
    override fun onStart() { super.onStart(); model.ask = { confirm.launch(IntentSenderRequest.Builder(it).build()) }; model.askApp = { remove.launch(it) }; model.shown() }
    override fun onResume() { super.onResume(); model.inFront(true) }
    override fun onPause() { super.onPause(); model.inFront(false) }
    override fun onStop() { super.onStop(); model.hidden() }
}
/** Outlives the activity, so turning the phone or changing text size doesn't lose your place. */
private object ViewModelNav { val nav = Nav() }
