package com.linewalk.autoad.test.v115108

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.engine.AdCloserHandler
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.engine.PatrolPhase
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/**
 * v1.15.108 Robolectric 模擬驗證測試（針對 Flip 5 v1.15.107 兩份實機診斷日誌）：
 * 1. 廣告載入中畫面含「請嘗試重新啟動應用程式」提示文案時，不得被誤判為系統／網路錯誤彈窗。
 * 2. 抽抽樂正常中獎結果彈窗（無背景廣告）在 AD_WATCHING 不得被 Step 0B 直接關閉，應平順切回 IN_GAME_SCAN 領取 x1 獲得。
 * 3. LINE 宣傳廣告關閉 (X) 幾何搜尋 ROI 收斂至右上角 (x=84%..98.5%, y<=14%)，忽略內側 (847, 403) 假交叉。
 * 4. 賓果與任務視窗第 5 次關閉不再點擊中央動態島硬禁區 (540, 149)，改先派發安全返回鍵並維持右上角尋跡。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_108SimulationTest {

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

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    private fun paintGreenArea(bmp: Bitmap, rect: Rect) {
        val green = Color.rgb(6, 200, 86)
        for (y in rect.top until rect.bottom step 2) {
            for (x in rect.left until rect.right step 2) {
                bmp.setPixel(x, y, green)
            }
        }
    }

    private fun drawPixelCircleX(
        bmp: Bitmap,
        cx: Int,
        cy: Int,
        radius: Int,
        armHalfLen: Int,
        halfStroke: Int,
        circleColor: Int,
        xStrokeColor: Int
    ) {
        val rSq = radius * radius
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= rSq) {
                    val px = cx + dx
                    val py = cy + dy
                    if (px in 0 until bmp.width && py in 0 until bmp.height) {
                        bmp.setPixel(px, py, circleColor)
                    }
                }
            }
        }
        for (d in -armHalfLen..armHalfLen) {
            for (t in -halfStroke..halfStroke) {
                val p1x = cx + d + t
                val p1y = cy + d
                val p2x = cx + d + t
                val p2y = cy - d
                if (p1x in 0 until bmp.width && p1y in 0 until bmp.height) {
                    bmp.setPixel(p1x, p1y, xStrokeColor)
                }
                if (p2x in 0 until bmp.width && p2y in 0 until bmp.height) {
                    bmp.setPixel(p2x, p2y, xStrokeColor)
                }
            }
        }
    }

    @Test
    fun test01_adLoadingScreenWithRestartHintOverBingoNotMisclassifiedAsErrorDialog() = runTest(timeout = 30.seconds) {
        val ocr = OcrRecognizer()
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(60, 60, 60)) }
        paintGreenArea(bmp, Rect(180, 1650, 900, 1800))

        try {
            // 1. 正常「廣告載入中」覆蓋層（疊加在賓果背景上，內含「請嘗試重新啟動應用程式」）
            val loadingItems = listOf(
                OcrItem("每日賓果", Rect(400, 280, 680, 350)),
                OcrItem("載入中...", Rect(420, 1280, 660, 1340)),
                OcrItem("若廣告載入時間過長，請嘗試重新啟動應用程式。", Rect(120, 1980, 960, 2050)),
                OcrItem("若仍無法獲得解決，請稍後再試。", Rect(180, 2060, 900, 2130)),
                OcrItem("取消", Rect(480, 2320, 600, 2390))
            )
            assertTrue("應辨識為廣告載入中畫面", ocr.isAdLoadingScreen(loadingItems, bmp))
            assertFalse("廣告載入中不得誤判為網路／系統錯誤彈窗", ocr.isNetworkErrorDialog(loadingItems))
            assertNull("廣告載入中不得回傳錯誤彈窗關閉鈕", ocr.findAdLoadErrorCloseButton(bmp, loadingItems))

            // 2. 真正的「無法讀取資料／將重新啟動應用程式。」錯誤彈窗仍必須正確偵測
            val realErrorItems = listOf(
                OcrItem("無法讀取資料", Rect(330, 770, 750, 840)),
                OcrItem("將重新啟動應用程式。", Rect(240, 1460, 840, 1540)),
                OcrItem("關閉", Rect(460, 1700, 620, 1770))
            )
            assertTrue("真實錯誤彈窗仍應辨識為系統／網路錯誤", ocr.isNetworkErrorDialog(realErrorItems))
            val match = ocr.findAdLoadErrorCloseButton(bmp, realErrorItems)
            assertNotNull("真實錯誤彈窗仍應命中底部 [關閉] 按鈕", match)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_normalLotteryWinResultInAdWatchingNotHijackedByStep0BAndReturnsToGameForX1Reward() = runTest(timeout = 30.seconds) {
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
        paintGreenArea(bmp, Rect(240, 1660, 840, 1800))

        try {
            val handler = AutomationEngine::class.java.getDeclaredField("adCloserHandler").apply { isAccessible = true }.get(engine) as AdCloserHandler

            // 情境 A：正常抽抽樂中獎結果彈窗（無背景廣告）
            val normalWinOcr = listOf(
                OcrItem("BIG 8獎", Rect(400, 420, 680, 490)),
                OcrItem("100枚金幣中獎囉!", Rect(260, 720, 820, 800)),
                OcrItem("x1 獲得", Rect(360, 1690, 720, 1760)),
                OcrItem("分享給好友", Rect(390, 1850, 690, 1910)),
                OcrItem("關閉", Rect(460, 1980, 620, 2060))
            )
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 16_000L)
            engine.currentPhase = PatrolPhase.LOTTERY
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)

            engine.handleAdWatching(mockSvc, bmp, normalWinOcr)

            assertFalse(
                "正常中獎結果彈窗不得觸發 Step 0B 遮擋背景廣告關閉",
                engine.getFullLogsFormatted().contains("中獎結果彈窗遮擋背景廣告")
            )
            assertTrue("正常中獎結果彈窗應不直接被 Step 0B 點關閉", clickedRects.isEmpty())
            assertEquals("應平順切回 IN_GAME_SCAN 交由 handleLotteryDialog 處理 x1 獲得", EngineState.IN_GAME_SCAN, statusFlowOf(engine).value.state)

            // 情境 B：確實存在背景廣告文字（「請好友」位於頂部）時，Step 0B 仍應優先點擊前景底部 [關閉]
            engine.clearFullLogs()
            clickedRects.clear()
            val overlapWinOcr = listOf(
                OcrItem("請好友", Rect(460, 310, 610, 370)),
                OcrItem("BIG", Rect(480, 400, 600, 460)),
                OcrItem("100枚金幣中獎囉!", Rect(260, 720, 820, 800)),
                OcrItem("x1 獲得", Rect(360, 1690, 720, 1760)),
                OcrItem("關閉", Rect(460, 1980, 620, 2060))
            )
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 16_000L)
            engine.currentPhase = PatrolPhase.LOTTERY
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)

            engine.handleAdWatching(mockSvc, bmp, overlapWinOcr)

            assertEquals("有背景廣告時 Step 0B 應點擊前景底部 [關閉]", 1, clickedRects.size)
            assertTrue("點擊座標應為底部 [關閉] (cy>=1900)", clickedRects[0].centerY() >= 1900)
            assertTrue(engine.getFullLogsFormatted().contains("中獎結果彈窗遮擋背景廣告"))
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_linePromoCloseButtonRoiIgnoresInnerArtworkAndTracksTopRightX() = runTest(timeout = 30.seconds) {
        val ocr = OcrRecognizer()
        val bmpFakeOnly = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(248, 248, 248))
        }
        val bmpBoth = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(248, 248, 248))
        }

        try {
            // 僅於內側 (847, 403) 繪製假幾何交叉：必須被排除並回落右上角安全座標
            drawPixelCircleX(bmpFakeOnly, 847, 403, 30, 17, 3, Color.rgb(55, 55, 55), Color.WHITE)
            val fallbackRect = ocr.findLineInHousePromoCloseButton(bmpFakeOnly, 1080, 2640)
            assertFalse(
                "不得命中內側假交叉 (847, 403)，實際=(${fallbackRect.centerX()},${fallbackRect.centerY()})",
                abs(fallbackRect.centerX() - 847) <= 30 && abs(fallbackRect.centerY() - 403) <= 30
            )
            assertTrue("回落座標應位於右上角安全區", fallbackRect.centerX() >= 900 && fallbackRect.centerY() <= 360)

            // 同時存在內側假交叉 (847, 403) 與右上角真 X (993, 243)：必須精準命中右上角真 X
            drawPixelCircleX(bmpBoth, 847, 403, 30, 17, 3, Color.rgb(55, 55, 55), Color.WHITE)
            drawPixelCircleX(bmpBoth, 993, 243, 30, 17, 3, Color.rgb(55, 55, 55), Color.WHITE)
            val realRect = ocr.findLineInHousePromoCloseButton(bmpBoth, 1080, 2640)
            assertTrue(
                "應命中右上角真 X (993, 243)，實際=(${realRect.centerX()},${realRect.centerY()})",
                abs(realRect.centerX() - 993) <= 12 && abs(realRect.centerY() - 243) <= 12
            )
        } finally {
            bmpFakeOnly.recycle()
            bmpBoth.recycle()
        }
    }

    @Test
    fun test04_bingoAndMissionDialogCloseAttempt5AvoidDynamicIslandZone() = runTest(timeout = 30.seconds) {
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

        try {
            // 1. 每日賓果第 5 次關閉
            val bingoOcr = listOf(
                OcrItem("每日賓果", Rect(400, 320, 680, 390)),
                OcrItem("1BINGO", Rect(200, 1600, 360, 1660))
            )
            engine.currentPhase = PatrolPhase.BINGO
            engine.isBingoCompleted = true
            setEngineField(engine, "bingoDialogCloseAttempts", 4)
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            engine.handleInGameScan(mockSvc, bmp, bingoOcr)

            verify(exactly = 1) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
            assertEquals(1, clickedRects.size)
            val bcx = clickedRects[0].centerX()
            val bcy = clickedRects[0].centerY()
            assertFalse("賓果第 5 次關閉不得點擊中央動態島硬禁區 ($bcx, $bcy)", bcx in 432..648 && bcy < 200)

            // 2. 任務視窗第 5 次關閉
            clickedRects.clear()
            val missionOcr = listOf(
                OcrItem("每日任務", Rect(400, 320, 680, 390)),
                OcrItem("特別", Rect(160, 500, 280, 560)),
                OcrItem("每日", Rect(480, 500, 600, 560)),
                OcrItem("每週", Rect(800, 500, 920, 560))
            )
            engine.currentPhase = PatrolPhase.MISSION
            engine.isMissionCompleted = true
            setEngineField(engine, "missionDialogCloseAttempts", 4)
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            engine.handleInGameScan(mockSvc, bmp, missionOcr)

            verify(exactly = 2) { mockSvc.safeNavigateBack(minIntervalMs = 400L, allowInGame = true) }
            assertEquals(1, clickedRects.size)
            val mcx = clickedRects[0].centerX()
            val mcy = clickedRects[0].centerY()
            assertFalse("任務第 5 次關閉不得點擊中央動態島硬禁區 ($mcx, $mcy)", mcx in 432..648 && mcy < 200)
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }
}
