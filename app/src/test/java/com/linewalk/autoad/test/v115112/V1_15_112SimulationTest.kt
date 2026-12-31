package com.linewalk.autoad.test.v115112

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AdCloserHandler
import com.linewalk.autoad.engine.AdStepResult
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.engine.PatrolPhase
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.tasks.BingoTask
import com.linewalk.autoad.tasks.FriendGiftTask
import com.linewalk.autoad.tasks.LotteryTask
import com.linewalk.autoad.tasks.MissionTask
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

/**
 * v1.15.112 Robolectric 模擬驗證測試（針對 Flip 5 v1.15.111 實機診斷日誌 v115111_log1.txt）：
 * 1. 主畫面日常圖示擴寬 OCR (y=24%..66%) 與同列兄弟標籤對齊，且不誤中橫幅「完成任務」。
 * 2. 點擊主畫面圖示連續 2 次跳轉 Chrome 立即觸發斷路器推進下一階段，且 Step 0A 不誤切入 AD_WATCHING。
 * 3. 好友頁排除同列含廣告 CTA 文字之綠色色塊，且點擊後跳轉外部瀏覽器立即加入略過名單。
 * 4. Meta (com.facebook.katana) End Card 備援盲點精準命中右上角關閉熱區，超時安全返回鍵帶 forceEscapeAdPackage=true。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_112SimulationTest {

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

    private fun setHandlerField(handler: AdCloserHandler, name: String, value: Any?) {
        val field = AdCloserHandler::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(handler, value)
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
    fun test01_mainScreenIconsSupportShiftedRowAndSiblingAlignmentWithoutMatchingBannerMission() = runTest(timeout = 30.seconds) {
        val sw = 1080
        val sh = 2640
        val bingoTask = BingoTask()
        val lotteryTask = LotteryTask()
        val missionTask = MissionTask()

        // y = 52% ≈ 1372px，下方 y = 65% ≈ 1716px 放置橫幅干擾文案「完成任務即可獲得」
        val shiftedItems = listOf(
            OcrItem("賓果", Rect(90, 1340, 190, 1404)),
            OcrItem("抽抽樂", Rect(330, 1340, 470, 1404)),
            OcrItem("任務", Rect(880, 1340, 980, 1404)),
            OcrItem("完成任務即可獲得", Rect(780, 1680, 1040, 1750))
        )

        val bingoRect = bingoTask.getMainScreenBingoIconRect(sw, sh, shiftedItems)
        val lotteryRect = lotteryTask.getMainScreenLotteryIconRect(sw, sh, shiftedItems)
        val missionRect = missionTask.getMainScreenMissionIconRect(sw, sh, shiftedItems)

        assertTrue("賓果應命中下移列 y≈1372，實際=${bingoRect.centerY()}", bingoRect.centerY() in 1320..1420)
        assertTrue("抽抽樂應命中下移列 y≈1372，實際=${lotteryRect.centerY()}", lotteryRect.centerY() in 1320..1420)
        assertTrue("任務應命中短標籤 y≈1372 而非橫幅，實際=${missionRect.centerY()}", missionRect.centerY() in 1320..1420)

        // 移除「任務」短標籤，僅留兄弟標籤「賓果」於 y=52% + 橫幅「完成任務」於 y=65%
        val siblingOnlyItems = listOf(
            OcrItem("賓果", Rect(90, 1340, 190, 1404)),
            OcrItem("完成任務", Rect(800, 1680, 1000, 1740))
        )
        val alignedMissionRect = missionTask.getMainScreenMissionIconRect(sw, sh, siblingOnlyItems)
        assertTrue("任務應透過兄弟標籤賓果對齊至 y≈50% (1260..1380)，實際=${alignedMissionRect.centerY()}", alignedMissionRect.centerY() in 1260..1380)
        assertTrue("任務 X 應落於最右側欄位，實際=${alignedMissionRect.centerX()}", alignedMissionRect.centerX() > 800)
    }

    @Test
    fun test02_mainScreenIconExternalRedirectCircuitBreakerAdvancesPhaseWithoutEnteringAdWatching() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val configField = AutomationEngine::class.java.getDeclaredField("config").apply { isAccessible = true }
        val origConfig = configField.get(engine)
        val config = AppConfig(ctx).apply {
            enableBingoTask = true
            enableLotteryTask = true
        }
        configField.set(engine, config)
        val chromeSvc = createMockService("com.android.chrome")
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            engine.currentPhase = PatrolPhase.BINGO
            engine.isBingoCompleted = false
            engine.isLotteryCompleted = false
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            // 第 1 次：點擊主畫面【每日賓果】後 1 秒跳轉 Chrome -> Step 0A 應留於 IN_GAME_SCAN 並呼叫返回鍵
            engine.lastMainScreenIconPhase = PatrolPhase.BINGO
            engine.lastMainScreenIconClickMs = System.currentTimeMillis() - 1000L
            engine.mainScreenIconExternalRedirectCount = 0
            engine.handleInGameScan(chromeSvc, bmp, emptyList())

            assertEquals("第 1 次主畫面誤跳 Chrome 不得進入 AD_WATCHING", EngineState.IN_GAME_SCAN, engine.uiStatus.value.state)
            assertEquals(1, engine.mainScreenIconExternalRedirectCount)
            assertFalse("第 1 次跳轉尚未達斷路器門檻", engine.isBingoCompleted)
            verify(exactly = 1) { chromeSvc.safeNavigateBack(minIntervalMs = 400L) }

            // 第 2 次：再次點擊主畫面【每日賓果】跳轉 Chrome -> 立即觸發斷路器推進至 LOTTERY
            engine.lastMainScreenIconPhase = PatrolPhase.BINGO
            engine.lastMainScreenIconClickMs = System.currentTimeMillis() - 1000L
            engine.handleInGameScan(chromeSvc, bmp, emptyList())

            assertEquals("第 2 次主畫面誤跳 Chrome 仍不得進入 AD_WATCHING", EngineState.IN_GAME_SCAN, engine.uiStatus.value.state)
            assertTrue("連續 2 次跳轉後應標記 isBingoCompleted=true", engine.isBingoCompleted)
            assertEquals("應強制推進至下一階段 LOTTERY", PatrolPhase.LOTTERY, engine.currentPhase)
            assertEquals("斷路器觸發後應歸零計數", 0, engine.mainScreenIconExternalRedirectCount)
            verify(exactly = 2) { chromeSvc.safeNavigateBack(minIntervalMs = 400L) }
        } finally {
            configField.set(engine, origConfig)
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_friendGiftSkipsAdBannerGreenClusterAndImmediatelySkipsRedirectingButton() = runTest(timeout = 30.seconds) {
        val sw = 1080
        val sh = 2640
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val canvas = Canvas(bmp)
        val greenPaint = Paint().apply { color = Color.rgb(6, 199, 85) }
        // 兩個亮綠按鈕色塊：上列為橫幅廣告 (y≈1281)，下列為真實好友禮物鈕 (y≈1790)
        canvas.drawRect(850f, 1245f, 970f, 1317f, greenPaint)
        canvas.drawRect(850f, 1754f, 970f, 1826f, greenPaint)

        val ocrItems = listOf(
            OcrItem("瞭解詳情", Rect(160, 1250, 420, 1310)),
            OcrItem("禮物", Rect(860, 1835, 960, 1880))
        )
        val task = FriendGiftTask()
        val chosen = task.findNextGiftButton(bmp, ocrItems)
        assertNotNull("應找到下列真實好友禮物按鈕", chosen)
        assertTrue("應跳過同列含「瞭解詳情」的橫幅綠色色塊，改選 y≈1790，實際=${chosen?.centerY()}", (chosen?.centerY() ?: 0) in 1740..1840)

        // 模擬點擊綠色按鈕 (909, 1281) 後 2 秒跳轉 Chrome -> handleExternalAppGuard 立即略過
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val chromeSvc = createMockService("com.android.chrome")
        try {
            engine.currentPhase = PatrolPhase.FRIEND_GIFT
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)
            setEngineField(engine, "pendingGiftButtonClickPoint", Point(909, 1281))
            setEngineField(engine, "lastFriendGiftBtnClickMs", System.currentTimeMillis() - 2000L)

            engine.handleExternalAppGuard(chromeSvc, "com.android.chrome")
            val engineFriendGiftTask = getEngineField(engine, "friendGiftTask") as FriendGiftTask
            assertTrue(
                "點擊後跳轉 Chrome 的座標 (909, 1281) 應立即加入略過名單",
                engineFriendGiftTask.isAlreadyGiftedOrSkipped(909, 1281, sh)
            )
            assertEquals("略過後應清空 pendingGiftButtonClickPoint", null, getEngineField(engine, "pendingGiftButtonClickPoint"))
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test04_metaFacebookEndCardFallbackHitsExactCornerAndTimeoutBackForcesEscape() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val matcher = mockk<TemplateMatcher>(relaxed = true) {
                coEvery { detectCornerFastForwardSkip(any(), any(), any()) } returns null
                coEvery { detectCornerGrayCircleCloseX(any(), any()) } returns null
                coEvery { detectCornerGeometricX(any(), any(), any(), any()) } returns null
            }
            val inspector = mockk<NodeInspector>(relaxed = true) {
                every { findAdCloseNode(any(), any(), any(), any(), any()) } returns null
            }
            val handler = AdCloserHandler(OcrRecognizer(), inspector, matcher, config)
            val fbSvc = createMockService("com.facebook.katana")

            val ocrItems = listOf(
                OcrItem("三", Rect(960, 174, 998, 214)),
                OcrItem("DONT MISS OUT!", Rect(300, 840, 760, 910))
            )

            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 60_000L)
            setHandlerField(handler, "lastFallbackCornerTimeMs", 0L)
            setHandlerField(handler, "lastBackActionTimeMs", System.currentTimeMillis())

            val fallbackRes = handler.processAdTick(fbSvc, bmp, ocrItems)
            assertTrue("Meta End Card 應優先點擊 Meta右上角關閉熱區: $fallbackRes", fallbackRes is AdStepResult.WatchdogBackTriggered)
            assertEquals("備援盲點[Meta右上角關閉熱區]", (fallbackRes as AdStepResult.WatchdogBackTriggered).actionLabel)
            verify(exactly = 0) { fbSvc.safeNavigateBack(any(), any(), any()) }

            // 下一 Tick 處於盲點冷卻內、返回冷卻已過 -> 超時安全返回鍵必須帶 forceEscapeAdPackage = true
            setHandlerField(handler, "lastBackActionTimeMs", 0L)
            val backRes = handler.processAdTick(fbSvc, bmp, ocrItems)
            assertTrue("應觸發超時安全返回鍵: $backRes", backRes is AdStepResult.WatchdogBackTriggered)
            assertEquals("超時安全返回鍵", (backRes as AdStepResult.WatchdogBackTriggered).actionLabel)
            verify(exactly = 1) { fbSvc.safeNavigateBack(minIntervalMs = any(), allowInGame = true, forceEscapeAdPackage = true) }
        } finally {
            bmp.recycle()
        }
    }
}
