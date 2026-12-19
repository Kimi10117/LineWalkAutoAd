package com.linewalk.autoad.test.v115107

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import com.linewalk.autoad.tasks.LotteryTask
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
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
 * v1.15.107 Robolectric 模擬驗證測試（針對 Flip 5 / S24FE v1.15.106 實機日誌與截圖）：
 * 1. Flip 5 截圖「無法讀取資料／將重新啟動應用程式。」（含缺字辨識）與 `FRIEND_GIFT` 開啟好友頁斷路器。
 * 2. S24FE 非 Meta/Coupang 廣告前段禁用純幾何 X（10s/14s 門檻）與跨廣告幾何誤觸 10 分鐘冷卻（杜絕連跳 momo 15 次）。
 * 3. 硬狀態列禁區預篩（`1080x2340` 封鎖 `(68,68)`、放行 `(78,105)`）與安全攔截不寫入點擊歷史／黑名單。
 * 4. `AD_WATCHING` 期間偵測抽抽樂中獎結果彈窗遮擋背景廣告（含缺字「請好友」與頂角「X」），立即點擊前景底部 `[關閉]`。
 * 5. 抽抽樂已完成關閉第 5 次嘗試不再點擊中央動態島禁區 `(540, 149)`。
 * 6. `handleRoundCompletion()` 正確歸零 `tabStagnationTicks` 與 `nonMainScreenIdleTicks`（杜絕每 5 輪誤觸 `[自癒]`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_107SimulationTest {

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

    private fun setEngineField(engine: AutomationEngine, name: String, value: Any?) {
        val field = AutomationEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(engine, value)
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    private fun paintGreenButton(bmp: Bitmap, rect: Rect) {
        val green = Color.rgb(6, 200, 86)
        for (y in rect.top until rect.bottom step 2) {
            for (x in rect.left until rect.right step 2) {
                bmp.setPixel(x, y, green)
            }
        }
    }

    @Test
    fun test01_dataLoadRestartErrorModalDetectedEvenWithPartialOcrAndFriendGiftCircuitBreakerBreaksLoop() = runTest(timeout = 30.seconds) {
        val ocr = OcrRecognizer()
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        paintGreenButton(bmp, Rect(160, 1730, 920, 1870))

        try {
            // 1. 標題缺字，但內文含「將重新啟動應用程式。」且有「關閉」按鈕
            val partialOcr = listOf(
                OcrItem("無去讀取資科", Rect(330, 770, 750, 840)),
                OcrItem("將重新啟動應用程式。", Rect(240, 1460, 840, 1540)),
                OcrItem("關閉", Rect(460, 1765, 620, 1835))
            )
            assertTrue("應辨識將重新啟動應用程式為系統／網路錯誤彈窗", ocr.isNetworkErrorDialog(partialOcr))
            val match = ocr.findAdLoadErrorCloseButton(bmp, partialOcr)
            assertNotNull("應命中錯誤彈窗底部 [關閉] 按鈕", match)
            assertTrue("關閉鈕應位於中下部 (cy>=1700)", match!!.second.centerY() >= 1700)

            // 2. FRIEND_GIFT 階段連續點擊底部【好友】達 8 次仍無法進入好友頁時應觸發斷路器推進
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val engine = AutomationEngine.getInstance(ctx)
            engine.stop("測試前置重設")
            engine.clearFullLogs()
            val configField = AutomationEngine::class.java.getDeclaredField("config").apply { isAccessible = true }
            val origConfig = configField.get(engine)
            val config = AppConfig(ctx).apply {
                enableMoveGaugeTask = false
                enableIdleRewardTask = false
                enableGachaTask = false
                enableStepBottleTask = false
                enableBingoTask = false
                enableLotteryTask = false
                enableDailyMissionTask = false
                enableFriendGiftTask = true
                enableReceiveGiftTask = true
            }
            configField.set(engine, config)
            val mockSvc = createMockService("com.linecorp.LGWKTW")
            val mainScreenOcr = listOf(
                OcrItem("首頁", Rect(60, 290, 200, 350)),
                OcrItem("步數", Rect(320, 290, 460, 350)),
                OcrItem("時間", Rect(580, 290, 720, 350)),
                OcrItem("遊戲", Rect(840, 290, 980, 350)),
                OcrItem("集點", Rect(60, 2380, 200, 2450)),
                OcrItem("好友", Rect(320, 2380, 460, 2450)),
                OcrItem("使用", Rect(580, 2380, 720, 2450)),
                OcrItem("精選", Rect(840, 2380, 980, 2450))
            )
            try {
                engine.currentPhase = PatrolPhase.FRIEND_GIFT
                engine.isFriendGiftCompleted = false
                engine.friendTabOpenAttempts = 0
                statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

                repeat(8) {
                    engine.handleInGameScan(mockSvc, bmp, mainScreenOcr)
                }

                assertTrue("達 8 次應標記好友送禮完成並推進階段", engine.isFriendGiftCompleted)
                assertEquals("應推進至 RECEIVE_GIFT 階段", PatrolPhase.RECEIVE_GIFT, engine.currentPhase)
                assertEquals(0, engine.friendTabOpenAttempts)
                verify(atLeast = 1) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
                assertTrue(engine.getFullLogsFormatted().contains("[斷路器] 連續點擊底部【好友】達 8 次"))
            } finally {
                configField.set(engine, origConfig)
                engine.stop("測試清理")
            }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_nonMetaGeoXWaitsUntil10sAndCrossAdGeoRedirectCoolsDown10Minutes() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val matcher = mockk<TemplateMatcher>(relaxed = true) {
                coEvery { detectCornerFastForwardSkip(any(), any(), any()) } returns null
                coEvery { detectCornerGrayCircleCloseX(any(), any()) } returns null
                coEvery { detectCornerGeometricX(any(), any(), any(), any()) } answers {
                    val blacklist = secondArg<(Int, Int) -> Boolean>()
                    if (blacklist(906, 170)) null else com.linewalk.autoad.vision.TemplateMatchResult(
                        score = 0.9f,
                        bounds = Rect(880, 145, 932, 195),
                        label = "右上角幾何X"
                    )
                }
            }
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), matcher, config)
            val svc = createMockService("com.linecorp.LGWKTW")
            setHandlerField(handler, "currentScreenWidth", 1080)
            setHandlerField(handler, "currentScreenHeight", 2340)

            // 1. 非 Meta/Coupang 廣告於 elapsed = 4s 播放保護期內不應執行純幾何 X
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 4_000L)
            val earlyRes = handler.processAdTick(svc, bmp, emptyList())
            assertFalse("elapsed=4s 播放保護期內非 Meta 廣告不應點擊右上角幾何X", earlyRes is AdStepResult.ClickedCloseOrSkip)

            // 2. 跨 2 支廣告於 (906, 170) 觸發 momo 跳轉後，第 3 支廣告在 elapsed=15s 應處於 10 分鐘跨廣告冷卻
            val geoRect = Rect(880, 145, 932, 195)
            handler.onEnterAdMode()
            handler.recordAndClick(svc, geoRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(906, 170), fromExternalApp = true)

            handler.onEnterAdMode() // 模擬下一支廣告進場（清空單支廣告黑名單）
            handler.recordAndClick(svc, geoRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(906, 170), fromExternalApp = true)

            handler.onEnterAdMode() // 第 3 支廣告
            assertTrue("跨 2 次外部跳轉後 elapsed=15s 應啟動冷卻", handler.isCrossAdGeoXCoolingDown(906, 170, elapsedSec = 15))
            assertFalse("超過 35s 應解除純幾何 X 冷卻", handler.isCrossAdGeoXCoolingDown(906, 170, elapsedSec = 35))

            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 15_000L)
            val thirdRes = handler.processAdTick(svc, bmp, emptyList())
            assertFalse("冷卻期間第 3 支廣告不應重複點擊 (906, 170) 純幾何X", thirdRes is AdStepResult.ClickedCloseOrSkip)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test03_hardStatusBarCeilingPreFiltersTopEdgeAndBlockedClickNeverBlacklists() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
        setHandlerField(handler, "currentScreenWidth", 1080)
        setHandlerField(handler, "currentScreenHeight", 2340)
        setHandlerField(handler, "isCurrentAdTopSponsored", true)

        // 1. S24FE 1080x2340 上 (68, 68 | 2.9%) 落在 hardCeiling (~78.2px) 上方，必須預先過濾；(78, 105) 放行
        assertTrue("左上角 (68, 68) 應遭硬狀態列禁區預先過濾", handler.isInvalidOrBlacklisted(68, 68))
        assertTrue("OCR 明確關閉判定亦應封鎖硬狀態列禁區 (68, 68)", handler.isInvalidOrBlacklistedForExplicitOcrClose(68, 68))
        assertFalse("Sponsored 左上角真實按鈕 (78, 105) 應正常放行", handler.isInvalidOrBlacklisted(78, 105))

        // 2. 底層安全閘門攔截手勢時 (gestureBlockCount 遞增且回傳 false)，不得計入黑名單或 closeClickCount
        var blockCount = 0
        val blockedSvc = mockk<AutoAdAccessibilityService>(relaxed = true) {
            every { gestureBlockCount } answers { blockCount }
            coEvery { clickRect(any(), any(), any()) } answers {
                blockCount++
                false
            }
        }
        handler.onEnterAdMode()
        val rect = Rect(50, 50, 86, 86)
        handler.recordAndClick(blockedSvc, rect, allowBlacklist = true, label = "OCR-角落[X]")
        handler.recordAndClick(blockedSvc, rect, allowBlacklist = true, label = "OCR-角落[X]")

        assertEquals("遭攔截手勢不得累加 closeClickCount", 0, getHandlerField(handler, "closeClickCount"))
        assertEquals("遭攔截手勢不得寫入 lastClickedPoint", null, getHandlerField(handler, "lastClickedPoint"))
        @Suppress("UNCHECKED_CAST")
        val blkPts = getHandlerField(handler, "blacklistedPoints") as List<Point>
        assertTrue("遭攔截手勢不得列入 blacklistedPoints", blkPts.isEmpty())
    }

    @Test
    fun test04_adWatchingDismissesOverlappingLotteryWinResultModalBeforeWatchdogTimeout() = runTest(timeout = 30.seconds) {
        val lotteryTask = LotteryTask()
        val overlapOcr = listOf(
            OcrItem("X", Rect(960, 220, 1015, 295)),
            OcrItem("請好友", Rect(460, 310, 610, 370)),
            OcrItem("BIG", Rect(480, 400, 600, 460)),
            OcrItem("100枚金幣中獎囉!", Rect(260, 720, 820, 800)),
            OcrItem("因x1 獲得", Rect(360, 1680, 720, 1750)),
            OcrItem("關閉", Rect(460, 1980, 620, 2060))
        )
        assertTrue("應辨識缺字「請好友」與頂角「X」背景廣告特徵", lotteryTask.hasBackgroundAdBehindLotteryResult(overlapOcr, 2640))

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

        try {
            val handler = AutomationEngine::class.java.getDeclaredField("adCloserHandler").apply { isAccessible = true }.get(engine) as AdCloserHandler
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 12_000L)
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.timeoutForceEscapeCount = 0
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)

            engine.handleAdWatching(mockSvc, bmp, overlapOcr)

            assertEquals("不應觸發 Watchdog 逾時強退", 0, engine.timeoutForceEscapeCount)
            assertEquals("應立即點擊前景中獎彈窗底部 [關閉]", 1, clickedRects.size)
            assertTrue("點擊座標應為底部 [關閉] (cy>=1900)，實際=${clickedRects[0].centerY()}", clickedRects[0].centerY() >= 1900)
            assertTrue(engine.getFullLogsFormatted().contains("中獎結果彈窗遮擋背景廣告"))
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test05_lotteryCloseAttempt5NoLongerTargetsDynamicIslandZone() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        val clickedRects = mutableListOf<Rect>()
        val slotRect = slot<Rect>()
        coEvery { mockSvc.clickRect(capture(slotRect), any(), any()) } answers {
            clickedRects.add(Rect(slotRect.captured))
            true
        }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val lotteryOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("5張抽一次", Rect(280, 2060, 800, 2180)),
            OcrItem("查看獎項", Rect(380, 1460, 700, 1520))
        )

        try {
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = true
            setEngineField(engine, "lotteryDialogCloseAttempts", 4)
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            engine.handleInGameScan(mockSvc, bmp, lotteryOcr)

            verify(atLeast = 1) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
            assertEquals(1, clickedRects.size)
            val cx = clickedRects[0].centerX()
            val cy = clickedRects[0].centerY()
            assertFalse("第 5 次關閉不得點擊中央動態島硬禁區 ($cx, $cy)", cx in 432..648 && cy < 200)
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test06_handleRoundCompletionResetsTabStagnationAndNonMainIdleTicks() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        try {
            engine.tabStagnationTicks = 12
            engine.nonMainScreenIdleTicks = 9
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            engine.handleRoundCompletion(createMockService())

            assertEquals("新輪次開始時應重設 tabStagnationTicks", 0, engine.tabStagnationTicks)
            assertEquals("新輪次開始時應重設 nonMainScreenIdleTicks", 0, engine.nonMainScreenIdleTicks)
        } finally {
            engine.stop("測試清理")
        }
    }
}
