package com.linewalk.autoad.test.v115110

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.engine.PatrolPhase
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.tasks.FriendGiftTask
import com.linewalk.autoad.tasks.ReceiveGiftTask
import com.linewalk.autoad.vision.OcrItem
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

/**
 * v1.15.110 Robolectric 模擬驗證測試（針對 Flip 5 v1.15.109 實機診斷日誌 log_v115109_20261229_012607.txt）：
 * 1. B5「巡邏起始於【好友】分頁」階梯式斷路器：第 4–6 次發送安全返回鍵（第 5 次加點右上角抽屜關閉備援），第 7 次歸零防 18 分鐘死鎖。
 * 2. friendGiftOpenDrawerTicks 第 3 次點擊右上角【禮物盒】後等待下一輪 B4 偵測抽屜，不在同 Tick 搶先結束輪次。
 * 3. 22:9 長螢幕開啟【禮物】抽屜時，頂部 y=18% 露出變暗的好友標題不會再誤否決 ReceiveGiftTask.isReceiveGiftDialogOpen()。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_110SimulationTest {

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
            every { isOwnMainActivityForeground() } returns false
            every { isDeviceLockedOrNonInteractive() } returns false
            every { hasActiveNotificationShadeOrTopBanner() } returns null
            every { getSafeRootNode() } returns null
            every { safeNavigateBack(any(), any(), any()) } returns true
            every { navigateBack() } returns true
            every { pressHome() } returns true
            every { openRecents() } returns false
            every { getLastBackActionTimeMs() } returns 0L
            every { bringAppToFront(any()) } returns true
            every { forceResetAppTaskToFront(any(), any()) } returns true
            every { lastBackRejectReason } returns ""
            every { lastGestureBlockReason } returns ""
            every { gestureBlockCount } returns 0
            coEvery { clickRect(any(), any(), any()) } returns true
            coEvery { performSwipe(any(), any(), any(), any(), any()) } returns true
        }
    }

    private fun setEngineField(engine: AutomationEngine, name: String, value: Any?) {
        val field = AutomationEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(engine, value)
    }

    private fun getEngineField(engine: AutomationEngine, name: String): Any? {
        val field = AutomationEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
        return field.get(engine)
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    @Test
    fun test01_friendsReturnMainCircuitBreakerTriggersSafeBackAndCloseFallbackInsteadOfInfiniteLoop() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.clearFullLogs()
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        val clickedRects = mutableListOf<Rect>()
        val slotRect = slot<Rect>()
        coEvery { mockSvc.clickRect(capture(slotRect), any(), any()) } answers {
            clickedRects.add(Rect(slotRect.captured))
            true
        }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val friendsOcr = listOf(
            OcrItem("好友排行榜", Rect(320, 440, 760, 510)),
            OcrItem("集點", Rect(60, 2440, 200, 2520)),
            OcrItem("好友", Rect(320, 2440, 460, 2520))
        )

        try {
            engine.currentPhase = PatrolPhase.MAIN_TABS
            engine.isFriendGiftCompleted = false
            engine.isReceiveGiftCompleted = false
            engine.friendsReturnMainAttempts = 0
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            // 第 1–3 次僅點擊底部【集點】
            repeat(3) { engine.handleInGameScan(mockSvc, bmp, friendsOcr) }
            verify(exactly = 0) { mockSvc.safeNavigateBack(any(), any(), any()) }
            assertEquals(3, engine.friendsReturnMainAttempts)

            // 第 4 次觸發安全返回鍵斷路器
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            verify(exactly = 1) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
            assertTrue(engine.getFullLogsFormatted().contains("[斷路器] 連續切換回底部【集點】達 4 次無效"))

            // 第 5 次除安全返回鍵外，額外點擊右上角抽屜關閉備援 (cy < sh * 0.35f)
            clickedRects.clear()
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            verify(exactly = 2) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
            assertTrue(
                "第 5 次應點擊右上角抽屜關閉備援 (cy<924)，實際=$clickedRects",
                clickedRects.any { it.centerY() < (2640 * 0.35f).toInt() && it.centerX() > 700 }
            )

            // 第 6 次再觸發安全返回鍵；第 7 次應歸零計數避免無限死鎖
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            assertEquals(6, engine.friendsReturnMainAttempts)
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            assertEquals("第 7 次脫困後應歸零 friendsReturnMainAttempts", 0, engine.friendsReturnMainAttempts)
            verify(exactly = 4) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test02_thirdGiftBoxClickWaitsForDrawerInsteadOfCompletingRoundImmediately() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val configField = AutomationEngine::class.java.getDeclaredField("config").apply { isAccessible = true }
        val origConfig = configField.get(engine)
        val config = AppConfig(ctx).apply {
            enableReceiveGiftTask = true
            enableFriendGiftTask = true
        }
        configField.set(engine, config)
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        val clickedRects = mutableListOf<Rect>()
        val slotRect = slot<Rect>()
        coEvery { mockSvc.clickRect(capture(slotRect), any(), any()) } answers {
            clickedRects.add(Rect(slotRect.captured))
            true
        }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val friendsOcr = listOf(
            OcrItem("好友排行榜", Rect(320, 440, 760, 510)),
            OcrItem("集點", Rect(60, 2440, 200, 2520)),
            OcrItem("好友", Rect(320, 2440, 460, 2520))
        )

        try {
            engine.currentPhase = PatrolPhase.RECEIVE_GIFT
            engine.isFriendGiftCompleted = true
            engine.isReceiveGiftCompleted = false
            setEngineField(engine, "friendGiftOpenDrawerTicks", 2)
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)
            val initialRound = engine.currentRound

            // 第 3 次點擊右上角【禮物盒】：必須保留等待，不在同 Tick 立刻結束輪次
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            assertEquals("第 3 次點擊後應遞增為 3", 3, getEngineField(engine, "friendGiftOpenDrawerTicks"))
            assertFalse("第 3 次點擊禮物盒當下不得立刻標記 isReceiveGiftCompleted=true", engine.isReceiveGiftCompleted)
            assertEquals("第 3 次點擊禮物盒當下不得提前進入下一輪", initialRound, engine.currentRound)
            assertEquals("當 Tick 應僅點擊 1 次禮物盒", 1, clickedRects.size)
            assertTrue("點擊目標應位於右上角禮物盒區域", clickedRects[0].centerY() < 400 && clickedRects[0].centerX() > 800)

            // 下一 Tick 若仍停留在好友頁（抽屜確實未開啟）：不再補點第 4 次禮物盒，直接點擊【集點】並完成輪次（handleRoundCompletion 會重置旗標並推進輪次）
            clickedRects.clear()
            engine.handleInGameScan(mockSvc, bmp, friendsOcr)
            assertEquals("等待一輪仍未開啟抽屜後應觸發 handleRoundCompletion 推進至下一輪", initialRound + 1, engine.currentRound)
            assertTrue(
                "結束輪次應點擊底部【集點】而非第 4 次禮物盒，實際=$clickedRects",
                clickedRects.any { it.centerY() > 2200 && it.centerX() < 350 }
            )
            assertTrue(clickedRects.none { it.centerY() < 400 && it.centerX() > 800 })
        } finally {
            configField.set(engine, origConfig)
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_receiveGiftDrawerDetectedOn22to9WhenDimmedFriendsHeaderPeeksAboveDrawer() = runTest(timeout = 30.seconds) {
        val receiveGiftTask = ReceiveGiftTask()
        val friendGiftTask = FriendGiftTask()
        val sh = 2640

        // 1. 22:9 長螢幕開啟禮物抽屜時，上緣 y=18.2% (480px) 透出變暗的「好友排行榜」「查看階層」
        val drawerOpenItems = listOf(
            OcrItem("好友排行榜", Rect(320, 450, 760, 510)),
            OcrItem("查看階層", Rect(720, 450, 960, 510)),
            OcrItem("禮物", Rect(460, 600, 620, 660)),
            OcrItem("領取", Rect(780, 1070, 920, 1130))
        )
        assertTrue(
            "22:9 抽屜上緣露出好友標題時仍應辨識為禮物抽屜開啟",
            receiveGiftTask.isReceiveGiftDialogOpen(drawerOpenItems, sh)
        )
        assertFalse(
            "禮物抽屜開啟時不應同時判為好友主頁",
            friendGiftTask.isFriendsPage(drawerOpenItems, sh, receiveGiftTask)
        )

        // 2. 中段 y=36.0% (950px) 出現「好友排行榜」代表抽屜未開啟，必須回傳 false
        val noDrawerItems = listOf(
            OcrItem("禮物", Rect(460, 600, 620, 660)),
            OcrItem("好友排行榜", Rect(320, 920, 760, 980))
        )
        assertFalse(
            "中段露出好友排行榜時不得誤判為禮物抽屜",
            receiveGiftTask.isReceiveGiftDialogOpen(noDrawerItems, sh)
        )
    }
}
