package com.linewalk.autoad.test.v115113

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import com.linewalk.autoad.tasks.LotteryTask
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

/**
 * v1.15.113 Robolectric 模擬驗證測試（針對抽抽樂 5張抽一次 載入超過 18s 遭取消並鎖定 15 分鐘退避冷卻）：
 * 1. AdCloserHandler 廣告載入等待延長至 22 ticks / 30 秒：18.5s 與 25s 不提早取消，達 30.5s 才取消；23s 載入完成切入廣告時正確設為 hasAdActuallyShown=true。
 * 2. 一般巡邏模式連續 2 次 30s 逾時改啟動 2 分鐘退避冷卻，且逾時日誌附帶 OCR 線索。
 * 3. 專刷抽抽樂／賓果＋抽抽樂模式不長鎖，僅啟動 20 秒短暫冷卻。
 * 4. 還原 01:00 截圖版面（999+ 票券、50抽/免費抽皆冷卻、5張抽1次亮橘色）時正確選中 5張抽一次。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_113SimulationTest {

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

    private fun getHandlerField(handler: AdCloserHandler, name: String): Any? {
        val field = AdCloserHandler::class.java.getDeclaredField(name).apply { isAccessible = true }
        return field.get(handler)
    }

    private fun getEngineHandler(engine: AutomationEngine): AdCloserHandler {
        val field = AutomationEngine::class.java.getDeclaredField("adCloserHandler").apply { isAccessible = true }
        return field.get(engine) as AdCloserHandler
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    @Test
    fun test01_adLoadingWaitsUpTo30SecondsBeforeCancelingAndAllowsLateAdStart() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
        val svc = createMockService("com.linecorp.LGWKTW")
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val loadingOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
            OcrItem("取消", Rect(460, 2380, 620, 2460))
        )

        try {
            // 1. 18.5s / 12 ticks：絕不提早取消
            handler.onEnterAdMode()
            setHandlerField(handler, "adLoadingTicks", 12)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 18_500L)
            val res18 = handler.processAdTick(svc, bmp, loadingOcr)
            assertTrue("18.5s 仍須維持 AdLoading: $res18", res18 is AdStepResult.AdLoading)

            // 2. 25s / 17 ticks：仍不提早取消
            setHandlerField(handler, "adLoadingTicks", 17)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 25_000L)
            val res25 = handler.processAdTick(svc, bmp, loadingOcr)
            assertTrue("25s 仍須維持 AdLoading: $res25", res25 is AdStepResult.AdLoading)
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }

            // 3. 30.5s：超過上限，執行取消並返回遊戲
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 30_500L)
            val res30 = handler.processAdTick(svc, bmp, loadingOcr)
            assertTrue("30.5s 應取消載入: $res30", res30 is AdStepResult.ReturnedToGame)
            assertEquals("廣告載入逾時已取消", (res30 as AdStepResult.ReturnedToGame).label)

            // 4. 第 23s 載入結束切入實際廣告：hasAdActuallyShown 必須為 true
            handler.onEnterAdMode()
            setHandlerField(handler, "wasAdLoading", true)
            setHandlerField(handler, "adLoadingTicks", 15)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 23_000L)
            handler.processAdTick(svc, bmp, listOf(OcrItem("Sponsored", Rect(80, 180, 260, 230))))
            assertEquals(true, getHandlerField(handler, "hasAdActuallyShown"))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_generalPatrolFiveDrawUses2MinCooldownAndLogsOcrSummary() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.clearFullLogs()
        val configField = AutomationEngine::class.java.getDeclaredField("config").apply { isAccessible = true }
        val origConfig = configField.get(engine)
        val config = AppConfig(ctx).apply {
            enableMoveGaugeTask = true
            enableLotteryTask = true
        }
        configField.set(engine, config)
        val svc = createMockService("com.linecorp.LGWKTW")
        val handler = getEngineHandler(engine)
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val loadingOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
            OcrItem("取消", Rect(460, 2380, 620, 2460))
        )

        try {
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)
            repeat(2) {
                engine.currentPhase = PatrolPhase.LOTTERY
                engine.isLotteryCompleted = false
                engine.lastLotteryDrawAction = "5張抽一次"
                handler.onEnterAdMode()
                setHandlerField(handler, "hasAdActuallyShown", false)
                setHandlerField(handler, "adLoadingTicks", 22)
                setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 30_500L)
                engine.handleAdWatching(svc, bmp, loadingOcr)
            }
            val now = System.currentTimeMillis()
            val remainMs = engine.fiveDrawTimeoutCooldownUntilMs - now
            assertTrue("一般模式冷卻應約 2 分鐘 (90s..130s)，實際=${remainMs}ms", remainMs in 90_000L..130_000L)
            val logs = engine.getFullLogsFormatted()
            assertTrue("逾時日誌應包含 OCR 線索", logs.contains("| OCR:") && logs.contains("載入中..."))
            assertTrue("應記錄啟動 2 分鐘退避冷卻", logs.contains("2 分鐘退避冷卻"))
        } finally {
            configField.set(engine, origConfig)
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_focusedLotteryModeUsesShort20sCooldownInsteadOfLongLock() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val configField = AutomationEngine::class.java.getDeclaredField("config").apply { isAccessible = true }
        val origConfig = configField.get(engine)
        val config = AppConfig(ctx).apply {
            enableStepBottleTask = false
            enableMoveGaugeTask = false
            enableIdleRewardTask = false
            enableGachaTask = false
            enableBingoTask = true
            enableLotteryTask = true
            enableDailyMissionTask = false
            enableFriendGiftTask = false
            enableReceiveGiftTask = false
        }
        configField.set(engine, config)
        val svc = createMockService("com.linecorp.LGWKTW")
        val handler = getEngineHandler(engine)
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val loadingOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
            OcrItem("取消", Rect(460, 2380, 620, 2460))
        )

        try {
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)
            repeat(2) {
                engine.currentPhase = PatrolPhase.LOTTERY
                engine.isLotteryCompleted = false
                engine.lastLotteryDrawAction = "5張抽一次"
                handler.onEnterAdMode()
                setHandlerField(handler, "hasAdActuallyShown", false)
                setHandlerField(handler, "adLoadingTicks", 22)
                setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 30_500L)
                engine.handleAdWatching(svc, bmp, loadingOcr)
            }
            val now = System.currentTimeMillis()
            val remainMs = engine.fiveDrawTimeoutCooldownUntilMs - now
            assertTrue("專刷模式冷卻應僅約 20 秒 (10s..25s)，實際=${remainMs}ms", remainMs in 10_000L..25_000L)
        } finally {
            configField.set(engine, origConfig)
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test04_screenshot0100LayoutSelectsFiveDrawWhenTicket999PlusAndOthersCooldown() = runTest(timeout = 30.seconds) {
        val sw = 1080
        val sh = 2640
        val orange = Color.rgb(255, 118, 22)
        val gray = Color.rgb(155, 148, 138)
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            // 右側橘色「5張 抽1次」按鈕 (x=54.9%..96.7%, y=41.5%..48.5%)
            for (y in 1096..1280) {
                for (x in 593..1044) {
                    setPixel(x, y, orange)
                }
            }
            // 下方灰底免費抽冷卻按鈕 (y=49.5%..55.0%)
            for (y in 1307..1452) {
                for (x in 588..1034) {
                    setPixel(x, y, gray)
                }
            }
        }

        val ocrItems = listOf(
            OcrItem("抽抽樂", Rect(430, 340, 650, 410)),
            OcrItem("999+", Rect(820, 500, 960, 550)),
            OcrItem("回復還需 00:25:00", Rect(160, 1220, 460, 1320)),
            OcrItem("5張", Rect(720, 1135, 860, 1190)),
            OcrItem("抽1次", Rect(720, 1195, 860, 1250)),
            OcrItem("回復還需 00:25:39", Rect(640, 1340, 980, 1410))
        )

        val task = LotteryTask()
        val chosen = task.findTargetDrawButton(bmp, ocrItems, TemplateMatcher())
        val fiveOnly = task.findFiveDrawOnly(bmp, ocrItems, TemplateMatcher())
        val disabled = TemplateMatcher().isPopupButtonDisabledGray(bmp, 1162, 790)
        val tickets = task.extractTicketCount(ocrItems, bmp, sh, sw)
        bmp.recycle()
        assertNotNull("999+ 票券且 50抽/免費抽冷卻時應選中 5張抽一次 (tickets=$tickets, disabled=$disabled, fiveOnly=$fiveOnly)", chosen)
        assertTrue("應回傳 5張抽一次，實際=${chosen?.first}", chosen?.first?.contains("5張") == true)
    }
}
