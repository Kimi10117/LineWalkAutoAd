package com.linewalk.autoad.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Android 11 (API 30+) 無障礙核心服務：
 * 1. 使用 takeScreenshot() 免每次詢問螢幕錄製權限即可擷取畫面。
 * 2. 使用 dispatchGesture() 派發帶有隨機座標微調 (Jitter) 與隨機按壓時間的擬真點擊。
 * 3. 提供 UI 節點樹查詢與系統返回鍵 (GLOBAL_ACTION_BACK) 防迷路控制。
 */
class AutoAdAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastEventPackageName: String? = null

    @Volatile
    var lastCapturedWidth: Int = 0

    @Volatile
    var lastCapturedHeight: Int = 0

    @Volatile
    var lastBackRejectReason: String = ""
        private set

    @Volatile
    var allowAdContainerGestures: Boolean = false

    @Volatile
    var allowRecentsSystemUiSwipe: Boolean = false

    @Volatile
    var lastGestureBlockReason: String = ""
        private set

    @Volatile
    var gestureBlockCount: Int = 0
        private set

    @Volatile
    private var lastObservedVolumeSignature: String? = null

    @Volatile
    internal var lastVolumeAdjustedAtMs: Long = 0L

    fun resetGestureBlockTelemetry() {
        gestureBlockCount = 0
        lastGestureBlockReason = ""
    }

    internal fun resetVolumeTrackingForTest() {
        lastObservedVolumeSignature = null
        lastVolumeAdjustedAtMs = 0L
    }

    internal fun readCurrentVolumeSignature(): String? {
        return try {
            val am = getSystemService(android.media.AudioManager::class.java) ?: return null
            val music = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val ring = am.getStreamVolume(android.media.AudioManager.STREAM_RING)
            val notif = am.getStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION)
            val alarm = am.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
            "$music:$ring:$notif:$alarm"
        } catch (_: Throwable) {
            null
        }
    }

    internal fun isVolumeRecentlyAdjusted(nowMs: Long = System.currentTimeMillis()): Boolean {
        val sig = readCurrentVolumeSignature()
        if (sig != null) {
            val prev = lastObservedVolumeSignature
            if (prev == null) {
                lastObservedVolumeSignature = sig
            } else if (sig != prev) {
                lastObservedVolumeSignature = sig
                lastVolumeAdjustedAtMs = nowMs
            }
        }
        return lastVolumeAdjustedAtMs > 0L && (nowMs - lastVolumeAdjustedAtMs) in 0L..VOLUME_ADJUST_GRACE_MS
    }

    private fun hasVolumeControlNode(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 24) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.isVisibleToUser) {
                    val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                    val text = node.text?.toString()?.lowercase().orEmpty()
                    val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                    if (viewId.contains("volume") || viewId.contains("sound_mode") ||
                        text.contains("音量") || text.contains("volume") ||
                        desc.contains("音量") || desc.contains("volume") ||
                        desc.contains("媒體音量") || desc.contains("鈴聲音量") || desc.contains("通知音量")
                    ) {
                        return true
                    }
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    internal fun isVolumeControlWindow(
        win: AccessibilityWindowInfo,
        winPkg: String?,
        bounds: Rect,
        maxW: Int,
        maxH: Int,
        statusBarSafeHeight: Int
    ): Boolean {
        if (bounds.isEmpty || maxW <= 0 || maxH <= 0) return false
        if (winPkg?.lowercase()?.contains("soundassistant") == true) {
            return true
        }
        if (winPkg != "com.android.systemui" && !(winPkg == null && win.type == AccessibilityWindowInfo.TYPE_SYSTEM)) {
            return false
        }
        val title = try {
            win.title?.toString()?.lowercase().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        if (title.contains("音量") || title.contains("volume")) {
            return true
        }
        val winRoot = try {
            win.root
        } catch (_: Throwable) {
            null
        }
        if (hasVolumeControlNode(winRoot)) {
            return true
        }
        val isThinTopStatusBar = bounds.top <= 16 && bounds.height() <= statusBarSafeHeight + 36
        val isThinBottomNavBar = bounds.bottom >= maxH - 16 &&
            bounds.height() <= maxOf(statusBarSafeHeight + 48, (maxH * 0.095f).toInt())
        val isTopHeadsUpBanner = bounds.top <= statusBarSafeHeight && bounds.bottom <= maxH * 0.22f
        val isFullExpandedShade = bounds.top <= 16 && bounds.height() > maxH * 0.35f && bounds.width() > maxW * 0.65f
        if (isThinTopStatusBar || isThinBottomNavBar || isTopHeadsUpBanner || isFullExpandedShade) {
            return false
        }
        return bounds.width() >= maxW * 0.055f &&
            bounds.height() >= maxH * 0.07f &&
            bounds.width() <= maxW * 0.96f &&
            bounds.height() <= maxH * 0.65f
    }

    private fun recordGestureBlock(reason: String) {
        gestureBlockCount++
        lastGestureBlockReason = reason
        Log.w(TAG, "[安全攔截] $reason")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        Log.i(TAG, "AutoAdAccessibilityService 已連線啟動")
    }

    private fun getSelfPackageName(): String? {
        return try {
            packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun isIgnoredOverlayPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        val selfPkg = getSelfPackageName()
        return (selfPkg != null && pkg == selfPkg) || AppConfig.isPassiveOverlayUtilityPackage(pkg)
    }

    /**
     * 辨識目前前景是否為《散步趣助手》自己的主設定 Activity (MainActivity)，
     * 嚴格區分「設定主畫面 (TYPE_APPLICATION)」與「遊戲上層懸浮控制窗 (FloatingOverlayService)」。
     */
    internal fun isOwnMainActivityForeground(): Boolean {
        if (MainActivity.isForegroundVisible) return true
        val selfPkg = getSelfPackageName() ?: return false
        val hasActiveOwnAppWindow = try {
            windows.orEmpty().any { win ->
                win.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    win.isActive &&
                    win.root?.packageName?.toString() == selfPkg
            }
        } catch (_: Throwable) {
            false
        }
        if (hasActiveOwnAppWindow) return true

        return try {
            val rootNode = rootInActiveWindow
            rootNode?.packageName?.toString() == selfPkg &&
                rootNode.window?.type == AccessibilityWindowInfo.TYPE_APPLICATION
        } catch (_: Throwable) {
            false
        }
    }

    fun clearBackRejectReason() {
        lastBackRejectReason = ""
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val selfPkg = getSelfPackageName()
        if (selfPkg != null && pkg == selfPkg &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.className?.toString() == MainActivity::class.java.name
        ) {
            // MainActivity 主設定頁真正切回前景，保留自身包名讓自動化引擎立即暫停點擊
            lastEventPackageName = selfPkg
        } else if (!isIgnoredOverlayPackage(pkg)) {
            // 忽略懸浮控制窗、SystemUI 與常駐動態島/輸入法覆蓋 App，紀錄底層真實前景 App 包名
            lastEventPackageName = pkg
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "AutoAdAccessibilityService 被系統中斷")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _instance.value = null
        Log.i(TAG, "AutoAdAccessibilityService 已解除綁定")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _instance.value = null
        super.onDestroy()
    }

    /**
     * 取得目前前景視窗的 Package Name（優先採用實際應用程式視窗，排除動態島與懸浮控制窗覆蓋；
     * 若本助手主設定 Activity 位於前景，明確回傳自身套件名以啟動防誤觸保護）。
     */
    fun getForegroundPackageName(): String? {
        val selfPkg = getSelfPackageName()
        val rootNode = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        }
        val rootPkg = rootNode?.packageName?.toString()
        if (!rootPkg.isNullOrBlank()) {
            if (selfPkg != null && rootPkg == selfPkg) {
                val rootWinType = try {
                    rootNode.window?.type
                } catch (_: Throwable) {
                    null
                }
                if (rootWinType == AccessibilityWindowInfo.TYPE_APPLICATION || MainActivity.isForegroundVisible) {
                    return selfPkg
                }
            } else if (!AppConfig.isPassiveOverlayUtilityPackage(rootPkg)) {
                return rootPkg
            }
        }

        // 若活動視窗焦點暫被 DynamicSpot / 懸浮補助軟體佔據，改掃描 TYPE_APPLICATION 視窗尋找底層真實 App
        val appWindows = try {
            windows
                ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val prioritized = appWindows.sortedByDescending { if (it.isActive) 1 else 0 }
        for (win in prioritized) {
            val pkg = try {
                win.root?.packageName?.toString()
            } catch (_: Exception) {
                null
            }
            if (pkg.isNullOrBlank()) continue
            if (selfPkg != null && pkg == selfPkg) {
                val otherAppExists = appWindows.any { other ->
                    val otherPkg = try {
                        other.root?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                    !otherPkg.isNullOrBlank() && otherPkg != selfPkg
                }
                if (win.isActive || MainActivity.isForegroundVisible || !otherAppExists) {
                    return selfPkg
                }
                continue
            }
            if (!AppConfig.isPassiveOverlayUtilityPackage(pkg)) {
                return pkg
            }
        }

        if (selfPkg != null && MainActivity.isForegroundVisible) {
            return selfPkg
        }

        return lastEventPackageName?.takeIf { pkg ->
            (selfPkg != null && pkg == selfPkg && MainActivity.isForegroundVisible) || !isIgnoredOverlayPackage(pkg)
        }
    }

    /**
     * 取得目前活動視窗的無障礙根節點 (供第一層節點樹檢查使用)。
     */
    fun getSafeRootNode(): AccessibilityNodeInfo? {
        return try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 使用 Android 11+ (API 30) 內建無障礙截圖 API 擷取全螢幕軟體 Bitmap (ARGB_8888)。
     * 注意：系統限制呼叫頻率約每秒 1~2 次，狀態機預設 2.2 秒呼叫一次完全符合規範。
     */
    suspend fun captureScreenBitmap(): Bitmap? = withTimeoutOrNull(2500L) {
        suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hardwareBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            try {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                                val softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap?.recycle()
                                softBitmap?.let {
                                    lastCapturedWidth = it.width
                                    lastCapturedHeight = it.height
                                }
                                if (cont.isActive) {
                                    cont.resume(softBitmap)
                                } else {
                                    softBitmap?.recycle()
                                }
                            } catch (t: Throwable) {
                                Log.e(TAG, "轉換 Screenshot HardwareBuffer 失敗", t)
                                if (cont.isActive) cont.resume(null)
                            } finally {
                                hardwareBuffer.close()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot 失敗，errorCode=$errorCode")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "呼叫 takeScreenshot 發生例外", e)
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * 檢查目前是否存在調整音量視窗（音量條／SoundAssistant）或展開中的系統通知列（Shade），
     * 若存在則應暫停所有自動操作以免誤觸音量條或系統通知介面。
     */
    fun hasActiveNotificationShadeOrTopBanner(): String? {
        if (isVolumeRecentlyAdjusted()) {
            return "VOLUME_ADJUSTING_GRACE"
        }
        val maxW = if (lastCapturedWidth > 0) lastCapturedWidth else resources.displayMetrics.widthPixels
        val maxH = if (lastCapturedHeight > 0) lastCapturedHeight else resources.displayMetrics.heightPixels
        if (maxW <= 0 || maxH <= 0) return null
        val statusBarSafeHeight = com.linewalk.autoad.vision.ScreenViewportCalibrator.getStatusBarSafeHeight(maxW, maxH)
        val allWindows = try {
            windows.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        val bounds = Rect()
        for (win in allWindows) {
            val winPkg = try {
                win.root?.packageName?.toString()
            } catch (_: Throwable) {
                null
            }
            try {
                win.getBoundsInScreen(bounds)
            } catch (_: Throwable) {
                continue
            }
            if (isVolumeControlWindow(win, winPkg, bounds, maxW, maxH, statusBarSafeHeight)) {
                return "VOLUME_BAR_OPEN"
            }
            if (winPkg == "com.android.systemui" &&
                !bounds.isEmpty &&
                bounds.top <= statusBarSafeHeight &&
                bounds.height() > maxH * 0.35f &&
                bounds.width() > maxW * 0.65f
            ) {
                return "SYSTEMUI_SHADE_OPEN"
            }
        }
        return null
    }

    /**
     * 檢查指定螢幕座標 (targetX, targetY) 是否被任何非遊戲／非授權廣告容器視窗遮擋
     * （例如系統音量條、系統下拉通知列、Heads-Up 通知橫幅、DynamicSpot 動態島展開卡片或外部懸浮窗）。
     */
    internal fun findOccludingWindowAt(targetX: Float, targetY: Float, maxW: Int, maxH: Int): String? {
        if (maxW <= 0 || maxH <= 0) return null
        val allWindows = try {
            windows.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        if (allWindows.isEmpty()) return null

        val selfPkg = getSelfPackageName()
        val statusBarSafeHeight = com.linewalk.autoad.vision.ScreenViewportCalibrator.getStatusBarSafeHeight(maxW, maxH)
        var targetAppLayer = -1
        for (win in allWindows) {
            val winPkg = try {
                win.root?.packageName?.toString()
            } catch (_: Throwable) {
                null
            }
            if (!winPkg.isNullOrBlank() &&
                win.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                AppConfig.isGestureAllowedForPackage(winPkg, allowAdContainerGestures)
            ) {
                if (win.layer > targetAppLayer) {
                    targetAppLayer = win.layer
                }
            }
        }

        val bounds = Rect()
        for (win in allWindows) {
            val winPkg = try {
                win.root?.packageName?.toString()
            } catch (_: Throwable) {
                null
            }
            // 本助手自身僅略過懸浮控制窗 (非 TYPE_APPLICATION)；MainActivity 本身絕不可略過
            if (selfPkg != null && winPkg == selfPkg && win.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                continue
            }
            try {
                win.getBoundsInScreen(bounds)
            } catch (_: Throwable) {
                continue
            }
            if (bounds.isEmpty) continue

            if (isVolumeControlWindow(win, winPkg, bounds, maxW, maxH, statusBarSafeHeight)) {
                return "VOLUME_BAR_OPEN(${winPkg ?: "systemui"},bounds=$bounds)"
            }

            if (winPkg == "com.android.systemui" &&
                bounds.top <= statusBarSafeHeight &&
                bounds.height() > maxH * 0.35f &&
                bounds.width() > maxW * 0.65f
            ) {
                return "SYSTEMUI_SHADE_OPEN"
            }

            val isAllowedWin = !winPkg.isNullOrBlank() &&
                AppConfig.isGestureAllowedForPackage(winPkg, allowAdContainerGestures) &&
                win.type == AccessibilityWindowInfo.TYPE_APPLICATION

            if (!isAllowedWin && (win.type != AccessibilityWindowInfo.TYPE_APPLICATION || targetAppLayer < 0 || win.layer >= targetAppLayer)) {
                val isOverlayOrSystem = winPkg == "com.android.systemui" ||
                    AppConfig.isPassiveOverlayUtilityPackage(winPkg) ||
                    win.type != AccessibilityWindowInfo.TYPE_APPLICATION
                val pad = if (isOverlayOrSystem) 24 else 12
                val padded = Rect(bounds.left - pad, bounds.top - pad, bounds.right + pad, bounds.bottom + pad)
                if (padded.contains(targetX.toInt(), targetY.toInt())) {
                    return "WINDOW_OCCLUDED(${winPkg ?: "type=${win.type}"},bounds=$bounds)"
                }

                // 僅在 DynamicSpot 真正向下展開（非前鏡頭待機小膠囊）或 SystemUI 彈出 Heads-Up 通知橫幅時，
                // 才對實際橫幅下緣 + 32px 以內啟用全寬保護，絕不可誤封主畫面頂部分頁列！
                val isDynamicSpotWin = winPkg == "com.jamworks.dynamicspot" ||
                    (winPkg?.lowercase()?.contains("dynamicspot") == true)
                val isExpandedDynamicSpot = isDynamicSpotWin &&
                    bounds.bottom > maxOf(statusBarSafeHeight + 48, (maxH * 0.065f).toInt())
                val isTopHeadsUpSystemUi = winPkg == "com.android.systemui" &&
                    bounds.top < maxH * 0.12f &&
                    bounds.height() > statusBarSafeHeight + 36
                if ((isExpandedDynamicSpot || isTopHeadsUpSystemUi) &&
                    targetY < bounds.bottom + 32
                ) {
                    return "TOP_BANNER_OR_DYNAMIC_ISLAND($winPkg,bottom=${bounds.bottom})"
                }
            }
        }
        return null
    }

    /**
     * 點擊目標矩形區域中心，並自動加入隨機偏移與隨機按壓時長 (65ms ~ 135ms)。
     */
    suspend fun clickRect(rect: Rect, maxJitterPx: Int = 6, allowTopSafeZone: Boolean = false): Boolean {
        val safeJitterX = minOf(maxJitterPx, (rect.width() / 4).coerceAtLeast(1))
        val safeJitterY = minOf(maxJitterPx, (rect.height() / 4).coerceAtLeast(1))
        val dx = Random.nextInt(-safeJitterX, safeJitterX + 1)
        val dy = Random.nextInt(-safeJitterY, safeJitterY + 1)
        return performClick(
            x = (rect.centerX() + dx).toFloat(),
            y = (rect.centerY() + dy).toFloat(),
            jitterPx = 0,
            allowTopSafeZone = allowTopSafeZone
        )
    }

    /**
     * 在螢幕指定座標派發擬真點擊手勢（內建 5 道不可繞過硬閘門）。
     */
    suspend fun performClick(
        x: Float,
        y: Float,
        jitterPx: Int = 5,
        allowTopSafeZone: Boolean = false
    ): Boolean =
        suspendCancellableCoroutine { cont ->
            // 閘門 1：本助手主設定頁位於前景
            if (isOwnMainActivityForeground()) {
                recordGestureBlock("OWN_MAIN_ACTIVITY")
                Log.w(TAG, "[防護] 前景為《散步趣助手》主設定畫面，拒絕派發自動點擊 ($x, $y)！")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            // 閘門 2：裝置鎖屏／非互動狀態
            if (isDeviceLockedOrNonInteractive()) {
                recordGestureBlock("DEVICE_LOCKED")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            // 閘門 2B：正在調整音量冷卻期（嚴禁誤觸音量條）
            if (isVolumeRecentlyAdjusted()) {
                recordGestureBlock("VOLUME_ADJUSTING_GRACE")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            // 閘門 3：即時前景套件白名單（Fail-Closed）
            val fgPkg = getForegroundPackageName()
            if (!AppConfig.isGestureAllowedForPackage(fgPkg, allowAdContainerGestures)) {
                recordGestureBlock("NON_GAME_FG_PKG(${fgPkg ?: "null"},adMode=$allowAdContainerGestures)")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }

            val maxW = if (lastCapturedWidth > 0) lastCapturedWidth else resources.displayMetrics.widthPixels
            val maxH = if (lastCapturedHeight > 0) lastCapturedHeight else resources.displayMetrics.heightPixels
            val offsetX = if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0
            val offsetY = if (jitterPx > 0) Random.nextInt(-jitterPx, jitterPx + 1) else 0
            val targetX = (x + offsetX).coerceIn(5f, (maxW - 5).toFloat())
            val targetY = (y + offsetY).coerceIn(5f, (maxH - 5).toFloat())

            // 閘門 4：永久不可繞過之頂部中央動態島／通知橫幅與極頂部狀態列禁區（即使 allowTopSafeZone = true 仍強制封鎖）
            val isCenterNotificationIslandZone = targetX in (maxW * 0.18f)..(maxW * 0.82f) && targetY < maxH * 0.085f
            val statusBarSafeHeight = com.linewalk.autoad.vision.ScreenViewportCalibrator.getStatusBarSafeHeight(maxW, maxH)
            val hardStatusBarCeiling = (statusBarSafeHeight * 0.85f).coerceAtLeast(maxH * 0.028f)
            val isHardTopEdge = targetY < hardStatusBarCeiling
            if (isCenterNotificationIslandZone || isHardTopEdge) {
                recordGestureBlock("HARD_DYNAMIC_ISLAND_OR_STATUS_BAR(x=${targetX.toInt()},y=${targetY.toInt()})")
                Log.w(TAG, "[防護禁區] 永久攔截頂部中央動態島／極頂部狀態列點擊 (targetX=$targetX, targetY=$targetY, ceiling=$hardStatusBarCeiling)")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            if (!allowTopSafeZone && targetY < statusBarSafeHeight.toFloat()) {
                recordGestureBlock("TOP_SAFE_ZONE(y=${targetY.toInt()}<$statusBarSafeHeight)")
                Log.w(TAG, "[防護禁區] 攔截頂部安全區點擊 (targetX=$targetX, targetY=$targetY, safeH=$statusBarSafeHeight)，已拒絕派發手勢！")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }

            // 閘門 5：即時無障礙視窗層級遮擋檢查（防通知橫幅、DynamicSpot、下拉通知列與外部懸浮窗）
            val occludeReason = findOccludingWindowAt(targetX, targetY, maxW, maxH)
            if (occludeReason != null) {
                recordGestureBlock(occludeReason)
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }

            val durationMs = Random.nextLong(65L, 138L)

            val path = Path().apply {
                moveTo(targetX, targetY)
                lineTo(targetX, targetY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        Log.w(TAG, "手勢點擊被取消: ($targetX, $targetY)")
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                Log.w(TAG, "dispatchGesture 回傳 false: ($targetX, $targetY)")
                cont.resume(false)
            }
        }

    /**
     * 在螢幕上派發平滑滑動手勢 (例如在好友排行榜向下滾動清單)，內建前置安全與防誤拉通知列閘門。
     */
    suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L
    ): Boolean = suspendCancellableCoroutine { cont ->
        if (isOwnMainActivityForeground()) {
            recordGestureBlock("OWN_MAIN_ACTIVITY")
            Log.w(TAG, "[防護] 前景為《散步趣助手》主設定畫面，拒絕派發滑動手勢！")
            if (cont.isActive) cont.resume(false)
            return@suspendCancellableCoroutine
        }
        if (isDeviceLockedOrNonInteractive()) {
            recordGestureBlock("DEVICE_LOCKED")
            if (cont.isActive) cont.resume(false)
            return@suspendCancellableCoroutine
        }
        if (isVolumeRecentlyAdjusted()) {
            recordGestureBlock("VOLUME_ADJUSTING_GRACE")
            if (cont.isActive) cont.resume(false)
            return@suspendCancellableCoroutine
        }
        val fgPkg = getForegroundPackageName()
        val isRecentsWhitelist = allowRecentsSystemUiSwipe && fgPkg != null && (
            fgPkg.contains("launcher", ignoreCase = true) ||
                fgPkg.contains("systemui", ignoreCase = true) ||
                fgPkg.contains("recents", ignoreCase = true)
            )
        if (!isRecentsWhitelist && !AppConfig.isGestureAllowedForPackage(fgPkg, allowAdContainerGestures)) {
            recordGestureBlock("NON_GAME_FG_PKG_SWIPE(${fgPkg ?: "null"},adMode=$allowAdContainerGestures)")
            if (cont.isActive) cont.resume(false)
            return@suspendCancellableCoroutine
        }

        val maxW = if (lastCapturedWidth > 0) lastCapturedWidth else resources.displayMetrics.widthPixels
        val maxH = if (lastCapturedHeight > 0) lastCapturedHeight else resources.displayMetrics.heightPixels
        if (!allowRecentsSystemUiSwipe) {
            val statusBarSafeHeight = com.linewalk.autoad.vision.ScreenViewportCalibrator.getStatusBarSafeHeight(maxW, maxH)
            val isCenterNotificationIslandZone = startX in (maxW * 0.18f)..(maxW * 0.82f) && startY < maxH * 0.085f
            if (startY < statusBarSafeHeight.toFloat() || isCenterNotificationIslandZone) {
                recordGestureBlock("SWIPE_TOP_SAFE_ZONE(x=${startX.toInt()},y=${startY.toInt()})")
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            val startOcclude = findOccludingWindowAt(startX, startY, maxW, maxH)
            if (startOcclude != null) {
                recordGestureBlock(startOcclude)
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            val endOcclude = findOccludingWindowAt(endX, endY, maxW, maxH)
            if (endOcclude != null) {
                recordGestureBlock(endOcclude)
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    @Volatile
    private var lastBackActionTimeMs: Long = 0L

    fun getLastBackActionTimeMs(): Long = lastBackActionTimeMs

    /**
     * 安全發送單次系統返回鍵：
     * 1. 合法第三方廣告容器常態防護：預設 forceEscapeAdPackage = false 時嚴禁發送系統返回鍵以免中斷廣告或遺失獎勵；
     *    僅當 Watchdog 計時逾時且明確傳入 forceEscapeAdPackage = true 時，記錄 [計時強退] 警告並突破容器防護派發返回鍵。
     * 2. 散步趣遊戲本體防護：非 allowInGame 時嚴禁發送返回鍵以免退出散步趣回到手機桌面；僅在內部選單放行。
     * 3. 強制至少 minIntervalMs (預設 2000ms) 冷卻間隔，防止連續快速發送返回鍵擊穿介面。
     * 4. 單次發送 (SINGLE BACK KEY ONLY)，並於遭拒或系統派發失敗時將原因寫入 lastBackRejectReason。
     */
    fun safeNavigateBack(
        minIntervalMs: Long = 2000L,
        allowInGame: Boolean = false,
        forceEscapeAdPackage: Boolean = false
    ): Boolean {
        val fg = getForegroundPackageName()
        val fgLabel = fg ?: "unknown"
        var bypassingAdContainer = false

        // 1. 合法第三方廣告容器防護：預設禁止發送返回鍵以免中斷廣告；僅計時強退時放行
        if (com.linewalk.autoad.config.AppConfig.isAdPackage(fg)) {
            if (!forceEscapeAdPackage) {
                lastBackRejectReason = "AD_CONTAINER_PROTECT($fgLabel)"
                Log.w(TAG, "目前前景為合法第三方廣告容器 ($fgLabel)，絕對禁止發送系統返回鍵以免中斷廣告！")
                return false
            }
            bypassingAdContainer = true
            Log.w(TAG, "[計時強退] 廣告等待逾時突破容器防護，準備對第三方廣告容器 ($fgLabel) 強制派發系統返回鍵")
        }

        // 2. 遊戲本體選單防護：非 allowInGame 時嚴禁發送返回鍵（嚴格排除 jp.naver.line.android）
        if (!allowInGame && (
            com.linewalk.autoad.config.AppConfig.isGamePackage(fg) ||
            fg == "com.linecorp.LGWALK" ||
            fg == "com.linecorp.LGWKTW"
        )) {
            lastBackRejectReason = "GAME_PROTECT($fgLabel)"
            Log.w(TAG, "目前前景為散步趣 ($fgLabel)，禁止發送系統返回鍵以免退出散步趣！")
            return false
        }

        val now = System.currentTimeMillis()
        val elapsedMs = now - lastBackActionTimeMs
        if (elapsedMs < minIntervalMs) {
            lastBackRejectReason = "COOLDOWN(${elapsedMs}ms<${minIntervalMs}ms)"
            Log.d(TAG, "返回鍵冷卻中 (${elapsedMs}ms < ${minIntervalMs}ms)，跳過派發")
            return false
        }
        lastBackActionTimeMs = now
        if (bypassingAdContainer) {
            Log.w(TAG, "[計時強退] 突破容器防護派發單次系統返回鍵 (GLOBAL_ACTION_BACK), 前景: $fgLabel")
        } else {
            Log.i(TAG, "派發單次安全系統返回鍵 (GLOBAL_ACTION_BACK), 前景: $fgLabel")
        }
        val dispatched = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!dispatched) {
            lastBackRejectReason = "SYSTEM_GLOBAL_ACTION_FAILED($fgLabel)"
            Log.w(TAG, "系統 performGlobalAction(GLOBAL_ACTION_BACK) 派發失敗, 前景: $fgLabel")
        } else {
            lastBackRejectReason = ""
        }
        return dispatched
    }

    /**
     * 當廣告或點擊誤跳轉至外部社群應用程式（如 Facebook 粉絲專頁 com.facebook.katana、Instagram 等）時，
     * 立即派發系統返回鍵退出外部社群 App 回到散步趣。
     */
    fun navigateBackFromExternalSocialApp(minIntervalMs: Long = 600L): Boolean {
        val now = System.currentTimeMillis()
        val elapsedMs = now - lastBackActionTimeMs
        if (elapsedMs < minIntervalMs) {
            lastBackRejectReason = "COOLDOWN(${elapsedMs}ms<${minIntervalMs}ms)"
            return false
        }
        lastBackActionTimeMs = now
        val fg = getForegroundPackageName()
        val fgLabel = fg ?: "unknown"
        Log.i(TAG, "派發外部社群應用返回鍵 (GLOBAL_ACTION_BACK), 前景: $fgLabel")
        val dispatched = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!dispatched) {
            lastBackRejectReason = "SYSTEM_GLOBAL_ACTION_FAILED($fgLabel)"
        } else {
            lastBackRejectReason = ""
        }
        return dispatched
    }

    fun navigateBack(allowInGame: Boolean = false): Boolean {
        return safeNavigateBack(allowInGame = allowInGame)
    }

    suspend fun doubleNavigateBack(allowInGame: Boolean = false): Boolean {
        return safeNavigateBack(allowInGame = allowInGame)
    }

    /**
     * 強制將指定的應用程式（如《LINE 散步趣》com.linecorp.LGWKTW / com.linecorp.LGWALK）喚醒拉回前景。
     * 用於廣告播放逾時（如超過 40 秒卡死在無關閉鈕的惡意廣告頁面）時強制恢復主畫面。
     */
    fun bringAppToFront(targetPackage: String = "com.linecorp.LGWKTW"): Boolean {
        val candidates = listOf(targetPackage, "com.linecorp.LGWKTW", "com.linecorp.LGWALK")
        for (pkg in candidates) {
            try {
                val intent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                if (intent != null) {
                    startActivity(intent)
                    return true
                }
            } catch (_: Exception) {
            }
        }
        return false
    }

    /**
     * 執行系統 Home 鍵返回桌面（用於脫離吞噬系統返回鍵的遊戲內嵌廣告 Activity）。
     */
    fun pressHome(): Boolean {
        return try {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 開啟系統多工切換畫面 (Recents)，供 Level 3 強制結束無法由 CLEAR_TASK 清除的頑固廣告任務。
     */
    fun openRecents(): Boolean {
        return try {
            performGlobalAction(GLOBAL_ACTION_RECENTS)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 於多工切換畫面無障礙節點樹中尋找《LINE 散步趣》任務卡片之水平中心座標：
     * 掃描前景及非本助手之系統視窗，嚴格透過 [isLineWalkRecentsLabel] 正向比對並排除「散步趣助手」，
     * 若同時出現多張符合卡片則優先選取最右側（One UI 最近任務）卡片，避免誤滑除其他使用者應用程式。
     */
    fun findRecentsAppCardCenterX(sw: Int, sh: Int): Int? {
        if (sw <= 0 || sh <= 0) return null
        val selfPkg = getSelfPackageName()
        val roots = collectRecentsRootNodes(selfPkg)
        if (roots.isEmpty()) return null

        val queue = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        roots.forEach { queue.add(it) }
        val matchedRects = mutableListOf<Rect>()
        var visited = 0
        while (queue.isNotEmpty() && visited < 450) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.isVisibleToUser) {
                    val txt = node.text?.toString().orEmpty()
                    val desc = node.contentDescription?.toString().orEmpty()
                    if (isLineWalkRecentsLabel(txt) || isLineWalkRecentsLabel(desc)) {
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        val cy = rect.centerY()
                        if (cy in (sh * 0.05f).toInt()..(sh * 0.85f).toInt() && rect.width() >= 20) {
                            matchedRects.add(rect)
                        }
                    }
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        val bestRect = matchedRects.maxByOrNull { it.centerX() } ?: return null
        return bestRect.centerX().coerceIn((sw * 0.14f).toInt(), (sw * 0.86f).toInt())
    }

    /**
     * 擷取系統多工切換畫面目前可見卡片標籤摘要（供 Level 3 診斷日誌追溯卡片位置與識別結果）。
     */
    fun describeRecentsCardsForLog(sw: Int, sh: Int): String {
        if (sw <= 0 || sh <= 0) return ""
        return try {
            val selfPkg = getSelfPackageName()
            val roots = collectRecentsRootNodes(selfPkg)
            if (roots.isEmpty()) return ""
            val queue = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
            roots.forEach { queue.add(it) }
            val chromeSkipTokens = setOf("更多選項", "關閉全部", "側螢幕面板", "close all", "more options")
            val lineWalkEntries = mutableListOf<String>()
            val otherEntries = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            var visited = 0
            while (queue.isNotEmpty() && visited < 450 && (lineWalkEntries.size + otherEntries.size) < 10) {
                val node = queue.removeFirst()
                visited++
                try {
                    if (node.isVisibleToUser) {
                        val label = sequenceOf(node.text?.toString(), node.contentDescription?.toString())
                            .mapNotNull { it?.trim()?.replace("\n", " ") }
                            .firstOrNull { it.length in 2..24 }
                        if (label != null) {
                            val lowerLabel = label.lowercase()
                            val isChrome = chromeSkipTokens.any { lowerLabel == it } ||
                                label.contains("運作中的應用程式")
                            val rect = Rect()
                            node.getBoundsInScreen(rect)
                            val cy = rect.centerY()
                            if (!isChrome && cy in (sh * 0.05f).toInt()..(sh * 0.85f).toInt() && rect.width() >= 20) {
                                val nx = (rect.centerX() * 100f / sw).toInt()
                                val key = "$label@$nx"
                                if (seen.add(key)) {
                                    val formatted = "\"$label\"@${nx}%"
                                    if (isLineWalkRecentsLabel(label)) {
                                        lineWalkEntries.add(formatted)
                                    } else {
                                        otherEntries.add(formatted)
                                    }
                                }
                            }
                        }
                    }
                    for (i in 0 until node.childCount) {
                        node.getChild(i)?.let { queue.add(it) }
                    }
                } catch (_: Exception) {
                }
            }
            (lineWalkEntries + otherEntries).take(6).joinToString(", ")
        } catch (_: Throwable) {
            ""
        }
    }

    private fun collectRecentsRootNodes(selfPkg: String?): List<android.view.accessibility.AccessibilityNodeInfo> {
        val result = mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
        fun tryAdd(node: android.view.accessibility.AccessibilityNodeInfo?) {
            if (node == null) return
            val pkg = try {
                node.packageName?.toString()
            } catch (_: Throwable) {
                null
            }
            if (selfPkg != null && pkg == selfPkg) return
            if (result.none { it === node }) {
                result.add(node)
            }
        }
        tryAdd(getSafeRootNode())
        val allWindows = try {
            windows.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        for (win in allWindows) {
            val wRoot = try {
                win.root
            } catch (_: Throwable) {
                null
            }
            tryAdd(wRoot)
        }
        return result
    }

    /**
     * 強制清棧拉回指定遊戲套件至前景，突破卡死在遊戲 Task 頂端的內嵌廣告 Activity：
     * - `clearTask = false`：使用 `FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_SINGLE_TOP or FLAG_ACTIVITY_RESET_TASK_IF_NEEDED` 嘗試清除上層廣告頁。
     * - `clearTask = true`：升級使用 `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TASK` 徹底重建遊戲主頁面 Task。
     */
    fun forceResetAppTaskToFront(
        targetPackage: String = "com.linecorp.LGWKTW",
        clearTask: Boolean = false
    ): Boolean {
        val candidates = listOf(targetPackage, "com.linecorp.LGWKTW", "com.linecorp.LGWALK")
        for (pkg in candidates) {
            try {
                val baseIntent = packageManager.getLaunchIntentForPackage(pkg) ?: continue
                val restartComponent = baseIntent.component
                val intent = if (clearTask && restartComponent != null) {
                    android.content.Intent.makeRestartActivityTask(restartComponent)
                } else {
                    baseIntent.apply {
                        flags = if (clearTask) {
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                        } else {
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        }
                    }
                }
                startActivity(intent)
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun isDeviceLockedOrNonInteractive(): Boolean {
        return try {
            val km = getSystemService(android.app.KeyguardManager::class.java)
            val pm = getSystemService(android.os.PowerManager::class.java)
            val dm = getSystemService(android.hardware.display.DisplayManager::class.java)
            val defaultDisplay = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val isDisplayOffOrDoze = defaultDisplay != null && defaultDisplay.state != android.view.Display.STATE_ON
            (km != null && (km.isKeyguardLocked || km.isDeviceLocked)) ||
                (pm != null && !pm.isInteractive) ||
                isDisplayOffOrDoze
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val TAG = "AutoAdAccService"
        internal const val VOLUME_ADJUST_GRACE_MS = 3000L

        private val _instance = MutableStateFlow<AutoAdAccessibilityService?>(null)
        val instance: StateFlow<AutoAdAccessibilityService?> = _instance.asStateFlow()

        /**
         * 判斷多工畫面卡片文字是否為《LINE 散步趣》遊戲本體，嚴格排除本助手《散步趣助手》自身卡片。
         */
        fun isLineWalkRecentsLabel(raw: String): Boolean {
            val clean = raw.trim()
            if (clean.isEmpty()) return false
            if (clean.contains("助手") || clean.contains("AutoAd", ignoreCase = true) ||
                clean.contains("輔助") || clean.contains("巡邏") ||
                clean.contains("待命") || clean.contains("監控") || clean.contains("設定保護")
            ) {
                return false
            }
            return clean.contains("LINE 散步趣", ignoreCase = true) ||
                clean.contains("LINE散步趣", ignoreCase = true) ||
                clean.contains("LINE Walk", ignoreCase = true) ||
                clean.contains("LINEWalk", ignoreCase = true) ||
                clean.contains("散步趣") ||
                clean.contains("LGWKTW", ignoreCase = true) ||
                clean.contains("LGWALK", ignoreCase = true)
        }
    }
}
