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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.retryWhen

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

    /** Withdrawing takes effect at once, even when the file cannot be written. */
    private val withdrawn = MutableStateFlow(false)

    override val ownerUid: Flow<String?> =
        store.data
            .retryWhen { error, _ ->
                (error is IOException).also {
                    if (it) {
                        emit(emptyPreferences())
                        delay(READ_RETRY_MILLIS)
                    }
                }
            }
            .combine(withdrawn) { saved, withdrawn -> if (withdrawn) null else saved[OWNER] }

    override suspend fun save(ownerUid: String?): Boolean {
        if (ownerUid == null) withdrawn.value = true
        return try {
            store.edit { if (ownerUid == null) it.remove(OWNER) else it[OWNER] = ownerUid }
            if (ownerUid != null) withdrawn.value = false
            true
        } catch (_: IOException) {
            false
        }
    }

    private companion object {
        const val READ_RETRY_MILLIS = 5_000L
        val OWNER = stringPreferencesKey("opted_in_owner")
    }
}
