package com.linewalk.autoad.engine

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.ui.FloatingOverlayService
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.ScreenViewportCalibrator
import com.linewalk.autoad.vision.TemplateMatcher
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

sealed class AdStepResult {
    data class RedirectRecovered(val externalPkg: String) : AdStepResult()
    data object AdChoicesDismissed : AdStepResult()
    data class AdLoading(val elapsedSec: Int) : AdStepResult()
    data class StillCountingDown(val remainingSec: Int, val elapsedSec: Int) : AdStepResult()
    data class WaitingGracePeriod(val elapsedSec: Int) : AdStepResult()
    data class ClickedCloseOrSkip(val sourceLabel: String, val bounds: Rect) : AdStepResult()
    data class ReturnedToGame(val confirmBounds: Rect?, val label: String) : AdStepResult()
    data class WatchdogBackTriggered(val elapsedSec: Int, val actionLabel: String = "返回鍵") : AdStepResult()
    data class SwipedToReveal(val attempt: Int, val elapsedSec: Int) : AdStepResult()
    data class ScanningAd(val elapsedSec: Int) : AdStepResult()
    data class ForceBringGameToFront(val elapsedSec: Int, val foregroundPkg: String, val reason: String) : AdStepResult()
}

/**
 * 通用多階段廣告關閉處理器 (AdCloserHandler)：
 * - 只有當真正偵測到《LINE 散步趣》主畫面 (isLineWalkMainScreenVisible) 時才判定廣告結束，
 *   不會因為廣告畫面內出現「邀請好友」「雙方都能獲得幣」而提早跳出廣告監控！
 * - 內建升級版幾何角落 X 偵測器，支援深色圓底白 X 與細線 X，並排除 AdChoices『ⓘ ▷』圖示。
 */
