package com.onlyillegal.reelvault

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.prefs.VaultSettings
import com.onlyillegal.reelvault.data.storage.StorageUsage
import com.onlyillegal.reelvault.ui.components.LiquidGlassDock
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.NsfwConfirmDialog
import com.onlyillegal.reelvault.ui.components.VaultTab
import com.onlyillegal.reelvault.ui.player.PooledReelPlayer
import com.onlyillegal.reelvault.ui.screens.AddScreen
import com.onlyillegal.reelvault.ui.screens.SettingsSheet
import com.onlyillegal.reelvault.ui.screens.VaultFeedScreen
import com.onlyillegal.reelvault.ui.screens.VaultGridScreen
import com.onlyillegal.reelvault.ui.screens.WebViewCookieActivity
import com.onlyillegal.reelvault.ui.theme.ReelVaultTheme
import com.onlyillegal.reelvault.ui.theme.VaultColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var pooledPlayer: PooledReelPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ReelVaultApp
        val reelDao = app.database.reelDao()
        val taskDao = app.database.downloadTaskDao()
        val storage = app.storageManager
        val prefs = app.preferences
        val scheduler = app.downloadScheduler

        pooledPlayer = PooledReelPlayer(this)

        setContent {
            ReelVaultTheme {
                val scope = rememberCoroutineScope()
                val lifecycleOwner = LocalLifecycleOwner.current

                // Reactive data streams
                val sfwReels by reelDao.observeByCategory(VaultCategory.SFW).collectAsState(emptyList())
                val nsfwReels by reelDao.observeByCategory(VaultCategory.NSFW).collectAsState(emptyList())
                val downloadTasks by taskDao.observeActiveAndFailed().collectAsState(emptyList())
                val settings by prefs.settingsFlow.collectAsState(VaultSettings())

                // Default Launch Screen MUST ALWAYS be the center Add tab on every cold launch
                var activeTab by remember { mutableStateOf(VaultTab.ADD) }
                var isNsfwUnlocked by remember { mutableStateOf(false) }
                var showNsfwConfirm by remember { mutableStateOf(false) }
                var nsfwExportConfirmOpen by remember { mutableStateOf(false) }

                var sfwGridMode by remember { mutableStateOf(false) }
                var nsfwGridMode by remember { mutableStateOf(false) }

                var showSettings by remember { mutableStateOf(false) }
                var storageUsage by remember { mutableStateOf<StorageUsage?>(null) }
                var hasCookies by remember { mutableStateOf(storage.hasCookies()) }
                var isUpdatingExtractor by remember { mutableStateOf(false) }
                var extractorStatus by remember { mutableStateOf<String?>(null) }

                var isMuted by remember { mutableStateOf(settings.startMuted) }
                var toastMessage by remember { mutableStateOf<String?>(null) }

                // Independent pager states for SFW and NSFW feeds
                val sfwPagerState = rememberPagerState(pageCount = { sfwReels.size.coerceAtLeast(1) })
                val nsfwPagerState = rememberPagerState(pageCount = { nsfwReels.size.coerceAtLeast(1) })

                // Clamp pager indices if items are removed
                LaunchedEffect(sfwReels.size) {
                    if (sfwReels.isNotEmpty() && sfwPagerState.currentPage >= sfwReels.size) {
                        sfwPagerState.scrollToPage(sfwReels.lastIndex)
                    }
                }
                LaunchedEffect(nsfwReels.size) {
                    if (nsfwReels.isNotEmpty() && nsfwPagerState.currentPage >= nsfwReels.size) {
                        nsfwPagerState.scrollToPage(nsfwReels.lastIndex)
                    }
                }

                // Sync initial mute setting when DataStore loads
                LaunchedEffect(settings.startMuted) {
                    isMuted = settings.startMuted
                }

                // Dynamic FLAG_SECURE hardening whenever NSFW confirmation, feed, grid, or export prompt is active
                val secureRequired = showNsfwConfirm || activeTab == VaultTab.NSFW || nsfwExportConfirmOpen
                LaunchedEffect(secureRequired) {
                    if (secureRequired) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                // Auto-lock NSFW & pause player whenever app goes to background (ON_STOP)
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_STOP -> {
                                pooledPlayer.pause()
                                showNsfwConfirm = false
                                nsfwExportConfirmOpen = false
                                isNsfwUnlocked = false
                                if (activeTab == VaultTab.NSFW) {
                                    activeTab = VaultTab.ADD
                                }
                            }
                            Lifecycle.Event.ON_RESUME -> {
                                hasCookies = storage.hasCookies()
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                // Auto-dismiss quiet glass toast pill
                LaunchedEffect(toastMessage) {
                    if (toastMessage != null) {
                        delay(2000L)
                        toastMessage = null
                    }
                }

                // Refresh storage breakdown when Settings opens
                LaunchedEffect(showSettings) {
                    if (showSettings) {
                        storageUsage = storage.calculateStorageUsage()
                        hasCookies = storage.hasCookies()
                    }
                }

                fun showToast(msg: String) {
                    toastMessage = msg
                }

                fun saveReelToGallery(reel: ReelEntity) {
                    scope.launch {
                        val res = storage.exportVideoToGallery(reel)
                        res.fold(
                            onSuccess = {
                                reelDao.setSavedToGallery(reel.id, true)
                                showToast("Saved to Movies/ReelVault")
                            },
                            onFailure = { showToast(it.message ?: "Export failed") }
                        )
                    }
                }

                fun batchSaveToGallery(items: List<ReelEntity>) {
                    scope.launch {
                        var saved = 0
                        for (reel in items) {
                            if (storage.exportVideoToGallery(reel).isSuccess) {
                                reelDao.setSavedToGallery(reel.id, true)
                                saved++
                            }
                        }
                        showToast("Saved $saved to Gallery")
                    }
                }

                fun moveReelCategory(reel: ReelEntity) {
                    scope.launch {
                        val target = reel.category.opposite()
                        val (newVideo, newThumb) = storage.moveClipFiles(reel, target)
                        reelDao.moveCategory(reel.id, target, newVideo, newThumb)
                        showToast(if (target == VaultCategory.NSFW) "Moved to Private" else "Moved to Vault")
                    }
                }

                fun batchMoveCategory(items: List<ReelEntity>) {
                    scope.launch {
                        items.forEach { reel ->
                            val target = reel.category.opposite()
                            val (newVideo, newThumb) = storage.moveClipFiles(reel, target)
                            reelDao.moveCategory(reel.id, target, newVideo, newThumb)
                        }
                        showToast("Moved ${items.size} clips")
                    }
                }

                fun deleteReel(reel: ReelEntity) {
                    scope.launch {
                        storage.deleteClipFiles(reel)
                        reelDao.delete(reel)
                        showToast("Deleted")
                    }
                }

                fun batchDelete(items: List<ReelEntity>) {
                    scope.launch {
                        items.forEach { storage.deleteClipFiles(it) }
                        reelDao.deleteByIds(items.map { it.id })
                        showToast("Deleted ${items.size} clips")
                    }
                }

                fun exportAndRemove(reel: ReelEntity) {
                    scope.launch {
                        val res = storage.exportVideoToGallery(reel)
                        res.fold(
                            onSuccess = {
                                storage.deleteClipFiles(reel)
                                reelDao.delete(reel)
                                showToast("Exported & removed from vault")
                            },
                            onFailure = { showToast(it.message ?: "Export failed") }
                        )
                    }
                }

                fun enterNsfwAfterGate() {
                    if (settings.biometricEnabled) {
                        authenticateBiometricOrPin(
                            onSuccess = {
                                showNsfwConfirm = false
                                isNsfwUnlocked = true
                                activeTab = VaultTab.NSFW
                            },
                            onError = { msg ->
                                showNsfwConfirm = false
                                showToast(msg)
                            }
                        )
                    } else {
                        showNsfwConfirm = false
                        isNsfwUnlocked = true
                        activeTab = VaultTab.NSFW
                    }
                }

                // Pause playback whenever not inside an active feed screen
                LaunchedEffect(activeTab, sfwGridMode, nsfwGridMode) {
                    val inFeed = (activeTab == VaultTab.SFW && !sfwGridMode) ||
                        (activeTab == VaultTab.NSFW && !nsfwGridMode && isNsfwUnlocked)
                    if (!inFeed) {
                        pooledPlayer.pause()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(VaultColors.PitchBlack)
                ) {
                    when (activeTab) {
                        VaultTab.ADD -> {
                            AddScreen(
                                tasks = downloadTasks,
                                onEnqueue = { url, category -> scheduler.enqueue(url, category) },
                                onRetry = { scheduler.retry(it) },
                                onDismiss = { scheduler.cancel(it) },
                                onOpenSettings = { showSettings = true },
                                onShowMessage = ::showToast
                            )
                        }

                        VaultTab.SFW -> {
                            if (sfwGridMode) {
                                VaultGridScreen(
                                    category = VaultCategory.SFW,
                                    reels = sfwReels,
                                    onSelectClip = { index ->
                                        sfwGridMode = false
                                        scope.launch { sfwPagerState.scrollToPage(index) }
                                    },
                                    onSwitchToFeed = { sfwGridMode = false },
                                    onBatchSaveToGallery = ::batchSaveToGallery,
                                    onBatchMoveCategory = ::batchMoveCategory,
                                    onBatchDelete = ::batchDelete,
                                    onNsfwExportConfirmChange = {}
                                )
                            } else {
                                VaultFeedScreen(
                                    category = VaultCategory.SFW,
                                    reels = sfwReels,
                                    pagerState = sfwPagerState,
                                    player = pooledPlayer,
                                    isMuted = isMuted,
                                    autoNext = settings.autoNext,
                                    isActiveScreen = activeTab == VaultTab.SFW && !sfwGridMode,
                                    onToggleMute = {
                                        isMuted = !isMuted
                                        pooledPlayer.setMuted(isMuted)
                                    },
                                    onToggleAutoNext = {
                                        scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                    },
                                    onOpenGrid = { sfwGridMode = true },
                                    onToggleFavorite = { reel ->
                                        scope.launch { reelDao.setFavorite(reel.id, !reel.isFavorite) }
                                    },
                                    onSaveToGallery = ::saveReelToGallery,
                                    onMoveCategory = ::moveReelCategory,
                                    onSaveFramePng = { reel, pos ->
                                        scope.launch {
                                            storage.saveCurrentFramePng(reel, pos).fold(
                                                onSuccess = { showToast("Frame saved to Pictures/ReelVault") },
                                                onFailure = { showToast(it.message ?: "Frame export failed") }
                                            )
                                        }
                                    },
                                    onExtractAudioM4a = { reel ->
                                        scope.launch {
                                            storage.extractAudioM4a(reel).fold(
                                                onSuccess = { showToast("Audio saved to Music/ReelVault") },
                                                onFailure = { showToast(it.message ?: "Audio export failed") }
                                            )
                                        }
                                    },
                                    onExportAndRemove = ::exportAndRemove,
                                    onDelete = ::deleteReel,
                                    onMarkWatched = { reel ->
                                        if (!reel.isWatched) {
                                            scope.launch { reelDao.markWatched(reel.id) }
                                        }
                                    },
                                    onNsfwExportConfirmChange = {}
                                )
                            }
                        }

                        VaultTab.NSFW -> {
                            if (isNsfwUnlocked) {
                                if (nsfwGridMode) {
                                    VaultGridScreen(
                                        category = VaultCategory.NSFW,
                                        reels = nsfwReels,
                                        onSelectClip = { index ->
                                            nsfwGridMode = false
                                            scope.launch { nsfwPagerState.scrollToPage(index) }
                                        },
                                        onSwitchToFeed = { nsfwGridMode = false },
                                        onBatchSaveToGallery = ::batchSaveToGallery,
                                        onBatchMoveCategory = ::batchMoveCategory,
                                        onBatchDelete = ::batchDelete,
                                        onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                    )
                                } else {
                                    VaultFeedScreen(
                                        category = VaultCategory.NSFW,
                                        reels = nsfwReels,
                                        pagerState = nsfwPagerState,
                                        player = pooledPlayer,
                                        isMuted = isMuted,
                                        autoNext = settings.autoNext,
                                        isActiveScreen = activeTab == VaultTab.NSFW && !nsfwGridMode,
                                        onToggleMute = {
                                            isMuted = !isMuted
                                            pooledPlayer.setMuted(isMuted)
                                        },
                                        onToggleAutoNext = {
                                            scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                        },
                                        onOpenGrid = { nsfwGridMode = true },
                                        onToggleFavorite = { reel ->
                                            scope.launch { reelDao.setFavorite(reel.id, !reel.isFavorite) }
                                        },
                                        onSaveToGallery = ::saveReelToGallery,
                                        onMoveCategory = ::moveReelCategory,
                                        onSaveFramePng = { reel, pos ->
                                            scope.launch {
                                                storage.saveCurrentFramePng(reel, pos).fold(
                                                    onSuccess = { showToast("Frame saved to Pictures/ReelVault") },
                                                    onFailure = { showToast(it.message ?: "Frame export failed") }
                                                )
                                            }
                                        },
                                        onExtractAudioM4a = { reel ->
                                            scope.launch {
                                                storage.extractAudioM4a(reel).fold(
                                                    onSuccess = { showToast("Audio saved to Music/ReelVault") },
                                                    onFailure = { showToast(it.message ?: "Audio export failed") }
                                                )
                                            }
                                        },
                                        onExportAndRemove = ::exportAndRemove,
                                        onDelete = ::deleteReel,
                                        onMarkWatched = { reel ->
                                            if (!reel.isWatched) {
                                                scope.launch { reelDao.markWatched(reel.id) }
                                            }
                                        },
                                        onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                    )
                                }
                            }
                        }
                    }

                    // Floating Liquid Glass Dock (3 icons, zero text labels)
                    LiquidGlassDock(
                        activeTab = activeTab,
                        onSfwTap = {
                            activeTab = VaultTab.SFW
                        },
                        onSfwDoubleTap = {
                            if (activeTab == VaultTab.SFW) {
                                sfwGridMode = !sfwGridMode
                            } else {
                                activeTab = VaultTab.SFW
                            }
                        },
                        onAddTap = {
                            activeTab = VaultTab.ADD
                        },
                        onNsfwTap = {
                            if (activeTab != VaultTab.NSFW || !isNsfwUnlocked) {
                                showNsfwConfirm = true
                            }
                        },
                        onNsfwDoubleTap = {
                            if (activeTab == VaultTab.NSFW && isNsfwUnlocked) {
                                nsfwGridMode = !nsfwGridMode
                            } else {
                                showNsfwConfirm = true
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    // Discreet Liquid Glass toast pill
                    AnimatedVisibility(
                        visible = toastMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 96.dp)
                    ) {
                        LiquidGlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            fillColor = VaultColors.GlassFillStrong,
                            borderColor = VaultColors.GlassBorderSpecular
                        ) {
                            Text(
                                text = toastMessage.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = VaultColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                }

                // Mandatory NSFW Confirmation Gate
                if (showNsfwConfirm) {
                    NsfwConfirmDialog(
                        biometricRequired = settings.biometricEnabled,
                        onCancel = { showNsfwConfirm = false },
                        onConfirm = ::enterNsfwAfterGate
                    )
                }

                // Settings Modal Sheet
                if (showSettings) {
                    SettingsSheet(
                        settings = settings,
                        storageUsage = storageUsage,
                        hasCookies = hasCookies,
                        isUpdatingExtractor = isUpdatingExtractor,
                        extractorStatus = extractorStatus,
                        onDismiss = { showSettings = false },
                        onUpdateExtractor = {
                            isUpdatingExtractor = true
                            extractorStatus = "Updating nightly yt-dlp..."
                            scope.launch {
                                val res = app.extractor.updateExtractor()
                                isUpdatingExtractor = false
                                res.fold(
                                    onSuccess = { status ->
                                        extractorStatus = status
                                        val v = app.extractor.currentVersion() ?: "nightly"
                                        prefs.recordExtractorUpdate(v)
                                        showToast(status)
                                    },
                                    onFailure = { err ->
                                        extractorStatus = "Update failed"
                                        showToast(err.message ?: "Extractor update failed")
                                    }
                                )
                            }
                        },
                        onOpenCookieLogin = {
                            showSettings = false
                            startActivity(Intent(this@MainActivity, WebViewCookieActivity::class.java))
                        },
                        onClearCookies = {
                            storage.clearCookies()
                            hasCookies = false
                            showToast("Cookies cleared")
                        },
                        onToggleBiometric = { enabled ->
                            scope.launch { prefs.setBiometricEnabled(enabled) }
                        },
                        onToggleAutoNext = { autoNext ->
                            scope.launch { prefs.setAutoNext(autoNext) }
                        },
                        onToggleStartMuted = { muted ->
                            scope.launch { prefs.setStartMuted(muted) }
                        },
                        onClearTemp = {
                            scope.launch {
                                storage.clearTempFiles()
                                storageUsage = storage.calculateStorageUsage()
                                showToast("Temp cache cleaned")
                            }
                        }
                    )
                }
            }
        }
    }

    private fun authenticateBiometricOrPin(
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val canAuth = manager.canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            // Device has no biometric or screen lock enrolled; fall back to confirmation already accepted
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify identity")
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }

    override fun onDestroy() {
        pooledPlayer.release()
        super.onDestroy()
    }
}
