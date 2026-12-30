package io.github.jacquesfize.hikewithvertigo.state

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.PRESETS
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.io.IOException

const val VERTIGO_KEY = "vertigo"

fun writeVertigo(settings: VertigoSettings) = Json.encodeToString(settings)

/** The settings of the last visit. Anything missing or unreadable falls back to the preset. */
fun readVertigo(saved: String?): VertigoSettings {
    val data = try {
        saved?.let(Json::parseToJsonElement) as? JsonObject
    } catch (_: SerializationException) {
        null // damaged: start again from the default
    }
    val preset = PresetKey.entries.find { it.savedName() == data?.get("preset")?.text() } ?: PresetKey.SENSITIVE
    val weights = data?.get("weights") as? JsonObject
    return VertigoSettings(preset, PRESETS.getValue(preset).weights.mapValues { (factor, standard) ->
        val saved = weights?.get(factor.savedName()) as? JsonPrimitive
        saved?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it in 0.0..1.0 } ?: standard
    })
}

/** The names written by the serializer, which are also those of the web app. */
private fun PresetKey.savedName() = name.lowercase()
private fun FactorKey.savedName() = name.lowercase()
private fun JsonElement.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private val Context.store: DataStore<Preferences> by preferencesDataStore(
    "settings", ReplaceFileCorruptionHandler { emptyPreferences() },
)

class StoredTexts(context: Context) : SavedTexts {
    private val store = context.applicationContext.store

    override suspend fun read(key: String) = try {
        store.data.first()[stringPreferencesKey(key)]
    } catch (_: IOException) {
        null
    }

    override suspend fun write(key: String, value: String) {
        try {
            store.edit { it[stringPreferencesKey(key)] = value }
        } catch (_: IOException) {
            // Full storage: the settings still hold until the app closes
        }
    }
}