class AdCloserHandler(
    private val ocrRecognizer: OcrRecognizer,
    private val nodeInspector: NodeInspector,
    private val templateMatcher: TemplateMatcher,
    private val config: AppConfig
) {

    private var adStartTimeMs: Long = 0L
    private var closeClickCount: Int = 0
    private var adChoicesDismissCount: Int = 0
    private var redirectCount: Int = 0
    private var hasRecentRedirect: Boolean = false
    private var socialLandingPageTicks: Int = 0
    private var socialLandingPageTotalRecoveries: Int = 0
    private var googlePlayPillClickCount: Int = 0
    private var lastGooglePlayPillClickTimeMs: Long = 0L
    private var topRightStoreGateClicks: Int = 0
    private var wasAdLoading: Boolean = false
    private var hasAdActuallyShown: Boolean = false
    private var adLoadingTicks: Int = 0
    private var adLoadStartedAtMs: Long = 0L
    private var adLoadElapsedSec: Int = 0
    private var lastObservedCountdownSec: Int? = null
    private var staleCountdownTicks: Int = 0
    private var lastCountdownSecForDiag: Int? = null
    private var lastClickedPoint: Point? = null
    private var lastClickedAdLabel: String? = null
    private var lastAdClickTimeMs: Long = 0L
    private var lastBackActionTimeMs: Long = 0L
    private var lastFallbackCornerTimeMs: Long = 0L
    private var lastRevealSwipeTimeMs: Long = 0L
    private var lastRevealSwipeRedirected: Boolean = false
    private var revealSwipeCount: Int = 0
    private var endCardFallbackTapAttempted: Boolean = false
    private var fallbackCornerCycle: Int = 0
    private var fastForwardSkipClicks: Int = 0
    private var leftCornerGeoXClicks: Int = 0
    private var leftCornerRedirectCount: Int = 0
    private var disableLeftCornerForCurrentAd: Boolean = false
    private var sponsoredTopLeftProbeCount: Int = 0
    private var watchdogForceBackAttempts: Int = 0
    private var swallowedEndCardBackAttempts: Int = 0
    private var linePromoCloseClicks: Int = 0
    private var lastLeftCornerClickTimeMs: Long = 0L
    private var lastRedirectReturnTimeMs: Long = 0L
    private var lastBlacklistTimeMs: Long = 0L
    private var lastBackRejectLogTimeMs: Long = 0L
    private var lastLoggedRejectReason: String = ""
    private var lastBlockedSkipDiag: String? = null
    private var lastBlacklistedEventDiag: String? = null
    private var lastCountdownSourceForDiag: String? = null
    private var currentHasTopRightGooglePlayPill: Boolean = false
    private var earlyVisualSkipBlacklistPoint: Point? = null
    private var earlyVisualSkipBlacklistedAtMs: Long = 0L
    private var visualRepeatBlacklistPoint: Point? = null
    private var phaseUpgradeExplicitOcrClickCount: Int = 0
    private var nextAdPodGraceExtended: Boolean = false
    private data class CrossAdGeoRedirect(
        val normX: Float,
        val normY: Float,
        val timestampMs: Long,
        val elapsedSec: Int = 0
    )
    private val redirectPointCounts = mutableListOf<Point>()
    private val clickedHistory = mutableListOf<Point>()
    private val cornerOcrXClickHistory = mutableListOf<Point>()
    private val blacklistedPoints = mutableListOf<Point>()
    private val crossAdGeoRedirectHistory = mutableListOf<CrossAdGeoRedirect>()

    fun consumeLastBlacklistEventDiag(): String? {
        val msg = lastBlacklistedEventDiag
        lastBlacklistedEventDiag = null
        return msg
    }

    /**
     * Watchdog 強制逾時退出廣告時重置廣告計時與退避計數，避免下一次外部跳轉拉回誤繼承已過期之 adStartTimeMs。
     */
    fun clearAdSessionTimer() {
        adStartTimeMs = 0L
        watchdogForceBackAttempts = 0
        swallowedEndCardBackAttempts = 0
    }

    /** 清除單支廣告結算後之點擊歸因上下文，避免數分鐘後的無關外部跳轉追溯封鎖真實關閉鈕 */
    fun clearCurrentClickContext() {
        lastClickedPoint = null
        lastClickedAdLabel = null
        lastAdClickTimeMs = 0L
        lastLeftCornerClickTimeMs = 0L
    }

    fun onEnterAdMode(preserveRedirectState: Boolean = false) {
        val now = System.currentTimeMillis()
        val needFreshAttemptTimer = !preserveRedirectState || adStartTimeMs == 0L || now - adStartTimeMs > 120_000L
        if (needFreshAttemptTimer) {
            adStartTimeMs = now
            socialLandingPageTicks = 0
            socialLandingPageTotalRecoveries = 0
            googlePlayPillClickCount = 0
            lastGooglePlayPillClickTimeMs = 0L
            wasAdLoading = false
            hasAdActuallyShown = false
            adLoadingTicks = 0
            adLoadStartedAtMs = 0L
            adLoadElapsedSec = 0
            lastObservedCountdownSec = null
            staleCountdownTicks = 0
            lastCountdownSecForDiag = null
            lastCountdownSourceForDiag = null
            lastClickedPoint = null
            lastClickedAdLabel = null
            lastAdClickTimeMs = 0L
            lastBackActionTimeMs = 0L
            lastFallbackCornerTimeMs = 0L
            lastRevealSwipeTimeMs = 0L
            lastRevealSwipeRedirected = false
            revealSwipeCount = 0
            endCardFallbackTapAttempted = false
            fallbackCornerCycle = 0
            fastForwardSkipClicks = 0
            leftCornerGeoXClicks = 0
            sponsoredTopLeftProbeCount = 0
            watchdogForceBackAttempts = 0
            swallowedEndCardBackAttempts = 0
            linePromoCloseClicks = 0
            lastLeftCornerClickTimeMs = 0L
            lastBackRejectLogTimeMs = 0L
            lastLoggedRejectReason = ""
        }
        // 每次進入 AD_WATCHING（含 Watchdog 重試重入）皆重置本輪動作與計數，避免殘留 redirectCount / closeClickCount
        // 封鎖後續 Reveal Swipe、備援盲點或觸發連續 LATE_REDIRECT_BACK_SWALLOWED 強退；
        // 當 preserveRedirectState = true 時，僅保留跨逾時座標封鎖紀錄 (blacklistedPoints / redirectPointCounts) 與左上角保護。
        closeClickCount = 0
        adChoicesDismissCount = 0
        redirectCount = 0
        topRightStoreGateClicks = 0
        hasRecentRedirect = false
        endCardFallbackTapAttempted = false
        lastRevealSwipeRedirected = false
        lastClickedAdLabel = null
        phaseUpgradeExplicitOcrClickCount = 0
        lastBlockedSkipDiag = null
        if (!preserveRedirectState) {
            disableLeftCornerForCurrentAd = false
            leftCornerRedirectCount = 0
            lastRedirectReturnTimeMs = 0L
            lastBlacklistTimeMs = 0L
            lastAdClickTimeMs = 0L
            earlyVisualSkipBlacklistPoint = null
            earlyVisualSkipBlacklistedAtMs = 0L
            visualRepeatBlacklistPoint = null
            lastBlacklistedEventDiag = null
            currentHasTopRightGooglePlayPill = false
            nextAdPodGraceExtended = false
            redirectPointCounts.clear()
            clickedHistory.clear()
            cornerOcrXClickHistory.clear()
            blacklistedPoints.clear()
        }
    }

    fun resetClickBlacklist() {
        blacklistedPoints.clear()
        clickedHistory.clear()
        visualRepeatBlacklistPoint = null
    }

    private fun isExpectedSkipLabel(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        if (label.startsWith("右上角")) return false
        return label.contains("Google Play", ignoreCase = true) ||
            label.contains("GooglePlay", ignoreCase = true) ||
            label.contains("略過") ||
            label.contains("快轉")
    }

    private fun countNearbyPoints(points: List<Point>, target: Point): Int {
        val radiusPx = getBlacklistRadiusPx(if (currentScreenWidth > 0) currentScreenWidth else 1080)
        return points.count { p ->
            hypot((p.x - target.x).toDouble(), (p.y - target.y).toDouble()) < radiusPx
        }
    }

    /**
     * 標記剛發生外部跳轉 (瀏覽器 / Play 商店 / 社群 App)：
     * - 若最近一次點擊為非預期略過按鈕（例如「左上角幾何X」誤點後喚起外部瀏覽器），第 1 次即把該誤觸座標加入黑名單，
     *   避免為觸發左側二次保護而重複跳轉瀏覽器；真正略過按鈕則仍保留累計 3 次保護，避免誤封必須二次互動之廣告。
     */
    fun markRecentRedirect(clickedPoint: Point? = null, fromExternalApp: Boolean = false) {
        val now = System.currentTimeMillis()
        // 僅在點擊後 5.5 秒內發生的外部跳轉才歸因於前一次隱式點擊座標，防止 11–12 秒後的 SDK 自動跳轉誤將真實關閉區拉黑；
        // 若最近 4.5 秒內剛執行過喚醒滑動，則將此次隱式跳轉歸因於滑動，切勿誤殺先前點擊的真實關閉按鈕！
        val recentlySwipedReveal = lastRevealSwipeTimeMs > 0L && now - lastRevealSwipeTimeMs <= 4_500L
        if (recentlySwipedReveal) {
            lastRevealSwipeRedirected = true
        }
        val isRecentClickForAttribution = clickedPoint == null &&
            !recentlySwipedReveal &&
            lastClickedPoint != null &&
            lastAdClickTimeMs > 0L &&
            now - lastAdClickTimeMs <= 5_500L
        val pt = clickedPoint ?: if (isRecentClickForAttribution) lastClickedPoint else null
        val sw = currentScreenWidth
        val sh = currentScreenHeight
        val clickedLeftCorner = pt != null && sw > 0 && sh > 0 &&
            pt.x < (sw * 0.25f).toInt() && pt.y < (sh * 0.20f).toInt()
        val leftCornerWindowMs = if (fromExternalApp) 10000L else 6000L
        val recentLeftCornerClick = !recentlySwipedReveal &&
            lastLeftCornerClickTimeMs > 0L &&
            now - lastLeftCornerClickTimeMs < leftCornerWindowMs
        if (clickedLeftCorner || recentLeftCornerClick) {
            leftCornerRedirectCount++
            // 允許冷卻後重試 1 次精確幾何 X，若累積達 2 次跳轉則永久封鎖左上角
            if (leftCornerRedirectCount >= 2) {
                disableLeftCornerForCurrentAd = true
            }
        }
        hasRecentRedirect = true
        redirectCount++
        lastRedirectReturnTimeMs = now

        val expectedSkipOrHighConf = isExpectedSkipLabel(lastClickedAdLabel) || isHighConfidenceAdTarget(lastClickedAdLabel)
        if (pt != null && isGeoXTarget(lastClickedAdLabel) && sw > 0 && sh > 0) {
            crossAdGeoRedirectHistory.removeAll { now - it.timestampMs > 600_000L }
            crossAdGeoRedirectHistory.add(
                CrossAdGeoRedirect(pt.x.toFloat() / sw, pt.y.toFloat() / sh, now, getElapsedSeconds())
            )
        }
        if (pt != null) {
            redirectPointCounts.add(pt)
            val nearbyRedirects = countNearbyPoints(redirectPointCounts, pt)
            // 非略過／非高可信節點（如幾何 X 或未知點）一旦直接引發外部跳轉，就地封鎖該座標；略過標籤與高可信關閉鈕保留 2 次寬容以免轉場誤殺
            if (!expectedSkipOrHighConf || nearbyRedirects >= 2) {
                addBlacklistPoint(pt)
                lastBlacklistedEventDiag = "pt=(${pt.x},${pt.y}) | src=${lastClickedAdLabel ?: "unknown"} | elapsed=${getElapsedSeconds()}s | redir=$redirectCount"
                if (lastClickedAdLabel == "右上角略過鈕(▶|)" || lastClickedAdLabel == "左上角略過鈕(▶|)") {
                    if (earlyVisualSkipBlacklistPoint == null) {
                        earlyVisualSkipBlacklistPoint = pt
                        earlyVisualSkipBlacklistedAtMs = now
                    }
                } else if (lastClickedAdLabel?.startsWith("OCR[") == true || lastClickedAdLabel?.startsWith("OCR-角落[") == true) {
                    earlyVisualSkipBlacklistPoint = null
                    earlyVisualSkipBlacklistedAtMs = 0L
                }
            }
        }
        lastClickedPoint = null
    }

    /** 將座標納入黑名單（以 16px 半徑去重，避免相同 OCR 座標重複塞滿快照與清單） */
    private fun addBlacklistPoint(pt: Point) {
        lastBlacklistTimeMs = System.currentTimeMillis()
        val alreadyBlocked = blacklistedPoints.any { existing ->
            hypot((existing.x - pt.x).toDouble(), (existing.y - pt.y).toDouble()) < 16.0
        }
        if (!alreadyBlocked) {
            blacklistedPoints.add(pt)
        }
    }

    /** 目前廣告是否已封鎖左上角掃描（供測試與診斷使用） */
    fun isLeftCornerDisabledForCurrentAd(): Boolean = disableLeftCornerForCurrentAd

    /**
     * 取得目前廣告有效的 Watchdog 最大等待秒數（以設定值為基準，並於載入緩衝期給予安全裕度）。
     */
    fun getEffectiveWatchdogLimitSec(baseLimitSec: Int): Int {
        val safeBase = baseLimitSec.coerceAtLeast(20)
        val extraSec = (if (wasAdLoading) 15 else 0) + (if (nextAdPodGraceExtended) 15 else 0)
        return safeBase + extraSec.coerceAtMost(20)
    }

    /**
     * 點擊多段廣告 (Next Ad -> / inmobi-pod-next) 切換下一則時，重置點擊重複歷史並賦予單次限額寬限。
     */
    private fun onNextAdPodClicked() {
        nextAdPodGraceExtended = true
        clickedHistory.clear()
        cornerOcrXClickHistory.clear()
        visualRepeatBlacklistPoint = null
        swallowedEndCardBackAttempts = 0
    }

    /**
     * 回傳供 [狀態Snap] 診斷日誌使用的廣告關閉器內部欄位摘要。
     */
    fun getDiagnosticsSnapshotFields(): String {
        val blkPreview = if (blacklistedPoints.isEmpty()) {
            ""
        } else {
            val pts = blacklistedPoints.take(5).joinToString(",") { "(${it.x},${it.y})" }
            if (blacklistedPoints.size > 5) "$pts,..." else pts
        }
        val lastClickStr = lastClickedPoint?.let { "(${it.x},${it.y})" } ?: "none"
        val cdStr = lastCountdownSecForDiag?.toString() ?: "none"
        val cdSrcPart = lastCountdownSourceForDiag?.let { " | cdSrc=$it" } ?: ""
        val blkSkipPart = lastBlockedSkipDiag?.let { " | blkSkip=$it" } ?: ""
        return "redir=$redirectCount | blk=${blacklistedPoints.size}[$blkPreview] | lastClick=$lastClickStr | load=${adLoadElapsedSec}s | cd=$cdStr$cdSrcPart$blkSkipPart"
    }

    /**
     * 取得最近一次點擊的廣告關閉／略過目標標籤（供外部跳轉防護判斷是否為預期略過按鈕）。
     */
    fun getLastClickedAdLabel(): String? = lastClickedAdLabel

    fun clearLastClickedAdLabel() {
        lastClickedAdLabel = null
    }

    fun markStoreGateReturnCooldown() {
        lastRedirectReturnTimeMs = System.currentTimeMillis()
    }

    fun hasRecentRedirectWithin(windowMs: Long): Boolean {
        if (redirectCount <= 0 && redirectPointCounts.isEmpty() && blacklistedPoints.isEmpty() && topRightStoreGateClicks <= 0) return false
        val now = System.currentTimeMillis()
        // 嚴格以實際重定向返回或加黑時間戳判定新鮮度，避免重進 AD_WATCHING 時 adStartTimeMs 不斷自我刷新導致舊黑名單永不過期
        return (lastRedirectReturnTimeMs > 0L && now - lastRedirectReturnTimeMs in 0L..windowMs) ||
            (lastBlacklistTimeMs > 0L && now - lastBlacklistTimeMs in 0L..windowMs)
    }

    fun clearRedirectMemory() {
        redirectCount = 0
        topRightStoreGateClicks = 0
        hasRecentRedirect = false
        lastRedirectReturnTimeMs = 0L
        lastBlacklistTimeMs = 0L
        earlyVisualSkipBlacklistPoint = null
        earlyVisualSkipBlacklistedAtMs = 0L
        visualRepeatBlacklistPoint = null
        lastBlacklistedEventDiag = null
        lastBlockedSkipDiag = null
        phaseUpgradeExplicitOcrClickCount = 0
        currentHasTopRightGooglePlayPill = false
        clearCurrentClickContext()
        redirectPointCounts.clear()
        cornerOcrXClickHistory.clear()
        blacklistedPoints.clear()
    }

    /**
     * 依螢幕寬度動態換算點擊黑名單半徑（1080px 基準約 64.8px，對應原固定 65.0px；小螢幕保底 28.0px）。
     */
    fun getBlacklistRadiusPx(sw: Int): Double = kotlin.math.max(28.0, sw * 0.060)

    private fun logThrottledBackReject(service: AutoAdAccessibilityService, contextLabel: String) {
        val now = System.currentTimeMillis()
        val reason = service.lastBackRejectReason.ifBlank { "UNKNOWN" }
        if (reason != lastLoggedRejectReason || now - lastBackRejectLogTimeMs >= 10_000L) {
            lastLoggedRejectReason = reason
            lastBackRejectLogTimeMs = now
            Log.w(TAG, "[返回攔截] $contextLabel 遭拒，原因: $reason")
        }
    }

    private fun isInLeftCornerZone(x: Int, y: Int): Boolean {
        val sw = currentScreenWidth
        val sh = currentScreenHeight
        if (sw <= 0 || sh <= 0) return false
        return x < (sw * 0.25f).toInt() && y < (sh * 0.20f).toInt()
    }

    fun getElapsedSeconds(): Int {
        if (adStartTimeMs == 0L) return 0
        return ((System.currentTimeMillis() - adStartTimeMs) / 1000L).toInt()
    }

    private var currentScreenWidth: Int = 0
    private var currentScreenHeight: Int = 0
    private var currentEffectiveBottomY: Int = 0
    private var currentHasThreeButtonNavBar: Boolean = false
    private var isCurrentAdTopSponsored: Boolean = false
    private var topSponsoredBottomY: Int = 0
    private var topSponsoredCenterY: Int = 0

    private fun isInsideCenterNotificationIslandZone(x: Int, y: Int, sw: Int, sh: Int): Boolean {
        val jitterMarginPx = 4
        val minX = (sw * 0.18f).toInt() - jitterMarginPx
        val maxX = (sw * 0.82f).toInt() + jitterMarginPx
        val maxY = (sh * 0.085f).toInt() + jitterMarginPx
        return x in minX..maxX && y < maxY
    }

    private fun isRejectedGenericNextOcr(item: OcrItem, sh: Int): Boolean {
        if (sh <= 0) return false
        val compact = item.text.trim().replace(" ", "")
        val hasExplicitSkipOrClose = compact.contains("skip", ignoreCase = true) ||
            compact.contains("close", ignoreCase = true) ||
            compact.contains("略過") ||
            compact.contains("跳過") ||
            compact.contains("略过") ||
            compact.contains("跳过") ||
            compact.contains("關閉") ||
            compact.contains("关闭") ||
            compact.contains("スキップ") ||
            compact.contains("閉じる")
        if (hasExplicitSkipOrClose) return false
        val isGenericNext = compact.contains("next", ignoreCase = true) ||
            compact.contains("下一則") ||
            compact.contains("下一個")
        if (!isGenericNext) return false
        val normY = item.bounds.centerY().toFloat() / sh
        val hasCountdown = Regex("""\(\s*\d+\s*s\s*\)|\b\d+\s*s\b|\d+\s*秒""", RegexOption.IGNORE_CASE)
            .containsMatchIn(item.text)
        return hasCountdown || normY >= 0.22f
    }

    internal fun isInvalidOrBlacklisted(x: Int, y: Int): Boolean {
        if (FloatingOverlayService.isInsideOverlay(x, y)) return true
        if (currentScreenHeight > 0 && currentScreenWidth > 0) {
            val sw = currentScreenWidth
            val sh = currentScreenHeight
            // 傳統三大金剛按鍵安全禁區：嚴禁點擊底部系統返回/首頁/多工導覽列
            if (currentHasThreeButtonNavBar && y >= currentEffectiveBottomY - (sh * 0.005f).toInt()) {
                return true
            }
            // 排除中央動態島與系統通知安全禁區（與服務層閘門 4 之 y < 8.5% 對齊並含抖動餘裕）及極頂部狀態列硬禁區
            if (isInsideCenterNotificationIslandZone(x, y, sw, sh)) return true
            val hardStatusBarCeiling = (ScreenViewportCalibrator.getStatusBarSafeHeight(sw, sh) * 0.85f)
                .coerceAtLeast(sh * 0.028f)
            if (y < hardStatusBarCeiling) return true
            if (isCurrentAdTopSponsored) {
                // Meta Sponsored 頂部白底橫幅模式 (同時支援 3M y≈0.029h 與 Trip.com y≈0.067h)：
                // 1) 頂部系統狀態列邊界保護
                if (y < (sh * 0.015f).toInt()) return true
                // 2) 放行左側獨立 X 關閉欄 (x in 2.5%..12.0% sw, y in 3.5%..10.0% sh)
                val isLeftCloseZone = x in (sw * 0.025f).toInt()..(sw * 0.120f).toInt() &&
                    y in (sh * 0.035f).toInt()..(sh * 0.100f).toInt()
                if (isLeftCloseZone) {
                    // 放行，不列入靜態黑名單禁區
                } else {
                    // 3) 嚴格封鎖品牌圓形頭像 (Trip. / 3M) 與標題文字跳轉區 (x in 12.0%..85.0% sw 且 y < 15.0% sh)
                    if (x in (sw * 0.120f).toInt()..(sw * 0.850f).toInt() && y < (sh * 0.150f).toInt()) return true
                    // 4) 嚴格封鎖左側過深區域 (避免點到廣告主卡片頂端)
                    if (x < (sw * 0.120f).toInt() && y in (sh * 0.105f).toInt()..(sh * 0.150f).toInt()) return true
                    // 5) 嚴格封鎖右上角靜音喇叭與 AdChoices 圖示 (x > 78% sw 且 y < 12.0% sh)
                    if (x > (sw * 0.78f).toInt() && y < (sh * 0.120f).toInt()) return true
                }
            } else {
                if (y < (sh * 0.024f).toInt()) return true
            }
        }
        val now = System.currentTimeMillis()
        val radiusPx = getBlacklistRadiusPx(if (currentScreenWidth > 0) currentScreenWidth else 1080)
        // 重定向冷卻節流緩衝 (3500ms)：若剛從外部重定向返回，且目標點為最近引發跳轉之座標，暫時抑制點擊以留出畫面渲染時間
        if (now - lastRedirectReturnTimeMs < 3500L) {
            val isRecentRedirectPt = redirectPointCounts.any { pt ->
                hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < radiusPx
            }
            if (isRecentRedirectPt) return true
        }

        // 若右上角「Google Play」商店膠囊曾觸發過外部重定向，整條同列左側膠囊區 (最高向左延伸 24% 螢幕寬) 一併封鎖，
        // 避免 GeoX 因圓形黑名單半徑未覆蓋到左方 "Google Play" 字樣裡的 'y'/'a' 而二次跳轉商店。
        // 嚴格限定畫面右上角確實存在 Google / Play / 商店 文字才啟用橫條封鎖，且垂直半頻寬收斂至 sh * 0.014 (~37px)！
        if (currentHasTopRightGooglePlayPill && currentScreenWidth > 0 && currentScreenHeight > 0) {
            val rowHalfBandY = kotlin.math.max(22.0, currentScreenHeight * 0.014)
            val hitsTopRightRedirectPillStrip = redirectPointCounts.any { pt ->
                pt.x >= currentScreenWidth * 0.72f &&
                    pt.y <= currentScreenHeight * 0.16f &&
                    x >= pt.x - currentScreenWidth * 0.24f &&
                    x <= pt.x + radiusPx &&
                    kotlin.math.abs(y - pt.y) <= rowHalfBandY
            }
            if (hitsTopRightRedirectPillStrip) return true
        }

        val swBase = if (currentScreenWidth > 0) currentScreenWidth else 1080
        val tightNoRedirectRadius = kotlin.math.max(20.0, swBase * 0.032)
        return blacklistedPoints.any { pt ->
            val isRedirectBlocked = redirectPointCounts.any { rp ->
                hypot((rp.x - pt.x).toDouble(), (rp.y - pt.y).toDouble()) < 24.0
            }
            val effectiveRadius = if (isRedirectBlocked) radiusPx else tightNoRedirectRadius
            hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < effectiveRadius
        }
    }

    /**
     * 專供 Step 7A2 明確獨立 OCR 角落 "X" / "(X)" 關閉字元使用之精準緊縮黑名單判定：
     * - 完整保留懸浮窗、狀態列、動態島與 Top Sponsored 安全區防護；
     * - 黑名單半徑收斂至 max(22px, sw * 0.026) (~28px)，避免 34px–55px 外的歷史幾何 X 誤觸或上階段 (X) 黑名單封死真實 End Card OCR "X" / "(X)"。
     */
    internal fun isInvalidOrBlacklistedForExplicitOcrClose(x: Int, y: Int): Boolean {
        if (FloatingOverlayService.isInsideOverlay(x, y)) return true
        if (currentScreenHeight > 0 && currentScreenWidth > 0) {
            val sw = currentScreenWidth
            val sh = currentScreenHeight
            if (currentHasThreeButtonNavBar && y >= currentEffectiveBottomY - (sh * 0.005f).toInt()) {
                return true
            }
            if (isInsideCenterNotificationIslandZone(x, y, sw, sh)) {
                return true
            }
            val hardStatusBarCeiling = (ScreenViewportCalibrator.getStatusBarSafeHeight(sw, sh) * 0.85f)
                .coerceAtLeast(sh * 0.028f)
            if (y < hardStatusBarCeiling) return true
            if (isCurrentAdTopSponsored) {
                if (y < (sh * 0.015f).toInt()) return true
                val isLeftCloseZone = x in (sw * 0.025f).toInt()..(sw * 0.120f).toInt() &&
                    y in (sh * 0.035f).toInt()..(sh * 0.100f).toInt()
                if (!isLeftCloseZone) {
                    if (x in (sw * 0.120f).toInt()..(sw * 0.850f).toInt() && y < (sh * 0.150f).toInt()) return true
                    if (x < (sw * 0.120f).toInt() && y in (sh * 0.105f).toInt()..(sh * 0.150f).toInt()) return true
                    if (x > (sw * 0.78f).toInt() && y < (sh * 0.120f).toInt()) return true
                }
            } else {
                if (y < (sh * 0.024f).toInt()) return true
            }
        }
        val swBase = if (currentScreenWidth > 0) currentScreenWidth else 1080
        val tightOcrRadius = kotlin.math.max(22.0, swBase * 0.026)
        val now = System.currentTimeMillis()
        if (now - lastRedirectReturnTimeMs < 3500L) {
            val isRecentExactRedirectPt = redirectPointCounts.any { pt ->
                hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < tightOcrRadius
            }
            if (isRecentExactRedirectPt) return true
        }
        return blacklistedPoints.any { pt ->
            hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < tightOcrRadius
        }
    }

    /**
     * 階段升級解鎖判定：若早期的視覺偵測「略過鈕(▶|)」因誤點觸發重定向並於 10 秒前納入黑名單，
     * 當廣告播放已滿 15 秒且畫面浮現明確文字「Skip」或「X」關閉鈕時，允許於同一區域解鎖最多 2 次明確 OCR 點擊，
     * 避免早期的單一視覺誤差永久封死後續真正的「Skip」與「X」（仍受懸浮窗、狀態列、動態島與其他誤觸點保護）。
     */
    internal fun canBypassEarlyVisualSkipBlacklist(x: Int, y: Int, elapsedSec: Int): Boolean {
        if (FloatingOverlayService.isInsideOverlay(x, y)) return false
        if (currentScreenHeight > 0 && currentScreenWidth > 0) {
            val sw = currentScreenWidth
            val sh = currentScreenHeight
            if (currentHasThreeButtonNavBar && y >= currentEffectiveBottomY - (sh * 0.005f).toInt()) {
                return false
            }
            if (isInsideCenterNotificationIslandZone(x, y, sw, sh)) {
                return false
            }
            if (isCurrentAdTopSponsored) {
                if (y < (sh * 0.015f).toInt()) return false
                val isLeftCloseZone = x in (sw * 0.025f).toInt()..(sw * 0.120f).toInt() &&
                    y in (sh * 0.035f).toInt()..(sh * 0.100f).toInt()
                if (!isLeftCloseZone) {
                    if (x in (sw * 0.120f).toInt()..(sw * 0.850f).toInt() && y < (sh * 0.150f).toInt()) return false
                    if (x < (sw * 0.120f).toInt() && y in (sh * 0.105f).toInt()..(sh * 0.150f).toInt()) return false
                    if (x > (sw * 0.78f).toInt() && y < (sh * 0.120f).toInt()) return false
                }
            } else {
                if (y < (sh * 0.024f).toInt()) return false
            }
        }
        if (phaseUpgradeExplicitOcrClickCount >= 2 || elapsedSec < 15) return false
        val swBase = if (currentScreenWidth > 0) currentScreenWidth else 1080
        val blockRadius = max(getBlacklistRadiusPx(swBase), max(22.0, swBase * 0.026))
        val tightCornerOcrRadius = max(22.0, swBase * 0.026)

        val earlyPt = earlyVisualSkipBlacklistPoint
        if (earlyPt != null && System.currentTimeMillis() - earlyVisualSkipBlacklistedAtMs >= 10_000L) {
            val blockedByOtherPoint = blacklistedPoints.any { pt ->
                val isSameAsEarlyPt = hypot((pt.x - earlyPt.x).toDouble(), (pt.y - earlyPt.y).toDouble()) <= 24.0
                !isSameAsEarlyPt && hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < blockRadius
            }
            if (!blockedByOtherPoint) return true
        }

        val visualRepeatPt = visualRepeatBlacklistPoint ?: return false
        val blockedByRedirect = redirectPointCounts.any { pt ->
            hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < blockRadius
        }
        val selfCornerRepeatBlocked = countNearbyPoints(cornerOcrXClickHistory, Point(x, y)) >= 2
        if (blockedByRedirect || selfCornerRepeatBlocked) return false

        val blockedOnlyByVisualRepeat = blacklistedPoints.any { pt ->
            val isSameAsRepeatPt = hypot((pt.x - visualRepeatPt.x).toDouble(), (pt.y - visualRepeatPt.y).toDouble()) <= 24.0
            isSameAsRepeatPt && hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < max(blockRadius, tightCornerOcrRadius)
        }
        val blockedByUnrelatedPoint = blacklistedPoints.any { pt ->
            val isSameAsRepeatPt = hypot((pt.x - visualRepeatPt.x).toDouble(), (pt.y - visualRepeatPt.y).toDouble()) <= 24.0
            !isSameAsRepeatPt && hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) < blockRadius
        }
        return blockedOnlyByVisualRepeat && !blockedByUnrelatedPoint
    }

    private fun hasTopRightRedirectPoint(): Boolean {
        if (currentScreenWidth <= 0 || currentScreenHeight <= 0) return false
        return redirectPointCounts.any { pt ->
            pt.x >= currentScreenWidth * 0.68f && pt.y <= currentScreenHeight * 0.22f
        }
    }

    suspend fun processAdTick(
        service: AutoAdAccessibilityService,
        screenBitmap: Bitmap,
        ocrItems: List<OcrItem>
    ): AdStepResult {
        if (adStartTimeMs == 0L) {
            adStartTimeMs = System.currentTimeMillis()
        }
        val sw = screenBitmap.width
        val sh = screenBitmap.height
        currentScreenWidth = sw
        currentScreenHeight = sh
        lastBlockedSkipDiag = null
        val vp = ScreenViewportCalibrator.detectViewport(sw, sh, screenBitmap, ocrItems)
        currentEffectiveBottomY = vp.effectiveBottomY
        currentHasThreeButtonNavBar = vp.hasThreeButtonNavBar
        currentHasTopRightGooglePlayPill = ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val cx = item.bounds.centerX().toFloat() / sw
            val t = item.text
            cy <= 0.20f && cx >= 0.55f &&
                (t.contains("Google", ignoreCase = true) || t.contains("Play", ignoreCase = true) || t.contains("商店"))
        }
        val topSponsoredItem = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.trim()
            cy < 0.12f && (
                t.contains("Sponsored", ignoreCase = true) ||
                t.contains("贊助") ||
                (cy < 0.09f && t.contains("Trip.com", ignoreCase = true))
            )
        }
        isCurrentAdTopSponsored = topSponsoredItem != null || ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.trim()
            cy < 0.12f && (
                t.contains("Sponsored", ignoreCase = true) ||
                t.contains("贊助")
            )
        }
        topSponsoredBottomY = topSponsoredItem?.bounds?.bottom ?: (sh * 0.085f).toInt()
        topSponsoredCenterY = if (topSponsoredItem != null) {
            topSponsoredItem.bounds.centerY().coerceIn((sh * 0.045f).toInt(), (sh * 0.075f).toInt())
        } else {
            (sh * 0.067f).toInt()
        }
        val elapsedSec = getElapsedSeconds()

        val fgPkg = service.getForegroundPackageName()
        val isAd = fgPkg != null && AppConfig.isAdPackage(fgPkg)
        val isGame = fgPkg != null && AppConfig.isGamePackage(fgPkg)

        // 0. 最優先檢查：僅限遊戲本體內跳出「無法載入廣告 / 請稍後再試。」錯誤彈窗時關閉（嚴禁於外部社群 App 誤觸發）
        if (isGame || fgPkg == null) {
            val adErrorClose = ocrRecognizer.findAdLoadErrorCloseButton(screenBitmap, ocrItems)
            if (adErrorClose != null) {
                hasAdActuallyShown = false
                recordAndClick(service, adErrorClose.second, allowBlacklist = false, label = "廣告載入失敗彈窗")
                return AdStepResult.ReturnedToGame(adErrorClose.second, "廣告載入失敗彈窗")
            }
        }

        // 1A-0. 【外部來電／通話畫面零誤觸保護】
        // 避免將 Instagram 等通訊／社群 App 之語音或視訊通話介面誤認為廣告並點擊「關閉視訊 / 關閉麥克風 / 結束通話」，
        // 偵測到通話介面時立即停止巡邏以保護使用者通話安全。
        val isIncomingOrActiveCallScreen = fgPkg == "com.instagram.android" && (
            ocrItems.any { item ->
                val t = item.text.replace(" ", "")
                t.contains("響鈴中") || t.contains("通話中") || t.contains("視訊通話") ||
                    t.contains("結束通話") || t.contains("關閉視訊") || t.contains("接聽")
            } || nodeInspector.findNodeByKeywords(
                root = service.getSafeRootNode(),
                keywords = listOf("關閉視訊", "關閉麥克風", "結束通話"),
                screenWidth = sw,
                screenHeight = sh,
                allowedPackagesOnly = false
            ) != null
        )
        if (isIncomingOrActiveCallScreen) {
            return AdStepResult.ReturnedToGame(null, "偵測到外部通話畫面")
        }

        // 1A-0B. 【Chrome 一般瀏覽器分頁／新分頁／歷史紀錄安全逃脫】
        // 因 Chrome Custom Tabs 與正規 Chrome App 共用 com.android.chrome 套件名稱，
        // 當誤跳轉至 Chrome 一般瀏覽器畫面（顯示「搜尋 Google 或輸...」「最近關閉的分頁」等）時，
        // 禁止點擊「最近關閉的分頁」，改為直接返回或強拉回散步趣主畫面！
        val isChromeRegularBrowserUi = fgPkg == "com.android.chrome" && ocrItems.any { item ->
            val compact = item.text.replace(" ", "")
            compact.contains("最近關閉的分頁") ||
                compact.contains("最近開閉的分頁") ||
                compact.contains("最近關閉的分真") ||
                compact.contains("最近開閉的") ||
                compact.contains("搜尋Google或輸", ignoreCase = true) ||
                compact.contains("新增分頁") ||
                compact.contains("新增無痕分頁") ||
                compact.contains("上次同步處理")
        }
        if (isChromeRegularBrowserUi) {
            hasAdActuallyShown = true
            markRecentRedirect()
            socialLandingPageTicks++
            if (socialLandingPageTicks >= 2) {
                socialLandingPageTicks = 0
                return AdStepResult.ForceBringGameToFront(elapsedSec, "com.android.chrome", "CHROME_BROWSER_UI_REDIRECT")
            }
            if (!service.safeNavigateBack(minIntervalMs = 500L, allowInGame = false, forceEscapeAdPackage = true)) {
                logThrottledBackReject(service, "Chrome一般分頁返回鍵")
            }
            return AdStepResult.RedirectRecovered("com.android.chrome")
        }

        // 1A. 防迷路檢查：若誤觸跳轉到 Google Play 商店或外部瀏覽器/Chrome Custom Tabs，立即按 BACK 並標記跳轉恢復
        val isExternal = fgPkg != null && AppConfig.isRedirectPackage(fgPkg) && !isAd
        val hasBrowserTitle = !isAd && !isGame && ocrItems.any { item ->
            val cy = item.bounds.centerY()
            cy < sh * 0.16f && (
                item.text.contains("正在載入") ||
                item.text.contains("klook") ||
                item.text.contains(".com") ||
                item.text.contains("http") ||
                item.text.contains("www.")
            )
        }

        val hasNonAdSocialFeature = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("發送訊息") || t.contains("追蹤中") || t.contains("粉絲") ||
                t.contains("限時動態") || t.contains("連續短片") || t == "貼文"
        }
        val hasExplicitAdFeatureForSocialGuard = ocrItems.any { item ->
            val t = item.text
            t.contains("Sponsored", ignoreCase = true) || t.contains("贊助") ||
                t.contains("立即下載") || t.contains("安裝") || t.contains("安装") ||
                Regex("""\bAd\s*\d*\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
        }
        val isSocialAppPkg = fgPkg != null && (
            (fgPkg.contains("facebook", ignoreCase = true) || fgPkg.contains("instagram", ignoreCase = true)) &&
                !AppConfig.isAdPackage(fgPkg) ||
                (fgPkg == "com.instagram.android" && hasNonAdSocialFeature && !hasExplicitAdFeatureForSocialGuard)
            )

        val hasGameOrSubDialogMarkers = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("中獎囉") || t.contains("分享給好友") || t.contains("抽抽樂") ||
            t.contains("每日賓果") || t.contains("今日賓果") || t.contains("獲得票券") ||
            t.contains("獲得金幣") || t.contains("好友排行榜")
        }
        val hasTopSocialHeader = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            val cy = item.bounds.centerY().toFloat() / sh
            cy < 0.18f && (
                t.contains("SOGO") || t.contains("粉絲專頁") || t.contains("貼文") ||
                t.contains("Reel") || (t.contains("Facebook") && !t.contains("fromMeta", ignoreCase = true))
            )
        }
        val hasBottomSocialBar = ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            cy > 0.65f && item.text.contains("讚")
        } && ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            cy > 0.65f && (item.text.contains("留言") || item.text.contains("發送訊息"))
        }
        val hasSocialStoryOrFeedOcr = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("限時動態") || t.contains("分享這則限時動態") ||
                t.contains("顯示這類限時動態") || t.contains("粉絲專頁") ||
                (t.contains("有興趣") && ocrItems.any { o -> o.text.contains("沒興趣") })
        }

        val isSocialLandingPage = !hasGameOrSubDialogMarkers && (
            isSocialAppPkg ||
                (hasTopSocialHeader && hasBottomSocialBar) ||
                hasSocialStoryOrFeedOcr
        )

        if (isExternal || hasBrowserTitle) {
            hasAdActuallyShown = true
            markRecentRedirect()
            lastClickedPoint?.let { badPt ->
                addBlacklistPoint(badPt)
                lastClickedPoint = null
            }
            if (!service.navigateBack()) {
                logThrottledBackReject(service, "外部跳轉返回鍵")
            }
            return AdStepResult.RedirectRecovered(fgPkg ?: "InAppBrowser")
        }

        if (isSocialLandingPage) {
            hasAdActuallyShown = true
            markRecentRedirect()
            socialLandingPageTicks++
            socialLandingPageTotalRecoveries++
            lastClickedPoint?.let { badPt ->
                addBlacklistPoint(badPt)
                lastClickedPoint = null
            }
            // 社群落地頁／限時動態極速返回：第 1 次派發外部社群返回鍵 (繞過 AD_CONTAINER_PROTECT)，第 2 次仍未離開直接拉回散步趣
            if (socialLandingPageTicks >= 2) {
                service.bringAppToFront("com.linecorp.LGWKTW")
                socialLandingPageTicks = 0
            } else {
                if (!service.navigateBackFromExternalSocialApp(minIntervalMs = 600L)) {
                    logThrottledBackReject(service, "社群落地頁返回鍵")
                }
            }
            return AdStepResult.RedirectRecovered("FacebookLandingPage")
        } else {
            socialLandingPageTicks = 0
        }

        // 1A-1. 強制外部套件零點擊防線：若前景既非遊戲本體亦非合法廣告容器，嚴禁任何點擊，立即切回《LINE 散步趣》！
        if (fgPkg != null && !isGame && !isAd) {
            hasAdActuallyShown = true
            if (!fgPkg.contains("launcher", ignoreCase = true)) {
                markRecentRedirect(fromExternalApp = true)
            }
            return AdStepResult.ForceBringGameToFront(elapsedSec, fgPkg, "NON_GAME_OR_AD_PKG_GUARD")
        }


        // 1A-2. 檢查是否誤入「選單」(設定) 畫面，安全返回散步趣遊戲介面
        val isMenuScreen = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            val cy = item.bounds.centerY().toFloat() / sh
            (cy in 0.08f..0.22f && (t == "選單" || t == "設定")) ||
            t.contains("應用程式設定") ||
            t.contains("關閉動畫效果") ||
            t.contains("省電模式") ||
            t.contains("位置資訊設定") ||
            t.contains("目前版本")
        }
        if (isGame && !isAd && isMenuScreen) {
            if (service.safeNavigateBack(allowInGame = true)) {
                return AdStepResult.ReturnedToGame(null, "已發送安全返回鍵退出選單回到散步趣介面")
            } else {
                logThrottledBackReject(service, "選單退出返回鍵")
            }
        }

        // 1A-4. LINE 內部促銷宣傳全螢幕廣告 (如『還沒有邀請好友 實在太可惜了！』『獲得金幣的流程』『邀請好友 最高可獲 10000 金幣 快來領取吧!!』)：
        // 屬於帶點廣告時可能彈出的促銷全螢幕廣告，絕不等待 30 秒倒數！
        // 雙重脫困機制：
        // 1. 先檢查右上角無障礙關閉節點，或使用幾何交叉偵測精準定位 (X) 立即點擊（第 1、3、5 次）
        // 2. 若點完 (X) 仍未關閉，偶數次（第 2、4、6 次）立即派發 safeNavigateBack(allowInGame = true) 安全返回鍵，將平均關閉耗時縮減一半！
        if (isGame && !isAd && ocrRecognizer.isLineInHousePromoAd(ocrItems)) {
            hasAdActuallyShown = true
            linePromoCloseClicks++

            if (linePromoCloseClicks % 2 == 1) {
                val promoNodeClose = nodeInspector.findAdCloseNode(
                    root = service.getSafeRootNode(),
                    screenWidth = sw,
                    screenHeight = sh,
                    blacklistedCoord = ::isInvalidOrBlacklisted,
                    isFullScreenAd = true
                )?.bounds?.takeIf { b -> b.centerX() > sw * 0.70f && b.centerY() < sh * 0.25f }
                val promoCloseRect = promoNodeClose
                    ?: ocrRecognizer.findLineInHousePromoCloseButton(screenBitmap, sw, sh)
                val promoLabel = "LINE宣傳廣告關閉(X)[第${linePromoCloseClicks}次]"
                lastClickedAdLabel = promoLabel
                closeClickCount++
                FloatingOverlayService.clickWithOverlayPassthrough(promoCloseRect) {
                    service.clickRect(promoCloseRect, maxJitterPx = 2, allowTopSafeZone = true)
                }
                return AdStepResult.ClickedCloseOrSkip(promoLabel, promoCloseRect)
            } else {
                val promoBackLabel = "LINE宣傳廣告安全返回鍵[第${linePromoCloseClicks}次]"
                if (service.safeNavigateBack(minIntervalMs = 600L, allowInGame = true)) {
                    return AdStepResult.ClickedCloseOrSkip(promoBackLabel, Rect())
                } else {
                    logThrottledBackReject(service, promoBackLabel)
                }
            }
        } else if (!ocrRecognizer.isLineInHousePromoAd(ocrItems)) {
            linePromoCloseClicks = 0
        }

        // 1A-5. Unity Ads / ironSource 隱私權資訊頁 & AdChoices 白頁自動返回防護：
        // 若誤觸廣告角落圖示進入「與您隱私權相關的訊息 / 全網退出 / 檢舉廣告」或獨立「AdChoices」白頁，
        // 優先點擊左上明確 [返回] 鈕，無按鈕或為 AdChoices 白頁則直接派發強制返回鍵退回廣告！
        val compactOcrTexts = ocrItems.map { it.text.replace(" ", "").trim() }
        val isUnityPrivacySheet = compactOcrTexts.any { t ->
            t.contains("與您隱私權相關") ||
                t.contains("隱私權相關的訊息") ||
                t.contains("此廣告由Unity提供", ignoreCase = true) ||
                t.contains("資料主體權利") ||
                t.contains("全網退出")
        } || (
            compactOcrTexts.any { it.contains("請求您的資料") } &&
                compactOcrTexts.any { it.contains("檢舉廣告") }
            ) || (
            compactOcrTexts.any { it.contains("Unity", ignoreCase = true) } &&
                compactOcrTexts.any { it.contains("我們的隱私權政策") || it.contains("Privacyinfo", ignoreCase = true) }
            )
        if (isUnityPrivacySheet) {
            hasAdActuallyShown = true
            val privacyBackItem = ocrItems.firstOrNull { item ->
                val cy = item.bounds.centerY()
                val t = item.text.replace(" ", "").trim()
                val excludedWord = t.contains("退出") || t.contains("隱私") ||
                    t.contains("檢舉") || t.contains("資料") || t.contains("政策")
                cy < sh * 0.35f && !excludedWord && (
                    t == "返回" || t.equals("Back", ignoreCase = true) ||
                        t == "關閉" || t.equals("Close", ignoreCase = true)
                    )
            }
            if (privacyBackItem != null) {
                lastClickedAdLabel = "隱私權頁面[返回]"
                recordAndClick(service, privacyBackItem.bounds, allowBlacklist = false, label = "隱私權頁面[返回]")
                return AdStepResult.ClickedCloseOrSkip("隱私權頁面[返回]", privacyBackItem.bounds)
            }
            lastBackActionTimeMs = System.currentTimeMillis()
            if (service.safeNavigateBack(minIntervalMs = 600L, allowInGame = true, forceEscapeAdPackage = true)) {
                return AdStepResult.WatchdogBackTriggered(elapsedSec, "隱私權頁面安全返回鍵")
            } else {
                logThrottledBackReject(service, "隱私權頁面安全返回鍵")
            }
        }

        val isAdChoicesInfoPage = ocrItems.size <= 6 && ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val t = item.text.replace(" ", "").trim()
            cy < sh * 0.28f && t.contains("AdChoices", ignoreCase = true)
        }
        if (isAdChoicesInfoPage) {
            hasAdActuallyShown = true
            lastBackActionTimeMs = System.currentTimeMillis()
            if (service.safeNavigateBack(minIntervalMs = 600L, allowInGame = true, forceEscapeAdPackage = true)) {
                return AdStepResult.WatchdogBackTriggered(elapsedSec, "AdChoices頁面安全返回鍵")
            } else {
                logThrottledBackReject(service, "AdChoices頁面安全返回鍵")
            }
        }

        // 1A-3. Meta 輪播廣告 / 外部跳轉安全防死循環返回機制：
        // 若剛剛剛從外部瀏覽器/Custom Tabs 透過返回鍵回到廣告畫面：
        // 由於點擊該廣告角落或畫面會再度觸發跳轉外部網頁，因此切勿再點擊畫面！
        // 直接對廣告 Activity 發送系統安全返回鍵 (safeNavigateBack)，安全關閉廣告退回遊戲！
        if (hasRecentRedirect) {
            hasRecentRedirect = false
            if (!isAd) {
                if (service.safeNavigateBack()) {
                    return AdStepResult.WatchdogBackTriggered(elapsedSec, "防重定向返回鍵")
                } else {
                    logThrottledBackReject(service, "防重定向返回鍵")
                }
            }
        }

        // 1B. 防誤觸 AdChoices 選單檢查：若誤點『ⓘ ▷』彈出『Hide Ad / Report Ad / Why am I seeing this ad?』選單，
        // 立即將觸發座標加入黑名單，並點擊上方半透明遮罩區 (或返回鍵) 關閉選單讓廣告繼續播放！
        if (ocrRecognizer.isAdChoicesMenuOpen(ocrItems)) {
            lastClickedPoint?.let { badPt ->
                addBlacklistPoint(badPt)
                lastClickedPoint = null
            }
            adChoicesDismissCount++
            if (adChoicesDismissCount % 2 == 1) {
                val backdropRect = Rect(
                    (sw * 0.40f).toInt(),
                    (sh * 0.25f).toInt(),
                    (sw * 0.60f).toInt(),
                    (sh * 0.35f).toInt()
                )
                service.clickRect(backdropRect)
            } else {
                if (!service.safeNavigateBack()) {
                    logThrottledBackReject(service, "AdChoices返回鍵")
                }
            }
            return AdStepResult.AdChoicesDismissed
        } else {
            adChoicesDismissCount = 0
        }

        // 1C. 檢查是否處於向伺服器緩衝/載入廣告之等待畫面 (畫面顯示『載入中...』與白色 [取消] 鈕)
        val isAdLoading = !hasAdActuallyShown && ocrRecognizer.isAdLoadingScreen(ocrItems, screenBitmap)
        if (isAdLoading) {
            wasAdLoading = true
            val nowLoadMs = System.currentTimeMillis()
            if (adLoadStartedAtMs == 0L) {
                adLoadStartedAtMs = nowLoadMs
            }
            val adLoadElapsedMs = (nowLoadMs - adLoadStartedAtMs).coerceAtLeast(0L)
            adLoadElapsedSec = (adLoadElapsedMs / 1000L).toInt()
            adLoadingTicks++
            // 在容許載入時間 (最多 22 個 tick 且未滿 30 秒) 內靜候廣告緩衝，給予 5張抽一次 充足的廣告載入時間
            if (adLoadingTicks < AD_LOADING_MAX_TICKS && adLoadElapsedMs < AD_LOADING_MAX_WAIT_MS) {
                return AdStepResult.AdLoading(adLoadingTicks)
            } else {
                // 連續超過 22 個 tick 或 30 秒伺服器無回應/無廣告庫存，點擊畫面上的 [取消] 鈕優雅返回遊戲
                wasAdLoading = false
                adLoadingTicks = 0
                val cancelBtn = ocrItems.find { item ->
                    val cy = item.bounds.centerY().toFloat() / sh
                    val t = item.text.trim()
                    cy in 0.82f..0.98f && (t == "取消" || t.contains("取消"))
                }?.bounds ?: Rect(
                    (sw * 0.25f).toInt(),
                    (sh * 0.88f).toInt(),
                    (sw * 0.75f).toInt(),
                    (sh * 0.93f).toInt()
                )
                recordAndClick(service, cancelBtn, label = "廣告載入逾時取消")
                return AdStepResult.ReturnedToGame(null, "廣告載入逾時已取消")
            }
        } else {
            adLoadingTicks = 0
            if (wasAdLoading) {
                // 廣告剛從『載入中...』緩衝完成切換至實際廣告畫面！
                // 保留載入耗時供診斷快照參考，並重置播放計時起點，確保實際廣告享有完整保護期與倒數計時！
                if (adLoadStartedAtMs > 0L) {
                    adLoadElapsedSec = ((System.currentTimeMillis() - adLoadStartedAtMs) / 1000L).toInt().coerceAtLeast(0)
                }
                wasAdLoading = false
                hasAdActuallyShown = true
                watchdogForceBackAttempts = 0
                swallowedEndCardBackAttempts = 0
                adStartTimeMs = System.currentTimeMillis()
            }
        }

        val isGameVisible = isGameScreenVisible(service, screenBitmap, ocrItems)
        if (!isGameVisible) {
            hasAdActuallyShown = true
        }

        // 2A. 若已關閉全螢幕廣告並跳出『獲得15張票券！ / 獲得金幣！』中央領獎彈窗，直接回傳並點擊 [ 關閉 ]！
        if (!isAd && elapsedSec >= 2 && (hasAdActuallyShown || elapsedSec >= 3)) {
            val modalClose = ocrRecognizer.findCenterRewardModalCloseButton(screenBitmap, ocrItems)
            if (modalClose != null) {
                return AdStepResult.ReturnedToGame(modalClose.second, "已關閉領獎彈窗 (${modalClose.first})")
            }
        }

        // 2B. 若畫面停留在『獲得票券！/ 獲得金幣！』下半部彈窗：
        // - 若彈窗內仍有可領取按鈕（例如前次點擊時彈窗尚在滑出動畫中導致未點中），滿 3 秒立即返回 IN_GAME_SCAN 重新點擊領取鈕，絕不誤點 [取消]！
        // - 僅當確認無可領取按鈕且按鈕皆在冷卻中 (下方有 [取消] 按鈕) 時，才點擊 [取消] 關閉彈窗回到遊戲！
        if (!isAd && elapsedSec >= 2 && (hasAdActuallyShown || elapsedSec >= 3)) {
            val btnCheckMargin = (sh * 0.045f).toInt()
            val pinkBtn = templateMatcher.findCoralPinkButton(screenBitmap, 0.66f, 0.88f, "彈窗看廣告鈕")
            val hasActivePinkClaim = pinkBtn != null &&
                !ocrRecognizer.isAreaInCooldown(ocrItems, pinkBtn.bounds.top - btnCheckMargin, pinkBtn.bounds.bottom + btnCheckMargin) &&
                !templateMatcher.isPopupButtonDisabledGray(screenBitmap, pinkBtn.bounds.centerY())

            val badgeBtn = templateMatcher.findPopupBonusBadgeAdButton(screenBitmap)
            val hasActiveBadgeClaim = badgeBtn != null &&
                !ocrRecognizer.isAreaInCooldown(ocrItems, badgeBtn.bounds.top - btnCheckMargin, badgeBtn.bounds.bottom + (sh * 0.06f).toInt())

            if (ocrRecognizer.isLoggedOutOrLoginScreen(ocrItems, fgPkg, sh)) {
                return AdStepResult.ReturnedToGame(null, "偵測到LINE散步趣已登出")
            }
            if (hasActivePinkClaim || hasActiveBadgeClaim) {
                if (!hasAdActuallyShown && elapsedSec >= 3 && closeClickCount == 0 && redirectCount == 0 && lastCountdownSecForDiag == null &&
                    (hasGameOrSubDialogMarkers || ocrItems.any {
                        val t = it.text.replace(" ", "")
                        t.contains("紅利") || t.contains("取消") || t.contains("跳過廣告")
                    })
                ) {
                    return AdStepResult.ReturnedToGame(null, "廣告未成功啟動")
                }
            } else {
                val cancelBtn = ocrRecognizer.findPopupCancelButton(screenBitmap, ocrItems, templateMatcher)
                if (cancelBtn != null) {
                    return AdStepResult.ReturnedToGame(cancelBtn, "已點擊彈窗 [取消]")
                }
            }
        }

        // 2C. 若處於《LINE 散步趣》介面：
        // 嚴格安全防護：
        // 1) 廣告確實已經播放過 (hasAdActuallyShown == true 或已點擊關閉鈕/曾外部重定向) 且已過至少 3 秒 -> 正常完成廣告並回到散步趣介面
        // 2) 若廣告點擊後完全未啟動 (hasAdActuallyShown == false 且無關閉點擊/重定向)，在未滿 4 秒前保持靜候，嚴禁在第 1 秒誤判回到遊戲！
        // 3) 若超過 4 秒畫面仍完全是遊戲畫面且從未出現過廣告特徵 -> 判定為廣告未啟動/無庫存，安全退出且不累計完成次數
        if (ocrRecognizer.isLoggedOutOrLoginScreen(ocrItems, fgPkg, sh)) {
            return AdStepResult.ReturnedToGame(null, "偵測到LINE散步趣已登出")
        }
        if (isGameVisible) {
            val hasAdShownEvidence = hasAdActuallyShown || closeClickCount > 0 || redirectCount > 0
            if (hasAdShownEvidence && elapsedSec >= 3) {
                return AdStepResult.ReturnedToGame(null, "已回到散步趣介面")
            } else if (!hasAdShownEvidence && elapsedSec >= 4) {
                return AdStepResult.ReturnedToGame(null, "廣告未成功啟動")
            } else {
                return AdStepResult.WaitingGracePeriod(elapsedSec)
            }
        }

        // 3A. 【最高優先攔截：英文/多語系防放棄確認彈窗】
        // 當畫面出現 "Would you like to close this ad? You will lose your reward." 等多語系確認視窗時，
        // 100% 點擊「Keep watching / Resume / Continue / Cancel / 繼續觀看 / 繼續 / 取消」，絕不可點關閉或放棄！
        val antiAbandonTriggerKeywords = listOf(
            "close this ad",
            "lose your reward",
            "would you like to close",
            "lose reward",
            "give up",
            "quit",
            "放棄獎勵",
            "無法獲得獎勵",
            "reward will be lost",
            "discard reward",
            "quit and forfeit",
            "確定要離開",
            "確定要退出",
            "確定要放棄",
            "確定放棄",
            "確定離開",
            "確定退出",
            "離開廣告"
        )
        val hasAntiAbandonPopup = ocrItems.any { item ->
            val t = item.text.trim().lowercase()
            antiAbandonTriggerKeywords.any { kw ->
                val matchesKeyword = if (kw == "quit") {
                    Regex("""\bquit\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
                } else {
                    t.contains(kw.lowercase())
                }
                matchesKeyword
            }
        }
        if (hasAntiAbandonPopup) {
            val continueKeywords = listOf(
                "Keep watching",
                "Resume",
                "Continue",
                "Cancel",
                "繼續觀看",
                "繼續",
                "取消"
            )
            val baitWords = listOf("Close", "CLOSE", "Quit", "QUIT", "Discard", "DISCARD", "放棄獎勵", "放棄", "離開", "退出")

            val continueBtn = ocrItems.firstOrNull { item ->
                val cx = item.bounds.centerX()
                val cy = item.bounds.centerY()
                val t = item.text.trim()
                val matches = continueKeywords.any { kw -> t.equals(kw, ignoreCase = true) || t.contains(kw, ignoreCase = true) }
                val isBait = baitWords.any { bait -> t.equals(bait, ignoreCase = true) || t.contains(bait, ignoreCase = true) }
                matches && !isBait && !isInvalidOrBlacklisted(cx, cy)
            }

            if (continueBtn != null) {
                hasAdActuallyShown = true
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                val continueLabel = "防放棄繼續[${continueBtn.text}]"
                recordAndClick(service, continueBtn.bounds, label = continueLabel)
                return AdStepResult.ClickedCloseOrSkip(continueLabel, continueBtn.bounds)
            }

            val rootNode = service.getSafeRootNode()
            val continueNode = nodeInspector.findNodeByKeywords(
                root = rootNode,
                keywords = continueKeywords,
                screenWidth = sw,
                screenHeight = sh,
                excludeKeywords = baitWords
            )
            if (continueNode != null && !isInvalidOrBlacklisted(continueNode.bounds.centerX(), continueNode.bounds.centerY())) {
                hasAdActuallyShown = true
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                val continueLabel = "防放棄繼續[${continueNode.label}]"
                recordAndClick(service, continueNode.bounds, label = continueLabel)
                return AdStepResult.ClickedCloseOrSkip(continueLabel, continueNode.bounds)
            }

            // 0% accidental close: 確認彈窗出現時，嚴格攔截所有關閉/略過行為
            return AdStepResult.ScanningAd(elapsedSec)
        }

        // 3. 廣告前保護期 (4 秒)：靜候播放
        if (elapsedSec < 4) {
            return AdStepResult.WaitingGracePeriod(elapsedSec)
        }

        // 3B. 【倒數計時絕對防護：若畫面正在倒數（含「56 秒後可獲獎勵」膠囊），嚴禁提早點擊任何關閉/略過按鈕！】
        // 優先偵測「\d+ 秒後可獲獎勵 / 發放獎勵」膠囊，防止誤觸廣告中斷確認彈窗；
        // 若倒數計時長期卡住未遞減 (>= 10 tick 且已播 >= 35s) 或已超過合理上限，主動解除封鎖放行後續幾何掃描與安全返回。
        val pendingRewardSec = ocrRecognizer.detectRewardPendingCountdownSeconds(ocrItems, sh)
        val countdownWithSource = if (pendingRewardSec != null) {
            pendingRewardSec to "rewardPending"
        } else {
            ocrRecognizer.detectAdCountdownWithSource(ocrItems, sh, sw)
        }
        val rawRemainingSec = countdownWithSource?.first
        lastCountdownSecForDiag = rawRemainingSec
        lastCountdownSourceForDiag = countdownWithSource?.second
        if (rawRemainingSec != null && rawRemainingSec > 1) {
            if (rawRemainingSec == lastObservedCountdownSec) {
                staleCountdownTicks++
            } else {
                staleCountdownTicks = 0
                lastObservedCountdownSec = rawRemainingSec
            }
        } else {
            staleCountdownTicks = 0
            lastObservedCountdownSec = null
        }

        val rewardGrantedOcr = ocrRecognizer.findMatch(
            items = ocrItems,
            keywords = OcrRecognizer.AD_REWARD_GRANTED_KEYWORDS,
            screenWidth = sw,
            screenHeight = sh,
            roiNormalized = RectF(0f, 0f, 1f, 0.25f)
        )
        if (rawRemainingSec != null || rewardGrantedOcr != null) {
            hasAdActuallyShown = true
        }
        val baseWatchdogLimitSec = getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)
        val baseExtraWaitSec = (baseWatchdogLimitSec - 65).coerceAtLeast(0)
        val countdownHardCutoffSec = minOf(48 + baseExtraWaitSec, (baseWatchdogLimitSec * 0.78).toInt().coerceAtLeast(35))
        val isActiveVerifiedCountdown = rawRemainingSec != null &&
            rawRemainingSec in 2..15 &&
            staleCountdownTicks < 6 &&
            (countdownWithSource.second.startsWith("kw(") || countdownWithSource.second == "rewardPending")
        val effectiveCutoffSec = if (isActiveVerifiedCountdown) {
            (baseWatchdogLimitSec - 2).coerceAtLeast(countdownHardCutoffSec)
        } else {
            countdownHardCutoffSec
        }
        val isCountdownStuckOrExpired = (staleCountdownTicks >= 10 && elapsedSec >= 35) || elapsedSec >= effectiveCutoffSec
        val remainingSec = if (isCountdownStuckOrExpired) null else rawRemainingSec
        if (remainingSec != null && remainingSec > 1 && rewardGrantedOcr == null) {
            return AdStepResult.StillCountingDown(remainingSec, elapsedSec)
        }

        // 多段式廣告（如 Meta/Google Ad 2 of 2）：偵測進入第 2 則以上時自動延長 Watchdog 15s 寬限並清除第一段點擊歷史
        val isSecondOrLaterAdPod = ocrItems.any { item ->
            val t = item.text.trim()
            Regex("""\bAd\s*[2-9]\s*of\s*[2-9]\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) ||
                t.contains("第2則廣告") ||
                t.contains("第 2 則廣告")
        }
        if (isSecondOrLaterAdPod && !nextAdPodGraceExtended) {
            hasAdActuallyShown = true
            onNextAdPodClicked()
        }

        // 4. 【最高優先：檢查是否有明確的「略過/跳過」按鈕（一旦略過出現立即秒點，絕不拖延等廣告播完）】
        // 4. 【最高優先：檢查是否有明確的「略過/跳過」按鈕（一旦略過出現立即秒點，絕不拖延等廣告播完）】
        // 4A. 無障礙節點樹中的明確略過按鈕 (node.text/desc/id 包含 略過/跳過/Skip/Close)
        val rootNode = service.getSafeRootNode()
        val explicitSkipNode = nodeInspector.findAdCloseNode(
            root = rootNode,
            screenWidth = sw,
            screenHeight = sh,
            blacklistedCoord = ::isInvalidOrBlacklisted,
            isFullScreenAd = true
        )?.takeIf { node ->
            if (isEarlyInertInmobiNode(node, elapsedSec, rewardGranted = rewardGrantedOcr != null)) {
                return@takeIf false
            }
            val txt = node.text?.toString().orEmpty()
            val desc = node.contentDesc?.toString().orEmpty()
            val vid = node.viewId?.toString().orEmpty()
            txt.contains("略過") || txt.contains("跳過") || txt.contains("略过") || txt.contains("跳过") ||
            txt.contains("Skip", ignoreCase = true) || (txt.contains(">>") && txt.trim().length <= 6) || txt.contains("▶|") ||
            desc.contains("略過") || desc.contains("跳過") || desc.contains("略过") || desc.contains("跳过") ||
            desc.contains("Skip", ignoreCase = true) || desc.contains("Close", ignoreCase = true) ||
            desc.contains("關閉") || desc.contains("关闭") ||
            vid.contains("skip", ignoreCase = true) || vid.contains("close", ignoreCase = true)
        }
        if (explicitSkipNode != null) {
            hasAdActuallyShown = true
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            recordAndClick(service, explicitSkipNode.bounds, label = explicitSkipNode.label)
            if (explicitSkipNode.label.contains("next ad", ignoreCase = true) ||
                explicitSkipNode.label.contains("inmobi-pod-next", ignoreCase = true)
            ) {
                onNextAdPodClicked()
            }
            return AdStepResult.ClickedCloseOrSkip(explicitSkipNode.label, explicitSkipNode.bounds)
        }

        // 4A-1. 【全畫面 ▶| / >| / >> / >>| 略過符號全域放行秒點】
        // 僅允許位於「四角落」(不可落在畫面中段 y=34.2% 之蝦皮商品列) 的純符號或帶略過關鍵字短標籤，嚴格排除「>>一起」等商品文句！
        val strictFastSkipSymbols = listOf("▶|", ">|", ">>|")
        val skipTextKeywords = listOf("skip", "略過", "跳過", "略过", "跳过", "next")
        val promoBaitWords = listOf(
            "必買", "雙11", "折", "搶", "逛", "買", "領", "優惠", "詳情",
            "下載", "安裝", "http", "www", "momo", "購物", "商場", "商店", "NT$", "$", "一起"
        )
        val fastSkipMatch = ocrItems.firstOrNull { item ->
            val cx = item.bounds.centerX()
            val cy = item.bounds.centerY()
            val t = item.text.replace(" ", "")
            val hasStrictSymbol = strictFastSkipSymbols.any { sym -> t.contains(sym) }
            val hasDoubleArrow = t.contains(">>")
            val hasExplicitSkipForDoubleArrow = t == ">>" || skipTextKeywords.any { kw -> t.contains(kw, ignoreCase = true) }
            val isValidSymbol = hasStrictSymbol || (hasDoubleArrow && hasExplicitSkipForDoubleArrow)
            val isShortSkipLabel = t.length <= 6 && promoBaitWords.none { bait -> t.contains(bait, ignoreCase = true) }
            val isInStrictCorner = (cy < sh * 0.18f || cy > sh * 0.84f) && (cx < sw * 0.30f || cx > sw * 0.70f)
            isValidSymbol && isShortSkipLabel && isInStrictCorner && !isInvalidOrBlacklisted(cx, cy)
        }
        if (fastSkipMatch != null) {
            hasAdActuallyShown = true
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            val fastSkipLabel = "快速略過[${fastSkipMatch.text}]"
            recordAndClick(service, fastSkipMatch.bounds, allowBlacklist = true, label = fastSkipLabel)
            return AdStepResult.ClickedCloseOrSkip(fastSkipLabel, fastSkipMatch.bounds)
        }

        // 4B. 全畫面 OCR 明確略過按鈕搜尋 (包含「略過廣告」、「可略過廣告」、「Skip Ad」、「略過」等)
        val explicitSkipOcr = ocrRecognizer.findMatch(
            items = ocrItems.filterNot { isRejectedGenericNextOcr(it, sh) },
            keywords = listOf(
                "可略過廣告",
                "略過廣告",
                "跳過廣告",
                "可跳過廣告",
                "廣告略過",
                "廣告跳過",
                "可略過",
                "可跳過",
                "略過",
                "跳過",
                "可跳过广告",
                "跳过广告",
                "可跳过",
                "跳过",
                "略过",
                "Skip Ad",
                "Skip ad",
                "Skip Ads",
                "Skip ads",
                "Skip Video",
                "Skip video",
                "Skip",
                "SKIP",
                "Next Ad",
                "Next ad",
                "NextAd",
                "Next",
                "Next ad ->",
                "Next Ad ->",
                "Next ->",
                "Next →",
                "Next ad →",
                "下一則廣告",
                "下一個廣告",
                "下一則",
                "下一個",
                "點擊略過",
                "點擊跳過",
                "點此略過",
                "按此略過",
                "点击跳过",
                "点击略过",
                "略過影片",
                "跳過影片",
                "広告をスキップ",
                "スキップ",
                ">>|",
                "▶|",
                ">|"
            ),
            screenWidth = sw,
            screenHeight = sh,
            roiNormalized = RectF(0.01f, 0.04f, 0.99f, 0.96f),
            excludeKeywords = OcrRecognizer.AD_CLOSE_EXCLUDE_KEYWORDS + listOf(
                "一起", "搶購", "雙11",
                "next step", "next coin", "next level", "next page", "next reward",
                "next stage", "next round", "下一步", "下一關", "下一頁", "領金幣", "金幣"
            ),
            maxTextLength = 16
        )
        // 全畫面放行：包含左上角/右上角 ▶|、>|、>> 及各類略過標籤，100% 派發點擊
        val isExplicitSkipGooglePlayPill = false // Compatibility contract: false so explicitSkipOcr is never nullified
        val validSkipOcr = if (isExplicitSkipGooglePlayPill) null else explicitSkipOcr

        if (validSkipOcr != null) {
            val skipCx = validSkipOcr.bounds.centerX()
            val skipCy = validSkipOcr.bounds.centerY()
            val normX = skipCx.toFloat() / sw
            val normY = skipCy.toFloat() / sh
            val compactSkipText = validSkipOcr.text.replace(" ", "")
            // 嚴格防護：自外部商店拉回遊戲本體後仍保留 AD_WATCHING 時，避免把領獎彈窗中央下半部的糖果 [跳過廣告] 誤當成廣告略過鈕點擊
            if (isGame && !isAd && compactSkipText == "跳過廣告" && normX in 0.22f..0.78f && normY in 0.52f..0.86f) {
                return AdStepResult.ReturnedToGame(null, "已回到散步趣領獎彈窗")
            }
            val normalAllowed = !isInvalidOrBlacklisted(skipCx, skipCy)
            val upgradeAllowed = !normalAllowed && canBypassEarlyVisualSkipBlacklist(skipCx, skipCy, elapsedSec)
            if (normalAllowed || upgradeAllowed) {
                if (upgradeAllowed) phaseUpgradeExplicitOcrClickCount++
                hasAdActuallyShown = true
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                val skipOcrLabel = "OCR[${validSkipOcr.text}]"
                recordAndClick(service, validSkipOcr.bounds, allowBlacklist = true, label = skipOcrLabel)
                val compactSkip = validSkipOcr.text.trim().replace(" ", "")
                if (compactSkip.contains("next", ignoreCase = true) ||
                    compactSkip.contains("下一則") ||
                    compactSkip.contains("下一個")
                ) {
                    onNextAdPodClicked()
                }
                return AdStepResult.ClickedCloseOrSkip(skipOcrLabel, validSkipOcr.bounds)
            } else {
                lastBlockedSkipDiag = "OCR[${validSkipOcr.text.trim()}]@${skipCx},${skipCy}(blk)"
            }
        }

        // 4B. 檢查左上角/頂部 Google AdMob 等多段廣告之「Next Ad -> / 下一則」膠囊按鈕 (例如 Ad 1 of 2 略過按鈕)
        val nextAdMatch = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val cx = item.bounds.centerX().toFloat() / sw
            val t = item.text.trim().replace(" ", "")
            cy in 0.04f..0.15f && cx in 0.02f..0.40f &&
            !t.contains("Google", ignoreCase = true) && !t.contains("Play", ignoreCase = true) && (
                t.contains("NextAd", ignoreCase = true) ||
                t.contains("Next", ignoreCase = true) ||
                t.contains("下一則") ||
                t.contains("下一個")
            )
        }
        if (nextAdMatch != null && !isInvalidOrBlacklisted(nextAdMatch.bounds.centerX(), nextAdMatch.bounds.centerY())) {
            hasAdActuallyShown = true
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            val nextAdLabel = "OCR[${nextAdMatch.text}]"
            recordAndClick(service, nextAdMatch.bounds, allowBlacklist = true, label = nextAdLabel)
            onNextAdPodClicked()
            return AdStepResult.ClickedCloseOrSkip(nextAdLabel, nextAdMatch.bounds)
        }

        // 5. 【倒數計時防護已於步驟 3B 優先執行完成】

        // 4B-2. 【左上角 [▶| Google Play] 略過膠囊按鈕極速專責偵測器】
        // 針對互動式試玩廣告 (如「解開港口」等 Google Play 可玩式廣告)：
        // 左上角頂欄浮現 [▶| Google Play] 膠囊按鈕 (cy in 0.025f..0.18f, cx in 0.02f..0.42f)，
        // 該按鈕為廣告略過之前置要件，必須第一時間立即點擊跳轉 Google Play 再按返回鍵才能略過！
        // 若未即時點擊會自動淡出隱藏，因此移除 4 秒延遲，第 1 秒起即刻秒點！
        val nowMsForPill = System.currentTimeMillis()
        val maxGooglePlayPillClicks = if (redirectCount > 0) 2 else 3
        if (elapsedSec >= 1 && googlePlayPillClickCount < maxGooglePlayPillClicks && nowMsForPill - lastGooglePlayPillClickTimeMs >= 2500L) {
            val topLeftGooglePlayPill = findTopLeftGooglePlaySkipPill(ocrItems, sw, sh)
            if (topLeftGooglePlayPill != null &&
                !isInvalidOrBlacklisted(topLeftGooglePlayPill.centerX(), topLeftGooglePlayPill.centerY())
            ) {
                googlePlayPillClickCount++
                lastGooglePlayPillClickTimeMs = nowMsForPill
                hasAdActuallyShown = true
                lastFallbackCornerTimeMs = nowMsForPill + 4000L
                val leftIconX = max((sw * 0.055f).toInt(), topLeftGooglePlayPill.left - (topLeftGooglePlayPill.height() * 0.45f).toInt())
                val leftTargetRight = min(topLeftGooglePlayPill.right, topLeftGooglePlayPill.left + max(36, (topLeftGooglePlayPill.width() * 0.30f).toInt()))
                val targetRect = if (leftTargetRight > leftIconX) {
                    Rect(leftIconX, topLeftGooglePlayPill.top, leftTargetRight, topLeftGooglePlayPill.bottom)
                } else {
                    topLeftGooglePlayPill
                }
                lastClickedAdLabel = "左上角[▶| Google Play]略過鈕"
                recordAndClick(service, targetRect, allowBlacklist = false)
                return AdStepResult.ClickedCloseOrSkip("左上角[▶| Google Play]略過鈕", targetRect)
            }

            // 同步支援韓系／Playable 廣告位於右上角頂欄的 [Google Play ▶|] 略過膠囊按鈕：
            // 僅在偵測到膠囊右側附帶略過符號 (▶| / >| / >> / ▶) 或同列右側檢測到 ▶| 圖示時精準點擊右側 ▶| 區域，避免誤觸純商店安裝按鈕。
            val topRightPill = if (elapsedSec >= 4 && topRightStoreGateClicks < 2 && !hasTopRightRedirectPoint()) {
                findTopRightGooglePlaySkipPill(ocrItems, sw, sh)
            } else {
                null
            }
            if (topRightPill != null) {
                val textHasSkipArrow = ocrItems.any { item ->
                    val sameRow = kotlin.math.abs(item.bounds.centerY() - topRightPill.centerY()) <= (sh * 0.035f).toInt()
                    val onOrRightOfPill = item.bounds.right >= topRightPill.left
                    val compact = item.text.replace(" ", "")
                    sameRow && onOrRightOfPill && (
                        compact.contains("▶|") || compact.contains(">|") || compact.contains(">>") ||
                            compact.contains("▶") || compact.contains("►") || compact.endsWith("|")
                        )
                }
                val rightSkipMatch = templateMatcher.detectCornerFastForwardSkip(
                    screenBitmap = screenBitmap,
                    blacklistedCoord = { x, y -> isInvalidOrBlacklisted(x, y) },
                    includeLeftZone = false
                )?.takeIf { match ->
                    kotlin.math.abs(match.bounds.centerY() - topRightPill.centerY()) <= (sh * 0.035f).toInt() &&
                        match.bounds.centerX() >= topRightPill.left
                }
                if (textHasSkipArrow || rightSkipMatch != null) {
                    val targetRect = rightSkipMatch?.bounds ?: run {
                        val arrowLeft = max(
                            topRightPill.left + (topRightPill.width() * 0.74f).toInt(),
                            topRightPill.right - max(36, (topRightPill.height() * 1.15f).toInt())
                        )
                        val arrowRight = min(sw - 6, topRightPill.right + (topRightPill.height() * 0.60f).toInt())
                        if (arrowRight > arrowLeft) {
                            Rect(arrowLeft, topRightPill.top, arrowRight, topRightPill.bottom)
                        } else {
                            topRightPill
                        }
                    }
                    if (!isInvalidOrBlacklisted(targetRect.centerX(), targetRect.centerY())) {
                        topRightStoreGateClicks++
                        googlePlayPillClickCount++
                        lastGooglePlayPillClickTimeMs = nowMsForPill
                        hasAdActuallyShown = true
                        lastFallbackCornerTimeMs = nowMsForPill + 4000L
                        lastClickedAdLabel = "右上角[Google Play ▶|]略過鈕"
                        recordAndClick(service, targetRect, allowBlacklist = true, label = "右上角[Google Play ▶|]略過鈕")
                        return AdStepResult.ClickedCloseOrSkip("右上角[Google Play ▶|]略過鈕", targetRect)
                    }
                }
            }
        }

        // 4AA. 【已獲取獎勵膠囊藥丸 [Reward granted ✕] 秒速點擊】
        // 當畫面頂部浮現 [Reward granted ✕] 膠囊按鈕時，✕ 位於膠囊藥丸最右側 (x in 88%..98% sw, y in 4%..16% sh)。
        // 立即點擊右側 ✕ 區域秒關廣告，絕不拖延等候！
        if (rewardGrantedOcr != null) {
            val isTopRightPill = rewardGrantedOcr.bounds.centerY() < sh * 0.16f &&
                                 rewardGrantedOcr.bounds.right >= sw * 0.55f
            val hasRewardText = rewardGrantedOcr.text.contains("Reward", ignoreCase = true) ||
                                rewardGrantedOcr.text.contains("granted", ignoreCase = true) ||
                                rewardGrantedOcr.text.contains("earned", ignoreCase = true) ||
                                rewardGrantedOcr.text.contains("獲得", ignoreCase = true) ||
                                rewardGrantedOcr.text.contains("✕") ||
                                rewardGrantedOcr.text.contains("X")
            if (isTopRightPill || hasRewardText) {
                val closeX = max((sw * 0.88f).toInt(), min((sw * 0.94f).toInt(), rewardGrantedOcr.bounds.right + (sw * 0.05f).toInt()))
                val closeY = rewardGrantedOcr.bounds.centerY()
                val pillCloseRect = Rect(closeX - 25, closeY - 25, closeX + 25, closeY + 25)
                if (!isInvalidOrBlacklisted(closeX, closeY)) {
                    hasAdActuallyShown = true
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    recordAndClick(service, pillCloseRect, allowBlacklist = true, label = "Reward granted [✕]")
                    return AdStepResult.ClickedCloseOrSkip("Reward granted [✕]", pillCloseRect)
                }
            }
        }

        val hasGooglePlayOnScreen = ocrItems.any { item ->
            val t = item.text
            t.contains("Google Play", ignoreCase = true) ||
            t.contains("Play 商店") ||
            (item.bounds.centerY() < sh * 0.16f && (t.contains("Google", ignoreCase = true) || t.contains("Play", ignoreCase = true)))
        }
        val isFacebookAdPkg = fgPkg == "com.facebook.katana" ||
            fgPkg == "com.facebook.orca" ||
            fgPkg == "com.instagram.android"
        val hasStrongMetaBrandOcr = ocrItems.any { item ->
            val t = item.text
            t.contains("Meta", ignoreCase = true) ||
                t.contains("Facebook", ignoreCase = true) ||
                t.contains("Trip", ignoreCase = true) ||
                t.contains("Sponsored", ignoreCase = true) ||
                t.contains("Audience Network", ignoreCase = true)
        }
        val isTripOrMultiPodMetaAd = isFacebookAdPkg && ocrItems.any { item ->
            val t = item.text
            t.contains("Trip.", ignoreCase = true) ||
                t.contains("Ad 1 of", ignoreCase = true) ||
                t.contains("立即预订") ||
                t.contains("立即預訂")
        }
        val isMetaAd = !hasGameOrSubDialogMarkers && (isCurrentAdTopSponsored ||
            fgPkg == "com.facebook.katana" || fgPkg == "com.facebook.orca" ||
            fgPkg == "com.facebook.lite" || fgPkg == "com.facebook.mlite" ||
            fgPkg == "com.instagram.android" || fgPkg?.lowercase()?.startsWith("com.facebook.ads") == true ||
            ocrItems.any { item ->
                val t = item.text
                t.contains("Meta", ignoreCase = true) ||
                t.contains("Facebook", ignoreCase = true) ||
                t.contains("Trip.com", ignoreCase = true) ||
                t.contains("Ads served by Meta", ignoreCase = true) ||
                t.contains("from Meta", ignoreCase = true) ||
                t.contains("Audience Network", ignoreCase = true) ||
                ((!isGame || hasStrongMetaBrandOcr) && (
                    t.contains("•") || t.contains("●") || t.contains("○") ||
                    t.contains("···") || t.contains("•••") ||
                    t.contains("1/") || t.contains("/3") || t.contains("1 of")
                ))
            }) && !hasGooglePlayOnScreen

        val previewTitleItem = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text
            (cy < 0.16f && (t.contains("Preview of", ignoreCase = true) || t.contains("Preview", ignoreCase = true) || t.contains("預覽"))) ||
                t.contains("meganeichiba", ignoreCase = true)
        }
        val isMetaWebPreview = previewTitleItem != null

        // 4C. 【全螢幕快轉/略過按鈕 (▶| 或 >>) 圖示偵測器】
        // 專門應對 Meta Audience Network / 韓系跨界黑邊影音廣告左上或右上角的深色圓底高亮快轉略過鈕 (▶|)。
        // 限制：非頂部白底 Sponsored 橫幅廣告、非 Meta 網頁預覽（交由 4D 嚴格限制頂部標題列）；
        // Meta 廣告 (`isFacebookAdPkg`) 禁用左上角掃描以免誤點靜音/資訊鈕，且視覺 ▶| 掃描延後至 32 秒避免早期誤跳轉瀏覽器；
        // 非 Facebook 之 Trip./Multi-pod Meta 延後至 12 秒再啟動視覺掃描！
        val step4cMinElapsedSec = if (isFacebookAdPkg) 32 else if (isTripOrMultiPodMetaAd) 12 else 4
        if (!isCurrentAdTopSponsored &&
            !isMetaWebPreview &&
            fastForwardSkipClicks < 3 &&
            (isMetaAd || isAd || isGame || fgPkg == null) &&
            (elapsedSec >= step4cMinElapsedSec || rewardGrantedOcr != null) &&
            (remainingSec == null || remainingSec <= 1 || rewardGrantedOcr != null)
        ) {
            val skipMatch = templateMatcher.detectCornerFastForwardSkip(
                screenBitmap = screenBitmap,
                blacklistedCoord = { x, y ->
                    isInvalidOrBlacklisted(x, y) || isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                },
                includeLeftZone = !isFacebookAdPkg
            )
            val hasAdjacentCapsuleOcr = if (skipMatch != null) {
                val isLeftPillIcon = skipMatch.bounds.centerX() < sw * 0.18f
                ocrItems.any { item ->
                    val sameRow = kotlin.math.abs(item.bounds.centerY() - skipMatch.bounds.centerY()) <= sh * 0.035f
                    val rightExtended = item.bounds.right >= skipMatch.bounds.left &&
                        item.bounds.left <= skipMatch.bounds.right + (sw * 0.14f).toInt()
                    val t = item.text.replace(" ", "")
                    val hasGooglePlay = !isLeftPillIcon &&
                        (t.contains("Google", ignoreCase = true) || t.contains("Play", ignoreCase = true))
                    sameRow && rightExtended && t.length >= 2 && (
                        t.contains("秒") ||
                            t.contains("獎勵") ||
                            hasGooglePlay ||
                            t.any { it.isDigit() }
                        )
                }
            } else {
                false
            }
            if (skipMatch != null && !hasAdjacentCapsuleOcr &&
                !isInvalidOrBlacklisted(skipMatch.bounds.centerX(), skipMatch.bounds.centerY())
            ) {
                fastForwardSkipClicks++
                hasAdActuallyShown = true
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                recordAndClick(service, skipMatch.bounds, allowBlacklist = true, label = skipMatch.label)
                return AdStepResult.ClickedCloseOrSkip(skipMatch.label, skipMatch.bounds)
            }
        }

        // 4D. 【Meta 網頁預覽 (Web Preview) 頂部標題列秒速關閉與防誤點隔離】
        // 應對內嵌網頁預覽層（如 Preview of ihg.com）：
        // 1) 嚴格鎖定頂部預覽標題列區域 (y <= previewHeaderMaxY, 約 <= 11.5% 螢幕高) 尋找真實 [▶|] 或幾何 X，
        //    徹底杜絕誤點下方網頁卡片內的假 X / 「檢視」/ 語言橫幅「×」(例如 y=12.5%, 19.4%) 觸發三星瀏覽器；
        // 2) 若無有效頂部關閉鈕或點擊未關閉，直接以 forceEscapeAdPackage=true 強制返回，連吞 2 次即 ForceBringGameToFront，
        //    絕不穿透至 Step 7 / Step 8 / Step 8B！
        if (isMetaWebPreview) {
            hasAdActuallyShown = true
            val previewHeaderMaxY = previewTitleItem?.let {
                (it.bounds.bottom + (sh * 0.025f).toInt()).coerceIn((sh * 0.095f).toInt(), (sh * 0.115f).toInt())
            } ?: (sh * 0.105f).toInt()

            // 先檢查預覽標題列右側明確的 OCR "X" 關閉字元（不受 Sponsored 上區封鎖與早期視覺 ▶| 連點黑名單誤封，僅防自身重複與真實跳轉座標），
            // 讓 Preview of momo / Preview of ihg 等標題列右側明確 "X" 第一時間精準關閉，不拖延至 Watchdog 逾時
            val previewOcrX = ocrRecognizer.findCornerAsciiCloseButton(ocrItems, sw, sh) { cx, cy ->
                isPreviewHeaderOcrCloseExcluded(cx, cy, ocrItems, sw, sh, previewHeaderMaxY)
            }
            if (previewOcrX != null) {
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                val previewXLabel = "OCR-角落[${previewOcrX.text.trim()}]"
                recordAndClick(service, previewOcrX.bounds, allowBlacklist = true, label = previewXLabel)
                return AdStepResult.ClickedCloseOrSkip(previewXLabel, previewOcrX.bounds)
            }

            if (fastForwardSkipClicks < 4) {
                val previewSkipMatch = templateMatcher.detectCornerFastForwardSkip(
                    screenBitmap = screenBitmap,
                    blacklistedCoord = { x, y ->
                        x < sw * 0.50f ||
                            y > previewHeaderMaxY ||
                            (isInvalidOrBlacklisted(x, y) && !canBypassEarlyVisualSkipBlacklist(x, y, elapsedSec)) ||
                            isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                    }
                )
                val hasStorePillNearSkip = previewSkipMatch != null && ocrItems.any { item ->
                    val t = item.text
                    (t.contains("Google Play", ignoreCase = true) || t.contains("Play Store", ignoreCase = true)) &&
                        kotlin.math.abs(item.bounds.centerY() - previewSkipMatch.bounds.centerY()) <= (sh * 0.045f).toInt() &&
                        kotlin.math.abs(item.bounds.centerX() - previewSkipMatch.bounds.centerX()) <= (sw * 0.28f).toInt()
                }
                if (previewSkipMatch != null && !hasStorePillNearSkip &&
                    (!isInvalidOrBlacklisted(previewSkipMatch.bounds.centerX(), previewSkipMatch.bounds.centerY()) ||
                        canBypassEarlyVisualSkipBlacklist(previewSkipMatch.bounds.centerX(), previewSkipMatch.bounds.centerY(), elapsedSec))
                ) {
                    fastForwardSkipClicks++
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    recordAndClick(service, previewSkipMatch.bounds, allowBlacklist = true, label = "Meta預覽略過鈕(▶|)")
                    return AdStepResult.ClickedCloseOrSkip("Meta預覽略過鈕(▶|)", previewSkipMatch.bounds)
                }
            }

            val geoMatch = templateMatcher.detectCornerGeometricX(
                screenBitmap = screenBitmap,
                blacklistedCoord = { x, y ->
                    y > previewHeaderMaxY ||
                        (isInvalidOrBlacklisted(x, y) && !canBypassEarlyVisualSkipBlacklist(x, y, elapsedSec)) ||
                        isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                },
                isRelaxed = true,
                includeLeftZone = !disableLeftCornerForCurrentAd
            )
            if (geoMatch != null && geoMatch.bounds.centerY() <= previewHeaderMaxY) {
                if (isInLeftCornerZone(geoMatch.bounds.centerX(), geoMatch.bounds.centerY())) {
                    lastLeftCornerClickTimeMs = System.currentTimeMillis()
                }
                lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                recordAndClick(service, geoMatch.bounds, allowBlacklist = true, label = "Meta預覽關閉(幾何X)")
                return AdStepResult.ClickedCloseOrSkip("Meta預覽關閉(幾何X)", geoMatch.bounds)
            }

            if (elapsedSec >= 5 || redirectCount > 0) {
                val now = System.currentTimeMillis()
                if (now - lastBackActionTimeMs >= 2500L) {
                    if (watchdogForceBackAttempts >= 2 || elapsedSec >= config.maxAdWaitSeconds) {
                        lastBackActionTimeMs = now
                        val reason = if (elapsedSec >= config.maxAdWaitSeconds) "META_PREVIEW_TIMEOUT" else "META_PREVIEW_STUCK"
                        return AdStepResult.ForceBringGameToFront(elapsedSec, fgPkg ?: "com.facebook.katana", reason)
                    }
                    watchdogForceBackAttempts++
                    lastBackActionTimeMs = now
                    if (service.safeNavigateBack(minIntervalMs = 300L, allowInGame = false, forceEscapeAdPackage = true)) {
                        return AdStepResult.WatchdogBackTriggered(elapsedSec, "Meta預覽強制返回鍵")
                    } else {
                        logThrottledBackReject(service, "Meta預覽強制返回鍵")
                    }
                }
            }
            return AdStepResult.ScanningAd(elapsedSec)
        }

        val isCoupangAd = ocrItems.any { item ->
            val t = item.text.lowercase()
            t.contains("coupang") || t.contains("酷澎") ||
                (t.contains("立即購買") && ocrItems.any { other ->
                    other.bounds.centerY() < sh * 0.16f && Regex("""-\d+%""").containsMatchIn(other.text)
                })
        }

        // 6. 第一層辨識：檢查無障礙節點樹是否有一般廣告關閉節點 (非略過按鈕，如頂部角落 X 節點)
        val closeNode = nodeInspector.findAdCloseNode(rootNode, sw, sh, ::isInvalidOrBlacklisted, isFullScreenAd = true)
        if (closeNode != null && !isEarlyInertInmobiNode(closeNode, elapsedSec, rewardGranted = rewardGrantedOcr != null)) {
            if (isCoupangAd && closeNode.bounds.centerY() < (sh * 0.088f).toInt() && closeNode.bounds.centerX() > (sw * 0.78f).toInt()) {
                val coupangCircle = templateMatcher.detectCornerGrayCircleCloseX(screenBitmap) { x, y ->
                    y <= closeNode.bounds.centerY() + (sh * 0.012f).toInt() ||
                        isInvalidOrBlacklisted(x, y) ||
                        isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                }
                if (coupangCircle != null) {
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    hasAdActuallyShown = true
                    recordAndClick(service, coupangCircle.bounds, allowBlacklist = true, label = "酷澎圓形關閉(X)")
                    return AdStepResult.ClickedCloseOrSkip("酷澎圓形關閉(X)", coupangCircle.bounds)
                }
            }
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            recordAndClick(service, closeNode.bounds, label = closeNode.label)
            return AdStepResult.ClickedCloseOrSkip(closeNode.label, closeNode.bounds)
        }

        // 7. 第二層辨識：一般全畫面關閉/確定/確認 OCR 辨識 (當倒數完畢或無倒數計時時)
        val safeCloseOcrItems = ocrItems.filterNot { isSurveyRowCloseSymbol(it, ocrItems, sw, sh) || isRejectedGenericNextOcr(it, sh) }
        val fullScreenCloseOcr = ocrRecognizer.findMatch(
            items = safeCloseOcrItems,
            keywords = OcrRecognizer.AD_CLOSE_OCR_KEYWORDS,
            screenWidth = sw,
            screenHeight = sh,
            roiNormalized = RectF(0.01f, 0.04f, 0.99f, 0.96f),
            excludeKeywords = OcrRecognizer.AD_CLOSE_EXCLUDE_KEYWORDS,
            maxTextLength = 16
        ) ?: safeCloseOcrItems.firstOrNull { item ->
            val cx = item.bounds.centerX()
            val cy = item.bounds.centerY()
            val normX = cx.toFloat() / sw
            val normY = cy.toFloat() / sh
            val t = item.text.trim().replace(" ", "")
            normX in 0.05f..0.95f &&
                normY in 0.06f..0.92f &&
                t.length <= 4 &&
                (t == "確認" || t == "確定" || t == "确认" || t == "确定")
        }
        if (fullScreenCloseOcr != null &&
            !isInvalidOrBlacklisted(fullScreenCloseOcr.bounds.centerX(), fullScreenCloseOcr.bounds.centerY()) &&
            !isBlockedByCornerPillOrSurveyOcr(fullScreenCloseOcr.bounds.centerX(), fullScreenCloseOcr.bounds.centerY(), ocrItems, sw, sh)
        ) {
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            val closeOcrLabel = "OCR[${fullScreenCloseOcr.text}]"
            recordAndClick(service, fullScreenCloseOcr.bounds, allowBlacklist = true, label = closeOcrLabel)
            return AdStepResult.ClickedCloseOrSkip(closeOcrLabel, fullScreenCloseOcr.bounds)
        }

        // 7A2. 角落獨立單字 X 關閉按鈕識別（如起漲K線廣告之左上角 "X"@6%,6%、End Card "X"@91%,10%、MITSUBISHI "(X)"@8%,5%），
        // 採用緊縮半徑 isInvalidOrBlacklistedForExplicitOcrClose 防止 34px–55px 外的舊誤觸點封死真實獨立 OCR 關閉字元；
        // 若僅因早期視覺略過鈕誤觸被拉黑且已達階段升級條件（滿 15s 且隔 10s），允許有限度解鎖真實 OCR 角落 "X"！
        var usedPhaseUpgradeCloseX = false
        val cornerAsciiCloseNormal = ocrRecognizer.findCornerAsciiCloseButton(safeCloseOcrItems, sw, sh) { cx, cy ->
            isInvalidOrBlacklistedForExplicitOcrClose(cx, cy) || isBlockedByCornerPillOrSurveyOcr(cx, cy, ocrItems, sw, sh)
        }
        val cornerAsciiClose = cornerAsciiCloseNormal ?: ocrRecognizer.findCornerAsciiCloseButton(safeCloseOcrItems, sw, sh) { cx, cy ->
            val blockedByPillOrSurvey = isBlockedByCornerPillOrSurveyOcr(cx, cy, ocrItems, sw, sh)
            val canUpgrade = !blockedByPillOrSurvey && canBypassEarlyVisualSkipBlacklist(cx, cy, elapsedSec)
            if (!canUpgrade && !blockedByPillOrSurvey) {
                lastBlockedSkipDiag = "OCR-角落@${cx},${cy}(blk)"
            }
            blockedByPillOrSurvey || !canUpgrade
        }?.also { usedPhaseUpgradeCloseX = true }
        if (cornerAsciiClose != null) {
            if (usedPhaseUpgradeCloseX) {
                phaseUpgradeExplicitOcrClickCount++
            }
            // 若為 Coupang 酷澎廣告且上方小 × (y < 8.8% sh) 下方緊鄰真實圓形灰底 (X)，優先點擊下方圓形 (X)
            if (isCoupangAd && cornerAsciiClose.bounds.centerY() < (sh * 0.088f).toInt() && cornerAsciiClose.bounds.centerX() > (sw * 0.78f).toInt()) {
                val coupangCircle = templateMatcher.detectCornerGrayCircleCloseX(screenBitmap) { x, y ->
                    y <= cornerAsciiClose.bounds.centerY() + (sh * 0.012f).toInt() ||
                        isInvalidOrBlacklisted(x, y) ||
                        isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                }
                if (coupangCircle != null) {
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    hasAdActuallyShown = true
                    recordAndClick(service, coupangCircle.bounds, allowBlacklist = true, label = "酷澎圓形關閉(X)")
                    return AdStepResult.ClickedCloseOrSkip("酷澎圓形關閉(X)", coupangCircle.bounds)
                }
            }
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            hasAdActuallyShown = true
            val cornerLabel = "OCR-角落[${cornerAsciiClose.text.trim()}]"
            recordAndClick(service, cornerAsciiClose.bounds, allowBlacklist = true, label = cornerLabel)
            return AdStepResult.ClickedCloseOrSkip(cornerLabel, cornerAsciiClose.bounds)
        }

        // 7A2-B. 半屏應用程式商店詳細資訊卡片（如 Shopee / Google Play Bottom Sheet: More Info / Install / 99.84 MB）
        // 關閉 X 位於卡片右上緣 (x in 86%..99% sw, y in 24%..42% sh)，獨立掃描以免漏掉中段關閉鈕
        if (sw < sh) {
            val hasInstallBtn = ocrItems.any { item ->
                val cy = item.bounds.centerY().toFloat() / sh
                val t = item.text.trim().replace(" ", "")
                cy in 0.40f..0.72f && (
                    t.equals("Install", ignoreCase = true) || t == "安裝" || t == "取得"
                )
            }
            val hasSheetMeta = ocrItems.any { item ->
                val cy = item.bounds.centerY().toFloat() / sh
                val t = item.text.trim()
                cy in 0.34f..0.72f && (
                    t.contains("More Info", ignoreCase = true) ||
                    t.contains("詳細資訊") ||
                    t.equals("Everyone", ignoreCase = true) ||
                    t.equals("Shopping", ignoreCase = true) ||
                    Regex("""\d+(?:\.\d+)?\s*MB""", RegexOption.IGNORE_CASE).containsMatchIn(t)
                )
            }
            if (hasInstallBtn && hasSheetMeta) {
                val sheetCloseZone = Rect(
                    (sw * 0.86f).toInt(),
                    (sh * 0.24f).toInt(),
                    (sw * 0.99f).toInt(),
                    (sh * 0.42f).toInt()
                )
                val sheetOcrX = ocrItems.firstOrNull { item ->
                    val cx = item.bounds.centerX()
                    val cy = item.bounds.centerY()
                    val t = item.text.trim().replace(" ", "")
                    cx in sheetCloseZone.left..sheetCloseZone.right &&
                        cy in sheetCloseZone.top..sheetCloseZone.bottom &&
                        (t == "X" || t == "x" || t == "✕" || t == "✖" || t == "×") &&
                        !isInvalidOrBlacklistedForExplicitOcrClose(cx, cy)
                }
                val sheetCloseTarget = sheetOcrX?.bounds ?: TemplateMatcher.detectGeometricXInZones(
                    screenBitmap = screenBitmap,
                    searchZones = listOf(sheetCloseZone),
                    blacklistedCoord = { x, y -> isInvalidOrBlacklisted(x, y) },
                    isRelaxed = true,
                    skipZone0BingoBox = false
                )?.bounds
                if (sheetCloseTarget != null) {
                    hasAdActuallyShown = true
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    recordAndClick(service, sheetCloseTarget, allowBlacklist = true, label = "商店彈窗關閉(X)")
                    return AdStepResult.ClickedCloseOrSkip("商店彈窗關閉(X)", sheetCloseTarget)
                }
            }
        }

        // 7B. 第二層辨識 B：中下方廣告控制欄「关闭 / 關閉」藥丸按鈕偵測 (如 Google 聯播網、何基鼎台股分析廣告)
        val bottomBarClose = ocrRecognizer.findBottomBarCloseButton(ocrItems, sw, sh)
        if (bottomBarClose != null &&
            !isInvalidOrBlacklisted(bottomBarClose.second.centerX(), bottomBarClose.second.centerY())
        ) {
            lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
            hasAdActuallyShown = true
            recordAndClick(service, bottomBarClose.second, allowBlacklist = true, label = bottomBarClose.first)
            return AdStepResult.ClickedCloseOrSkip(bottomBarClose.first, bottomBarClose.second)
        }

        // 8. 第三層辨識：啟動「高精度免樣本幾何角落 X 偵測器」（現場框選取樣已全面移除）
        // 全面支援右上角與左上角幾何 (X) 偵測（解決 CACO 雙11 等左上角白底黑邊圓形 (X) 廣告與 Meta 左上角 (X) 廣告）！
        val noActiveCountdown = remainingSec == null || remainingSec <= 1
        val shouldCheckGeoX = if (isMetaAd || isCoupangAd) {
            elapsedSec >= 5 || noActiveCountdown || rewardGrantedOcr != null
        } else {
            (elapsedSec >= 6 && noActiveCountdown) || elapsedSec >= 10 || rewardGrantedOcr != null
        }

        if (shouldCheckGeoX) {
            if (isCoupangAd || clickedHistory.any { it.x > (sw * 0.78f).toInt() && it.y < (sh * 0.088f).toInt() }) {
                val coupangCircle = templateMatcher.detectCornerGrayCircleCloseX(
                    screenBitmap = screenBitmap,
                    blacklistedCoord = { x, y ->
                        isInvalidOrBlacklisted(x, y) || isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                    }
                )
                if (coupangCircle != null) {
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    hasAdActuallyShown = true
                    recordAndClick(service, coupangCircle.bounds, allowBlacklist = true, label = "酷澎圓形關閉(X)")
                    return AdStepResult.ClickedCloseOrSkip("酷澎圓形關閉(X)", coupangCircle.bounds)
                }
            }
            val isRelaxed = elapsedSec >= 14 || rewardGrantedOcr != null || isCurrentAdTopSponsored
            // 左上角掃描防護：若本支廣告已累積 2 次左上角外部跳轉 (永久封鎖)，或非 Meta 廣告已嘗試 2 次左上角幾何 X 仍未關閉，封鎖左上角；並加入冷卻防止連擊
            val leftCornerAllowedForAd = !disableLeftCornerForCurrentAd && (isMetaAd || leftCornerGeoXClicks < 2)
            val leftCornerCooldownOk = System.currentTimeMillis() - lastLeftCornerClickTimeMs >= 2500L
            val enableLeftCornerScan = leftCornerAllowedForAd && leftCornerCooldownOk &&
                (isMetaAd || (noActiveCountdown && elapsedSec >= 5) || rewardGrantedOcr != null)
            val geoMatch = templateMatcher.detectCornerGeometricX(
                screenBitmap = screenBitmap,
                blacklistedCoord = { x, y ->
                    isInvalidOrBlacklisted(x, y) ||
                        isCrossAdGeoXCoolingDown(x, y, elapsedSec) ||
                        isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh) ||
                        (!leftCornerAllowedForAd && isInLeftCornerZone(x, y)) ||
                        (isInLeftCornerZone(x, y) && !isCurrentAdTopSponsored && y < (sh * 0.036f).toInt())
                },
                isRelaxed = isRelaxed,
                includeLeftZone = enableLeftCornerScan
            )
            if (geoMatch != null) {
                val gcx = geoMatch.bounds.centerX()
                val gcy = geoMatch.bounds.centerY()
                if (isInLeftCornerZone(gcx, gcy)) {
                    leftCornerGeoXClicks++
                    lastLeftCornerClickTimeMs = System.currentTimeMillis()
                }
                val isTopRightGooglePlayCloseX = gcx >= sw * 0.72f && gcy <= sh * 0.16f && ocrItems.any { item ->
                    val t = item.text.trim()
                    (t.contains("Google", ignoreCase = true) || t.contains("Play", ignoreCase = true)) &&
                        kotlin.math.abs(item.bounds.centerY() - gcy) <= sh * 0.035f &&
                        item.bounds.right <= gcx + (sw * 0.02f).toInt()
                }
                val effectiveGeoLabel = if (isTopRightGooglePlayCloseX && topRightStoreGateClicks == 0 && !hasTopRightRedirectPoint()) {
                    topRightStoreGateClicks++
                    "右上角[Google Play ×]關閉鈕"
                } else {
                    geoMatch.label
                }
                recordAndClick(service, geoMatch.bounds, allowBlacklist = true, label = effectiveGeoLabel)
                if (!isInvalidOrBlacklisted(gcx, gcy)) {
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                }
                return AdStepResult.ClickedCloseOrSkip(effectiveGeoLabel, geoMatch.bounds)
            }
            // 若為頂部白底 Sponsored 橫幅廣告 (如 3M 或 Trip.com) 且無倒數計時：
            // 建構熱區前，先對 (x in 0.02..0.15, y in topSponsoredCenterY±r) 執行聚焦幾何 X 偵測，優先採用真實幾何 X；
            // 若仍無幾何 X 才執行初次受控試探點擊。
            if (isCurrentAdTopSponsored && (elapsedSec >= 5 || rewardGrantedOcr != null) && (remainingSec == null || remainingSec <= 1)) {
                if (!disableLeftCornerForCurrentAd && leftCornerCooldownOk) {
                    val r = max(24, (sh * 0.025f).toInt())
                    val focusMinX = (sw * 0.02f).toInt()
                    val focusMaxX = (sw * 0.15f).toInt()
                    val focusMinY = (topSponsoredCenterY - r).coerceAtLeast((sh * 0.015f).toInt())
                    val focusMaxY = (topSponsoredCenterY + r).coerceAtMost((sh * 0.105f).toInt())
                    val focusedGeoX = templateMatcher.detectCornerGeometricX(
                        screenBitmap = screenBitmap,
                        blacklistedCoord = { x, y ->
                            x !in focusMinX..focusMaxX ||
                                y !in focusMinY..focusMaxY ||
                                isInvalidOrBlacklisted(x, y) ||
                                isCrossAdGeoXCoolingDown(x, y, elapsedSec) ||
                                isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)
                        },
                        isRelaxed = true,
                        includeLeftZone = true
                    )
                    if (focusedGeoX != null) {
                        leftCornerGeoXClicks++
                        lastLeftCornerClickTimeMs = System.currentTimeMillis()
                        lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                        recordAndClick(service, focusedGeoX.bounds, allowBlacklist = true, label = focusedGeoX.label)
                        return AdStepResult.ClickedCloseOrSkip(focusedGeoX.label, focusedGeoX.bounds)
                    }
                }
                val halfH = max(14, (sh * 0.012f).toInt())
                val sponsoredLeftTopX = Rect(
                    (sw * 0.048f).toInt(),
                    (topSponsoredCenterY - halfH).coerceAtLeast((sh * 0.016f).toInt()),
                    (sw * 0.098f).toInt(),
                    (topSponsoredCenterY + halfH).coerceAtMost((sh * 0.092f).toInt())
                )
                if (!disableLeftCornerForCurrentAd && !isInvalidOrBlacklisted(sponsoredLeftTopX.centerX(), sponsoredLeftTopX.centerY()) && leftCornerCooldownOk && sponsoredTopLeftProbeCount < 1) {
                    sponsoredTopLeftProbeCount++
                    lastLeftCornerClickTimeMs = System.currentTimeMillis()
                    lastFallbackCornerTimeMs = System.currentTimeMillis() + 4000L
                    recordAndClick(service, sponsoredLeftTopX, allowBlacklist = true, label = "Sponsored頂部左上角X")
                    return AdStepResult.ClickedCloseOrSkip("Sponsored頂部左上角X", sponsoredLeftTopX)
                }
            }
        }

        val now = System.currentTimeMillis()
        val effectiveLimitSec = getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)
        val extraWaitSec = (effectiveLimitSec - 65).coerceAtLeast(0)
        val hasBottomProgressBar = hasActiveBottomAdProgressBar(screenBitmap, sw, sh)
        val allowEarlyForceEscape = effectiveLimitSec <= 65 && !hasBottomProgressBar

        // 7B. 廣告結束卡片 (End Card) 快速識別與安全返回：
        // 現代全螢幕廣告 (如 Meta/Google Ads/Facebook) 播放完畢後會顯示純靜態結尾卡片 (如『Download Facebook from Meta』)，
        // 此類卡片畫面上往往沒有 (X) 亦無倒數計時，需透過 Android 系統返回鍵安全關閉回到遊戲！
        val isEndCard = elapsedSec >= 5 && remainingSec == null &&
            ocrItems.any { item ->
                val t = item.text
                t.contains("Download", ignoreCase = true) ||
                t.contains("Google Play", ignoreCase = true) ||
                t.contains("Play 商店") ||
                t.contains("Play商店") ||
                t.contains("from Meta", ignoreCase = true) ||
                t.contains("免費下載") ||
                t.contains("立即下載") ||
                t.contains("下載") ||
                t.contains("立即遊玩") ||
                t.contains("開啟商店") ||
                t.contains("安裝") ||
                t.contains("安装") ||
                t.contains("馬上體驗") ||
                t.contains("立即體驗") ||
                t.contains("免費體驗") ||
                t.contains("開始體驗")
            } && ocrItems.any { item ->
                val t = item.text
                t.contains("Facebook", ignoreCase = true) ||
                t.contains("Meta", ignoreCase = true) ||
                t.contains("Google Play", ignoreCase = true) ||
                t.contains("Play 商店") ||
                t.contains("Download", ignoreCase = true) ||
                t.contains("下載") ||
                t.contains("安裝") ||
                t.contains("安装") ||
                t.contains("ShopBack", ignoreCase = true) ||
                t.contains("金幣") ||
                t.contains("連勝") ||
                t.contains("現金回饋") ||
                t.contains("Playio", ignoreCase = true) ||
                t.contains("換好禮") ||
                t.contains("换好禮")
            }
        val isPreRegisterShowcaseAd = ocrItems.any { item ->
            val t = item.text.lowercase()
            t.contains("pre-register") || t.contains("preregister") ||
                t.contains("預先註冊") || t.contains("預先登錄") || t.contains("事前登錄")
        }
        val endCardOrRedirectBackMinSec = (if (isPreRegisterShowcaseAd) 56 else 42) + extraWaitSec
        val lateFallbackOrBackMinSec = (if (isPreRegisterShowcaseAd) 56 else 45) + extraWaitSec

        val isOutsideGame = !isGame && !isAd

        // Compatibility contract: isEndCard && elapsedSec >= 15 (upgraded to 42s in v1.15.67, 56s for 60s Pre-register ads in v1.15.91, dynamically shifted with maxAdWaitSeconds)
        if (isEndCard && elapsedSec >= endCardOrRedirectBackMinSec && (elapsedSec >= 15 || rewardGrantedOcr != null) && now - lastBackActionTimeMs >= 2500L) {
            hasAdActuallyShown = true
            // 若首次結束卡片返回鍵遭內嵌廣告吞噬，且本支廣告從未發生過角落誤觸拉黑，
            // 在升級 CLEAR_TASK 失去獎勵前先嘗試 1 次乾淨無文字遮擋之右上角安全關閉熱區（高於 9%..23% 商店標頭）
            if (swallowedEndCardBackAttempts == 1 && !endCardFallbackTapAttempted &&
                !isOutsideGame && blacklistedPoints.isEmpty() && redirectPointCounts.isEmpty() &&
                now - lastFallbackCornerTimeMs >= 3000L
            ) {
                trySingleSafeEndCardCornerFallback(service, elapsedSec, sw, sh, ocrItems, now)?.let { return it }
            }
            lastBackActionTimeMs = now
            if (endCardFallbackTapAttempted) {
                lastFallbackCornerTimeMs = max(lastFallbackCornerTimeMs, now + 4000L)
            }
            trySafeEndCardOrRedirectBack(
                service = service,
                elapsedSec = elapsedSec,
                actionLabel = "廣告結束卡片安全返回鍵",
                escalateTag = "END_CARD_BACK_SWALLOWED",
                allowEarlyForceEscape = allowEarlyForceEscape,
                effectiveLimitSec = effectiveLimitSec
            )?.let { return it }
        }

        // 8B. 主動安全返回策略與熱區防護：
        // 當廣告已播放超過 30 秒 (或已獲取獎勵)，且畫面仍未看見散步趣主畫面 (因為 line 264 已排除 isGameVisible)，
        // 代表廣告播放已完成但未自動關閉。此時透過安全返回鍵關閉廣告 Activity 最為安全，
        // 絕不盲目點擊螢幕中央或廣告內容，杜絕誤跳轉至 Google Play 商店！
        val isPlayableAd = false
        if (!isOutsideGame && isPlayableAd) {
            // 互動廣告推進點擊（外部應用嚴格禁止）
        }

        if (remainingSec == null && elapsedSec >= 5) {
            if (isFacebookAdPkg && !isMetaWebPreview && closeClickCount >= 1 &&
                elapsedSec >= 40 + extraWaitSec && now - lastAdClickTimeMs >= 12_000L && now - lastBackActionTimeMs >= 2500L
            ) {
                lastBackActionTimeMs = now
                trySafeEndCardOrRedirectBack(
                    service = service,
                    elapsedSec = elapsedSec,
                    actionLabel = "Meta略過後安全返回鍵",
                    escalateTag = "META_POST_SKIP_STUCK",
                    forceEscapeAdPackage = true,
                    allowEarlyForceEscape = allowEarlyForceEscape,
                    effectiveLimitSec = effectiveLimitSec
                )?.let { return it }
            }

            // 重定向拉回後安全返回：必須在廣告播滿至少 42 秒（Pre-register 展示型廣告滿 56 秒）且畫面無關閉鈕時才允許返回鍵關閉！
            if (redirectCount > 0 && !isGame && !isMetaWebPreview && elapsedSec >= endCardOrRedirectBackMinSec && now - lastBackActionTimeMs >= 2500L) {
                lastBackActionTimeMs = now
                trySafeEndCardOrRedirectBack(
                    service = service,
                    elapsedSec = elapsedSec,
                    actionLabel = "重定向安全返回鍵",
                    escalateTag = "POST_REDIRECT_BACK_SWALLOWED",
                    allowEarlyForceEscape = allowEarlyForceEscape,
                    effectiveLimitSec = effectiveLimitSec
                )?.let { return it }
            }

            // 廣告已明確獲得獎勵：優先派發安全系統返回鍵關閉廣告回到遊戲！
            if (rewardGrantedOcr != null && !isGame && now - lastBackActionTimeMs >= 2500L) {
                lastBackActionTimeMs = now
                if (service.safeNavigateBack(allowInGame = false)) {
                    return AdStepResult.WatchdogBackTriggered(elapsedSec, "已獲獎勵安全返回鍵")
                } else {
                    logThrottledBackReject(service, "已獲獎勵安全返回鍵")
                }
            }

            // 廣告已明確獲得獎勵且已在內部嘗試過點擊（或播放超過 8 秒但畫面仍未回到散步趣主畫面）：派發返回鍵安全關閉廣告！
            if (rewardGrantedOcr != null && !isGameVisible && (closeClickCount > 0 || elapsedSec >= 8) && now - lastBackActionTimeMs >= 2500L) {
                lastBackActionTimeMs = now
                if (service.safeNavigateBack(allowInGame = true)) {
                    return AdStepResult.WatchdogBackTriggered(elapsedSec, "已獲獎勵內部返回鍵")
                } else {
                    logThrottledBackReject(service, "已獲獎勵內部返回鍵")
                }
            }

            // Meta 備援關閉熱區：在確認為 Top Sponsored Meta 廣告（或非 Facebook 主容器）且播放滿 28 秒或無倒數計時時，對頂部左上角 X 區域發送精確點擊
            if (isMetaAd && (!isFacebookAdPkg || isCurrentAdTopSponsored) && !hasGooglePlayOnScreen && (elapsedSec >= 28 || (remainingSec == null && elapsedSec >= 25)) && !isOutsideGame && leftCornerRedirectCount < 2 && !disableLeftCornerForCurrentAd && closeClickCount == 0 && now - lastFallbackCornerTimeMs >= 3000L) {
                val halfH = max(14, (sh * 0.012f).toInt())
                val metaLeftTopHotZone = Rect(
                    (sw * 0.048f).toInt(),
                    (topSponsoredCenterY - halfH).coerceAtLeast((sh * 0.016f).toInt()),
                    (sw * 0.098f).toInt(),
                    (topSponsoredCenterY + halfH).coerceAtMost((sh * 0.092f).toInt())
                )
                if (!isInvalidOrBlacklisted(metaLeftTopHotZone.centerX(), metaLeftTopHotZone.centerY())) {
                    lastFallbackCornerTimeMs = now
                    recordAndClick(service, metaLeftTopHotZone, allowBlacklist = true, label = "Meta備援左上角熱區")
                    return AdStepResult.WatchdogBackTriggered(elapsedSec, "Meta備援左上角熱區")
                }
            }

            // 備援盲點與安全返回：僅在超過動態安全下限且非底部進度條播放中時觸發（或達使用者設定秒數上限）
            if (elapsedSec >= lateFallbackOrBackMinSec && (!hasBottomProgressBar || elapsedSec >= effectiveLimitSec)) {
                // 若已經發生過外部重定向，嚴禁一般盲點輪點角落熱區以免再度跳轉 Google Play；
                // 但若重定向僅為 SDK 自動跳轉（redirectPointCounts 與 blacklistedPoints 皆為空）且首次返回鍵遭吞噬，
                // 允許在升級 CLEAR_TASK 前試探 1 次無文字遮擋的頂部右上角安全關閉熱區。
                if (redirectCount > 0) {
                    if (swallowedEndCardBackAttempts == 1 && !endCardFallbackTapAttempted &&
                        !isOutsideGame && blacklistedPoints.isEmpty() && redirectPointCounts.isEmpty() &&
                        now - lastFallbackCornerTimeMs >= 3000L
                    ) {
                        trySingleSafeEndCardCornerFallback(service, elapsedSec, sw, sh, ocrItems, now)?.let { return it }
                    }
                    if (now - lastBackActionTimeMs >= 2000L) {
                        lastBackActionTimeMs = now
                        trySafeEndCardOrRedirectBack(
                            service = service,
                            elapsedSec = elapsedSec,
                            actionLabel = "末期安全返回鍵",
                            escalateTag = "LATE_REDIRECT_BACK_SWALLOWED",
                            allowEarlyForceEscape = allowEarlyForceEscape,
                            effectiveLimitSec = effectiveLimitSec
                        )?.let { return it }
                    }
                } else {
                    // 若未發生重定向，輪流嘗試已過濾狀態列與黑名單的右上角備援熱區與安全返回鍵（盲點試探不自我納入黑名單）
                    if (!isOutsideGame && now - lastFallbackCornerTimeMs >= 3000L) {
                        val (label, targetRect) = getNextFallbackTarget(sw, sh, ocrItems, isFacebookAdPkg = isFacebookAdPkg)
                        lastFallbackCornerTimeMs = now
                        if (!isInvalidOrBlacklisted(targetRect.centerX(), targetRect.centerY())) {
                            val fallbackLabel = "備援盲點[$label]"
                            recordAndClick(service, targetRect, allowBlacklist = false, label = fallbackLabel)
                            return AdStepResult.WatchdogBackTriggered(elapsedSec, fallbackLabel)
                        }
                    }
                    if ((!isGame || !isGameVisible) && now - lastBackActionTimeMs >= 3000L) {
                        lastBackActionTimeMs = now
                        trySafeEndCardOrRedirectBack(
                            service = service,
                            elapsedSec = elapsedSec,
                            actionLabel = "超時安全返回鍵",
                            escalateTag = "END_CARD_BACK_SWALLOWED",
                            forceEscapeAdPackage = isFacebookAdPkg,
                            allowEarlyForceEscape = allowEarlyForceEscape,
                            effectiveLimitSec = effectiveLimitSec
                        )?.let { return it }
                    }
                }
            }
        }

        // 8B. 【試玩廣告控制項隱藏之滑動螢幕重新喚醒機制 (Reveal Swipe)】
        // 針對可玩式試玩廣告 (如「解開港口」「JOIN LIVE」「SPINNER」)，若廣告已播放 3 秒以上，
        // 且左上角 [▶| Google Play] 膠囊已淡出隱藏、右上角亦未出現關閉/略過按鈕，
        // 於避開中央 CTA 文字框之側邊安全帶輕輕滑動一次以喚醒廣告頂部 UI，杜絕滑過 "JOIN LIVE"@49%,70% 誤開商店！
        val allowAutoRedirectOnlyReveal = redirectCount > 0 &&
            redirectPointCounts.isEmpty() &&
            !lastRevealSwipeRedirected &&
            elapsedSec in 15..38 &&
            revealSwipeCount == 0 &&
            now - lastRedirectReturnTimeMs >= 4500L
        if (elapsedSec >= 3 && remainingSec == null && revealSwipeCount < 4 &&
            (redirectCount == 0 || allowAutoRedirectOnlyReveal) &&
            googlePlayPillClickCount == 0 && topRightStoreGateClicks == 0 &&
            now - lastRevealSwipeTimeMs >= 3500L && now - lastGooglePlayPillClickTimeMs >= 2500L &&
            !isOutsideGame
        ) {
            val hasPlayableKeywords = ocrItems.any { item ->
                val t = item.text.replace(" ", "")
                t.contains("立即遊玩") || t.contains("試玩") || t.contains("互動") ||
                    t.contains("港口") || t.contains("關卡") ||
                    t.contains("JOINLIVE", ignoreCase = true) ||
                    t.contains("SPINNER", ignoreCase = true) ||
                    t.contains("FRUIT", ignoreCase = true) ||
                    t.contains("立即開玩") ||
                    t.contains("CashGiraffe", ignoreCase = true)
            }
            val hasStoreOrEndCardMarkers = ocrItems.any { item ->
                val t = item.text.replace(" ", "")
                t.contains("CLAIM", ignoreCase = true) ||
                    t.contains("TryAgain", ignoreCase = true) ||
                    t.contains("GooglePlay", ignoreCase = true) ||
                    t.contains("Install", ignoreCase = true) ||
                    t.contains("Download", ignoreCase = true) ||
                    t.contains("Drag", ignoreCase = true) ||
                    t.contains("安裝") ||
                    t.contains("安装") ||
                    t.contains("下載") ||
                    t.contains("探索") ||
                    t.contains("瞭解更多") ||
                    t.contains("了解更多") ||
                    t.contains("立即查看") ||
                    t.contains("立即查詢") ||
                    t.contains("前往") ||
                    t.contains("官網") ||
                    t.contains("LearnMore", ignoreCase = true) ||
                    t.contains("Visit", ignoreCase = true) ||
                    t.contains("ShopNow", ignoreCase = true) ||
                    t.contains("FedEx", ignoreCase = true) ||
                    t.contains("Criteo", ignoreCase = true) ||
                    t.contains("AdChoices", ignoreCase = true) ||
                    t.contains("Shopee", ignoreCase = true) ||
                    t.contains("蝦皮") ||
                    t.contains("蝦幣") ||
                    t.contains("免運") ||
                    t.contains("商城") ||
                    t.contains("購物") ||
                    t.contains("$")
            }
            // 僅對真正包含試玩關鍵字之可玩式廣告（且非商店／非進度條廣告）執行側邊喚醒滑動，
            // 徹底杜絕 21–26s 對一般影音／蝦皮廣告盲滑引發外部跳轉！
            if (hasPlayableKeywords && !hasStoreOrEndCardMarkers && !hasBottomProgressBar) {
                revealSwipeCount++
                lastRevealSwipeTimeMs = now
                hasAdActuallyShown = true
                val swipePath = pickSafeRevealSwipePath(sw, sh, ocrItems)
                service.performSwipe(
                    startX = swipePath[0],
                    startY = swipePath[1],
                    endX = swipePath[2],
                    endY = swipePath[3],
                    durationMs = 360L
                )
                return AdStepResult.SwipedToReveal(revealSwipeCount, elapsedSec)
            }
        }

        // 9. 防卡死 Watchdog：若單支廣告超過有效計時上限 (含使用者設定與 Ad 2 of 2 寬限)，以計時強制返回鍵突破容器防護強制退回；
        // 若連續 2 次強制返回仍無法脫離第三方容器／卡死畫面，回傳 ForceBringGameToFront 拉回散步趣。
        if (elapsedSec >= effectiveLimitSec && now - lastBackActionTimeMs >= 2000L) {
            if (watchdogForceBackAttempts >= 2) {
                lastBackActionTimeMs = now
                val reason = service.lastBackRejectReason.ifBlank { "FORCE_BACK_2_ATTEMPTS_NO_ESCAPE" }
                return AdStepResult.ForceBringGameToFront(elapsedSec, fgPkg ?: "unknown", reason)
            }
            watchdogForceBackAttempts++
            lastBackActionTimeMs = now
            val backOk = service.safeNavigateBack(
                minIntervalMs = 300L,
                allowInGame = true,
                forceEscapeAdPackage = true
            )
            if (backOk) {
                return AdStepResult.WatchdogBackTriggered(elapsedSec, "計時強制返回鍵[第${watchdogForceBackAttempts}次]")
            }
            logThrottledBackReject(service, "計時強制返回鍵[第${watchdogForceBackAttempts}次]")
            if (watchdogForceBackAttempts >= 2) {
                val reason = service.lastBackRejectReason.ifBlank { "FORCE_BACK_REJECTED" }
                return AdStepResult.ForceBringGameToFront(elapsedSec, fgPkg ?: "unknown", reason)
            }
        }

        // 播放廣告期間嚴格保持靜候，禁止無差別滑動螢幕以免誤觸購物廣告商品卡或內嵌網頁！
        return AdStepResult.ScanningAd(elapsedSec)
    }

    /**
     * 偵測全螢幕廣告左上角頂欄的 `[▶| Google Play]` 略過/推進膠囊按鈕（如 iHEALTH 走路賺取現金獎勵廣告）。
     * - 嚴格限定於左上角區域 (cy in 2.5%..18.0% sh, cx in 2.0%..42.0% sw)，自適應 16:9 無黑邊與 21:9/22:9 摺疊機頂部黑邊。
     * - 膠囊尺寸必須為小型獨立標籤 (寬度 <= 42% sw, 高度 <= 8% sh)，嚴格排除畫面中下方的商店橫幅或大型廣告圖卡。
     */
    private fun isGooglePlaySkipPillNoise(rawText: String): Boolean {
        val compact = rawText.replace(" ", "")
        if (compact.isEmpty()) return true
        val noiseKeywords = listOf(
            "★", "⭐", "☆", "下載", "安裝", "免費", "推薦", "評分", "評論", "萬次",
            "廣告", "Sponsored", "...", "…"
        )
        if (noiseKeywords.any { compact.contains(it, ignoreCase = true) }) {
            return true
        }
        if (Regex("""\d+\.\d""").containsMatchIn(compact)) {
            return true
        }
        val googleIdx = compact.indexOf("Google", ignoreCase = true)
        if (googleIdx > 0) {
            val prefix = compact.substring(0, googleIdx)
            val strippedPrefix = prefix.replace(Regex("""[▶▸►▷>|│/\\:\[\]()·•\-–—]"""), "")
            if (strippedPrefix.length > 1 || strippedPrefix.any { it in '\u4E00'..'\u9FFF' }) {
                return true
            }
        }
        return false
    }

    fun findTopLeftGooglePlaySkipPill(
        ocrItems: List<OcrItem>,
        sw: Int,
        sh: Int
    ): Rect? {
        if (sw <= 0 || sh <= 0) return null
        val topLeftItems = ocrItems.filter { item ->
            val cyRatio = item.bounds.centerY().toFloat() / sh
            val cxRatio = item.bounds.centerX().toFloat() / sw
            val leftRatio = item.bounds.left.toFloat() / sw
            val wRatio = item.bounds.width().toFloat() / sw
            val hRatio = item.bounds.height().toFloat() / sh
            cyRatio in 0.025f..0.155f &&
                cxRatio in 0.020f..0.285f &&
                leftRatio <= 0.160f &&
                wRatio <= 0.34f &&
                hRatio <= 0.07f &&
                !isGooglePlaySkipPillNoise(item.text)
        }
        if (topLeftItems.isEmpty()) return null

        // 1. 單一 OCR 行直接包含 "Google Play" 或 "GooglePlay"
        val directPill = topLeftItems.firstOrNull { item ->
            val clean = item.text.replace(" ", "")
            clean.contains("GooglePlay", ignoreCase = true) ||
                (clean.contains("Google", ignoreCase = true) && clean.contains("Play", ignoreCase = true))
        }
        if (directPill != null) {
            return directPill.bounds
        }

        // 2. 同一水平線上分開的 "Google" 與 "Play" 元素合併
        val googleItem = topLeftItems.firstOrNull { it.text.contains("Google", ignoreCase = true) }
        val playItem = topLeftItems.firstOrNull { it.text.contains("Play", ignoreCase = true) }
        if (googleItem != null && playItem != null &&
            kotlin.math.abs(googleItem.bounds.centerY() - playItem.bounds.centerY()) <= sh * 0.025f
        ) {
            return Rect(
                min(googleItem.bounds.left, playItem.bounds.left),
                min(googleItem.bounds.top, playItem.bounds.top),
                max(googleItem.bounds.right, playItem.bounds.right),
                max(googleItem.bounds.bottom, playItem.bounds.bottom)
            )
        }
        return null
    }

    internal fun findTopRightGooglePlaySkipPill(
        ocrItems: List<OcrItem>,
        sw: Int,
        sh: Int
    ): Rect? {
        if (sw <= 0 || sh <= 0) return null
        val topRightItems = ocrItems.filter { item ->
            val cyRatio = item.bounds.centerY().toFloat() / sh
            val cxRatio = item.bounds.centerX().toFloat() / sw
            val rightRatio = item.bounds.right.toFloat() / sw
            val wRatio = item.bounds.width().toFloat() / sw
            val hRatio = item.bounds.height().toFloat() / sh
            cyRatio in 0.025f..0.165f &&
                cxRatio in 0.62f..0.98f &&
                rightRatio >= 0.78f &&
                wRatio <= 0.42f &&
                hRatio <= 0.075f &&
                !isGooglePlaySkipPillNoise(item.text)
        }
        if (topRightItems.isEmpty()) return null

        val directPill = topRightItems.firstOrNull { item ->
            val clean = item.text.replace(" ", "")
            clean.contains("GooglePlay", ignoreCase = true) ||
                (clean.contains("Google", ignoreCase = true) && clean.contains("Play", ignoreCase = true))
        }
        if (directPill != null) {
            return directPill.bounds
        }

        val googleItem = topRightItems.firstOrNull { it.text.contains("Google", ignoreCase = true) }
        val playItem = topRightItems.firstOrNull { it.text.contains("Play", ignoreCase = true) }
        if (googleItem != null && playItem != null &&
            kotlin.math.abs(googleItem.bounds.centerY() - playItem.bounds.centerY()) <= sh * 0.025f
        ) {
            return Rect(
                min(googleItem.bounds.left, playItem.bounds.left),
                min(googleItem.bounds.top, playItem.topOrSelf(playItem)),
                max(googleItem.bounds.right, playItem.bounds.right),
                max(googleItem.bounds.bottom, playItem.bounds.bottom)
            )
        }
        return null
    }

    private fun OcrItem.topOrSelf(other: OcrItem): Int = other.bounds.top

    internal fun isPreviewHeaderOcrCloseExcluded(
        x: Int,
        y: Int,
        ocrItems: List<OcrItem>,
        sw: Int,
        sh: Int,
        previewHeaderMaxY: Int
    ): Boolean {
        if (x < sw * 0.50f || y > previewHeaderMaxY) return true
        if (FloatingOverlayService.isInsideOverlay(x, y)) return true
        if (sh > 0 && sw > 0) {
            if (currentHasThreeButtonNavBar && y >= currentEffectiveBottomY - (sh * 0.005f).toInt()) {
                return true
            }
            if (isInsideCenterNotificationIslandZone(x, y, sw, sh)) {
                return true
            }
            if (y < (sh * 0.024f).toInt()) return true
        }
        if (isBlockedByCornerPillOrSurveyOcr(x, y, ocrItems, sw, sh)) return true
        val target = Point(x, y)
        if (countNearbyPoints(cornerOcrXClickHistory, target) >= 2) return true
        val hitRealRedirect = redirectPointCounts.any { pt ->
            hypot((pt.x - x).toDouble(), (pt.y - y).toDouble()) <= 28.0
        }
        return hitRealRedirect
    }

    /**
     * 選擇避開中央 CTA（如 "JOIN LIVE"@49%,70% 或 "SPINNER"/"ShopBack" 卡片）的安全喚醒滑動路徑：
     * 優先於左側／右側無 OCR 文字遮擋的安全直帶輕微滑動，僅在兩側皆被遮擋時才回退中下方區域。
     */
    internal fun pickSafeRevealSwipePath(
        sw: Int,
        sh: Int,
        ocrItems: List<OcrItem>
    ): FloatArray {
        val candidates = listOf(
            floatArrayOf(sw * 0.16f, sh * 0.42f, sw * 0.16f, sh * 0.20f),
            floatArrayOf(sw * 0.84f, sh * 0.42f, sw * 0.84f, sh * 0.20f),
            floatArrayOf(sw * 0.16f, sh * 0.66f, sw * 0.16f, sh * 0.44f),
            floatArrayOf(sw * 0.50f, sh * 0.68f, sw * 0.50f, sh * 0.44f)
        )
        val padX = (sw * 0.045f).toInt().coerceAtLeast(16)
        val padY = (sh * 0.030f).toInt().coerceAtLeast(24)
        for (path in candidates) {
            val minX = min(path[0], path[2]).toInt() - padX
            val maxX = max(path[0], path[2]).toInt() + padX
            val minY = min(path[1], path[3]).toInt() - padY
            val maxY = max(path[1], path[3]).toInt() + padY
            val hitsOcr = ocrItems.any { item ->
                item.bounds.right >= minX && item.bounds.left <= maxX &&
                    item.bounds.bottom >= minY && item.bounds.top <= maxY
            }
            if (!hitsOcr) return path
        }
        return candidates.first()
    }

    /**
     * End Card 首次返回遭吞噬且尚無任何角落誤點紀錄時，於升級 CLEAR_TASK 失去獎勵前試探 1 次安全右上角熱區：
     * 嚴格確認該熱區（y: 4.5%..8.8%，高於 9%..23% 商店標頭）未被任何非 X OCR 文字（如「普遍級」或「Google Play」）佔據。
     */
    private suspend fun trySingleSafeEndCardCornerFallback(
        service: AutoAdAccessibilityService,
        elapsedSec: Int,
        sw: Int,
        sh: Int,
        ocrItems: List<OcrItem>,
        now: Long
    ): AdStepResult? {
        val targetRect = Rect(
            (sw * 0.87f).toInt(),
            (sh * 0.045f).toInt(),
            (sw * 0.96f).toInt(),
            (sh * 0.088f).toInt()
        )
        val cx = targetRect.centerX()
        val cy = targetRect.centerY()
        if (isInvalidOrBlacklisted(cx, cy) || isBlockedByCornerPillOrSurveyOcr(cx, cy, ocrItems, sw, sh)) {
            return null
        }
        val pad = 12
        val hasBlockingOcrInHotzone = ocrItems.any { item ->
            val trimmed = item.text.trim()
            val isCloseChar = trimmed.length <= 3 && trimmed.trim('(', ')', '[', ']', ' ')
                .let { it.equals("X", ignoreCase = true) || it == "×" || it == "✕" || it == "✖" }
            !isCloseChar &&
                item.bounds.right >= targetRect.left - pad &&
                item.bounds.left <= targetRect.right + pad &&
                item.bounds.bottom >= targetRect.top - pad &&
                item.bounds.top <= targetRect.bottom + pad
        }
        if (hasBlockingOcrInHotzone) {
            return null
        }
        endCardFallbackTapAttempted = true
        lastFallbackCornerTimeMs = now
        val fallbackLabel = "備援盲點[結束卡右上角熱區]"
        recordAndClick(service, targetRect, allowBlacklist = false, label = fallbackLabel)
        return AdStepResult.WatchdogBackTriggered(elapsedSec, fallbackLabel)
    }

    private fun getNextFallbackTarget(
        sw: Int,
        sh: Int,
        ocrItems: List<OcrItem> = emptyList(),
        isFacebookAdPkg: Boolean = false
    ): Pair<String, Rect> {
        val targets = mutableListOf<Pair<String, Rect>>()

        if (isFacebookAdPkg) {
            targets.add("Meta右上角關閉熱區" to Rect(
                (sw * 0.885f).toInt(),
                (sh * 0.064f).toInt(),
                (sw * 0.945f).toInt(),
                (sh * 0.082f).toInt()
            ))
        }

        val hasGooglePlayNear = ocrItems.any { item ->
            val icx = item.bounds.centerX()
            val icy = item.bounds.centerY()
            icx < sw * 0.40f && icy in (sh * 0.04f).toInt()..(sh * 0.16f).toInt() && (
                item.text.contains("Google", ignoreCase = true) ||
                item.text.contains("Play", ignoreCase = true) ||
                item.text.contains("商店")
            )
        }

        // 歷史備援說明：先前版本曾包含 if (!hasGooglePlayNear) 盲點 "螢幕左上角熱區"，但在 Meta 廣告中該處為廣告主專頁頭像 (例如「3M 好物嚴選」)，引發點擊喚起三星瀏覽器 (com.sec.android.app.sbrowser) 的嚴重退步。
        // 現已徹底重構備援盲點序列：完全移除 "螢幕左上角熱區"（即使 !hasGooglePlayNear 為 true 亦嚴禁啟用左上角），杜絕任何喚起外部瀏覽器的危險盲點！
        // 改為以安全關閉優先序列：右上角 (0.91w, 0.045h) -> 右下角 (0.91w, 0.92h) -> 右上角更偏角 (0.95w, 0.08h)

        // 1. 螢幕右上角關閉熱區 (中心錨定 0.915w, 0.066h，完全避開頂部系統狀態列與廣告下載橫幅)
        targets.add("螢幕右上角熱區" to Rect(
            (sw * 0.87f).toInt(),
            (sh * 0.045f).toInt(),
            (sw * 0.96f).toInt(),
            (sh * 0.088f).toInt()
        ))

        // 2. 螢幕右上角更偏角熱區 (中心錨定 0.942w, 0.090h，應對 16:9 / 4:3 劇院黑邊或更靠外緣之 (X) 按鈕；已移除易誤點底部安裝 CTA 的右下角熱區)
        targets.add("內容右上角熱區" to Rect(
            (sw * 0.90f).toInt(),
            (sh * 0.068f).toInt(),
            (sw * 0.985f).toInt(),
            (sh * 0.112f).toInt()
        ))

        for (attempt in targets.indices) {
            val idx = (fallbackCornerCycle + attempt) % targets.size
            val candidate = targets[idx]
            if (!isInvalidOrBlacklisted(candidate.second.centerX(), candidate.second.centerY())) {
                fallbackCornerCycle = idx + 1
                return candidate
            }
        }
        val target = targets[fallbackCornerCycle % targets.size]
        fallbackCornerCycle++
        return target
    }

    internal fun isCrossAdGeoXCoolingDown(x: Int, y: Int, elapsedSec: Int): Boolean {
        if (currentScreenWidth <= 0 || currentScreenHeight <= 0) return false
        val now = System.currentTimeMillis()
        crossAdGeoRedirectHistory.removeAll { now - it.timestampMs > 600_000L }
        val nx = x.toFloat() / currentScreenWidth
        val ny = y.toFloat() / currentScreenHeight
        val matching = crossAdGeoRedirectHistory.filter {
            hypot((it.normX - nx).toDouble(), (it.normY - ny).toDouble()) < 0.06
        }
        if (matching.size < 2) return false
        if (elapsedSec < 35) return true
        val lateHits = matching.count { it.elapsedSec >= 35 }
        return lateHits >= 2 && elapsedSec < getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)
    }

    private fun isGeoXTarget(label: String?): Boolean {
        return label == "左上角幾何X" ||
            label == "右上角幾何X" ||
            label == "酷澎圓形關閉(X)" ||
            label == "右上角[Google Play ×]關閉鈕" ||
            label == "Meta預覽關閉(幾何X)" ||
            label == "Sponsored頂部左上角X"
    }

    private fun isEarlyInertInmobiNode(
        node: com.linewalk.autoad.vision.MatchedNode,
        elapsedSec: Int,
        rewardGranted: Boolean = false
    ): Boolean {
        if (rewardGranted) return false
        val vid = node.viewId ?: return false
        val isBlankLabel = node.text.isNullOrBlank() && node.contentDesc.isNullOrBlank()
        if (!isBlankLabel) return false
        val isInmobiEnhanced = vid.contains("inmobi_enhanced_skip_close_btn", ignoreCase = true)
        val isGenericSkipClose = vid.equals("skip-close", ignoreCase = true) ||
            vid.endsWith("/skip-close", ignoreCase = true) ||
            vid.endsWith(":id/skip-close", ignoreCase = true)
        return (isInmobiEnhanced && elapsedSec < 14) || (isGenericSkipClose && elapsedSec < 12)
    }

    private fun isHighConfidenceAdTarget(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        return label.contains("Google Play", ignoreCase = true) ||
            label.contains("GooglePlay", ignoreCase = true) ||
            (label.startsWith("Node[") && (
                label.contains("inmobi_", ignoreCase = true) ||
                    label.contains("close", ignoreCase = true) ||
                    label.contains("skip", ignoreCase = true)
            ))
    }

    /**
     * 偵測畫面底邊（或三大金剛鍵上方邊界）是否存在正在向右推進的高彩度廣告進度條：
     * 只要左側起點呈現一致的高彩度顏色並佔據 6%~96% 寬度、右側為不同底色軌道，即代表廣告仍在播放進度中。
     */
    internal fun hasActiveBottomAdProgressBar(
        screenBitmap: Bitmap,
        sw: Int,
        sh: Int
    ): Boolean {
        if (sw < 120 || sh < 240) return false
        return try {
            val bw = min(sw, screenBitmap.width)
            val bh = min(sh, screenBitmap.height)
            if (bw < 120 || bh < 240) return false
            val bottomEdgeY = if (currentHasThreeButtonNavBar && currentEffectiveBottomY in (bh * 0.80f).toInt()..bh) {
                currentEffectiveBottomY
            } else {
                bh
            }
            val bandHeight = max(10, (bh * 0.008f).toInt())
            val startY = (bottomEdgeY - bandHeight).coerceAtLeast(0)
            val sampleCount = 40
            val sampleXs = IntArray(sampleCount) { idx ->
                val ratio = 0.02f + (0.96f * idx / (sampleCount - 1))
                (bw * ratio).toInt().coerceIn(0, bw - 1)
            }

            var y = startY
            while (y < bottomEdgeY) {
                var seedIdx = -1
                var seedR = 0
                var seedG = 0
                var seedB = 0
                for (i in 0..2) {
                    val px = screenBitmap.getPixel(sampleXs[i], y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    if (maxC - minC >= 45 && maxC >= 45) {
                        seedIdx = i
                        seedR = r
                        seedG = g
                        seedB = b
                        break
                    }
                }
                if (seedIdx >= 0) {
                    var filledEndIdx = seedIdx
                    for (i in (seedIdx + 1) until sampleCount) {
                        val px = screenBitmap.getPixel(sampleXs[i], y)
                        val r = (px shr 16) and 0xFF
                        val g = (px shr 8) and 0xFF
                        val b = px and 0xFF
                        val diff = max(kotlin.math.abs(r - seedR), max(kotlin.math.abs(g - seedG), kotlin.math.abs(b - seedB)))
                        if (diff <= 45) {
                            filledEndIdx = i
                        } else {
                            break
                        }
                    }
                    val filledCount = filledEndIdx - seedIdx + 1
                    val trackCount = (sampleCount - 1) - filledEndIdx
                    if (filledCount in 3..37 && trackCount >= 2) {
                        var trackDifferentCount = 0
                        for (i in (filledEndIdx + 1) until sampleCount) {
                            val px = screenBitmap.getPixel(sampleXs[i], y)
                            val r = (px shr 16) and 0xFF
                            val g = (px shr 8) and 0xFF
                            val b = px and 0xFF
                            val diff = max(kotlin.math.abs(r - seedR), max(kotlin.math.abs(g - seedG), kotlin.math.abs(b - seedB)))
                            if (diff >= 45) {
                                trackDifferentCount++
                            }
                        }
                        if (trackDifferentCount >= max(2, trackCount / 2)) {
                            return true
                        }
                    }
                }
                y += 2
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun trySafeEndCardOrRedirectBack(
        service: AutoAdAccessibilityService,
        elapsedSec: Int,
        actionLabel: String,
        escalateTag: String,
        forceEscapeAdPackage: Boolean = false,
        allowEarlyForceEscape: Boolean = true,
        effectiveLimitSec: Int = getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)
    ): AdStepResult? {
        if (swallowedEndCardBackAttempts >= 2) {
            if (!allowEarlyForceEscape && elapsedSec < effectiveLimitSec) {
                return null
            }
            val fgPkg = service.getForegroundPackageName() ?: "unknown"
            return AdStepResult.ForceBringGameToFront(
                elapsedSec,
                fgPkg,
                "${escalateTag}(${swallowedEndCardBackAttempts}_ATTEMPTS)"
            )
        }
        if (service.safeNavigateBack(allowInGame = true, forceEscapeAdPackage = forceEscapeAdPackage)) {
            swallowedEndCardBackAttempts++
            return AdStepResult.WatchdogBackTriggered(elapsedSec, actionLabel)
        }
        logThrottledBackReject(service, actionLabel)
        return null
    }

    private fun containsCornerStoreOrActionOcr(text: String): Boolean {
        val lower = text.trim().lowercase()
        if (lower.isEmpty()) return false
        if (lower == "google" || lower == "play") return true
        return STORE_PILL_OR_SURVEY_OCR_KEYWORDS.any { kw -> lower.contains(kw) }
    }

    private fun isSurveyRowOcr(text: String): Boolean {
        val lower = text.trim().lowercase()
        return lower.contains("not interested") ||
            lower.contains("interested") ||
            lower.contains("hide ad") ||
            lower.contains("report ad")
    }

    private fun isSurveyRowCloseSymbol(item: OcrItem, ocrItems: List<OcrItem>, sw: Int, sh: Int): Boolean {
        val trimmed = item.text.trim()
        if (trimmed.length > 3) return false
        val rowTolY = max(24, (sh * 0.03f).toInt())
        val cx = item.bounds.centerX()
        val cy = item.bounds.centerY()
        return ocrItems.any { other ->
            other !== item &&
                isSurveyRowOcr(other.text) &&
                kotlin.math.abs(other.bounds.centerY() - cy) <= rowTolY &&
                other.bounds.centerX() in (cx - (sw * 0.15f).toInt())..(cx + (sw * 0.45f).toInt())
        }
    }

    /**
     * 排除商店膠囊文字 (如 `[Google Play ×]` 中的 `'y'`/`'a'`)、安裝/下載按鈕與問卷調查列 (`✓ Interested` / `✕ Not interested`)，
     * 防止幾何 X 或單字元 OCR 誤點導流進商店或問卷。
     */
    internal fun isBlockedByCornerPillOrSurveyOcr(
        x: Int,
        y: Int,
        ocrItems: List<OcrItem>,
        sw: Int,
        sh: Int
    ): Boolean {
        if (ocrItems.isEmpty() || sw <= 0 || sh <= 0) return false
        val padX = (sw * 0.008f).toInt().coerceAtLeast(6)
        val padY = (sh * 0.006f).toInt().coerceAtLeast(8)
        val rowTolY = max(24, (sh * 0.03f).toInt())

        for (item in ocrItems) {
            val trimmed = item.text.trim()
            if (trimmed.isEmpty()) continue
            val b = item.bounds

            if (isSurveyRowOcr(trimmed)) {
                val surveyLeft = (b.left - (sw * 0.09f).toInt()).coerceAtLeast(0)
                val surveyRight = b.right + padX
                if (x in surveyLeft..surveyRight && y in (b.top - padY)..(b.bottom + padY)) {
                    return true
                }
                continue
            }

            if (containsCornerStoreOrActionOcr(trimmed)) {
                val lowerTrimmed = trimmed.lowercase()
                val isPreRegisterBannerRow = b.centerY() in (sh * 0.09f).toInt()..(sh * 0.24f).toInt() && (
                    lowerTrimmed.contains("pre-register") ||
                        lowerTrimmed.contains("preregister") ||
                        lowerTrimmed.contains("預先註冊") ||
                        lowerTrimmed.contains("預先登錄") ||
                        lowerTrimmed.contains("事前登錄") ||
                        lowerTrimmed.contains("預約註冊")
                )
                if (isPreRegisterBannerRow && y in (b.top - rowTolY)..(b.bottom + rowTolY)) {
                    return true
                }
                val endsWithCloseChar = trimmed.length >= 4 &&
                    trimmed.last() in charArrayOf('×', '✕', '✖', 'x', 'X') &&
                    trimmed[trimmed.length - 2].let { it == ' ' || it == '|' || it == '·' || it == '•' || it == ':' }
                val effectiveRight = if (!hasTopRightRedirectPoint() && topRightStoreGateClicks == 0 && endsWithCloseChar) {
                    b.right - max(28, (b.width() * 0.22f).toInt())
                } else {
                    b.right + padX
                }
                if (x in (b.left - padX)..effectiveRight && y in (b.top - padY)..(b.bottom + padY)) {
                    return true
                }
                // 若先前已在同列右側觸發過重定向，連帶封鎖該商店文字右側整段膠囊區
                if ((redirectCount > 0 || redirectPointCounts.isNotEmpty()) && b.centerY() <= sh * 0.25f) {
                    val hasSameRowRedirect = redirectPointCounts.any { pt ->
                        pt.x >= b.left && kotlin.math.abs(pt.y - b.centerY()) <= rowTolY
                    }
                    val pillRight = (b.right + (sw * 0.14f).toInt()).coerceAtMost(sw)
                    if (hasSameRowRedirect && x in (b.left - padX)..pillRight && kotlin.math.abs(y - b.centerY()) <= rowTolY) {
                        return true
                    }
                }
            }
        }
        return false
    }

    internal suspend fun recordAndClick(
        service: AutoAdAccessibilityService,
        rect: Rect,
        allowBlacklist: Boolean = true,
        label: String? = null
    ) {
        val effectiveLabel = label ?: lastClickedAdLabel
        val prevBlockCount = service.gestureBlockCount
        var dispatched = false
        FloatingOverlayService.clickWithOverlayPassthrough(rect) {
            dispatched = service.clickRect(rect, maxJitterPx = 2, allowTopSafeZone = true)
        }
        // 若底層安全閘門實際攔截了此次手勢（gestureBlockCount 增加），切勿寫入點擊歷史、拉黑名單或延後返回鍵，
        // 避免如狀態列硬禁區假 X 反覆誤計 repeat=2 並拖延 4.5 秒。
        if (!dispatched && service.gestureBlockCount > prevBlockCount) {
            return
        }
        if (label != null) {
            lastClickedAdLabel = label
        }
        // 僅在點擊真實關閉／略過目標時重置吞鍵重試計數；備援盲點試探與超時返回鍵交替期間不可歸零，否則會拖延至 Watchdog 逾時
        if (effectiveLabel?.startsWith("備援盲點") != true) {
            swallowedEndCardBackAttempts = 0
        }
        val now = System.currentTimeMillis()
        val pt = Point(rect.centerX(), rect.centerY())
        lastClickedPoint = pt
        lastAdClickTimeMs = now
        // 記錄最近一次點擊是否位於左上角（若隨後觸發外部跳轉，用於封鎖本支廣告的左上角區域）
        lastLeftCornerClickTimeMs = if (isInLeftCornerZone(pt.x, pt.y)) now else 0L
        if (allowBlacklist) {
            clickedHistory.add(pt)
        }
        val nearbyClicks = if (!allowBlacklist) {
            0
        } else if (effectiveLabel == "Meta預覽略過鈕(▶|)") {
            clickedHistory.count { prev ->
                hypot((prev.x - pt.x).toDouble(), (prev.y - pt.y).toDouble()) <= 32.0
            }
        } else {
            countNearbyPoints(clickedHistory, pt)
        }
        val isGeoX = isGeoXTarget(effectiveLabel)
        val isCornerOcrX = effectiveLabel?.startsWith("OCR-角落") == true
        val cornerNearbyClicks = if (isCornerOcrX) {
            cornerOcrXClickHistory.add(pt)
            countNearbyPoints(cornerOcrXClickHistory, pt)
        } else {
            0
        }
        val isHighConfidence = isHighConfidenceAdTarget(effectiveLabel)
        if (allowBlacklist) {
            // OCR-角落[X] 僅比對專屬點擊歷史，避免前階段 Skip/▶| 歷史點導致首次點擊 X 即被誤認 repeat=2 封鎖，
            // 且絕不可誤觸非高可信分枝導致 repeat=1 自鎖；
            // 幾何 X 在已發生過外部重定向時亦縮短為 2 次即封鎖，否則保留 3 次；其餘非高可信目標保留 4 次
            val geoLimit = if (redirectCount > 0 || redirectPointCounts.isNotEmpty()) 2 else 3
            val hitRepeatBlacklist = (isCornerOcrX && cornerNearbyClicks >= 2) ||
                (isGeoX && nearbyClicks >= geoLimit) ||
                (!isHighConfidence && !isCornerOcrX && nearbyClicks >= 4)
            if (hitRepeatBlacklist) {
                addBlacklistPoint(pt)
                if (!isCornerOcrX &&
                    effectiveLabel?.contains("略過鈕(▶|)") == true &&
                    redirectPointCounts.none { hypot((it.x - pt.x).toDouble(), (it.y - pt.y).toDouble()) < 30.0 }
                ) {
                    visualRepeatBlacklistPoint = pt
                }
                val diagCount = if (isCornerOcrX) cornerNearbyClicks else nearbyClicks
                lastBlacklistedEventDiag = "pt=(${pt.x},${pt.y}) | src=${effectiveLabel ?: "unknown"}(repeat=$diagCount) | elapsed=${getElapsedSeconds()}s | redir=$redirectCount"
            }
        }
        if (effectiveLabel?.startsWith("備援盲點") != true && effectiveLabel != "Meta備援左上角熱區") {
            val backDelayMs = if (isHighConfidence || isCornerOcrX) 4500L else 2000L
            lastBackActionTimeMs = max(lastBackActionTimeMs, System.currentTimeMillis() + backDelayMs)
        }
        closeClickCount++
    }

    fun isGameScreenVisible(service: AutoAdAccessibilityService, screenBitmap: Bitmap, ocrItems: List<OcrItem>): Boolean {
        // 0. 若畫面正在向廣告伺服器載入廣告（如『載入中...』），代表正在等候廣告，絕非遊戲主畫面！
        if (ocrRecognizer.isAdLoadingScreen(ocrItems)) {
            return false
        }

        // 0B. 若畫面為 LINE 內部促銷宣傳廣告 (如『還沒有邀請好友 實在太可惜了！』)，絕非遊戲主畫面！
        if (ocrRecognizer.isLineInHousePromoAd(ocrItems)) {
            return false
        }

        // 0C. 若畫面為「關閉廣告？您將無法獲得獎勵」防放棄確認彈窗，絕非遊戲畫面，保持在廣告監控中點擊 [繼續]！
        val hasAdAbortConfirm = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("無法獲得獎勵") || (t.contains("關閉廣告") && (t.contains("？") || t.contains("?"))) || t.contains("放棄獎勵")
        }
        if (hasAdAbortConfirm) {
            return false
        }

        val fgPkg = service.getForegroundPackageName()
        if (fgPkg != null && AppConfig.isRedirectPackage(fgPkg)) {
            return false
        }
        if (fgPkg != null && !AppConfig.isGamePackage(fgPkg)) {
            return false
        }
        if (ocrRecognizer.isLineWalkMainScreenVisible(screenBitmap, ocrItems, templateMatcher)) {
            return true
        }

        val sh = screenBitmap.height

        // 嚴格安全防護：頂部分頁必須精準匹配標籤文字且長度<=3，且至少同時出現 2 個標籤或配合底部導覽列！
        // 絕對禁止單憑廣告文案中的「遊戲」或「時間」句子即誤判為回到散步趣！
        val topTabCount = ocrItems.count { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.replace(" ", "")
            cy in 0.08f..0.18f && t.length <= 3 &&
                (t == "首頁" || t == "首真" || t == "首夏" || t == "步數" || t == "步敷" || t == "時間" || t == "時問" || t == "遊戲" || t == "移動")
        }
        val hasBottomNav = ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.replace(" ", "")
            cy > 0.85f && (
                t == "集點" ||
                (t.contains("好友") && !t.contains("邀請") && !t.contains("被") && !t.contains("名單") && t.length <= 4) ||
                (t.contains("使用") && !t.contains("條款") && t.length <= 4) ||
                (t.contains("精選") && t.length <= 4)
            )
        }
        val hasMainScreenMarkers = topTabCount >= 2 || (hasBottomNav && topTabCount >= 1)
        if (hasMainScreenMarkers) {
            return true
        }

        // 檢查是否在四大分頁的真正領獎下半部彈窗 (必須同時具備彈窗標題與取消按鈕，嚴禁因底層廣告粉紅像素誤判)
        val hasBottomModalTitle = ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.replace(" ", "")
            cy in 0.52f..0.75f &&
                !t.contains("輕鬆") && !t.contains("簡單") && !t.contains("遊玩") && !t.contains("Sponsored") && !t.contains("AD") &&
                (t.contains("獲得票券") || t.contains("獲得金幣"))
        }
        val hasBottomModalCancel = ocrItems.any { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val t = item.text.trim()
            cy in 0.85f..0.97f && t == "取消"
        }
        if (hasBottomModalTitle && hasBottomModalCancel) {
            return true
        }

        // 0C2. 原生《LINE 散步趣》日常子視窗強標題判定（抽抽樂／每日賓果／好友排行榜／接收禮物／任務）：
        // 由於抽抽樂與賓果視窗內嵌原生廣告橫幅常帶「立即下載 / Google Play / AD」，必須在 0D 一票否決前即先行放行，
        // 徹底防止已回到抽抽樂畫面仍誤判為廣告播放長達 51–66 秒！
        val hasTopLotteryTitle = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            item.bounds.centerY() < sh * 0.25f &&
                (t.contains("抽抽樂") || t.contains("抽曲樂") || t.contains("抽抽楽"))
        }
        val hasLotteryBodyMarker = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("查看獎項") || t.contains("獎項一覽") || t.contains("中獎囉") || t.contains("中奬囉") ||
                t.contains("50張") || t.contains("5張") || t.contains("免費抽") || t.contains("回復還需") ||
                t.contains("分享給好友")
        }
        val hasStrongGameSubDialogHeader = (hasTopLotteryTitle && hasLotteryBodyMarker) ||
            ocrItems.any { item ->
                val cy = item.bounds.centerY().toFloat() / sh
                val t = item.text.replace(" ", "")
                cy < 0.28f && (
                    t.contains("每日賓果") ||
                    t.contains("今日賓果") ||
                    t.contains("好友排行榜") ||
                    t.contains("接收禮物") ||
                    t.contains("特別任務") ||
                    t.contains("每日任務")
                )
            }
        if (hasStrongGameSubDialogHeader) {
            return true
        }
        // 0D. 明確全螢幕廣告特徵一票否決，防止廣告文案或商店按鈕誤中 subDialog 特徵
        val hasExplicitAdMarkerInSubCheck = ocrItems.any { item ->
            val compact = item.text.replace(" ", "")
            compact.contains("GooglePlay", ignoreCase = true) ||
                item.text.contains("Play 商店") ||
                compact.contains("PlayStore", ignoreCase = true) ||
                compact.contains("Pre-register", ignoreCase = true) ||
                compact.contains("Preregister", ignoreCase = true) ||
                compact.contains("預先註冊") ||
                compact.contains("預先登錄") ||
                compact.contains("事前登錄") ||
                compact.contains("Notinterested", ignoreCase = true) ||
                compact.contains("CLAIM!", ignoreCase = true) ||
                compact.contains("立即下載") ||
                compact.contains("免費下載") ||
                compact.contains("開啟商店")
        }
        if (hasExplicitAdMarkerInSubCheck) {
            return false
        }

        // 檢查是否回到每日賓果、好友排行榜、任務、抽抽樂或禮物盒彈窗 (排除全家禮物卡等廣告字眼)
        val matchesSubDialog = ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val t = item.text.trim()
            (cy < sh * 0.35f && (
                t.contains("每日賓果") ||
                t.contains("今日賓果") ||
                t.contains("賓果") ||
                t.contains("好友排行榜") ||
                t.contains("排行榜") ||
                ((t == "禮物" || t == "禮物盒") && !t.contains("卡") && !t.contains("券") && !t.contains("超商")) ||
                t.contains("抽抽樂") ||
                (t.length <= 6 && t.contains("任務"))
            )) || (cy in (sh * 0.35f).toInt()..(sh * 0.88f).toInt() && (
                t.contains("BINGO") || t.contains("今日上限") || t.contains("COMPLETE") ||
                t.contains("50張") || t.contains("抽1次") || t.contains("免費抽") ||
                t.contains("抽抽樂") || t.contains("中獎") || t.contains("中奬") || t.contains("分享給好友") || t.contains("獲得票券") || t.contains("獲得金幣")
            )) || (cy > sh * 0.88f && (
                t == "集點" || t == "好友" || t == "使用" || t == "精選"
            ))
        }
        if (!matchesSubDialog) return false

        return true
    }

    companion object {
        private const val TAG = "AdCloserHandler"
        internal const val AD_LOADING_MAX_TICKS = 22
        internal const val AD_LOADING_MAX_WAIT_MS = 30_000L
        private val STORE_PILL_OR_SURVEY_OCR_KEYWORDS = listOf(
            "google play", "play store", "play 商店", "play商店",
            "pre-register", "preregister", "預先註冊", "預先登錄", "事前登錄", "預約註冊",
            "開啟商店", "前往商店", "下載", "安裝", "安装", "download", "install",
            "not interested", "interested", "hide ad", "report ad"
        )
    }
}
