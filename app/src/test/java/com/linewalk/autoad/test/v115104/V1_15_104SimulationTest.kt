package com.linewalk.autoad.test.v115104

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.service.AutoAdAccessibilityService
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.15.104 Robolectric 模擬驗證測試（針對 Flip 5 `v1.15.103` 實機日誌與使用者回饋）：
 * 1. 修復 DynamicSpot 常駐待機小膠囊 (`bottom=118`) 誤觸發全寬 16% 禁區，導致【首頁／步數／時間／遊戲】分頁與右上禮物盒／關閉鈕遭攔截。
 * 2. 展開後之 DynamicSpot 卡片與 Heads-Up 通知橫幅仍依實際 `bounds.bottom + 32` 嚴格攔截。
 * 3. 偵測系統音量條（`com.android.systemui` 音量面板／Samsung One UI 側邊音量條／`com.samsung.android.soundassistant`）時全面暫停點擊與滑動，且不誤封一般狀態列與導覽手勢條。
 * 4. 透過音量簽章偵測使用者調整音量時，立即啟動 3 秒 `VOLUME_ADJUSTING_GRACE` 保護期，超過 3 秒後自動恢復。
 * 5. `AutomationEngine.executeSingleTick()` 於音量條開啟或調整冷卻期內零截圖、零點擊並寫入安全暫停日誌。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_104SimulationTest {

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        } catch (_: Throwable) {
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun serviceFlow(): MutableStateFlow<AutoAdAccessibilityService?> {
        val field = AutoAdAccessibilityService::class.java.getDeclaredField("_instance").apply { isAccessible = true }
        return field.get(null) as MutableStateFlow<AutoAdAccessibilityService?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    private fun buildSpiedRealService(
        fgPkg: String,
        activeWindows: List<AccessibilityWindowInfo> = emptyList(),
        volumeSigSequence: ArrayDeque<String?>? = null
    ): AutoAdAccessibilityService {
        val realSvc = Robolectric.buildService(AutoAdAccessibilityService::class.java).create().get()
        realSvc.lastCapturedWidth = 1080
        realSvc.lastCapturedHeight = 2640
        realSvc.resetVolumeTrackingForTest()
        return spyk(realSvc) {
            every { isOwnMainActivityForeground() } returns false
            every { isDeviceLockedOrNonInteractive() } returns false
            every { getForegroundPackageName() } returns fgPkg
            every { windows } returns activeWindows
            if (volumeSigSequence != null) {
                every { readCurrentVolumeSignature() } answers {
                    if (volumeSigSequence.isNotEmpty()) volumeSigSequence.removeFirst() else null
                }
            } else {
                every { readCurrentVolumeSignature() } returns "8:5:5:7"
            }
            every {
                dispatchGesture(any<GestureDescription>(), any<AccessibilityService.GestureResultCallback>(), any())
            } answers {
                val cb = secondArg<AccessibilityService.GestureResultCallback?>()
                cb?.onCompleted(firstArg())
                true
            }
        }
    }

    private fun mockWindow(
        pkg: String,
        type: Int,
        layer: Int,
        rect: Rect,
        isActive: Boolean = false,
        title: String? = null,
        rootNode: AccessibilityNodeInfo? = null
    ): AccessibilityWindowInfo {
        val node = rootNode ?: mockk(relaxed = true) {
            every { packageName } returns pkg
        }
        return mockk(relaxed = true) {
            every { this@mockk.type } returns type
            every { this@mockk.layer } returns layer
            every { this@mockk.isActive } returns isActive
            every { this@mockk.root } returns node
            every { this@mockk.title } returns title
            every { getBoundsInScreen(any()) } answers {
                firstArg<Rect>().set(rect)
            }
        }
    }

    @Test
    fun test01_idleDynamicSpotPillDoesNotBlockMainTabsGiftBoxOrCornerCloseX() = runTest {
        val fullScreenGameWin = mockWindow(
            pkg = "com.linecorp.LGWKTW",
            type = AccessibilityWindowInfo.TYPE_APPLICATION,
            layer = 1,
            rect = Rect(0, 0, 1080, 2640),
            isActive = true
        )
        // Flip 5 實機日誌重現：DynamicSpot 待機小膠囊 (bottom=118)
        val idlePillWin = mockWindow(
            pkg = "com.jamworks.dynamicspot",
            type = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            layer = 12,
            rect = Rect(380, 20, 700, 118)
        )
        val svcIdlePill = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, idlePillWin))
        assertTrue("【時間】分頁按鈕 (675, 320) 必須正常點擊", svcIdlePill.performClick(675f, 320f, jitterPx = 0, allowTopSafeZone = false))
        assertTrue("右上角禮物盒 (930, 190) 必須正常點擊", svcIdlePill.performClick(930f, 190f, jitterPx = 0, allowTopSafeZone = true))
        assertTrue("右上角廣告關閉鈕 (990, 243) 必須正常點擊", svcIdlePill.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse("待機膠囊本體內 (540, 100) 仍必須攔截", svcIdlePill.performClick(540f, 100f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse("動態島防區 (540, 120) 仍必須攔截", svcIdlePill.performClick(540f, 120f, jitterPx = 0, allowTopSafeZone = true))

        // 即便 DynamicSpot 待機膠囊視窗回報為全寬 [0, 0, 1080, 118] (bottom=118)，仍不可封鎖頂部分頁列！
        val fullWidthIdleWin = mockWindow(
            pkg = "com.jamworks.dynamicspot",
            type = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            layer = 12,
            rect = Rect(0, 0, 1080, 118)
        )
        val svcFullWidthIdle = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, fullWidthIdleWin))
        assertTrue("全寬待機 DynamicSpot (bottom=118) 不可封鎖【時間】分頁 (675, 320)", svcFullWidthIdle.performClick(675f, 320f, jitterPx = 0, allowTopSafeZone = false))
        assertTrue("全寬待機 DynamicSpot 不可封鎖廣告關閉鈕 (990, 243)", svcFullWidthIdle.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true))
    }

    @Test
    fun test02_expandedDynamicSpotAndHeadsUpBannerStillBlockedAcrossWidth() = runTest {
        val fullScreenGameWin = mockWindow(
            pkg = "com.linecorp.LGWKTW",
            type = AccessibilityWindowInfo.TYPE_APPLICATION,
            layer = 1,
            rect = Rect(0, 0, 1080, 2640),
            isActive = true
        )
        val expandedDynamicSpot = mockWindow(
            pkg = "com.jamworks.dynamicspot",
            type = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            layer = 12,
            rect = Rect(60, 30, 1020, 280)
        )
        val svc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, expandedDynamicSpot))
        assertFalse("展開 DynamicSpot 卡片必須封鎖 (540, 260)", svc.performClick(540f, 260f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse("展開 DynamicSpot 卡片必須封鎖右上 (990, 243)", svc.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true))
        assertTrue("展開卡片下方安全區 (540, 1200) 應正常點擊", svc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))
    }

    @Test
    fun test03_volumeBarWindowAndSoundAssistantBlockClicksWithoutFalseBlockingNormalBars() = runTest {
        assertTrue(AppConfig.isPassiveOverlayUtilityPackage("com.samsung.android.soundassistant"))

        val fullScreenGameWin = mockWindow(
            pkg = "com.linecorp.LGWKTW",
            type = AccessibilityWindowInfo.TYPE_APPLICATION,
            layer = 1,
            rect = Rect(0, 0, 1080, 2640),
            isActive = true
        )

        // 1. Samsung One UI 側邊音量條 (帶「音量」標題)
        val samsungVolBar = mockWindow(
            pkg = "com.android.systemui",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 15,
            rect = Rect(890, 460, 1045, 1120),
            title = "音量"
        )
        val volSvc1 = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, samsungVolBar))
        assertEquals("VOLUME_BAR_OPEN", volSvc1.hasActiveNotificationShadeOrTopBanner())
        assertFalse("音量條開啟時應全面暫停點擊 (540, 1200)", volSvc1.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))
        assertFalse("音量條開啟時不可點到音量條本身 (960, 750)", volSvc1.performClick(960f, 750f, jitterPx = 0, allowTopSafeZone = false))
        assertFalse("音量條開啟時應全面暫停滑動", volSvc1.performSwipe(540f, 1600f, 540f, 800f, 250L))
        assertTrue(volSvc1.lastGestureBlockReason.startsWith("VOLUME_BAR_OPEN"))

        // 2. 無標題純幾何側邊浮動音量條 [900, 480, 1040, 1100]
        val unnamedVolBar = mockWindow(
            pkg = "com.android.systemui",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 15,
            rect = Rect(900, 480, 1040, 1100)
        )
        val volSvc2 = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, unnamedVolBar))
        assertEquals("VOLUME_BAR_OPEN", volSvc2.hasActiveNotificationShadeOrTopBanner())
        assertFalse(volSvc2.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))

        // 3. Samsung Sound Assistant 懸浮面板
        val soundAssistantWin = mockWindow(
            pkg = "com.samsung.android.soundassistant",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 16,
            rect = Rect(60, 420, 420, 1400)
        )
        val saSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, soundAssistantWin))
        assertEquals("VOLUME_BAR_OPEN", saSvc.hasActiveNotificationShadeOrTopBanner())
        assertFalse(saSvc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))

        // 4. 正常系統狀態列、底部全螢幕手勢列、窄側邊手勢返回條絕不可誤判為音量條！
        val statusBar = mockWindow("com.android.systemui", AccessibilityWindowInfo.TYPE_SYSTEM, 5, Rect(0, 0, 1080, 96))
        val navGestureBar = mockWindow("com.android.systemui", AccessibilityWindowInfo.TYPE_SYSTEM, 5, Rect(0, 2590, 1080, 2640))
        val sideEdgeHandle = mockWindow("com.android.systemui", AccessibilityWindowInfo.TYPE_SYSTEM, 5, Rect(1050, 600, 1080, 1400))
        val normalSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, statusBar, navGestureBar, sideEdgeHandle))
        assertNull("正常狀態列/手勢列不可誤報為音量條或通知列", normalSvc.hasActiveNotificationShadeOrTopBanner())
        assertTrue("正常畫面下方按鈕 (540, 1800) 應正常點擊", normalSvc.performClick(540f, 1800f, jitterPx = 0, allowTopSafeZone = false))
    }

    @Test
    fun test04_audioManagerVolumeChangeGraceBlocksClicksAndResumesAfter3Seconds() = runTest {
        val seq = ArrayDeque<String?>(listOf("8:5:5:7", "9:5:5:7", "9:5:5:7", "9:5:5:7", "9:5:5:7", "9:5:5:7", "9:5:5:7"))
        val svc = buildSpiedRealService("com.linecorp.LGWKTW", emptyList(), volumeSigSequence = seq)

        // 首次讀取僅建立基準簽章，不應觸發誤擋
        assertFalse(svc.isVolumeRecentlyAdjusted())
        // 第 2 次簽章改變 (8 -> 9)，立即進入 3 秒音量調整保護期，封鎖點擊與滑動
        assertTrue(svc.isVolumeRecentlyAdjusted())
        assertFalse(svc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))
        assertEquals("VOLUME_ADJUSTING_GRACE", svc.lastGestureBlockReason)
        assertFalse(svc.performSwipe(540f, 1600f, 540f, 900f, 250L))

        // 超過 3000ms 後自動解除保護，恢復點擊
        val now = System.currentTimeMillis()
        assertFalse(svc.isVolumeRecentlyAdjusted(nowMs = now + 3_500L))
        svc.lastVolumeAdjustedAtMs = now - 3_500L
        assertTrue(svc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))
    }

    @Test
    fun test05_enginePausesCleanlyWhenVolumeBarOrGraceActive() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value

        val mockVolSvc = mockk<AutoAdAccessibilityService>(relaxed = true) {
            every { getForegroundPackageName() } returns "com.linecorp.LGWKTW"
            every { isDeviceLockedOrNonInteractive() } returns false
            every { hasActiveNotificationShadeOrTopBanner() } returns "VOLUME_BAR_OPEN"
        }
        svcFlow.value = mockVolSvc
        statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)

        try {
            engine.clearFullLogs()
            engine.executeSingleTick()
            coVerify(exactly = 0) { mockVolSvc.captureScreenBitmap() }
            coVerify(exactly = 0) { mockVolSvc.clickRect(any(), any(), any()) }
            assertTrue(engine.getFullLogsFormatted().contains("偵測到正在調整音量"))
            assertEquals("[安全] 音量調整暫停中", engine.uiStatus.value.overlaySafeDetail)
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }
}
