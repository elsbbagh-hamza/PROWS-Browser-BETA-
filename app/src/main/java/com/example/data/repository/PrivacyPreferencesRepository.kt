package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.SafeSearchLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.privacyDataStore: DataStore<Preferences> by preferencesDataStore(name = "prowsai_privacy_prefs")

data class PrivacyPreferences(
    val historyConsentGranted: Boolean = false,
    val safeSearchLevel: SafeSearchLevel = SafeSearchLevel.MODERATE,
    val searchHistory: List<String> = emptyList(),
)

interface PrivacyPreferencesRepository {
    val preferences: Flow<PrivacyPreferences>
    suspend fun setHistoryConsent(granted: Boolean)
    suspend fun setSafeSearchLevel(level: SafeSearchLevel)
    suspend fun recordQueryIfConsented(sanitizedQuery: String)
    suspend fun clearHistory()
}

class DataStorePrivacyPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : PrivacyPreferencesRepository {

    constructor(context: Context) : this(context.privacyDataStore)

    private object Keys {
        val HISTORY_CONSENT = booleanPreferencesKey("history_consent_granted")
        val SAFE_SEARCH = stringPreferencesKey("safe_search_level")
        val SEARCH_HISTORY = stringPreferencesKey("search_history_lines")
    }

    override val preferences: Flow<PrivacyPreferences> = dataStore.data.map { prefs ->
        val consent = prefs[Keys.HISTORY_CONSENT] ?: false
        val safeSearch = prefs[Keys.SAFE_SEARCH]?.let { stored ->
            SafeSearchLevel.entries.firstOrNull { it.name == stored }
        } ?: SafeSearchLevel.MODERATE
        val history = if (consent) {
            prefs[Keys.SEARCH_HISTORY]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        } else {
            emptyList()
        }
        PrivacyPreferences(
            historyConsentGranted = consent,
            safeSearchLevel = safeSearch,
            searchHistory = history,
        )
    }

    override suspend fun setHistoryConsent(granted: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.HISTORY_CONSENT] = granted
            if (!granted) {
                prefs.remove(Keys.SEARCH_HISTORY)
            }
        }
    }

    override suspend fun setSafeSearchLevel(level: SafeSearchLevel) {
        dataStore.edit { prefs ->
            prefs[Keys.SAFE_SEARCH] = level.name
        }
    }

    override suspend fun recordQueryIfConsented(sanitizedQuery: String) {
        val clean = sanitizedQuery.replace("\n", " ").trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val consent = prefs[Keys.HISTORY_CONSENT] ?: false
            if (!consent) return@edit
            val existing = prefs[Keys.SEARCH_HISTORY]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val updated = (listOf(clean) + existing.filterNot { it.equals(clean, ignoreCase = true) })
                .take(MAX_HISTORY_ITEMS)
            prefs[Keys.SEARCH_HISTORY] = updated.joinToString("\n")
        }
    }

    override suspend fun clearHistory() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.SEARCH_HISTORY)
        }
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 15
    }
}
