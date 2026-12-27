package com.example.ironpath.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** A missing, unreadable or corrupt file always means "off". */
@Singleton
class DataStoreAutoBackupConsentStore
internal constructor(scope: CoroutineScope, file: () -> File) : AutoBackupConsentStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @AutoBackupScope scope: CoroutineScope,
    ) : this(scope, { context.preferencesDataStoreFile("ironpath_auto_backup") })

    private val store: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = file,
        )

    override val ownerUid: Flow<String?> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { it[OWNER] }

    override suspend fun save(ownerUid: String?): Boolean =
        try {
            store.edit { if (ownerUid == null) it.remove(OWNER) else it[OWNER] = ownerUid }
            true
        } catch (_: IOException) {
            false
        }

    private companion object {
        val OWNER = stringPreferencesKey("opted_in_owner")
    }
}
