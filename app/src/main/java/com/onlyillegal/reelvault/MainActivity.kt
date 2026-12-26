package com.onlyillegal.reelvault

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onlyillegal.reelvault.data.backup.BackupRestoreResult
import com.onlyillegal.reelvault.data.backup.VaultBackupManager
import com.onlyillegal.reelvault.data.db.MediaFilter
import com.onlyillegal.reelvault.data.db.MediaType
import com.onlyillegal.reelvault.data.db.PlaylistEntity
import com.onlyillegal.reelvault.data.db.PlaylistItemCrossRef
import com.onlyillegal.reelvault.data.db.ReelEntity
import com.onlyillegal.reelvault.data.db.VaultCategory
import com.onlyillegal.reelvault.data.prefs.VaultSettings
import com.onlyillegal.reelvault.data.share.SharePackItem
import com.onlyillegal.reelvault.data.storage.StorageUsage
import com.onlyillegal.reelvault.ui.components.FormatUtils
import com.onlyillegal.reelvault.ui.components.GlassConfig
import com.onlyillegal.reelvault.ui.components.GlassConfirmDialog
import com.onlyillegal.reelvault.ui.components.LiquidGlassDock
import com.onlyillegal.reelvault.ui.components.LiquidGlassSurface
import com.onlyillegal.reelvault.ui.components.LocalGlassConfig
import com.onlyillegal.reelvault.ui.components.NsfwConfirmDialog
import com.onlyillegal.reelvault.ui.components.VaultTab
import com.onlyillegal.reelvault.ui.player.MusicPlayerController
import com.onlyillegal.reelvault.ui.player.PooledReelPlayer
import com.onlyillegal.reelvault.ui.screens.AddScreen
import com.onlyillegal.reelvault.ui.screens.InAppBrowserScreen
import com.onlyillegal.reelvault.ui.screens.MusicMiniPlayerBar
import com.onlyillegal.reelvault.ui.screens.MusicScreen
import com.onlyillegal.reelvault.ui.screens.NowPlayingScreen
import com.onlyillegal.reelvault.ui.screens.PhotoViewerScreen
import com.onlyillegal.reelvault.ui.screens.SettingsScreen
import com.onlyillegal.reelvault.ui.screens.VaultFeedScreen
import com.onlyillegal.reelvault.ui.screens.VaultGridScreen
import com.onlyillegal.reelvault.ui.screens.VideoWatchScreen
import com.onlyillegal.reelvault.ui.screens.WebViewCookieActivity
import com.onlyillegal.reelvault.ui.screens.circularStartPage
import com.onlyillegal.reelvault.ui.screens.circularVirtualPageCount
import com.onlyillegal.reelvault.ui.theme.ReelVaultTheme
import com.onlyillegal.reelvault.ui.theme.VaultColors
import com.onlyillegal.reelvault.worker.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private sealed interface SectionViewMode {
    data object Grid : SectionViewMode
    data class AllViewer(val startId: String) : SectionViewMode
    data class VideoViewer(val startId: String) : SectionViewMode
    data class WatchVideo(val startId: String) : SectionViewMode
    data class PhotoViewer(val startId: String) : SectionViewMode
}

class MainActivity : FragmentActivity() {

