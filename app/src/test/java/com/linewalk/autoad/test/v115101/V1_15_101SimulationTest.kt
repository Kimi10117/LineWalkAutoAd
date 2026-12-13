package com.linewalk.autoad.test.v115101

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AdCloserHandler
import com.linewalk.autoad.engine.AdStepResult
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
import io.mockk.verify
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

/**
 * v1.15.101 Robolectric 模擬驗證測試（針對 Flip 5 與 S24FE 實機 v1.15.100 截圖與診斷日誌之 6 大根因修復）：
 * 1. `OcrRecognizer.findCenterRewardModalCloseButton` 嚴格拒將【遊戲】分頁頂部 Adjoe 橫幅「獲得金幣!!」或「簡單賺金幣！」誤判為領獎彈窗，
 *    避免對 `(540, 1837)` 空位連點上千次與無限觸發斷路器，同時仍正常關閉真實「獲得 50 金幣！」領獎彈窗。
 * 2. 抽抽樂廣告載入 18 秒逾時時，`AutomationEngine.handleAdWatching` 立即設定 `isLotteryCompleted = true` 並推進階段，
 *    下一個巡邏 Tick 不再重複點擊 `5張抽一次`（根除 203 次死循環）。
 * 3. `AdCloserHandler` 支援韓文／Playable 廣告右上角 `[Google Play ▶|]` 略過膠囊，並精準點擊右側 `▶|` 區域。
 * 4. `AdCloserHandler` Step 4D 針對 Meta 網頁預覽 (`Preview of momo…` / `Preview of ihg.…`) 標題列右側明確 `OCR "X"`，
 *    不因 Top Sponsored 或前期視覺 `▶|` 黑名單遭封鎖而拖延至 65s 逾時。
 * 5. Chrome 一般分頁（「最近關閉的分頁 / 搜尋 Google」）與 Instagram 通話畫面（「響鈴中.. / 關閉視訊 / 結束通話」）防護，
 *    確保 `NodeInspector` 拒絕通話與底部控制節點，Chrome 立即安全返回、IG 通話停止巡邏零誤觸。
 * 6. 看門狗達 65s 時即使 `fgPkg` 短暫未刷新，只要畫面已呈現三大／四大主分頁即直接恢復 `IN_GAME_SCAN` 不連按 BACK。
 * 7. `Meta預覽略過鈕(▶|)` 採 32px 近鄰半徑計算，不因 55px 外的 `右上角略過鈕(▶|)` 連點於第 1 次即觸發 `repeat=4` 自鎖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_101SimulationTest {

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

    private fun fillRect(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        val l = left.coerceIn(0, bmp.width - 1)
        val r = right.coerceIn(0, bmp.width)
        val t = top.coerceIn(0, bmp.height - 1)
        val b = bottom.coerceIn(0, bmp.height)
        for (y in t until b) {
            for (x in l until r) {
                bmp.setPixel(x, y, color)
            }
        }
    }

    @Test
    fun test01_gameTabWithAdjoeBannerAndSevenCoinsNeverMisidentifiedAsRewardModal() {
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        // 模擬 Flip 5 截圖：遊戲分頁含深色街機台、白底半透明區特徵以及紫底 Adjoe「獲得金幣!!」、標題「簡單賺金幣！」與卡片「完成1次」
        val gameTabBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(95, 95, 95))
        }
        fillRect(gameTabBmp, 120, (sh * 0.24f).toInt(), 960, (sh * 0.72f).toInt(), Color.rgb(30, 35, 65))
        val gameTabOcr = listOf(
            OcrItem("首頁", Rect(90, 290, 180, 350)),
            OcrItem("步數", Rect(340, 290, 430, 350)),
            OcrItem("時間", Rect(590, 290, 680, 350)),
            OcrItem("遊戲", Rect(840, 290, 930, 350)),
            OcrItem("獲得", Rect(720, 510, 860, 560)),
            OcrItem("金幣!!", Rect(700, 570, 860, 625)),
            OcrItem("開始遊玩 >", Rect(700, 650, 960, 720)),
            OcrItem("玩 LINE POINTS GAME 簡單賺金幣！", Rect(110, 830, 960, 890)),
            OcrItem("獲得金幣", Rect(430, 1290, 660, 1370)),
            OcrItem("LINE 秘寶挖挖哇", Rect(310, 1520, 760, 1590)),
            OcrItem("完成1次", Rect(330, 1660, 500, 1720)),
            OcrItem("挑戰", Rect(810, 1600, 990, 1690))
        )

        val falseRewardMatch = ocr.findCenterRewardModalCloseButton(gameTabBmp, gameTabOcr)
        assertNull("遊戲分頁含 Adjoe 獲得金幣!! 與暗色街機台不可誤判為中央領獎彈窗", falseRewardMatch)

        // 確認同一遊戲分頁上若真實彈出「獲得 50 金幣！」+ 白底「關閉」鈕，仍必須精準關閉
        val modalBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(85, 85, 85))
        }
        fillRect(modalBmp, 130, (sh * 0.24f).toInt(), 950, (sh * 0.74f).toInt(), Color.WHITE)
        val realRewardOcr = gameTabOcr + listOf(
            OcrItem("獲得 50 金幣！", Rect(340, 820, 740, 900)),
            OcrItem("關閉", Rect(460, 1790, 620, 1860))
        )
        val realRewardMatch = ocr.findCenterRewardModalCloseButton(modalBmp, realRewardOcr)
        assertNotNull("真實中央領獎彈窗應正常識別並點擊關閉", realRewardMatch)
        assertEquals("OCR[關閉]", realRewardMatch!!.first)
    }

    @Test
    fun test02_lotteryAdLoadTimeoutSetsCompletedAndExitsWithoutLoop() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val service = createMockService("com.linecorp.LGWKTW")
        val handler = getAdCloserHandler(engine)
        try {
            engine.currentPhase = PatrolPhase.LOTTERY
            engine.isLotteryCompleted = false
            handler.onEnterAdMode()
            setHandlerField(handler, "hasAdActuallyShown", false)
            setHandlerField(handler, "adLoadingTicks", 12)
            setHandlerField(handler, "adLoadStartedAtMs", System.currentTimeMillis() - 18_500L)
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 19_000L)

            val loadingOverLotteryBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            val loadingOcr = listOf(
                OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
                OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
                OcrItem("取消", Rect(460, 2380, 620, 2460))
            )

            engine.handleAdWatching(service, loadingOverLotteryBmp, loadingOcr)
            assertTrue("抽抽樂廣告載入逾時後必須立即設定 isLotteryCompleted = true", engine.isLotteryCompleted)
            assertEquals(PatrolPhase.MISSION, engine.currentPhase)

            // 下一個 Tick 即使抽抽樂視窗還未完全關閉，handleInGameScan 應關閉抽抽樂而非再次點擊 5張抽一次
            val openLotteryOcr = listOf(
                OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
                OcrItem("100", Rect(790, 480, 880, 530)),
                OcrItem("5張抽一次", Rect(280, 2060, 800, 2180)),
                OcrItem("查看獎項", Rect(380, 1460, 700, 1520))
            )
            engine.handleInGameScan(service, loadingOverLotteryBmp, openLotteryOcr)
            coVerify(exactly = 0) {
                service.clickRect(match { it.centerY() in 2000..2220 }, any(), any())
            }
        } finally {
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_topRightGooglePlaySkipPillClicksRightArrow() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val nodeInspector = NodeInspector()
        val templateMatcher = TemplateMatcher()
        val config = AppConfig(ctx)
        val handler = AdCloserHandler(ocr, nodeInspector, templateMatcher, config)
        val service = createMockService("com.linecorp.LGWKTW")

        val sw = 1080
        val sh = 2340
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(225, 225, 225))
        }
        // 右上角黑底白字膠囊 [Google Play ▶|]
        fillRect(bmp, 790, 220, 1030, 280, Color.rgb(42, 42, 42))

        handler.onEnterAdMode()
        setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 6_000L)

        val koreanAdOcr = listOf(
            OcrItem("Google Play ▶|", Rect(790, 220, 1030, 280)),
            OcrItem("걷기만 해도", Rect(240, 680, 840, 800)),
            OcrItem("현금 드림", Rect(240, 830, 840, 960)),
            OcrItem("지금 다운로드 >", Rect(160, 1680, 920, 1820))
        )

        val res = handler.processAdTick(service, bmp, koreanAdOcr)
        assertTrue("應辨識並點擊右上角 Google Play 略過膠囊, got=$res", res is AdStepResult.ClickedCloseOrSkip)
        val clicked = res as AdStepResult.ClickedCloseOrSkip
        assertEquals("右上角[Google Play ▶|]略過鈕", clicked.sourceLabel)
        assertTrue("點擊座標應精準落在右側 ▶| 區域", clicked.bounds.centerX() >= 940)
    }

    @Test
    fun test04_metaWebPreviewClicksExplicitHeaderXEvenWithSponsoredOrPriorVisualBlacklist() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val nodeInspector = NodeInspector()
        val templateMatcher = TemplateMatcher()
        val config = AppConfig(ctx)
        val handler = AdCloserHandler(ocr, nodeInspector, templateMatcher, config)
        val service = createMockService("com.facebook.katana")

        val sw = 1080
        val sh = 2640
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)

        handler.onEnterAdMode()
        setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 48_000L)
        // 模擬早期在 (984, 192) 被視覺 ▶| 連點進入黑名單且設定為 visualRepeatBlacklistPoint，同時畫面上還帶 Sponsored
        handler.recordAndClick(service, Rect(964, 172, 1004, 212), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        handler.recordAndClick(service, Rect(964, 172, 1004, 212), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        handler.recordAndClick(service, Rect(964, 172, 1004, 212), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        handler.recordAndClick(service, Rect(964, 172, 1004, 212), allowBlacklist = true, label = "Meta預覽略過鈕(▶|)")

        val previewOcr = listOf(
            OcrItem("Sponsored", Rect(100, 110, 260, 155)),
            OcrItem("Preview of momo…", Rect(240, 165, 620, 220)),
            OcrItem("X", Rect(965, 168, 1005, 218)),
            OcrItem("檢視", Rect(830, 320, 960, 380))
        )

        val res = handler.processAdTick(service, bmp, previewOcr)
        assertTrue("Meta 網頁預覽標題列右側明確 X 不應被 TopSponsored 或視覺黑名單封死, got=$res", res is AdStepResult.ClickedCloseOrSkip)
        val clicked = res as AdStepResult.ClickedCloseOrSkip
        assertEquals("OCR-角落[X]", clicked.sourceLabel)
        assertTrue(clicked.bounds.centerX() >= 960)
    }

    @Test
    fun test05_chromeBrowserHistoryAndInstagramCallNeverClickedAsAdClose() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val nodeInspector = NodeInspector()
        val templateMatcher = TemplateMatcher()
        val config = AppConfig(ctx)
        val handler = AdCloserHandler(ocr, nodeInspector, templateMatcher, config)

        val sw = 1080
        val sh = 2640
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)

        // 5A. Chrome 一般新分頁／歷史頁絕不點擊「最近關閉的分頁」
        val chromeSvc = createMockService("com.android.chrome")
        handler.onEnterAdMode()
        setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 10_000L)
        val chromeOcr = listOf(
            OcrItem("搜尋 Google 或輸入網址", Rect(140, 150, 620, 210)),
            OcrItem("最近關閉的分頁", Rect(90, 305, 360, 360)),
            OcrItem("首頁 - Canva", Rect(180, 810, 480, 870))
        )
        val chromeRes = handler.processAdTick(chromeSvc, bmp, chromeOcr)
        assertTrue("Chrome 一般分頁應立即返回脫離而非停在分頁中, got=$chromeRes", chromeRes is AdStepResult.RedirectRecovered)
        coVerify(exactly = 0) { chromeSvc.clickRect(any(), any(), any()) }

        // 5B. Instagram 通話控制節點遭 NodeInspector 拒絕，且 AdCloserHandler 回報偵測到外部通話畫面
        val igCameraNode = mockk<AccessibilityNodeInfo>(relaxed = true) {
            every { isVisibleToUser } returns true
            every { packageName } returns "com.instagram.android"
            every { viewIdResourceName } returns "com.instagram.android:id/camera_button"
            every { text } returns ""
            every { contentDescription } returns "關閉視訊"
            every { childCount } returns 0
            every { getBoundsInScreen(any()) } answers {
                firstArg<Rect>().set(90, 2380, 210, 2500)
            }
        }
        assertNull(
            "NodeInspector 不可回傳 Instagram 通話 camera_button",
            nodeInspector.findAdCloseNode(igCameraNode, sw, sh, isFullScreenAd = true)
        )

        val igSvc = createMockService("com.instagram.android")
        every { igSvc.getSafeRootNode() } returns igCameraNode
        handler.onEnterAdMode()
        setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 10_000L)
        val igCallOcr = listOf(
            OcrItem("痞顏抓鬼", Rect(400, 740, 660, 800)),
            OcrItem("響鈴中..", Rect(420, 820, 640, 880))
        )
        val igRes = handler.processAdTick(igSvc, bmp, igCallOcr)
        assertTrue(igRes is AdStepResult.ReturnedToGame)
        assertEquals("偵測到外部通話畫面", (igRes as AdStepResult.ReturnedToGame).label)
        coVerify(exactly = 0) { igSvc.clickRect(any(), any(), any()) }
        verify(exactly = 0) { igSvc.navigateBack() }
    }

    @Test
    fun test06_watchdogTimeoutSkippedWhenMainTabsAlreadyVisibleDespiteStalePackage() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val stalePkgService = createMockService("com.facebook.katana")
        val handler = getAdCloserHandler(engine)
        try {
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 67_000L)

            val mainScreenBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            val mainTabsOcr = listOf(
                OcrItem("107,060", Rect(160, 150, 320, 210)),
                OcrItem("首頁", Rect(90, 295, 180, 345)),
                OcrItem("步數", Rect(340, 295, 430, 345)),
                OcrItem("時間", Rect(590, 295, 680, 345)),
                OcrItem("遊戲", Rect(840, 295, 930, 345))
            )

            val prevTimeoutCount = engine.timeoutForceEscapeCount
            engine.handleAdWatching(stalePkgService, mainScreenBmp, mainTabsOcr)
            assertEquals("畫面已呈現在四大主分頁時不可誤觸看門狗強退", prevTimeoutCount, engine.timeoutForceEscapeCount)
            verify(exactly = 0) { stalePkgService.safeNavigateBack(any(), any(), any()) }
        } finally {
            engine.stop("測試清理")
        }
    }

    @Test
    fun test07_metaPreviewSkipDoesNotTriggerRepeat4FromFarVerticalSkipClicks() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val service = createMockService("com.facebook.katana")

        handler.onEnterAdMode()
        handler.recordAndClick(service, Rect(969, 195, 1009, 235), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        handler.recordAndClick(service, Rect(969, 195, 1009, 235), allowBlacklist = true, label = "右上角略過鈕(▶|)")
        handler.recordAndClick(service, Rect(969, 195, 1009, 235), allowBlacklist = true, label = "右上角略過鈕(▶|)")

        handler.recordAndClick(service, Rect(964, 140, 1004, 180), allowBlacklist = true, label = "Meta預覽略過鈕(▶|)")
        assertNull(
            "距離 55px 外的右上角略過鈕不可讓首次 Meta預覽略過鈕(▶|) 當場觸發 repeat=4 黑名單",
            handler.consumeLastBlacklistEventDiag()
        )
        assertFalse(handler.isInvalidOrBlacklisted(984, 160))
    }
}
