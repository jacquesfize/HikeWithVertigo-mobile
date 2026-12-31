package io.github.jacquesfize.hikewithvertigo

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.jacquesfize.hikewithvertigo.state.AndroidDocuments
import io.github.jacquesfize.hikewithvertigo.state.StoredTexts
import io.github.jacquesfize.hikewithvertigo.state.TrekSource
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import io.github.jacquesfize.hikewithvertigo.ui.HikeApp

class MainActivity : ComponentActivity() {
    private val parts by lazy { (application as HikeApplication).services.parts }
    private val model: TrekViewModel by viewModels {
        viewModelFactory {
            initializer {
                TrekViewModel(
                    (application as HikeApplication).services.offline.documents(AndroidDocuments(applicationContext)), parts.loader, parts.scorer, parts.explainer, StoredTexts(applicationContext), createSavedStateHandle(),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark symbols in the system bars even when the phone uses a dark theme: the app is always light
        val light = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(light, light)
        setContent { HikeApp(model, parts) }
        // Not when the screen is only built again, nor when an old hike is picked among the recent apps
        val old = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !old) openFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A file sent by another app, with "Open with" or "Share". */
    private fun openFrom(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        // Only documents served by an app: a plain path could point at our own private files
        if (uri?.scheme == ContentResolver.SCHEME_CONTENT) model.open(TrekSource.Document(uri.toString()))
    }
}
