package com.linewalk.autoad.test.v11598

import android.content.Context
import android.content.Intent
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.ui.FloatingOverlayService
import com.linewalk.autoad.ui.MainActivity
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * v1.15.98 Robolectric 模擬驗證測試（針對 SM-F731N 實機 v1.15.97 日誌 `v11597_20261202_170954` 之根因修正）：
 * 1. `FloatingOverlayService` 與 `MainActivity` 於巡邏運行中且非鎖屏待機狀態時動態掛載 `FLAG_KEEP_SCREEN_ON` 防止 10 分鐘休眠鎖屏，
 *    於停止巡邏或鎖屏待機時立即卸除。
 * 2. 巡邏運行期間 `IN_GAME_SCAN` / 其他狀態發生自動返回意外退回《散步趣助手》時，5 秒內無須等待立即自動拉回《LINE 散步趣》。
 * 3. 遊戲異常退出或任務堆疊暴露導致無人操作停留《散步趣助手》頁滿 15 秒時自動拉回；使用者主動開啟或互動則享有 60 秒設定保護寬限期。
 * 4. 60 秒內最多自動拉回 3 次防止死循環，且《LINE 散步趣》穩定前景滿 10 秒後自動重設計數器。
 * 5. `onMainActivityResumedWhileRunning` 記錄狀態、階段與時間間隔診斷欄位；通知欄點擊 intent 帶入 `EXTRA_USER_OPENED_SETTINGS`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_98SimulationTest {

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        } catch (_: Throwable) {
        }
    }

    private fun createMockService(fgPkg: String = "com.linecorp.LGWKTW"): AutoAdAccessibilityService {
        return mockk(relaxed = true) {
            every { getForegroundPackageName() } returns fgPkg
            every { isDeviceLockedOrNonInteractive() } returns false
            every { getSafeRootNode() } returns null
            every { safeNavigateBack(any(), any(), any()) } returns true
            every { navigateBack() } returns true
            every { pressHome() } returns true
            every { openRecents() } returns false
            every { getLastBackActionTimeMs() } returns 0L
            every { bringAppToFront(any()) } returns true
            every { forceResetAppTaskToFront(any(), any()) } returns true
            every { lastBackRejectReason } returns ""
            coEvery { clickRect(any(), any(), any()) } returns true
            coEvery { performSwipe(any(), any(), any(), any(), any()) } returns true
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    @Suppress("UNCHECKED_CAST")
    private fun serviceFlow(): MutableStateFlow<AutoAdAccessibilityService?> {
        val field = AutoAdAccessibilityService::class.java.getDeclaredField("_instance").apply { isAccessible = true }
        return field.get(null) as MutableStateFlow<AutoAdAccessibilityService?>
    }

    @Test
    fun test01_keepScreenOnFlagTracksPatrolAndLockscreenStandby() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        val statusFlow = statusFlowOf(engine)
        val origStatus = statusFlow.value

        // 1. 檢查 FloatingOverlayService.shouldKeepScreenOn 純函式邏輯
        assertFalse(
            "未運行時不可鎖定常亮",
            FloatingOverlayService.shouldKeepScreenOn(EngineUiStatus(isRunning = false, state = EngineState.IDLE))
        )
        assertTrue(
            "正常巡邏運行中應開啟常亮",
            FloatingOverlayService.shouldKeepScreenOn(EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN))
        )
        assertTrue(
            "廣告監控運行中應開啟常亮",
            FloatingOverlayService.shouldKeepScreenOn(EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING))
        )
        assertTrue(
            "設定保護暫停期間仍應維持常亮以防未察覺鎖屏",
            FloatingOverlayService.shouldKeepScreenOn(
                EngineUiStatus(
                    isRunning = true,
                    state = EngineState.IN_GAME_SCAN,
                    statusDetail = "[等待] 位於助手主畫面，已暫停點擊保護設定...",
                    overlaySafeDetail = "[等待] 保護設定暫停中"
                )
            )
        )
        assertFalse(
            "螢幕鎖定/AOD 待機狀態時必須釋放常亮",
            FloatingOverlayService.shouldKeepScreenOn(
                EngineUiStatus(
                    isRunning = true,
                    state = EngineState.IN_GAME_SCAN,
                    statusDetail = "[待機] 螢幕鎖定/AOD 待機中，暫停操作...",
                    overlaySafeDetail = "[待機] 螢幕鎖定暫停中"
                )
            )
        )

        // 2. 檢查 FloatingOverlayService.syncKeepScreenOnFlag 旗標切換
        val serviceController = Robolectric.buildService(FloatingOverlayService::class.java).create()
        val overlaySvc = serviceController.get()
        val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val lp = overlaySvc.layoutParams!!
            assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            overlaySvc.syncKeepScreenOnFlag(true)
            assertTrue(
                "syncKeepScreenOnFlag(true) 應設定 FLAG_KEEP_SCREEN_ON",
                (lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            )

            overlaySvc.syncKeepScreenOnFlag(false)
            assertEquals(
                "syncKeepScreenOnFlag(false) 應清除 FLAG_KEEP_SCREEN_ON",
                0,
                lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )

            // 3. 檢查 MainActivity 視窗旗標隨 EngineUiStatus 動態切換
            val activity = activityController.get()
            statusFlow.value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN, statusDetail = "巡邏中")
            Shadows.shadowOf(activity.mainLooper).idle()
            assertTrue(
                "MainActivity 於運行中應包含 FLAG_KEEP_SCREEN_ON",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            )

            statusFlow.value = EngineUiStatus(
                isRunning = true,
                state = EngineState.IN_GAME_SCAN,
                statusDetail = "[待機] 螢幕鎖定/AOD 待機中，暫停操作...",
                overlaySafeDetail = "[待機] 螢幕鎖定暫停中"
            )
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(
                "MainActivity 於鎖屏待機時應清除 FLAG_KEEP_SCREEN_ON",
                0,
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )

            statusFlow.value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING, statusDetail = "廣告中")
            Shadows.shadowOf(activity.mainLooper).idle()
            assertTrue(
                "從鎖屏待機恢復後應重新設定 FLAG_KEEP_SCREEN_ON",
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            )

            statusFlow.value = EngineUiStatus(isRunning = false, state = EngineState.IDLE, statusDetail = "待命")
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(
                "停止巡邏後應清除 FLAG_KEEP_SCREEN_ON",
                0,
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        } finally {
            statusFlow.value = origStatus
            MainActivity.isForegroundVisible = false
            activityController.destroy()
            serviceController.destroy()
        }
    }

    @Test
    fun test02_autoBackFastRecoveryWorksInInGameScanAndOtherStates() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.resetClickCircuitBreaker()
        val svcFlow = serviceFlow()
        val statusFlow = statusFlowOf(engine)
        val origSvc = svcFlow.value

        try {
            engine.clearFullLogs()
            engine.selfFgAutoRecoverTotalCount = 0
            val mockSvc = createMockService(ctx.packageName)
            every { mockSvc.getLastBackActionTimeMs() } returns (System.currentTimeMillis() - 1_200L)
            svcFlow.value = mockSvc
            engine.transitionTo(EngineState.IN_GAME_SCAN, "巡邏中...", "[巡邏] 掃描中...")
            statusFlow.value = statusFlow.value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)

            engine.executeSingleTick()

            verify(exactly = 1) { mockSvc.bringAppToFront(any()) }
            assertEquals(1, engine.selfFgAutoRecoverTotalCount)
            assertEquals(0L, engine.selfFgEnteredAtMs)
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_unattendedCrashRecoveryAfter15sAndUserInteractionGrace60s() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.resetClickCircuitBreaker()
        val svcFlow = serviceFlow()
        val statusFlow = statusFlowOf(engine)
        val origSvc = svcFlow.value

        try {
            engine.clearFullLogs()
            engine.selfFgAutoRecoverTotalCount = 0
            val mockSvc = createMockService(ctx.packageName)
            every { mockSvc.getLastBackActionTimeMs() } returns 0L
            svcFlow.value = mockSvc
            engine.transitionTo(EngineState.IN_GAME_SCAN, "巡邏中...", "[巡邏] 掃描中...")
            statusFlow.value = statusFlow.value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)

            // 1. t = 0 剛落入設定主畫面時不立即拉回（等待 15 秒確認無人操作）
            engine.executeSingleTick()
            verify(exactly = 0) { mockSvc.bringAppToFront(any()) }
            assertTrue("selfFgEnteredAtMs 應已記錄進入時間", engine.selfFgEnteredAtMs > 0L)

            // 2. t = 16s 無任何使用者互動 -> 自動拉回《LINE 散步趣》
            engine.selfFgEnteredAtMs = System.currentTimeMillis() - 16_000L
            engine.executeSingleTick()
            verify(exactly = 1) { mockSvc.bringAppToFront(any()) }
            assertEquals(1, engine.selfFgAutoRecoverTotalCount)

            // 3. 使用者 10 秒前有操作互動 -> 即使停留 20 秒仍尊重使用者，絕不拉回
            engine.lastUserSettingsInteractionMs = System.currentTimeMillis() - 10_000L
            engine.selfFgEnteredAtMs = System.currentTimeMillis() - 20_000L
            engine.executeSingleTick()
            verify(exactly = 1) { mockSvc.bringAppToFront(any()) }

            // 4. 使用者已超過 60 秒無任何互動（65 秒前開啟/互動）-> 逾時自動恢復巡邏
            engine.lastUserOpenedSettingsMs = System.currentTimeMillis() - 65_000L
            engine.lastUserSettingsInteractionMs = System.currentTimeMillis() - 65_000L
            engine.selfFgEnteredAtMs = System.currentTimeMillis() - 65_000L
            engine.executeSingleTick()
            verify(exactly = 2) { mockSvc.bringAppToFront(any()) }
            assertEquals(2, engine.selfFgAutoRecoverTotalCount)
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test04_selfFgRecoveryCircuitBreakerAndStableGameReset() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.resetClickCircuitBreaker()
        val svcFlow = serviceFlow()
        val statusFlow = statusFlowOf(engine)
        val origSvc = svcFlow.value

        try {
            engine.clearFullLogs()
            engine.selfFgAutoRecoverTotalCount = 0
            val selfSvc = createMockService(ctx.packageName)
            every { selfSvc.getLastBackActionTimeMs() } returns 0L
            svcFlow.value = selfSvc
            engine.transitionTo(EngineState.IN_GAME_SCAN, "巡邏中...", "[巡邏] 掃描中...")
            statusFlow.value = statusFlow.value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)

            // 60 秒內前 3 次無人逾時皆允許自動拉回
            repeat(3) { idx ->
                engine.selfFgEnteredAtMs = System.currentTimeMillis() - 16_000L
                engine.executeSingleTick()
                assertEquals(idx + 1, engine.selfFgAutoRecoverCount)
            }
            verify(exactly = 3) { selfSvc.bringAppToFront(any()) }

            // 第 4 次觸及斷路器上限 -> 停止拉回並寫入冷卻日誌
            engine.selfFgEnteredAtMs = System.currentTimeMillis() - 16_000L
            engine.executeSingleTick()
            verify(exactly = 3) { selfSvc.bringAppToFront(any()) }
            assertTrue(
                "應記錄斷路器安全冷卻日誌",
                engine.getFullLogsFormatted().contains("進入安全冷卻暫停以防迴圈")
            )

            // 遊戲穩定回到前景滿 10 秒 -> 重置計數器為 0
            val gameSvc = createMockService("com.linecorp.LGWKTW")
            coEvery { gameSvc.captureScreenBitmap() } returns null
            svcFlow.value = gameSvc
            engine.selfFgLastRecoverTimeMs = System.currentTimeMillis() - 12_000L
            engine.executeSingleTick()
            assertEquals("遊戲穩定前景 10 秒後應重設拉回計數器", 0, engine.selfFgAutoRecoverCount)
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test05_onMainActivityResumedEnrichedDiagnosticLogAndNotificationIntent() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.resetClickCircuitBreaker()
        val svcFlow = serviceFlow()
        val statusFlow = statusFlowOf(engine)
        val origSvc = svcFlow.value
        val origStatus = statusFlow.value

        val intent = Intent(ctx, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_USER_OPENED_SETTINGS, true)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent)
        try {
            engine.clearFullLogs()
            val mockSvc = createMockService("com.linecorp.LGWKTW")
            every { mockSvc.getLastBackActionTimeMs() } returns (System.currentTimeMillis() - 800L)
            svcFlow.value = mockSvc
            statusFlow.value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN, statusDetail = "巡邏中")

            controller.setup()
            assertTrue("通知欄 intent 啟動時應標記 lastUserOpenedSettingsMs", engine.lastUserOpenedSettingsMs > 0L)

            val fullLogs = engine.getFullLogsFormatted()
            assertTrue("日誌應包含 state=IN_GAME_SCAN", fullLogs.contains("state=IN_GAME_SCAN"))
            assertTrue("日誌應包含 phase=", fullLogs.contains("phase="))
            assertTrue("日誌應包含 距自動返回=", fullLogs.contains("距自動返回="))
            assertTrue("日誌應包含 距遊戲前景=", fullLogs.contains("距遊戲前景="))
            assertTrue("日誌應包含 主動開啟=true", fullLogs.contains("主動開啟=true"))
        } finally {
            svcFlow.value = origSvc
            statusFlow.value = origStatus
            MainActivity.isForegroundVisible = false
            controller.destroy()
            engine.stop("測試清理")
        }
    }
}
