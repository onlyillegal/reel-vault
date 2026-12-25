package com.onlyillegal.reelvault

import android.app.Application
import com.onlyillegal.reelvault.data.db.ReelVaultDatabase
import com.onlyillegal.reelvault.data.extractor.SecureCookieStore
import com.onlyillegal.reelvault.data.extractor.VideoExtractor
import com.onlyillegal.reelvault.data.extractor.YtDlpVideoExtractor
import com.onlyillegal.reelvault.data.prefs.VaultPreferences
import com.onlyillegal.reelvault.data.storage.VaultStorageManager
import com.onlyillegal.reelvault.share.DirectShareHelper
import com.onlyillegal.reelvault.worker.DownloadScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReelVaultApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: ReelVaultDatabase
        private set

    lateinit var storageManager: VaultStorageManager
        private set

    lateinit var secureCookieStore: SecureCookieStore
        private set

    lateinit var preferences: VaultPreferences
        private set

    lateinit var extractor: VideoExtractor
        private set

    lateinit var downloadScheduler: DownloadScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        database = ReelVaultDatabase.getInstance(this)
        storageManager = VaultStorageManager(this)
        secureCookieStore = SecureCookieStore(this).also {
            it.migrateFromLegacyFileIfNeeded(storageManager.cookiesFile)
        }
        preferences = VaultPreferences(this)
        extractor = YtDlpVideoExtractor(this)
        downloadScheduler = DownloadScheduler(
            context = this,
            taskDao = database.downloadTaskDao(),
            reelDao = database.reelDao(),
            extractor = extractor,
            appScope = appScope,
            secureCookieStore = secureCookieStore,
            tempDir = storageManager.tempDir,
            cookiesEnabledProvider = { preferences.settingsFlow.first().cookiesEnabled }
        )

        DirectShareHelper.publishShortcuts(this)
    }

    fun backgroundScopeLaunch(block: suspend CoroutineScope.() -> Unit) {
        appScope.launch(block = block)
    }
}
