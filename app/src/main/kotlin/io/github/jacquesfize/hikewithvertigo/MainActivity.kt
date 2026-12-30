package io.github.jacquesfize.hikewithvertigo

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.jacquesfize.hikewithvertigo.state.AndroidDocuments
import io.github.jacquesfize.hikewithvertigo.state.StoredTexts
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import io.github.jacquesfize.hikewithvertigo.state.fakeExplainer
import io.github.jacquesfize.hikewithvertigo.state.fakeLoader
import io.github.jacquesfize.hikewithvertigo.state.fakeScorer
import io.github.jacquesfize.hikewithvertigo.ui.AppParts
import io.github.jacquesfize.hikewithvertigo.ui.FakeOverview
import io.github.jacquesfize.hikewithvertigo.ui.HikeApp

/** FAKES: the assembly step replaces them with :core, :data and :render. */
private val parts = AppParts(fakeLoader, fakeScorer, fakeExplainer, ::FakeOverview)

class MainActivity : ComponentActivity() {
    private val model: TrekViewModel by viewModels {
        viewModelFactory {
            initializer {
                TrekViewModel(
                    AndroidDocuments(applicationContext), parts.loader, parts.scorer, parts.explainer, StoredTexts(applicationContext), createSavedStateHandle(),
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
    }
}
