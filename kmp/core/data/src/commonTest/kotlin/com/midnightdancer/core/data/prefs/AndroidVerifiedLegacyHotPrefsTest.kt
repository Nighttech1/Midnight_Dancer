package com.midnightdancer.core.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.midnightdancer.core.domain.settings.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AndroidVerifiedLegacyHotPrefsTest {
    private val legacy = buildJsonObject {
        put(SettingsKeys.UI_LANGUAGE, "en"); put(SettingsKeys.LEGAL_TERMS_ACCEPTED, true)
        put(SettingsKeys.DANCE_REMINDER_ENABLED, true); put(SettingsKeys.DANCE_REMINDER_HOUR, 7)
        put(SettingsKeys.DANCE_REMINDER_MINUTE, 15); put(SettingsKeys.DANCE_REMINDER_MODE, "weekly")
        put(SettingsKeys.DANCE_REMINDER_WEEKDAY, 2)
    }
    @Test fun emptyPrefsCopyLanguageLegalAndReminderAtomicallyAndRepeatDoesNotOverwriteLaterChoices() = runTest {
        val store = InMemoryPreferencesDataStore()
        val prefs = DataStoreReadWriteUserPrefs(store)
        prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(legacy)
        assertEquals(UiLanguage.EN, prefs.readUiLanguage())
        assertTrue(prefs.readLegalTermsAccepted())
        assertEquals(DanceReminderConfig(true, 7, 15, DanceReminderMode.weekly, 2), prefs.readDanceReminder())
        assertEquals(true, store.data.first()[PrefsPreferenceKeys.androidVerifiedLegacyHotPrefsV1])
        prefs.writeUiLanguage(UiLanguage.ES); prefs.writeLegalTermsAccepted(false)
        prefs.writeDanceReminder(DanceReminderConfig(enabled = false))
        DataStoreReadWriteUserPrefs(store).migrateVerifiedAndroidLegacySettingsIfEmpty(legacy)
        assertEquals(UiLanguage.ES, prefs.readUiLanguage()); assertFalse(prefs.readLegalTermsAccepted())
        assertFalse(prefs.readDanceReminder().enabled)
    }

    @Test fun populatedStoreWinsAsAWholeIncludingUnknownKeysAndDoesNotReceiveLegacyConsent() = runTest {
        val unknown = stringPreferencesKey("future_current_preference")
        val store = InMemoryPreferencesDataStore(mutablePreferencesOf(unknown to "preserve", PrefsPreferenceKeys.uiLanguage to "es"))
        val prefs = DataStoreReadWriteUserPrefs(store)
        prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(legacy)
        assertEquals("preserve", store.data.first()[unknown])
        assertEquals(UiLanguage.ES, prefs.readUiLanguage())
        assertFalse(prefs.readLegalTermsAccepted()); assertFalse(prefs.readDanceReminder().enabled)
        assertEquals(true, store.data.first()[PrefsPreferenceKeys.androidVerifiedLegacyHotPrefsV1])
    }

    @Test fun failedAtomicWriteLeavesNeitherCopiedFieldsNorSuccessMarkerAndRetryWorks() = runTest {
        val underlying = InMemoryPreferencesDataStore()
        var fail = true
        val store = object : DataStore<Preferences> {
            override val data = underlying.data
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = underlying.updateData { before ->
                val next = transform(before)
                if (fail) error("fixture-before-durable-commit")
                next
            }
        }
        val prefs = DataStoreReadWriteUserPrefs(store)
        assertFails { prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(legacy) }
        assertTrue(underlying.data.first().asMap().isEmpty())
        fail = false
        prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(legacy)
        assertEquals(UiLanguage.EN, prefs.readUiLanguage()); assertTrue(prefs.readLegalTermsAccepted())
        assertTrue(prefs.readDanceReminder().enabled)
    }

    @Test fun malformedLegacyHotFieldDoesNotPartiallyCopyEarlierFieldsOrMarkSuccess() = runTest {
        val store = InMemoryPreferencesDataStore()
        val invalid = JsonObject(legacy.toMutableMap().apply { put(SettingsKeys.LEGAL_TERMS_ACCEPTED, JsonPrimitive("yes")) })
        assertFails { DataStoreReadWriteUserPrefs(store).migrateVerifiedAndroidLegacySettingsIfEmpty(invalid) }
        assertTrue(store.data.first().asMap().isEmpty())
    }

    @Test fun oldGenericMarkerWithoutUserValuesDoesNotHideVerifiedLegacySettings() = runTest {
        val store = InMemoryPreferencesDataStore(mutablePreferencesOf(PrefsPreferenceKeys.prefsMigratedFromFlutterV1 to true))
        val prefs = DataStoreReadWriteUserPrefs(store)
        prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(legacy)
        assertEquals(UiLanguage.EN, prefs.readUiLanguage()); assertTrue(prefs.readLegalTermsAccepted())
        assertEquals(true, store.data.first()[PrefsPreferenceKeys.androidVerifiedLegacyHotPrefsV1])
    }

    @Test fun missingLegacyConsentNeverCreatesAcceptance() = runTest {
        val store = InMemoryPreferencesDataStore()
        val prefs = DataStoreReadWriteUserPrefs(store)
        prefs.migrateVerifiedAndroidLegacySettingsIfEmpty(buildJsonObject { put(SettingsKeys.UI_LANGUAGE, "es") })
        assertEquals(UiLanguage.ES, prefs.readUiLanguage()); assertFalse(prefs.readLegalTermsAccepted())
        assertFalse(prefs.readDanceReminder().enabled)
    }
}