    private lateinit var pooledPlayer: PooledReelPlayer
    private lateinit var musicController: MusicPlayerController
    private var pendingOpenTabName = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(DownloadWorker.EXTRA_OPEN_TAB)?.let { tabName ->
            pendingOpenTabName.value = tabName
            intent.removeExtra(DownloadWorker.EXTRA_OPEN_TAB)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        intent?.getStringExtra(DownloadWorker.EXTRA_OPEN_TAB)?.let { tabName ->
            pendingOpenTabName.value = tabName
            intent?.removeExtra(DownloadWorker.EXTRA_OPEN_TAB)
        }

        val app = application as ReelVaultApp
        val reelDao = app.database.reelDao()
        val playlistDao = app.database.playlistDao()
        val taskDao = app.database.downloadTaskDao()
        val storage = app.storageManager
        val prefs = app.preferences
        val scheduler = app.downloadScheduler

        pooledPlayer = PooledReelPlayer(this)
        musicController = MusicPlayerController(
            context = this,
            onPlaybackStarted = { pooledPlayer.pause() }
        )

        setContent {
            ReelVaultTheme {
                val scope = rememberCoroutineScope()
                val lifecycleOwner = LocalLifecycleOwner.current

                val sfwAll by reelDao.observeByCategory(VaultCategory.SFW).collectAsState(emptyList())
                val nsfwAll by reelDao.observeByCategory(VaultCategory.NSFW).collectAsState(emptyList())
                val musicAll by reelDao.observeByCategory(VaultCategory.MUSIC).collectAsState(emptyList())
                val sfwPlaylists by playlistDao.observeByCategory(VaultCategory.SFW).collectAsState(emptyList())
                val nsfwPlaylists by playlistDao.observeByCategory(VaultCategory.NSFW).collectAsState(emptyList())
                val musicPlaylists by playlistDao.observeByCategory(VaultCategory.MUSIC).collectAsState(emptyList())
                val sfwCrossRefs by playlistDao.observeCrossRefsByCategory(VaultCategory.SFW).collectAsState(emptyList())
                val nsfwCrossRefs by playlistDao.observeCrossRefsByCategory(VaultCategory.NSFW).collectAsState(emptyList())
                val musicCrossRefs by playlistDao.observeCrossRefsByCategory(VaultCategory.MUSIC).collectAsState(emptyList())
                val downloadTasks by taskDao.observeActiveAndFailed().collectAsState(emptyList())
                val settings by prefs.settingsFlow.collectAsState(VaultSettings())
                var restoreSummaryResult by remember { mutableStateOf<BackupRestoreResult?>(null) }

                val musicQueue by musicController.queue.collectAsState()
                val currentMusicTrack by musicController.currentTrack.collectAsState()
                val currentMusicIndex by musicController.currentIndex.collectAsState()
                val isMusicPlaying by musicController.isPlaying.collectAsState()
                val musicPositionMs by musicController.positionMs.collectAsState()
                val musicDurationMs by musicController.durationMs.collectAsState()
                val musicShuffleEnabled by musicController.shuffleEnabled.collectAsState()
                val musicRepeatMode by musicController.repeatMode.collectAsState()
                val isVideoPlaying by pooledPlayer.isPlaying.collectAsState()
                var showNowPlaying by remember { mutableStateOf(false) }

                LaunchedEffect(isVideoPlaying) {
                    if (isVideoPlaying) musicController.pause()
                }

                val sfwShortsAndPhotos = remember(sfwAll) {
                    sfwAll.filter { it.isShortVideo || it.mediaType == MediaType.PHOTO }
                }
                val sfwLongVideos = remember(sfwAll) { sfwAll.filter { it.isLongVideo } }
                val sfwPhotos = remember(sfwAll) { sfwAll.filter { it.mediaType == MediaType.PHOTO } }
                val nsfwShortsAndPhotos = remember(nsfwAll) {
                    nsfwAll.filter { it.isShortVideo || it.mediaType == MediaType.PHOTO }
                }
                val nsfwLongVideos = remember(nsfwAll) { nsfwAll.filter { it.isLongVideo } }
                val nsfwPhotos = remember(nsfwAll) { nsfwAll.filter { it.mediaType == MediaType.PHOTO } }

                // Lazily backfill width/height for older saved videos where dimensions are missing
                val attemptedDimensionIds = remember { mutableSetOf<String>() }
                LaunchedEffect(sfwAll, nsfwAll) {
                    val pending = (sfwAll + nsfwAll).filter { item ->
                        item.mediaType == MediaType.VIDEO &&
                            (item.width == 0 || item.height == 0) &&
                            item.id !in attemptedDimensionIds
                    }
                    if (pending.isNotEmpty()) {
                        pending.forEach { attemptedDimensionIds.add(it.id) }
                        scope.launch(Dispatchers.IO) {
                            pending.forEach { item ->
                                val f = File(item.localVideoPath)
                                if (f.exists()) {
                                    val (w, h) = storage.readVideoDimensions(f)
                                    if (w > 0 && h > 0) {
                                        reelDao.updateDimensions(item.id, w, h)
                                    }
                                }
                            }
                        }
                    }
                }

                // Cold launch defaults to Main Vault (VaultTab.SFW, never Private)
                var activeTab by remember { mutableStateOf(VaultTab.SFW) }
                var appliedInitialTab by remember { mutableStateOf(false) }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = {}
                )

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (!appliedInitialTab && pendingOpenTabName.value == null) {
                        val initial = prefs.settingsFlow.first()
                        activeTab = if (initial.defaultLaunchTab == "ADD") VaultTab.ADD else VaultTab.SFW
                        appliedInitialTab = true
                    }
                }

                // Grid/Home-first navigation modes for Main Vault & Private sections
                var sfwViewMode by remember { mutableStateOf<SectionViewMode>(SectionViewMode.Grid) }
                var nsfwViewMode by remember { mutableStateOf<SectionViewMode>(SectionViewMode.Grid) }
                var sfwFilter by remember { mutableStateOf(MediaFilter.ALL) }
                var nsfwFilter by remember { mutableStateOf(MediaFilter.ALL) }
                var isFullscreen by remember { mutableStateOf(false) }
                var isLandscapeFullscreen by remember { mutableStateOf(false) }
                var showInAppBrowser by remember { mutableStateOf(false) }

                // Locked section gate state
                var isNsfwUnlocked by remember { mutableStateOf(false) }
                var showNsfwConfirm by remember { mutableStateOf(false) }
                var nsfwExportConfirmOpen by remember { mutableStateOf(false) }

                // Settings & extractor status
                var storageUsage by remember { mutableStateOf<StorageUsage?>(null) }
                var hasCookies by remember { mutableStateOf(app.secureCookieStore.hasCookies()) }
                var savedCookieDomains by remember {
                    mutableStateOf(parseSavedCookieDomains(app.secureCookieStore.getCookies()))
                }
                var isUpdatingExtractor by remember { mutableStateOf(false) }
                var extractorStatus by remember { mutableStateOf<String?>(null) }

                var isMuted by remember { mutableStateOf(settings.startMuted) }
                var toastMessage by remember { mutableStateOf<String?>(null) }

                // Independent circular pagers for unified All feeds and Shorts-only feeds
                val sfwAllPagerState = rememberPagerState(
                    initialPage = circularStartPage(0, sfwAll.size),
                    pageCount = { circularVirtualPageCount(sfwAll.size) }
                )
                val nsfwAllPagerState = rememberPagerState(
                    initialPage = circularStartPage(0, nsfwAll.size),
                    pageCount = { circularVirtualPageCount(nsfwAll.size) }
                )
                val sfwPagerState = rememberPagerState(
                    initialPage = circularStartPage(0, sfwShortsAndPhotos.size),
                    pageCount = { circularVirtualPageCount(sfwShortsAndPhotos.size) }
                )
                val nsfwPagerState = rememberPagerState(
                    initialPage = circularStartPage(0, nsfwShortsAndPhotos.size),
                    pageCount = { circularVirtualPageCount(nsfwShortsAndPhotos.size) }
                )

                LaunchedEffect(sfwAll.size) {
                    if (sfwAll.size <= 1 && sfwAllPagerState.currentPage != 0) {
                        sfwAllPagerState.scrollToPage(0)
                    }
                }
                LaunchedEffect(nsfwAll.size) {
                    if (nsfwAll.size <= 1 && nsfwAllPagerState.currentPage != 0) {
                        nsfwAllPagerState.scrollToPage(0)
                    }
                }
                LaunchedEffect(sfwShortsAndPhotos.size) {
                    if (sfwShortsAndPhotos.size <= 1 && sfwPagerState.currentPage != 0) {
                        sfwPagerState.scrollToPage(0)
                    }
                }
                LaunchedEffect(nsfwShortsAndPhotos.size) {
                    if (nsfwShortsAndPhotos.size <= 1 && nsfwPagerState.currentPage != 0) {
                        nsfwPagerState.scrollToPage(0)
                    }
                }

                LaunchedEffect(settings.startMuted) {
                    isMuted = settings.startMuted
                }

                // Track viewer & watch-screen modes
                val inWatchVideo = (activeTab == VaultTab.SFW && sfwViewMode is SectionViewMode.WatchVideo) ||
                    (activeTab == VaultTab.NSFW && isNsfwUnlocked && nsfwViewMode is SectionViewMode.WatchVideo)
                val inAnyViewer = (activeTab == VaultTab.SFW && sfwViewMode !is SectionViewMode.Grid) ||
                    (activeTab == VaultTab.NSFW && isNsfwUnlocked && nsfwViewMode !is SectionViewMode.Grid)

                LaunchedEffect(inAnyViewer, inWatchVideo) {
                    if (!inAnyViewer && isFullscreen) isFullscreen = false
                    if (!inWatchVideo && isLandscapeFullscreen) isLandscapeFullscreen = false
                }

                // Toggle orientation & immersive sticky system bars cleanly for fullscreen landscape
                LaunchedEffect(isFullscreen, isLandscapeFullscreen) {
                    requestedOrientation = if (isLandscapeFullscreen) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    if (isFullscreen || isLandscapeFullscreen) {
                        controller.systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                }

                // Handle system Back cleanly inside non-WatchVideo viewers -> return to home/grid
                BackHandler(enabled = inAnyViewer && !inWatchVideo) {
                    isFullscreen = false
                    isLandscapeFullscreen = false
                    if (activeTab == VaultTab.SFW) sfwViewMode = SectionViewMode.Grid
                    if (activeTab == VaultTab.NSFW) nsfwViewMode = SectionViewMode.Grid
                }

                // Dynamic FLAG_SECURE hardening
                val secureRequired = settings.alwaysSecureWindow ||
                    showNsfwConfirm ||
                    activeTab == VaultTab.NSFW ||
                    nsfwExportConfirmOpen
                LaunchedEffect(secureRequired) {
                    if (secureRequired) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                // Auto-lock locked section & pause playback on ON_STOP
                DisposableEffect(lifecycleOwner, settings.autoLockOnStop) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_STOP -> {
                                pooledPlayer.pause()
                                if (settings.autoLockOnStop) {
                                    showNsfwConfirm = false
                                    nsfwExportConfirmOpen = false
                                    isNsfwUnlocked = false
                                    nsfwViewMode = SectionViewMode.Grid
                                    isFullscreen = false
                                    isLandscapeFullscreen = false
                                    if (activeTab == VaultTab.NSFW) {
                                        activeTab = VaultTab.SFW
                                    }
                                }
                            }
                            Lifecycle.Event.ON_RESUME -> {
                                hasCookies = app.secureCookieStore.hasCookies()
                                savedCookieDomains = parseSavedCookieDomains(app.secureCookieStore.getCookies())
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(toastMessage) {
                    if (toastMessage != null) {
                        delay(2200L)
                        toastMessage = null
                    }
                }

                LaunchedEffect(activeTab) {
                    if (activeTab == VaultTab.SETTINGS) {
                        storageUsage = storage.calculateStorageUsage()
                        hasCookies = app.secureCookieStore.hasCookies()
                        savedCookieDomains = parseSavedCookieDomains(app.secureCookieStore.getCookies())
                    }
                }

                fun showToast(msg: String) {
                    toastMessage = msg
                }

                fun saveItemToGallery(entity: ReelEntity) {
                    scope.launch {
                        storage.exportMediaToGallery(entity).fold(
                            onSuccess = { count ->
                                reelDao.setSavedToGallery(entity.id, true)
                                val dest = if (entity.mediaType == MediaType.VIDEO) "Movies/ReelVault"
                                else "Pictures/ReelVault"
                                showToast(if (count > 1) "Saved $count originals to $dest" else "Saved original to $dest")
                            },
                            onFailure = { showToast(it.message ?: "Export failed") }
                        )
                    }
                }

                fun saveSinglePhotoSlide(entity: ReelEntity, slidePath: String) {
                    scope.launch {
                        storage.exportSinglePhotoToGallery(entity, slidePath).fold(
                            onSuccess = {
                                reelDao.setSavedToGallery(entity.id, true)
                                showToast("Saved original to Pictures/ReelVault")
                            },
                            onFailure = { showToast(it.message ?: "Export failed") }
                        )
                    }
                }

                fun batchSaveToGallery(items: List<ReelEntity>) {
                    scope.launch {
                        var total = 0
                        for (item in items) {
                            storage.exportMediaToGallery(item).onSuccess { count ->
                                reelDao.setSavedToGallery(item.id, true)
                                total += count
                            }
                        }
                        showToast("Saved $total original file(s)")
                    }
                }

                fun moveItemCategory(entity: ReelEntity) {
                    scope.launch {
                        val target = entity.category.opposite()
                        val (newPrimary, newThumb, newCarousel) = storage.moveClipFiles(entity, target)
                        playlistDao.removeReelFromAllPlaylists(entity.id)
                        reelDao.moveCategory(entity.id, target, newPrimary, newThumb, newCarousel)
                        if (activeTab == VaultTab.SFW && sfwViewMode !is SectionViewMode.Grid) {
                            sfwViewMode = SectionViewMode.Grid
                        }
                        if (activeTab == VaultTab.NSFW && nsfwViewMode !is SectionViewMode.Grid) {
                            nsfwViewMode = SectionViewMode.Grid
                        }
                        showToast(if (target == VaultCategory.NSFW) "Moved to Locked" else "Moved to SFW")
                    }
                }

                fun batchMoveCategory(items: List<ReelEntity>) {
                    scope.launch {
                        items.forEach { entity ->
                            val target = entity.category.opposite()
                            val (newPrimary, newThumb, newCarousel) = storage.moveClipFiles(entity, target)
                            reelDao.moveCategory(entity.id, target, newPrimary, newThumb, newCarousel)
                        }
                        playlistDao.removeReelsFromAllPlaylists(items.map { it.id })
                        showToast("Moved ${items.size} items")
                    }
                }

                fun deleteItem(entity: ReelEntity) {
                    scope.launch {
                        if (entity.category == VaultCategory.MUSIC) {
                            musicController.handleTrackDeleted(entity.id)
                        }
                        storage.deleteClipFiles(entity)
                        playlistDao.removeReelFromAllPlaylists(entity.id)
                        reelDao.delete(entity)
                        if (entity.mediaType == MediaType.PHOTO) {
                            if (activeTab == VaultTab.SFW && sfwPhotos.size <= 1) {
                                sfwViewMode = SectionViewMode.Grid
                            }
                            if (activeTab == VaultTab.NSFW && nsfwPhotos.size <= 1) {
                                nsfwViewMode = SectionViewMode.Grid
                            }
                        }
                        showToast("Deleted")
                    }
                }

                fun batchDelete(items: List<ReelEntity>) {
                    scope.launch {
                        items.forEach { item ->
                            if (item.category == VaultCategory.MUSIC) {
                                musicController.handleTrackDeleted(item.id)
                            }
                            storage.deleteClipFiles(item)
                        }
                        val ids = items.map { it.id }
                        playlistDao.removeReelsFromAllPlaylists(ids)
                        reelDao.deleteByIds(ids)
                        showToast("Deleted ${items.size} items")
                    }
                }

                fun nukeCategory(category: VaultCategory) {
                    scope.launch {
                        if (category == VaultCategory.MUSIC) {
                            musicController.stopAndClear()
                            showNowPlaying = false
                        }
                        val items = reelDao.getByCategory(category)
                        items.forEach { storage.deleteClipFiles(it) }
                        storage.clearCategoryFiles(category)
                        playlistDao.deleteCrossRefsByCategory(category)
                        playlistDao.deletePlaylistsByCategory(category)
                        reelDao.deleteByCategory(category)
                        when (category) {
                            VaultCategory.SFW -> sfwViewMode = SectionViewMode.Grid
                            VaultCategory.NSFW -> nsfwViewMode = SectionViewMode.Grid
                            VaultCategory.MUSIC -> Unit
                        }
                        storageUsage = storage.calculateStorageUsage()
                        val msg = when (category) {
                            VaultCategory.SFW -> "Public vault cleared"
                            VaultCategory.NSFW -> "Private vault cleared"
                            VaultCategory.MUSIC -> "Music vault cleared"
                        }
                        showToast(msg)
                    }
                }

                fun createPlaylist(category: VaultCategory, name: String) {
                    val trimmed = name.trim()
                    if (trimmed.isEmpty()) return
                    scope.launch {
                        playlistDao.insertPlaylist(
                            PlaylistEntity(
                                id = UUID.randomUUID().toString(),
                                name = trimmed,
                                category = category,
                                createdAt = System.currentTimeMillis()
                            )
                        )
                        showToast("Playlist \"$trimmed\" created")
                    }
                }

                fun renamePlaylist(playlistId: String, newName: String) {
                    val trimmed = newName.trim()
                    if (trimmed.isEmpty()) return
                    scope.launch {
                        playlistDao.renamePlaylist(playlistId, trimmed)
                        showToast("Playlist renamed")
                    }
                }

                fun deletePlaylist(playlistId: String) {
                    scope.launch {
                        playlistDao.deleteCrossRefsForPlaylist(playlistId)
                        playlistDao.deletePlaylistById(playlistId)
                        showToast("Playlist deleted")
                    }
                }

                fun addToPlaylist(playlistId: String, reelIds: List<String>) {
                    if (reelIds.isEmpty()) return
                    scope.launch {
                        val startPos = (playlistDao.getMaxPosition(playlistId) ?: -1) + 1
                        val refs = reelIds.distinct().mapIndexed { idx, rid ->
                            PlaylistItemCrossRef(
                                playlistId = playlistId,
                                reelId = rid,
                                position = startPos + idx
                            )
                        }
                        playlistDao.insertCrossRefs(refs)
                        showToast(if (refs.size == 1) "Added to playlist" else "Added ${refs.size} items to playlist")
                    }
                }

                fun renameAndTags(id: String, title: String, tags: String) {
                    scope.launch {
                        reelDao.updateTitleAndTags(id, title, tags)
                        showToast("Saved")
                    }
                }

                fun cleanOrphanedFiles() {
                    scope.launch {
                        val res = storage.cleanOrphanedFiles(reelDao, playlistDao)
                        storageUsage = storage.calculateStorageUsage()
                        val freedStr = FormatUtils.formatBytes(res.freedBytes)
                        showToast(
                            "Cleaned ${res.deletedFiles} files, ${res.removedRows} rows ($freedStr freed)"
                        )
                    }
                }

                fun importPackItems(items: List<SharePackItem>, overrideCategory: VaultCategory?) {
                    scope.launch {
                        var queued = 0
                        var skipped = 0
                        items.forEach { item ->
                            val existing = reelDao.findBySourceUrl(item.sourceUrl.trim())
                            if (existing != null) {
                                skipped++
                            } else {
                                val targetCat = overrideCategory ?: item.category
                                scheduler.enqueue(
                                    rawUrl = item.sourceUrl,
                                    category = targetCat,
                                    onMessage = {}
                                )
                                queued++
                            }
                        }
                        showToast(
                            if (skipped > 0) "Queued $queued items ($skipped duplicates skipped)"
                            else "Queued $queued items"
                        )
                    }
                }

                val exportBackupLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json")
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        VaultBackupManager.exportToUri(
                            context = this@MainActivity,
                            uri = uri,
                            reelDao = reelDao,
                            playlistDao = playlistDao
                        ).fold(
                            onSuccess = { count -> showToast("Exported backup ($count items)") },
                            onFailure = { err -> showToast(err.message ?: "Backup export failed") }
                        )
                    }
                }

                val importBackupLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        VaultBackupManager.importFromUri(
                            context = this@MainActivity,
                            uri = uri,
                            reelDao = reelDao,
                            playlistDao = playlistDao
                        ).fold(
                            onSuccess = { res -> restoreSummaryResult = res },
                            onFailure = { err -> showToast(err.message ?: "Backup import failed") }
                        )
                    }
                }

