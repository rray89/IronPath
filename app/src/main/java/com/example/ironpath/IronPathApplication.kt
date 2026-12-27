package com.example.ironpath

import android.app.Application
import com.example.ironpath.domain.backup.AutoBackupController
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class IronPathApplication : Application() {
    @Inject lateinit var autoBackup: AutoBackupController

    override fun onCreate() {
        super.onCreate()
        autoBackup.start()
    }
}
