package com.linewalk.autoad.test.v115102

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AdCloserHandler
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.PatrolPhase
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.15.102 Robolectric 模擬驗證測試（針對 Flip 5 `v1.15.101` 83 輪實機長跑日誌之兩項精準優化）：
 * 1. `AdCloserHandler` 偵測 Meta / Google 多段式廣告進入 `"Ad 2 of 2"` 時自動延長 Watchdog 上限 15 秒 (`65s -> 80s`)，
 *    並清除第一段點擊歷史與黑名單狀態。
 * 2. `5張抽一次` 連續 2 次觸發 18 秒廣告載入逾時後立即啟動 15 分鐘退避冷卻，跨輪次有效避免白等 18 秒。
 * 3. 冷卻期間進入抽抽樂若僅有 `5張抽一次` 則直接關閉不空等，但仍正常允許優先點擊 `50張抽一次` 與 `免費抽`。
 * 4. 當 `5張抽一次` 實際成功進入中獎結果畫面時，立即重設連續逾時計數與冷卻。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_102SimulationTest {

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

    private fun getAdCloserHandler(engine: AutomationEngine): AdCloserHandler {
        val field = AutomationEngine::class.java.getDeclaredField("adCloserHandler").apply { isAccessible = true }
        return field.get(engine) as AdCloserHandler
    }

    private fun setHandlerField(handler: AdCloserHandler, name: String, value: Any?) {
        val field = AdCloserHandler::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(handler, value)
    }

    @Suppress("UNCHECKED_CAST")
    private fun getClickedHistory(handler: AdCloserHandler): MutableList<Point> {
        val field = AdCloserHandler::class.java.getDeclaredField("clickedHistory").apply { isAccessible = true }
        return field.get(handler) as MutableList<Point>
    }

    @Test
    fun test01_ad2Of2ExtendsWatchdogLimitAndClearsPod1ClickHistory() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val service = createMockService("com.facebook.katana")

        handler.onEnterAdMode()
        setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 48_000L)
        handler.recordAndClick(service, Rect(964, 172, 1004, 212), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        assertEquals(1, getClickedHistory(handler).size)
        assertEquals(65, handler.getEffectiveWatchdogLimitSec(65))

        val sw = 1080
        val sh = 2640
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val ad2Ocr = listOf(
            OcrItem("2026楓之谷時装周", Rect(320, 420, 760, 480)),
            OcrItem("Ad 2 of 2", Rect(100, 2400, 260, 2460))
        )

        handler.processAdTick(service, bmp, ad2Ocr)
        assertEquals("進入 Ad 2 of 2 應自動延長 Watchdog 上限 15 秒", 80, handler.getEffectiveWatchdogLimitSec(65))
        assertEquals("進入 Ad 2 of 2 應清空第一段點擊歷史", 0, getClickedHistory(handler).size)
    }

    @Test
    fun test02_fiveDrawConsecutiveLoadTimeoutsActivate15MinCooldown() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val service = createMockService("com.linecorp.LGWKTW")
        val handler = getAdCloserHandler(engine)
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val loadingOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
            OcrItem("取消", Rect(460, 2380, 620, 2460))
        )

        try {
            // 第 1 次 5張抽一次 逾時：累計計數=1，尚未啟動退避冷卻
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = false
            engine.lastLotteryDrawAction = "5張抽一次"
            handler.onEnterAdMode()
            setHandlerField(handler, "hasAdActuallyShown", false)
            setHandlerField(handler, "adLoadingTicks", 22)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 30_500L)
            engine.handleAdWatching(service, bmp, loadingOcr)

            assertEquals(1, engine.consecutiveFiveDrawLoadTimeouts)
            assertEquals(0L, engine.fiveDrawTimeoutCooldownUntilMs)
            assertTrue(engine.isLotteryCompleted)
            assertNull(engine.lastLotteryDrawAction)

            // 第 2 次 5張抽一次 逾時：連續 2 次，立即啟動 2 分鐘退避冷卻（v1.15.113 由 15 分鐘調整為 2 分鐘）
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = false
            engine.lastLotteryDrawAction = "5張抽一次"
            handler.onEnterAdMode()
            setHandlerField(handler, "hasAdActuallyShown", false)
            setHandlerField(handler, "adLoadingTicks", 22)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 30_500L)
            engine.handleAdWatching(service, bmp, loadingOcr)

            assertEquals(2, engine.consecutiveFiveDrawLoadTimeouts)
            assertTrue(
                "連續 2 次逾時應設定未來 2 分鐘冷卻時間",
                engine.fiveDrawTimeoutCooldownUntilMs > System.currentTimeMillis() + 90_000L
            )
            assertTrue(engine.isLotteryCompleted)
        } finally {
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_fiveDrawCooldownSkipsFiveDrawButStillAllowsFiftyAndFreeDraw() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val service = createMockService("com.linecorp.LGWKTW")
        val whiteBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            // 為「5張抽1次」填入飽和橘色、為「免費抽1次」填入飽和黃色，避免被誤判為反灰按鈕
            for (y in 1100..1240) {
                for (x in 600..940) {
                    setPixel(x, y, Color.rgb(255, 140, 20))
                }
            }
            for (y in 1360..1500) {
                for (x in 600..940) {
                    setPixel(x, y, Color.rgb(250, 205, 30))
                }
            }
        }
        try {
            // 3A. 冷卻期間僅有 5張抽一次 時：直接關閉抽抽樂，絕不點擊 5張抽一次
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = false
            engine.consecutiveFiveDrawLoadTimeouts = 2
            engine.fiveDrawTimeoutCooldownUntilMs = System.currentTimeMillis() + AutomationEngine.FIVE_DRAW_TIMEOUT_COOLDOWN_MS

            val onlyFiveDrawOcr = listOf(
                OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
                OcrItem("100", Rect(790, 480, 880, 530)),
                OcrItem("5張抽1次", Rect(620, 1120, 920, 1220)),
                OcrItem("回復還需 59:00", Rect(620, 1380, 920, 1460)),
                OcrItem("查看獎項", Rect(380, 1540, 700, 1600))
            )
            engine.handleInGameScan(service, whiteBmp, onlyFiveDrawOcr)
            assertTrue("冷卻期間遇 5張抽一次 應直接標記完成並關閉抽抽樂", engine.isLotteryCompleted)
            coVerify(exactly = 0) {
                service.clickRect(match { it.centerX() > 540 && it.centerY() in 1100..1240 }, any(), any())
            }

            // 3B. 冷卻期間若同時出現 免費抽：依然正常點擊免費抽
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = false
            val freeDrawOcr = listOf(
                OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
                OcrItem("100", Rect(790, 480, 880, 530)),
                OcrItem("5張抽1次", Rect(620, 1120, 920, 1220)),
                OcrItem("免費抽1次", Rect(620, 1380, 920, 1480))
            )
            engine.handleInGameScan(service, whiteBmp, freeDrawOcr)
            coVerify(atLeast = 1) {
                service.clickRect(match { it.centerX() > 540 && it.centerY() in 1350..1500 }, any(), any())
            }
            assertFalse(engine.isLotteryCompleted)
        } finally {
            engine.stop("測試清理")
        }
    }

    @Test
    fun test04_fiveDrawSuccessResetsConsecutiveTimeoutCounterAndCooldown() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val service = createMockService("com.linecorp.LGWKTW")
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        try {
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.consecutiveFiveDrawLoadTimeouts = 2
            engine.fiveDrawTimeoutCooldownUntilMs = System.currentTimeMillis() + 600_000L
            engine.lastLotteryDrawAction = "5張抽一次"

            val winResultOcr = listOf(
                OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
                OcrItem("100枚金幣中獎囉！", Rect(240, 720, 840, 810)),
                OcrItem("分享給好友", Rect(320, 1960, 760, 2040)),
                OcrItem("關閉", Rect(420, 2060, 660, 2130))
            )
            engine.handleInGameScan(service, bmp, winResultOcr)

            assertEquals(0, engine.consecutiveFiveDrawLoadTimeouts)
            assertEquals(0L, engine.fiveDrawTimeoutCooldownUntilMs)
            assertNull(engine.lastLotteryDrawAction)
        } finally {
            engine.stop("測試清理")
        }
    }
}