                fun exportAndRemove(entity: ReelEntity) {
                    scope.launch {
                        storage.exportMediaToGallery(entity).fold(
                            onSuccess = {
                                storage.deleteClipFiles(entity)
                                playlistDao.removeReelFromAllPlaylists(entity.id)
                                reelDao.delete(entity)
                                showToast("Exported original & removed from vault")
                            },
                            onFailure = { showToast(it.message ?: "Export failed") }
                        )
                    }
                }

                fun enterLockedAfterGate() {
                    if (settings.biometricEnabled) {
                        authenticateFingerprintOrCredential(
                            onSuccess = {
                                showNsfwConfirm = false
                                isNsfwUnlocked = true
                                nsfwViewMode = SectionViewMode.Grid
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
                        nsfwViewMode = SectionViewMode.Grid
                        activeTab = VaultTab.NSFW
                    }
                }

                fun toggleFavorite(entity: ReelEntity) {
                    scope.launch {
                        reelDao.setFavorite(entity.id, !entity.isFavorite)
                    }
                }

                // Route notification taps carrying extra_open_tab (SFW, MUSIC, or biometric-gated NSFW)
                val pendingTab by pendingOpenTabName
                LaunchedEffect(pendingTab) {
                    val target = pendingTab ?: return@LaunchedEffect
                    pendingOpenTabName.value = null
                    appliedInitialTab = true
                    isFullscreen = false
                    isLandscapeFullscreen = false
                    showInAppBrowser = false
                    showNowPlaying = false
                    when (target) {
                        VaultCategory.SFW.name -> {
                            activeTab = VaultTab.SFW
                            sfwViewMode = SectionViewMode.Grid
                        }
                        VaultCategory.MUSIC.name -> {
                            activeTab = VaultTab.MUSIC
                        }
                        VaultCategory.NSFW.name -> {
                            enterLockedAfterGate()
                        }
                    }
                }

                // Pause video playback whenever not inside an active All/Short/Watch viewer
                val inVideoViewer = (activeTab == VaultTab.SFW &&
                    (sfwViewMode is SectionViewMode.AllViewer ||
                        sfwViewMode is SectionViewMode.VideoViewer ||
                        sfwViewMode is SectionViewMode.WatchVideo)) ||
                    (activeTab == VaultTab.NSFW && isNsfwUnlocked &&
                        (nsfwViewMode is SectionViewMode.AllViewer ||
                            nsfwViewMode is SectionViewMode.VideoViewer ||
                            nsfwViewMode is SectionViewMode.WatchVideo))
                LaunchedEffect(inVideoViewer) {
                    if (!inVideoViewer) {
                        pooledPlayer.pause()
                    } else {
                        musicController.pause()
                    }
                }

                val glassConfig = remember(
                    settings.pureBlackAmoled,
                    settings.glassBlurRadius,
                    settings.dockOpacity,
                    settings.dockWidthPercent,
                    settings.highContrastBorders
                ) {
                    GlassConfig(
                        canvasColor = if (settings.pureBlackAmoled) VaultColors.PitchBlack else Color(0xFF0A0A0C),
                        blurRadiusPx = settings.glassBlurRadius,
                        dockOpacity = settings.dockOpacity,
                        dockWidthPercent = settings.dockWidthPercent,
                        highContrastBorders = settings.highContrastBorders
                    )
                }

                CompositionLocalProvider(LocalGlassConfig provides glassConfig) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(glassConfig.canvasColor)
                    ) {
                        when (activeTab) {
                            VaultTab.ADD -> {
                                AddScreen(
                                    tasks = downloadTasks,
                                    onEnqueue = { url, category ->
                                        scheduler.enqueue(
                                            rawUrl = url,
                                            category = category,
                                            onMessage = ::showToast
                                        )
                                    },
                                    onEnqueueGallery = { url ->
                                        scheduler.enqueue(
                                            rawUrl = url,
                                            category = VaultCategory.SFW,
                                            exportToGalleryOnly = true,
                                            onMessage = ::showToast
                                        )
                                    },
                                    onOpenBrowser = { showInAppBrowser = true },
                                    onRetry = { scheduler.retry(it) },
                                    onDismiss = { scheduler.cancel(it) },
                                    onShowMessage = ::showToast,
                                    onImportPack = ::importPackItems
                                )
                            }

                            VaultTab.MUSIC -> {
                                MusicScreen(
                                    tracks = musicAll,
                                    currentTrack = currentMusicTrack,
                                    isPlaying = isMusicPlaying,
                                    hasMiniPlayer = currentMusicTrack != null,
                                    onPlayTrack = { queue, index ->
                                        pooledPlayer.pause()
                                        musicController.playQueue(queue, startIndex = index, shuffle = false)
                                    },
                                    onShufflePlay = { queue ->
                                        pooledPlayer.pause()
                                        musicController.playQueue(queue, startIndex = 0, shuffle = true)
                                    },
                                    onToggleFavorite = ::toggleFavorite,
                                    onDeleteTrack = ::deleteItem,
                                    onCopyLink = ::showToast,
                                    playlists = musicPlaylists,
                                    playlistCrossRefs = musicCrossRefs,
                                    onCreatePlaylist = { name -> createPlaylist(VaultCategory.MUSIC, name) },
                                    onRenamePlaylist = ::renamePlaylist,
                                    onDeletePlaylist = ::deletePlaylist,
                                    onAddToPlaylist = ::addToPlaylist,
                                    onRenameAndTags = ::renameAndTags,
                                    onBatchDelete = ::batchDelete
                                )
                            }

                            VaultTab.SFW -> {
                                when (val mode = sfwViewMode) {
                                    is SectionViewMode.Grid -> {
                                        VaultGridScreen(
                                            category = VaultCategory.SFW,
                                            allItems = sfwAll,
                                            columns = settings.gridColumns,
                                            showBadges = settings.showGridBadges,
                                            activeFilter = sfwFilter,
                                            onFilterChange = { sfwFilter = it },
                                            onOpenShort = { item ->
                                                isFullscreen = false
                                                isLandscapeFullscreen = false
                                                val idx = sfwShortsAndPhotos.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                sfwViewMode = SectionViewMode.VideoViewer(item.id)
                                                scope.launch { sfwPagerState.scrollToPage(circularStartPage(idx, sfwShortsAndPhotos.size)) }
                                            },
                                            onOpenLongVideo = { item ->
                                                isFullscreen = false
                                                isLandscapeFullscreen = false
                                                sfwViewMode = SectionViewMode.WatchVideo(item.id)
                                            },
                                            onOpenPhoto = { item ->
                                                isFullscreen = false
                                                isLandscapeFullscreen = false
                                                val idx = sfwShortsAndPhotos.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                sfwViewMode = SectionViewMode.VideoViewer(item.id)
                                                scope.launch { sfwPagerState.scrollToPage(circularStartPage(idx, sfwShortsAndPhotos.size)) }
                                            },
                                            onToggleFavorite = ::toggleFavorite,
                                            onSaveToGallery = ::saveItemToGallery,
                                            onMoveCategory = ::moveItemCategory,
                                            onDelete = ::deleteItem,
                                            onCopyLink = ::showToast,
                                            onBatchSaveToGallery = ::batchSaveToGallery,
                                            onBatchMoveCategory = ::batchMoveCategory,
                                            onBatchDelete = ::batchDelete,
                                            playlists = sfwPlaylists,
                                            playlistCrossRefs = sfwCrossRefs,
                                            onCreatePlaylist = { name -> createPlaylist(VaultCategory.SFW, name) },
                                            onRenamePlaylist = ::renamePlaylist,
                                            onDeletePlaylist = ::deletePlaylist,
                                            onAddToPlaylist = ::addToPlaylist,
                                            onRenameAndTags = ::renameAndTags,
                                            onNsfwExportConfirmChange = {}
                                        )
                                    }

                                    is SectionViewMode.AllViewer -> {
                                        VaultFeedScreen(
                                            category = VaultCategory.SFW,
                                            reels = sfwAll,
                                            pagerState = sfwAllPagerState,
                                            player = pooledPlayer,
                                            isMuted = isMuted,
                                            autoNext = settings.autoNext,
                                            pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                            isActiveScreen = true,
                                            onToggleMute = {
                                                isMuted = !isMuted
                                                pooledPlayer.setMuted(isMuted)
                                            },
                                            onToggleAutoNext = {
                                                scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                            },
                                            onSaveToGallery = ::saveItemToGallery,
                                            onMoveCategory = ::moveItemCategory,
                                            onDelete = ::deleteItem,
                                            onMarkWatched = { reel ->
                                                if (!reel.isWatched) {
                                                    scope.launch { reelDao.markWatched(reel.id) }
                                                }
                                            },
                                            onCopyLink = ::showToast,
                                            onNsfwExportConfirmChange = {}
                                        )
                                    }

                                    is SectionViewMode.VideoViewer -> {
                                        VaultFeedScreen(
                                            category = VaultCategory.SFW,
                                            reels = sfwShortsAndPhotos,
                                            pagerState = sfwPagerState,
                                            player = pooledPlayer,
                                            isMuted = isMuted,
                                            autoNext = settings.autoNext,
                                            pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                            isActiveScreen = true,
                                            onToggleMute = {
                                                isMuted = !isMuted
                                                pooledPlayer.setMuted(isMuted)
                                            },
                                            onToggleAutoNext = {
                                                scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                            },
                                            onSaveToGallery = ::saveItemToGallery,
                                            onMoveCategory = ::moveItemCategory,
                                            onDelete = ::deleteItem,
                                            onMarkWatched = { reel ->
                                                if (!reel.isWatched) {
                                                    scope.launch { reelDao.markWatched(reel.id) }
                                                }
                                            },
                                            onCopyLink = ::showToast,
                                            onNsfwExportConfirmChange = {}
                                        )
                                    }

                                    is SectionViewMode.WatchVideo -> {
                                        VideoWatchScreen(
                                            category = VaultCategory.SFW,
                                            videos = sfwLongVideos,
                                            initialVideoId = mode.startId,
                                            player = pooledPlayer,
                                            isMuted = isMuted,
                                            isFullscreenLandscape = isLandscapeFullscreen,
                                            onFullscreenChange = { isLandscapeFullscreen = it },
                                            onBack = {
                                                isLandscapeFullscreen = false
                                                sfwViewMode = SectionViewMode.Grid
                                            },
                                            onSavePosition = { id, posMs ->
                                                scope.launch { reelDao.updateLastPosition(id, posMs) }
                                            },
                                            onSaveToGallery = ::saveItemToGallery,
                                            onMoveCategory = ::moveItemCategory,
                                            onDelete = ::deleteItem,
                                            onCopyLink = ::showToast,
                                            onRenameAndTags = ::renameAndTags,
                                            onMarkWatched = { reel ->
                                                if (!reel.isWatched) {
                                                    scope.launch { reelDao.markWatched(reel.id) }
                                                }
                                            },
                                            onNsfwExportConfirmChange = {}
                                        )
                                    }

                                    is SectionViewMode.PhotoViewer -> {
                                        PhotoViewerScreen(
                                            category = VaultCategory.SFW,
                                            photos = sfwPhotos,
                                            initialEntityId = mode.startId,
                                            pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                            isFullscreen = isFullscreen,
                                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                                            onBack = {
                                                isFullscreen = false
                                                sfwViewMode = SectionViewMode.Grid
                                            },
                                            onSaveSlideToGallery = ::saveSinglePhotoSlide,
                                            onMoveCategory = ::moveItemCategory,
                                            onDelete = ::deleteItem,
                                            onCopyLink = ::showToast,
                                            onNsfwExportConfirmChange = {}
                                        )
                                    }
                                }
                            }

                            VaultTab.NSFW -> {
                                if (isNsfwUnlocked) {
                                    when (val mode = nsfwViewMode) {
                                        is SectionViewMode.Grid -> {
                                            VaultGridScreen(
                                                category = VaultCategory.NSFW,
                                                allItems = nsfwAll,
                                                columns = settings.gridColumns,
                                                showBadges = settings.showGridBadges,
                                                activeFilter = nsfwFilter,
                                                onFilterChange = { nsfwFilter = it },
                                                onOpenShort = { item ->
                                                    isFullscreen = false
                                                    isLandscapeFullscreen = false
                                                    val idx = nsfwShortsAndPhotos.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                    nsfwViewMode = SectionViewMode.VideoViewer(item.id)
                                                    scope.launch { nsfwPagerState.scrollToPage(circularStartPage(idx, nsfwShortsAndPhotos.size)) }
                                                },
                                                onOpenLongVideo = { item ->
                                                    isFullscreen = false
                                                    isLandscapeFullscreen = false
                                                    nsfwViewMode = SectionViewMode.WatchVideo(item.id)
                                                },
                                                onOpenPhoto = { item ->
                                                    isFullscreen = false
                                                    isLandscapeFullscreen = false
                                                    val idx = nsfwShortsAndPhotos.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                                    nsfwViewMode = SectionViewMode.VideoViewer(item.id)
                                                    scope.launch { nsfwPagerState.scrollToPage(circularStartPage(idx, nsfwShortsAndPhotos.size)) }
                                                },
                                                onToggleFavorite = ::toggleFavorite,
                                                onSaveToGallery = ::saveItemToGallery,
                                                onMoveCategory = ::moveItemCategory,
                                                onDelete = ::deleteItem,
                                                onCopyLink = ::showToast,
                                                onBatchSaveToGallery = ::batchSaveToGallery,
                                                onBatchMoveCategory = ::batchMoveCategory,
                                                onBatchDelete = ::batchDelete,
                                                playlists = nsfwPlaylists,
                                                playlistCrossRefs = nsfwCrossRefs,
                                                onCreatePlaylist = { name -> createPlaylist(VaultCategory.NSFW, name) },
                                                onRenamePlaylist = ::renamePlaylist,
                                                onDeletePlaylist = ::deletePlaylist,
                                                onAddToPlaylist = ::addToPlaylist,
                                                onRenameAndTags = ::renameAndTags,
                                                onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                            )
                                        }

                                        is SectionViewMode.AllViewer -> {
                                            VaultFeedScreen(
                                                category = VaultCategory.NSFW,
                                                reels = nsfwAll,
                                                pagerState = nsfwAllPagerState,
                                                player = pooledPlayer,
                                                isMuted = isMuted,
                                                autoNext = settings.autoNext,
                                                pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                                isActiveScreen = true,
                                                onToggleMute = {
                                                    isMuted = !isMuted
                                                    pooledPlayer.setMuted(isMuted)
                                                },
                                                onToggleAutoNext = {
                                                    scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                                },
                                                onSaveToGallery = ::saveItemToGallery,
                                                onMoveCategory = ::moveItemCategory,
                                                onDelete = ::deleteItem,
                                                onMarkWatched = { reel ->
                                                    if (!reel.isWatched) {
                                                        scope.launch { reelDao.markWatched(reel.id) }
                                                    }
                                                },
                                                onCopyLink = ::showToast,
                                                onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                            )
                                        }

                                        is SectionViewMode.VideoViewer -> {
                                            VaultFeedScreen(
                                                category = VaultCategory.NSFW,
                                                reels = nsfwShortsAndPhotos,
                                                pagerState = nsfwPagerState,
                                                player = pooledPlayer,
                                                isMuted = isMuted,
                                                autoNext = settings.autoNext,
                                                pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                                isActiveScreen = true,
                                                onToggleMute = {
                                                    isMuted = !isMuted
                                                    pooledPlayer.setMuted(isMuted)
                                                },
                                                onToggleAutoNext = {
                                                    scope.launch { prefs.setAutoNext(!settings.autoNext) }
                                                },
                                                onSaveToGallery = ::saveItemToGallery,
                                                onMoveCategory = ::moveItemCategory,
                                                onDelete = ::deleteItem,
                                                onMarkWatched = { reel ->
                                                    if (!reel.isWatched) {
                                                        scope.launch { reelDao.markWatched(reel.id) }
                                                    }
                                                },
                                                onCopyLink = ::showToast,
                                                onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                            )
                                        }

                                        is SectionViewMode.WatchVideo -> {
                                            VideoWatchScreen(
                                                category = VaultCategory.NSFW,
                                                videos = nsfwLongVideos,
                                                initialVideoId = mode.startId,
                                                player = pooledPlayer,
                                                isMuted = isMuted,
                                                isFullscreenLandscape = isLandscapeFullscreen,
                                                onFullscreenChange = { isLandscapeFullscreen = it },
                                                onBack = {
                                                    isLandscapeFullscreen = false
                                                    nsfwViewMode = SectionViewMode.Grid
                                                },
                                                onSavePosition = { id, posMs ->
                                                    scope.launch { reelDao.updateLastPosition(id, posMs) }
                                                },
                                                onSaveToGallery = ::saveItemToGallery,
                                                onMoveCategory = ::moveItemCategory,
                                                onDelete = ::deleteItem,
                                                onCopyLink = ::showToast,
                                                onRenameAndTags = ::renameAndTags,
                                                onMarkWatched = { reel ->
                                                    if (!reel.isWatched) {
                                                        scope.launch { reelDao.markWatched(reel.id) }
                                                    }
                                                },
                                                onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                            )
                                        }

                                        is SectionViewMode.PhotoViewer -> {
                                            PhotoViewerScreen(
                                                category = VaultCategory.NSFW,
                                                photos = nsfwPhotos,
                                                initialEntityId = mode.startId,
                                                pinchToZoomEnabled = settings.pinchToZoomEnabled,
                                                isFullscreen = isFullscreen,
                                                onToggleFullscreen = { isFullscreen = !isFullscreen },
                                                onBack = {
                                                    isFullscreen = false
                                                    nsfwViewMode = SectionViewMode.Grid
                                                },
                                                onSaveSlideToGallery = ::saveSinglePhotoSlide,
                                                onMoveCategory = ::moveItemCategory,
                                                onDelete = ::deleteItem,
                                                onCopyLink = ::showToast,
                                                onNsfwExportConfirmChange = { nsfwExportConfirmOpen = it }
                                            )
                                        }
                                    }
                                }
                            }

                            VaultTab.SETTINGS -> {
                                SettingsScreen(
                                    settings = settings,
                                    storageUsage = storageUsage,
                                    hasCookies = hasCookies,
                                    savedCookieDomains = savedCookieDomains,
                                    isUpdatingExtractor = isUpdatingExtractor,
                                    extractorStatus = extractorStatus,
                                    onUpdateExtractor = {
                                        isUpdatingExtractor = true
                                        extractorStatus = "Updating yt-dlp nightly..."
                                        scope.launch {
                                            val res = app.extractor.updateExtractor()
                                            isUpdatingExtractor = false
                                            res.fold(
                                                onSuccess = { status ->
                                                    extractorStatus = status
                                                    prefs.recordExtractorUpdate(app.extractor.currentVersion() ?: "nightly")
                                                    showToast(status)
                                                },
                                                onFailure = { err ->
                                                    extractorStatus = "Update failed"
                                                    showToast(err.message ?: "Extractor update failed")
                                                }
                                            )
                                        }
                                    },
                                    onResetBinariesAndUpdate = {
                                        isUpdatingExtractor = true
                                        extractorStatus = "Clearing stale binary & fetching nightly..."
                                        scope.launch {
                                            val res = app.extractor.resetBinariesAndUpdate()
                                            isUpdatingExtractor = false
                                            res.fold(
                                                onSuccess = { status ->
                                                    extractorStatus = status
                                                    prefs.recordExtractorUpdate(app.extractor.currentVersion() ?: "nightly")
                                                    showToast(status)
                                                },
                                                onFailure = { err ->
                                                    extractorStatus = "Reset failed"
                                                    showToast(err.message ?: "Binary reset failed")
                                                }
                                            )
                                        }
                                    },
                                    onOpenCookieLogin = {
                                        startActivity(Intent(this@MainActivity, WebViewCookieActivity::class.java))
                                    },
                                    onImportRawCookies = { raw ->
                                        val content = raw.trim() + "\n"
                                        app.secureCookieStore.saveCookies(content)
                                        storage.saveCookies(content)
                                        hasCookies = app.secureCookieStore.hasCookies()
                                        savedCookieDomains = parseSavedCookieDomains(app.secureCookieStore.getCookies())
                                        showToast("Cookies saved securely")
                                    },
                                    onClearCookies = {
                                        app.secureCookieStore.clearCookies()
                                        storage.clearCookies()
                                        hasCookies = false
                                        savedCookieDomains = emptyList()
                                        showToast("Cookies cleared")
                                    },
                                    onSetPureBlackAmoled = { scope.launch { prefs.setPureBlackAmoled(it) } },
                                    onSetHighContrastBorders = { scope.launch { prefs.setHighContrastBorders(it) } },
                                    onSetGlassBlurRadius = { scope.launch { prefs.setGlassBlurRadius(it) } },
                                    onSetDockOpacity = { scope.launch { prefs.setDockOpacity(it) } },
                                    onSetDockWidthPercent = { scope.launch { prefs.setDockWidthPercent(it) } },
                                    onSetDefaultLaunchTab = { scope.launch { prefs.setDefaultLaunchTab(it) } },
                                    onSetGridColumns = { scope.launch { prefs.setGridColumns(it) } },
                                    onSetShowGridBadges = { scope.launch { prefs.setShowGridBadges(it) } },
                                    onSetAutoNext = { scope.launch { prefs.setAutoNext(it) } },
                                    onSetStartMuted = { scope.launch { prefs.setStartMuted(it) } },
                                    onSetPinchToZoom = { scope.launch { prefs.setPinchToZoomEnabled(it) } },
                                    onSetHoldRight2x = { scope.launch { prefs.setHoldRight2xEnabled(it) } },
                                    onSetDoubleTapFavorite = { scope.launch { prefs.setDoubleTapFavoriteEnabled(it) } },
                                    onSetTapToMute = { scope.launch { prefs.setTapToMuteEnabled(it) } },
                                    onSetBiometricEnabled = { scope.launch { prefs.setBiometricEnabled(it) } },
                                    onSetAutoLockOnStop = { scope.launch { prefs.setAutoLockOnStop(it) } },
                                    onSetAlwaysSecureWindow = { scope.launch { prefs.setAlwaysSecureWindow(it) } },
                                    onClearTemp = {
                                        scope.launch {
                                            storage.clearTempFiles()
                                            storageUsage = storage.calculateStorageUsage()
                                            showToast("Temp cache cleaned")
                                        }
                                    },
                                    onCleanOrphans = ::cleanOrphanedFiles,
                                    onExportBackup = {
                                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                        exportBackupLauncher.launch("reelvault_backup_$stamp.json")
                                    },
                                    onImportBackup = {
                                        importBackupLauncher.launch(arrayOf("application/json", "text/*"))
                                    },
                                    onVerifyNukePrivate = { onVerified ->
                                        authenticateFingerprintOrCredential(
                                            onSuccess = onVerified,
                                            onError = { msg -> showToast(msg) }
                                        )
                                    },
                                    onNukeCategory = ::nukeCategory
                                )
                            }
                        }

                        // Backup restore summary dialog (one-tap queue missing links)
                        restoreSummaryResult?.let { res ->
                            val missingCount = res.missingItems.size
                            val summaryLines = buildString {
                                append("Updated existing: ${res.updatedExisting}\n")
                                append("Skipped unchanged: ${res.skippedDuplicates}\n")
                                append("Playlists merged: ${res.playlistsMerged}\n")
                                append("Playlist links restored: ${res.mappingsLinked}")
                                if (missingCount > 0) {
                                    append("\n\nMissing links not downloaded yet: $missingCount")
                                }
                            }
                            GlassConfirmDialog(
                                title = "Backup Restored",
                                message = summaryLines,
                                confirmLabel = if (missingCount > 0) "Queue $missingCount missing" else "Done",
                                onCancel = { restoreSummaryResult = null },
                                onConfirm = {
                                    val toQueue = res.missingItems
                                    restoreSummaryResult = null
                                    if (toQueue.isNotEmpty()) {
                                        toQueue.forEach { missing ->
                                            scheduler.enqueue(
                                                rawUrl = missing.sourceUrl,
                                                category = missing.category,
                                                onMessage = {}
                                            )
                                        }
                                        showToast("Queued ${toQueue.size} missing items")
                                    }
                                }
                            )
                        }

                        // Persistent Mini-Player Bar + Floating 5-icon Liquid Glass Dock
                        val showDockAndMiniPlayer =
                            !isFullscreen && !isLandscapeFullscreen && !inWatchVideo && !showInAppBrowser && !showNowPlaying
                        AnimatedVisibility(
                            visible = showDockAndMiniPlayer,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.align(Alignment.BottomCenter)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (activeTab == VaultTab.MUSIC) {
                                    currentMusicTrack?.let { track ->
                                        MusicMiniPlayerBar(
                                            track = track,
                                            isPlaying = isMusicPlaying,
                                            positionMs = musicPositionMs,
                                            durationMs = musicDurationMs,
                                            onOpenNowPlaying = { showNowPlaying = true },
                                            onTogglePlayPause = { musicController.togglePlayPause() },
                                            onSkipNext = { musicController.skipNext() }
                                        )
                                    }
                                }
                                LiquidGlassDock(
                                    activeTab = activeTab,
                                    onSelectTab = { tab ->
                                        isFullscreen = false
                                        isLandscapeFullscreen = false
                                        when (tab) {
                                            VaultTab.SFW -> {
                                                activeTab = VaultTab.SFW
                                                sfwViewMode = SectionViewMode.Grid
                                            }
                                            VaultTab.MUSIC -> activeTab = VaultTab.MUSIC
                                            VaultTab.ADD -> activeTab = VaultTab.ADD
                                            VaultTab.NSFW -> {
                                                if (activeTab == VaultTab.NSFW && isNsfwUnlocked) {
                                                    nsfwViewMode = SectionViewMode.Grid
                                                } else {
                                                    // Direct biometric unlock — no intermediate confirmation dialog
                                                    enterLockedAfterGate()
                                                }
                                            }
                                            VaultTab.SETTINGS -> activeTab = VaultTab.SETTINGS
                                        }
                                    }
                                )
                            }
                        }

                        if (showInAppBrowser) {
                            InAppBrowserScreen(
                                onClose = { showInAppBrowser = false },
                                onDownloadStream = { streamUrl, category, referer, userAgent, cookieHeader, exportToGalleryOnly ->
                                    scheduler.enqueue(
                                        rawUrl = streamUrl,
                                        category = category,
                                        referer = referer,
                                        userAgent = userAgent,
                                        cookieHeader = cookieHeader,
                                        exportToGalleryOnly = exportToGalleryOnly,
                                        onMessage = ::showToast
                                    )
                                }
                            )
                        }

                        LaunchedEffect(currentMusicTrack) {
                            if (currentMusicTrack == null) showNowPlaying = false
                        }

                        if (showNowPlaying) {
                            currentMusicTrack?.let { track ->
                                NowPlayingScreen(
                                    track = track,
                                    queue = musicQueue,
                                    currentIndex = currentMusicIndex,
                                    isPlaying = isMusicPlaying,
                                    positionMs = musicPositionMs,
                                    durationMs = musicDurationMs,
                                    shuffleEnabled = musicShuffleEnabled,
                                    repeatMode = musicRepeatMode,
                                    onDismiss = { showNowPlaying = false },
                                    onTogglePlayPause = { musicController.togglePlayPause() },
                                    onSeekTo = { musicController.seekTo(it) },
                                    onSkipNext = { musicController.skipNext() },
                                    onSkipPrevious = { musicController.skipPrevious() },
                                    onToggleShuffle = { musicController.toggleShuffle() },
                                    onCycleRepeat = { musicController.cycleRepeatMode() },
                                    onJumpToIndex = { idx ->
                                        pooledPlayer.pause()
                                        musicController.playTrackAt(idx)
                                    }
                                )
                            }
                        }

                        // Quiet Liquid Glass toast pill
                        val toastBottomPadding = when {
                            isFullscreen -> 28.dp
                            showDockAndMiniPlayer && activeTab == VaultTab.MUSIC && currentMusicTrack != null -> 156.dp
                            else -> 88.dp
                        }
                        AnimatedVisibility(
                            visible = toastMessage != null,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = toastBottomPadding)
                        ) {
                            LiquidGlassSurface(
                                shape = RoundedCornerShape(20.dp),
                                fillColor = VaultColors.GlassFillStrong,
                                borderColor = glassConfig.specularBorderColor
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
                }
            }
        }
    }

    private fun authenticateFingerprintOrCredential(
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val manager = BiometricManager.from(this)
        val executor = ContextCompat.getMainExecutor(this)

        val callback = object : BiometricPrompt.AuthenticationCallback() {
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

        val prompt = BiometricPrompt(this, executor, callback)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
                // Fall back if device has neither strong biometric nor screen lock configured
                onError("Set up fingerprint or device lock in Android Settings")
                return
            }
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Private Vault")
                .setSubtitle("Confirm your fingerprint or device credential")
                .setAllowedAuthenticators(authenticators)
                .build()
            prompt.authenticate(promptInfo)
        } else {
            @Suppress("DEPRECATION")
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Private Vault")
                .setSubtitle("Confirm your fingerprint or device credential")
                .setDeviceCredentialAllowed(true)
                .build()
            prompt.authenticate(promptInfo)
        }
    }

    private fun parseSavedCookieDomains(rawNetscapeCookies: String?): List<String> {
        if (rawNetscapeCookies.isNullOrBlank()) return emptyList()
        val matched = linkedSetOf<String>()
        rawNetscapeCookies.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split('\t')
            if (parts.size < 7) return@forEach
            val domain = parts[0].trim().lowercase().trimStart('.')
            when {
                domain.contains("instagram.com") || domain.contains("instagr.am") -> matched.add("Instagram")
                domain.contains("reddit.com") || domain.contains("redd.it") -> matched.add("Reddit")
                domain.contains("youtube.com") || domain.contains("youtu.be") || domain == "google.com" -> matched.add("YouTube")
                domain.contains("twitter.com") || domain.contains("x.com") -> matched.add("X")
                domain.contains("tiktok.com") -> matched.add("TikTok")
                domain.contains("redgifs.com") -> matched.add("Redgifs")
                domain.isNotBlank() -> {
                    val label = domain.substringBefore('.').replaceFirstChar { it.uppercase() }
                    if (label.isNotBlank()) matched.add(label)
                }
            }
        }
        return matched.toList()
    }

    override fun onDestroy() {
        musicController.release()
        pooledPlayer.release()
        super.onDestroy()
    }
}
