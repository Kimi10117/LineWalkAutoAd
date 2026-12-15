package com.linewalk.autoad.test.v11599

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
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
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

/**
 * v1.15.99 Robolectric 模擬驗證測試（針對 Flip 5 與 S24FE 實機 v1.15.98 雙裝置截圖與診斷日誌之 7 項根因修復）：
 * 1. `AutomationEngine` 掛載 OS 級 `SCREEN_BRIGHT_WAKE_LOCK`（於活動巡邏續約，停止／鎖屏待機釋放），防止無人值守休眠鎖屏。
 * 2. 新版獲得獎勵彈窗（`獲得50 金幣!` + 黃色 `完成任務 即可獲得 大量金幣!!` + `關閉` 鈕）精準點擊關閉，並維持真抽抽樂畫面互斥；
 *    橫向全螢幕廣告 (`sw > sh`) 嚴格禁用中央領獎彈窗備援並於 `handleInGameScan` 立即轉入 `AD_WATCHING`，根除 732 次誤點跳轉瀏覽器。
 * 3. `isMetaWebPreview` 優先點擊右上方明確 `OCR-角落[X]`、封鎖左側圖示 `(174,184)`、`recordAndClick` 杜絕 `OCR-角落[X]` `repeat=1` 自鎖與盲點污染、
 *    非 Sponsored Facebook 廣告 26 秒禁用左上角盲點、`isGameScreenVisible` 辨識 `抽曲樂`。
 * 4. 商店半屏詳細卡片 (`More Info / Install / 99.84 MB`) 偵測右側關閉鈕 `商店彈窗關閉(X)`；Step 7 嚴格精確比對 `確認`／`確定`，不誤點 `:6②確認商品總數為6`。
 * 5. `今天不再顯示` 遊戲活動公告彈窗自動偵測並點擊右上角 `[X]` 解除遮擋。
 * 6. `handleExternalAppGuard` 啟用 `includeLeftZone = true` 以偵測並點擊外部廣告左上角 `(X)`（如國泰航空 `Ad 2 of 2`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_99SimulationTest {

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

    private fun drawCrispCircleX(bmp: Bitmap, cx: Int, cy: Int, arm: Int = 18, bgColor: Int = Color.WHITE, xColor: Int = Color.rgb(45, 45, 45)) {
        val rad = arm + 12
        for (dy in -rad..rad) {
            for (dx in -rad..rad) {
                if (dx * dx + dy * dy <= rad * rad) {
                    val px = cx + dx
                    val py = cy + dy
                    if (px in 0 until bmp.width && py in 0 until bmp.height) {
                        bmp.setPixel(px, py, bgColor)
                    }
                }
            }
        }
        for (d in -arm..arm) {
            for (w in -2..2) {
                val p1x = cx + d
                val p1y = cy + d + w
                val p2x = cx + d
                val p2y = cy - d + w
                if (p1x in 0 until bmp.width && p1y in 0 until bmp.height) bmp.setPixel(p1x, p1y, xColor)
                if (p2x in 0 until bmp.width && p2y in 0 until bmp.height) bmp.setPixel(p2x, p2y, xColor)
            }
        }
    }

    private fun drawCornerSkipPill(bmp: Bitmap, cx: Int, cy: Int) {
        val rad = 28
        for (dy in -rad..rad) {
            for (dx in -rad..rad) {
                if (dx * dx + dy * dy <= rad * rad) {
                    val px = cx + dx
                    val py = cy + dy
                    if (px in 0 until bmp.width && py in 0 until bmp.height) {
                        bmp.setPixel(px, py, Color.rgb(88, 88, 92))
                    }
                }
            }
        }
        for (dy in -10..10) {
            val maxDx = (10 - abs(dy)) * 12 / 10
            for (dx in -9..(-9 + maxDx)) {
                val px = cx + dx
                val py = cy + dy
                if (px in 0 until bmp.width && py in 0 until bmp.height) bmp.setPixel(px, py, Color.WHITE)
            }
            for (dx in 6..9) {
                val px = cx + dx
                val py = cy + dy
                if (px in 0 until bmp.width && py in 0 until bmp.height) bmp.setPixel(px, py, Color.WHITE)
            }
        }
    }

    private fun buildDimmedPortraitRewardBmp(sw: Int = 1080, sh: Int = 2340): Bitmap {
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 90, 90))
        }
        fillRect(bmp, (sw * 0.12f).toInt(), (sh * 0.24f).toInt(), (sw * 0.88f).toInt(), (sh * 0.74f).toInt(), Color.WHITE)
        fillRect(bmp, (sw * 0.25f).toInt(), (sh * 0.675f).toInt(), (sw * 0.75f).toInt(), (sh * 0.710f).toInt(), Color.WHITE)
        fillRect(bmp, (sw * 0.45f).toInt(), (sh * 0.682f).toInt(), (sw * 0.55f).toInt(), (sh * 0.703f).toInt(), Color.rgb(30, 30, 30))
        return bmp
    }

    @Test
    fun test01_wakeLockAcquiredDuringPatrolAndReleasedOnStopAndLockscreen() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val statusFlow = statusFlowOf(engine)
        val origSvc = svcFlow.value

        try {
            assertFalse("待命時不應持有螢幕常亮 WakeLock", engine.isKeepScreenWakeLockActive)

            val gameSvc = createMockService("com.linecorp.LGWKTW")
            coEvery { gameSvc.captureScreenBitmap() } returns null
            svcFlow.value = gameSvc
            statusFlow.value = statusFlow.value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)

            // 1. 活動巡邏 Tick -> 立即續約 OS 級 SCREEN_BRIGHT_WAKE_LOCK
            engine.executeSingleTick()
            assertTrue("巡邏 Tick 應啟用 OS 級螢幕常亮 WakeLock", engine.isKeepScreenWakeLockActive)

            // 2. 偵測到鎖屏／AOD 待機 -> 立即釋放 WakeLock
            val lockedSvc = createMockService("com.samsung.android.app.aodservice")
            every { lockedSvc.isDeviceLockedOrNonInteractive() } returns true
            svcFlow.value = lockedSvc
            engine.executeSingleTick()
            assertFalse("進入鎖屏待機時必須立即釋放 WakeLock", engine.isKeepScreenWakeLockActive)

            // 3. 重新喚醒續約後呼叫 stop() -> 同樣必須釋放 WakeLock
            engine.refreshKeepScreenWakeLock()
            assertTrue(engine.isKeepScreenWakeLockActive)
            engine.stop("測試停止釋放")
            assertFalse("stop() 後必須立即釋放 WakeLock", engine.isKeepScreenWakeLockActive)
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test02_rewardModalPortraitYellowBannerClosesAndLandscapeVetoPrevents732Loop() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()

        // 1A. S24FE 新版領獎彈窗 (獲得50 金幣! + 黃色廣告條 完成任務 即可獲得 大量金幣!! + 白底 關閉 鈕) -> 必須精準點關閉
        val portraitBmp = buildDimmedPortraitRewardBmp(1080, 2340)
        val newModalOcr = listOf(
            OcrItem("獲得50 金幣!", Rect(340, 720, 740, 810)),
            OcrItem("完成任務", Rect(330, 910, 490, 960)),
            OcrItem("即可獲得", Rect(530, 910, 730, 960)),
            OcrItem("大量金幣!!", Rect(230, 980, 850, 1110)),
            OcrItem("關閉", Rect(460, 1580, 620, 1650))
        )
        val resWithTitle = ocr.findCenterRewardModalCloseButton(portraitBmp, newModalOcr)
        assertNotNull("新版領獎彈窗含黃色廣告橫幅仍須辨識出關閉鈕", resWithTitle)
        assertEquals("OCR[關閉]", resWithTitle!!.first)

        // 1B. 若上半部「獲得50 金幣!」被懸浮窗遮蔽，但畫面仍具明確底部 [關閉] + 壓暗中央白卡 -> 仍不可被黃色橫幅一票否決
        val occludedTitleModalOcr = newModalOcr.drop(1)
        val resOccluded = ocr.findCenterRewardModalCloseButton(portraitBmp, occludedTitleModalOcr)
        assertNotNull("標題遭懸浮窗遮擋時，有明確底部關閉鈕仍應正常關閉", resOccluded)
        assertEquals("OCR[關閉]", resOccluded!!.first)

        // 1C. 真實抽抽樂中獎／主面板 (含「抽抽樂」「中獎囉」「完成任務」「大量金幣」) 仍必須回傳 null 以防誤點！
        val genuineLotteryOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 290, 660, 360)),
            OcrItem("10枚金幣中獎囉!", Rect(310, 640, 770, 720)),
            OcrItem("完成任務", Rect(330, 910, 490, 960)),
            OcrItem("大量金幣!!", Rect(230, 980, 850, 1110))
        )
        assertNull("真實抽抽樂畫面必須維持否決，不可誤判中央領獎彈窗", ocr.findCenterRewardModalCloseButton(portraitBmp, genuineLotteryOcr))

        // 2. 橫向 2340x1080 廣告畫面：findCenterRewardModalCloseButton 必回 null 且 handleInGameScan 必立即轉入 AD_WATCHING
        val landscapeBmp = buildDimmedPortraitRewardBmp(2340, 1080)
        assertNull("橫向畫面絕不可觸發中央領獎彈窗備援關閉", ocr.findCenterRewardModalCloseButton(landscapeBmp, emptyList()))

        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        svcFlow.value = mockSvc
        try {
            engine.clearFullLogs()
            engine.transitionTo(EngineState.IN_GAME_SCAN, "巡邏中...", "[巡邏] 掃描中...")
            engine.handleInGameScan(mockSvc, landscapeBmp, emptyList())
            assertEquals("橫向畫面於 IN_GAME_SCAN 必須立即切入 AD_WATCHING", EngineState.AD_WATCHING, engine.uiStatus.value.state)
            coVerify(exactly = 0) { mockSvc.clickRect(any(), any(), any()) }
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test03_metaWebPreviewClicksRightOcrXNeverLeftIconAndPreventsRepeat1SelfBlacklist() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        // 1. Meta Web Preview ("Preview of reur...") 左上角誤擺圖示 (174, 184)，右側為明確 OCR "X" @ (985, 193)
        //    先模擬前階段盲點與右上角略過鈕連點並於 62s 達 repeat 封鎖 (redir=0)
        val previewBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            drawCornerSkipPill(this, 174, 184)
        }
        val svc = createMockService("com.facebook.katana")
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        adCloser.onEnterAdMode()
        val startField = AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
        val clickedHistField = AdCloserHandler::class.java.getDeclaredField("clickedHistory").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val clickedHist = clickedHistField.get(adCloser) as MutableList<Point>

        // 3 次備援盲點 (allowBlacklist = false) 不得污染 clickedHistory
        repeat(3) {
            val dummyRect = Rect(967, 155, 1007, 195)
            adCloser.recordAndClick(svc, dummyRect, allowBlacklist = false, label = "備援盲點[螢幕右上角熱區]")
        }
        assertEquals("allowBlacklist=false 不得增加 clickedHistory", 0, clickedHist.size)

        // 4 次無重定向右上角略過鈕(▶|) 觸發 visualRepeatBlacklistPoint 封鎖 @ (984, 192)
        repeat(4) {
            val skipRect = Rect(964, 172, 1004, 212)
            adCloser.recordAndClick(svc, skipRect, allowBlacklist = true, label = "右上角略過鈕(▶|)")
        }
        assertNotNull(adCloser.consumeLastBlacklistEventDiag())
        assertTrue("4 次無效右上角略過鈕應納入黑名單", adCloser.isInvalidOrBlacklisted(984, 192))

        // 於 62s 進入 Meta Web Preview：右側明確 OCR "X" @ (985, 193) 必須透過階段升級解鎖點擊，絕不可點左圖示 (174, 184)
        startField.setLong(adCloser, System.currentTimeMillis() - 62_000L)
        val previewOcr = listOf(
            OcrItem("Preview of reur...", Rect(220, 170, 620, 215)),
            OcrItem("X", Rect(965, 173, 1005, 213))
        )
        val res = adCloser.processAdTick(svc, previewBmp, previewOcr)
        assertTrue("Meta Preview 應點擊右側 OCR-角落[X]: $res", res is AdStepResult.ClickedCloseOrSkip)
        val clicked = res as AdStepResult.ClickedCloseOrSkip
        assertEquals("OCR-角落[X]", clicked.sourceLabel)
        assertTrue("不可點到左側圖示 (174,184)", clicked.bounds.centerX() > sw * 0.50f)
        assertNull("第 1 次點擊 OCR-角落[X] 絕不可產生 repeat=1 黑名單事件", adCloser.consumeLastBlacklistEventDiag())

        // 1B. 獨立驗證：即使 clickedHistory 已有 3 筆鄰近點，第 1 次點擊 OCR-角落[X] 仍絕不可於 repeat=1 自鎖；第 2 次連點才封鎖
        val cleanXHandler = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        cleanXHandler.onEnterAdMode()
        startField.setLong(cleanXHandler, System.currentTimeMillis() - 20_000L)
        @Suppress("UNCHECKED_CAST")
        val cleanHist = clickedHistField.get(cleanXHandler) as MutableList<Point>
        repeat(3) { cleanHist.add(Point(984, 192)) }
        cleanXHandler.recordAndClick(svc, Rect(965, 173, 1005, 213), allowBlacklist = true, label = "OCR-角落[X]")
        assertFalse("第 1 次點擊 OCR-角落[X] 絕不可遭 repeat=1 自鎖", cleanXHandler.isInvalidOrBlacklisted(985, 193))
        cleanXHandler.recordAndClick(svc, Rect(965, 173, 1005, 213), allowBlacklist = true, label = "OCR-角落[X]")
        assertTrue("連續第 2 次點擊無效 OCR-角落[X] 仍應納入黑名單", cleanXHandler.isInvalidOrBlacklisted(985, 193))

        // 2. 確認非 Sponsored Facebook 廣告於 26s 不得觸發 Meta備援左上角熱區 盲點左上角 (78, 176)
        val nonSponsoredMeta = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        nonSponsoredMeta.onEnterAdMode()
        startField.setLong(nonSponsoredMeta, System.currentTimeMillis() - 26_000L)
        val nonSponsoredBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val nonSponsoredOcr = listOf(
            OcrItem("Sponsored ad content", Rect(200, 1600, 700, 1660))
        )
        val res26s = nonSponsoredMeta.processAdTick(svc, nonSponsoredBmp, nonSponsoredOcr)
        assertFalse("非 Sponsored com.facebook.katana 26 秒不得觸發左上角盲點", res26s is AdStepResult.WatchdogBackTriggered && res26s.actionLabel == "Meta備援左上角熱區")

        // 3. 驗證 `抽曲樂` + `10枚金幣中奬囉!` 穩定辨識為已回到遊戲畫面
        val gameSvc = createMockService("com.linecorp.LGWKTW")
        val lotteryMisreadOcr = listOf(
            OcrItem("抽曲樂", Rect(430, 350, 650, 410)),
            OcrItem("10枚金幣中奬囉!", Rect(310, 740, 770, 810))
        )
        assertTrue("抽抽樂誤識為抽曲樂仍須辨識為遊戲畫面", nonSponsoredMeta.isGameScreenVisible(gameSvc, nonSponsoredBmp, lotteryMisreadOcr))
    }

    @Test
    fun test04_shopeeInstallBottomSheetClosesMidRightXAndRejectsPromoConfirmText() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        // 1. Shopee 半屏安裝詳情卡：右上角 (1025, 835) 有幾何 X，下半部有 `:6②確認商品總數為6` 誘餌文句
        val sheetBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            fillRect(this, 0, 0, sw, (sh * 0.28f).toInt(), Color.rgb(60, 60, 60))
            drawCrispCircleX(this, 1025, 835, arm = 16, bgColor = Color.WHITE, xColor = Color.rgb(50, 50, 50))
        }
        val svc = createMockService("com.linecorp.LGWKTW")
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        adCloser.onEnterAdMode()
        AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
            .setLong(adCloser, System.currentTimeMillis() - 10_000L)

        val sheetOcr = listOf(
            OcrItem("Shopee TW", Rect(280, 920, 540, 970)),
            OcrItem("Everyone", Rect(100, 1080, 260, 1130)),
            OcrItem("Shopping", Rect(430, 1080, 620, 1130)),
            OcrItem("99.84 MB", Rect(780, 1080, 960, 1130)),
            OcrItem("More Info", Rect(120, 1290, 420, 1400)),
            OcrItem("Install", Rect(620, 1290, 960, 1400)),
            OcrItem(":6②確認商品總數為6", Rect(500, 1840, 930, 1900))
        )
        val sheetRes = adCloser.processAdTick(svc, sheetBmp, sheetOcr)
        assertTrue("應識別並點擊半屏商店卡片右側 X: $sheetRes", sheetRes is AdStepResult.ClickedCloseOrSkip)
        assertEquals("商店彈窗關閉(X)", (sheetRes as AdStepResult.ClickedCloseOrSkip).sourceLabel)

        // 2. 無商店詳情卡僅有 `:6②確認商品總數為6` 時，Step 7 不得匹配 substring "確認"
        val cleanBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val promoOnlyHandler = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        promoOnlyHandler.onEnterAdMode()
        AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
            .setLong(promoOnlyHandler, System.currentTimeMillis() - 10_000L)
        val promoRes = promoOnlyHandler.processAdTick(svc, cleanBmp, listOf(OcrItem(":6②確認商品總數為6", Rect(500, 1840, 930, 1900))))
        assertFalse("長句商品促銷文字 `:6②確認商品總數為6` 絕不可被 Step 7 誤點: $promoRes", promoRes is AdStepResult.ClickedCloseOrSkip)

        // 3. 獨立短按鈕「確認」仍必須可正常點擊
        val exactConfirmRes = promoOnlyHandler.processAdTick(svc, cleanBmp, listOf(OcrItem("確認", Rect(460, 1800, 620, 1870))))
        assertTrue("獨立短按鈕「確認」仍必須被點擊: $exactConfirmRes", exactConfirmRes is AdStepResult.ClickedCloseOrSkip)
    }

    @Test
    fun test05_announcementModalTodayNoShowDismissesTopRightX() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        val modalBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(80, 80, 80))
            fillRect(this, (sw * 0.05f).toInt(), (sh * 0.21f).toInt(), (sw * 0.95f).toInt(), (sh * 0.78f).toInt(), Color.rgb(255, 210, 220))
            drawCrispCircleX(this, 985, 642, arm = 16, bgColor = Color.rgb(140, 140, 140), xColor = Color.WHITE)
        }
        val modalOcr = listOf(
            OcrItem("首頁", Rect(60, 250, 180, 315)),
            OcrItem("步數", Rect(320, 250, 440, 315)),
            OcrItem("歡慶1歲生日感謝有你", Rect(140, 720, 940, 800)),
            OcrItem("今天不再顯示", Rect(90, 2060, 390, 2130)),
            OcrItem("X", Rect(960, 618, 1010, 668))
        )
        val closeRect = ocr.findInGameAnnouncementModalCloseButton(modalBmp, modalOcr)
        assertNotNull("應識別活動公告彈窗右上角 X", closeRect)
        assertTrue(closeRect!!.centerX() > sw * 0.80f && closeRect.centerY() in (sh * 0.16f).toInt()..(sh * 0.35f).toInt())

        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        svcFlow.value = mockSvc
        val spiedOcr = spyk(OcrRecognizer())
        val ocrField = AutomationEngine::class.java.getDeclaredField("ocrRecognizer").apply { isAccessible = true }
        val origOcr = ocrField.get(engine)
        try {
            ocrField.set(engine, spiedOcr)
            engine.clearFullLogs()
            engine.transitionTo(EngineState.IN_GAME_SCAN, "巡邏中...", "[巡邏] 掃描中...")
            engine.handleInGameScan(mockSvc, modalBmp, modalOcr)
            coVerify(exactly = 1) { mockSvc.clickRect(match { it.centerX() > sw * 0.80f && it.centerY() < sh * 0.35f }, any(), true) }
            assertTrue("日誌應記錄活動公告彈窗關閉", engine.getFullLogsFormatted().contains("活動公告彈窗（今天不再顯示）"))
        } finally {
            ocrField.set(engine, origOcr)
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test06_externalAppGuardDetectsTopLeftGeometricXOnCathayAd() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value

        val sw = 1080
        val sh = 2640
        val adBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            // 國泰航空 Ad 2 of 2 左上角 (84, 295) 實心白底深色 X 圓鈕
            drawCrispCircleX(this, 84, 295, arm = 18, bgColor = Color.WHITE, xColor = Color.BLACK)
        }
        val extSvc = createMockService("com.cathaypacific.mobile")
        coEvery { extSvc.captureScreenBitmap() } returns adBmp
        svcFlow.value = extSvc
        val statusFlow = statusFlowOf(engine)
        statusFlow.value = statusFlow.value.copy(isRunning = true, state = EngineState.AD_WATCHING)

        try {
            engine.clearFullLogs()
            engine.handleExternalAppGuard(extSvc, "com.cathaypacific.mobile")
            coVerify(exactly = 0) { extSvc.clickRect(any(), any(), any()) }
            verify(atLeast = 1) { extSvc.safeNavigateBack(any(), any(), any()) }
            assertTrue("日誌應記錄嚴禁外部點擊並改發送安全返回鍵", engine.getFullLogsFormatted().contains("嚴格禁止外部點擊"))
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }
}
