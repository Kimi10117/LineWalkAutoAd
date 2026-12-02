package com.linewalk.autoad.test.v11597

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
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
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
import kotlin.math.abs

/**
 * v1.15.97 Robolectric 模擬驗證測試（針對 SM-F731N 與 SM-S7210 實機 v1.15.96 四份長時診斷日誌之根因修正）：
 * 1. `COUNTDOWN_REGEX` 新增 `Close in N` / `Skip in N` / `Reward in N` 無 s 尾綴，並於未停滯 (<6 tick) 的有效獎勵倒數時
 *    放行超過 48 秒硬截斷上限，避免 54–56 秒倒數尚未發放獎勵即遭誤殺 (`END_CARD_BACK_SWALLOWED`)。
 * 2. Meta `com.facebook.katana` 容器將 Step 4C 視覺 ▶| 掃描延後至 32 秒以免早期誤開瀏覽器；
 *    Meta Web Preview (Step 4D) 放行早期視覺略過黑名單解鎖標題列關閉 X；
 *    Step 8B 針對 Skip 後卡死之 `com.facebook.katana` 落地頁使用 `forceEscapeAdPackage = true` 提前脫困，不再遭 `AD_CONTAINER_PROTECT` 拖延至 65 秒 Watchdog。
 * 3. `OCR-角落[X]` 使用專屬 `cornerOcrXClickHistory` 隔離前階段 `OCR[Skip]` / `▶|` 歷史點，消除「首點 X 即誤認 repeat=2 封鎖」；
 *    同時保留連續 2 次真實點擊無效 `OCR-角落[X]` 之自動封鎖合約。
 * 4. `Next Ad ->` 多段換卡清除前段歷史並賦予單次 +15 秒限額寬限（含 `wasAdLoading` 合計上限 +20 秒）。
 * 5. 非 Sponsored 廣告禁止點擊頂部狀態列內 (`y < 3.6%`) `左上角幾何X`，並升級 Level 3 多工卡片摘要優先保留「LINE 散步趣」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_97SimulationTest {

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        } catch (_: Throwable) {
        }
    }

    private fun drawCornerSkipPill(bmp: Bitmap, cx: Int, cy: Int) {
        val rad = 30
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
                if (px in 0 until bmp.width && py in 0 until bmp.height) {
                    bmp.setPixel(px, py, Color.WHITE)
                }
            }
            for (dx in 6..9) {
                val px = cx + dx
                val py = cy + dy
                if (px in 0 until bmp.width && py in 0 until bmp.height) {
                    bmp.setPixel(px, py, Color.WHITE)
                }
            }
        }
    }

    private fun drawWhiteGeometricX(bmp: Bitmap, cx: Int, cy: Int, arm: Int = 16) {
        for (d in -arm..arm) {
            for (w in -2..2) {
                val p1x = cx + d
                val p1y = cy + d + w
                val p2x = cx + d
                val p2y = cy - d + w
                if (p1x in 0 until bmp.width && p1y in 0 until bmp.height) bmp.setPixel(p1x, p1y, Color.WHITE)
                if (p2x in 0 until bmp.width && p2y in 0 until bmp.height) bmp.setPixel(p2x, p2y, Color.WHITE)
            }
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
            every { findRecentsAppCardCenterX(any(), any()) } returns null
            every { describeRecentsCardsForLog(any(), any()) } returns "mock-cards"
            every { getLastBackActionTimeMs() } returns 0L
            every { bringAppToFront(any()) } returns true
            every { forceResetAppTaskToFront(any(), any()) } returns true
            every { lastBackRejectReason } returns ""
            coEvery { clickRect(any(), any(), any()) } returns true
            coEvery { performSwipe(any(), any(), any(), any(), any()) } returns true
        }
    }

    @Test
    fun test01_activeCountdownPast48sRewardInAndCloseInNotPrematurelyKilled() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        // 1. 無 s 尾綴的 "Close in 4" 與帶 seconds 的 "Reward in 5 seconds" 皆應識別為 kw(...)
        val closeInMatch = ocr.detectAdCountdownWithSource(
            listOf(OcrItem("Close in 4", Rect(830, 520, 1020, 575))),
            sh,
            sw
        )
        assertNotNull("Close in 4 必須正確辨識為倒數計時", closeInMatch)
        assertEquals(4, closeInMatch!!.first)
        assertTrue(closeInMatch.second.startsWith("kw("))

        val rewardInMatch = ocr.detectAdCountdownWithSource(
            listOf(OcrItem("Reward in 5 seconds", Rect(730, 140, 1000, 195))),
            sh,
            sw
        )
        assertNotNull("Reward in 5 seconds 必須正確辨識為倒數計時", rewardInMatch)
        assertEquals(5, rewardInMatch!!.first)
        assertTrue(rewardInMatch.second.startsWith("kw("))

        // 2. elapsed=56s 時仍有活躍遞減中 (staleCountdownTicks < 6) 的 Reward in 5/4/3 秒倒數，絕不可提早誤殺或盲點
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val svc = createMockService("com.linecorp.LGWKTW")
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        adCloser.onEnterAdMode()
        val startField = AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
        val staleField = AdCloserHandler::class.java.getDeclaredField("staleCountdownTicks").apply { isAccessible = true }
        startField.setLong(adCloser, System.currentTimeMillis() - 56_000L)

        val r1 = adCloser.processAdTick(svc, bmp, listOf(OcrItem("Reward in 5 seconds", Rect(730, 140, 1000, 195))))
        assertTrue("56s 時活躍倒數 Reward in 5 seconds 應回傳 StillCountingDown: $r1", r1 is AdStepResult.StillCountingDown)
        assertEquals(5, (r1 as AdStepResult.StillCountingDown).remainingSec)

        val r2 = adCloser.processAdTick(svc, bmp, listOf(OcrItem("Close in 4", Rect(830, 520, 1020, 575))))
        assertTrue("56s 時活躍遞減 Close in 4 應持續保護等待: $r2", r2 is AdStepResult.StillCountingDown)
        assertEquals(4, (r2 as AdStepResult.StillCountingDown).remainingSec)

        // 3. 若同一倒數值停滯 >= 6 次，失去活躍豁免並正常恢復超時防護放行
        staleField.setInt(adCloser, 6)
        val rFrozen = adCloser.processAdTick(svc, bmp, listOf(OcrItem("Close in 4", Rect(830, 520, 1020, 575))))
        assertFalse("停滯 >= 6 次的倒數應立即退回一般截斷保護: $rFrozen", rFrozen is AdStepResult.StillCountingDown)
    }

    @Test
    fun test02_facebookAdDelaysStep4CAndMetaPreviewBypassesEarlySkipAndPostSkipEscapes() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640

        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val fbSvc = createMockService("com.facebook.katana")
        val bmpWithPill = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            drawCornerSkipPill(this, 929, 192)
        }

        // 1. com.facebook.katana 於 elapsed=16s 時，Step 4C 不得再提早點擊視覺 ▶| 誤跳轉三星瀏覽器
        adCloser.onEnterAdMode()
        val startField = AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
        val lastClickMsField = AdCloserHandler::class.java.getDeclaredField("lastAdClickTimeMs").apply { isAccessible = true }
        val lastBackMsField = AdCloserHandler::class.java.getDeclaredField("lastBackActionTimeMs").apply { isAccessible = true }
        val lastLabelField = AdCloserHandler::class.java.getDeclaredField("lastClickedAdLabel").apply { isAccessible = true }
        val earlyBlkAtField = AdCloserHandler::class.java.getDeclaredField("earlyVisualSkipBlacklistedAtMs").apply { isAccessible = true }
        val retTimeField = AdCloserHandler::class.java.getDeclaredField("lastRedirectReturnTimeMs").apply { isAccessible = true }
        val hasRecentRedirField = AdCloserHandler::class.java.getDeclaredField("hasRecentRedirect").apply { isAccessible = true }
        val closeClicksField = AdCloserHandler::class.java.getDeclaredField("closeClickCount").apply { isAccessible = true }

        startField.setLong(adCloser, System.currentTimeMillis() - 16_000L)
        val earlyFbRes = adCloser.processAdTick(
            fbSvc,
            bmpWithPill,
            listOf(OcrItem("立即購買", Rect(400, 1900, 680, 1970)))
        )
        assertFalse("com.facebook.katana 在 32 秒內不得被 Step 4C 視覺掃描誤點: $earlyFbRes", earlyFbRes is AdStepResult.ClickedCloseOrSkip)

        // 2. Meta Web Preview (Preview of ...) 在 38 秒遇到早期視覺黑名單 (994, 187) 時，Step 4D 必須解鎖點擊幾何 X
        adCloser.clearRedirectMemory()
        adCloser.onEnterAdMode()
        lastLabelField.set(adCloser, "右上角略過鈕(▶|)")
        lastClickMsField.setLong(adCloser, System.currentTimeMillis() - 1_000L)
        adCloser.markRecentRedirect(Point(994, 187), fromExternalApp = true)
        adCloser.onEnterAdMode(preserveRedirectState = true)
        hasRecentRedirField.setBoolean(adCloser, false)
        retTimeField.setLong(adCloser, System.currentTimeMillis() - 15_000L)
        earlyBlkAtField.setLong(adCloser, System.currentTimeMillis() - 15_000L)
        startField.setLong(adCloser, System.currentTimeMillis() - 38_000L)

        val previewBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(35, 35, 38))
            drawWhiteGeometricX(this, 994, 187, arm = 18)
        }
        val previewOcr = listOf(OcrItem("Preview of brand.com", Rect(100, 140, 620, 200)))
        val previewRes = adCloser.processAdTick(fbSvc, previewBmp, previewOcr)
        assertTrue("Meta Web Preview 應透過相位升級繞過早期視覺黑名單點擊 X: $previewRes", previewRes is AdStepResult.ClickedCloseOrSkip)
        assertEquals("Meta預覽關閉(幾何X)", (previewRes as AdStepResult.ClickedCloseOrSkip).sourceLabel)

        // 3. Skip 後卡死的 Meta 落地頁 (雙11水箱補貨目, elapsed=44s, lastClick>=12s)：使用 forceEscapeAdPackage=true 並於 2 次吞鍵後強退
        val stuckHandler = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val blankBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        stuckHandler.onEnterAdMode()
        startField.setLong(stuckHandler, System.currentTimeMillis() - 44_000L)
        closeClicksField.setInt(stuckHandler, 1)
        lastClickMsField.setLong(stuckHandler, System.currentTimeMillis() - 15_000L)
        lastBackMsField.setLong(stuckHandler, 0L)

        val stuckOcr = listOf(OcrItem("雙11水箱補貨目", Rect(260, 140, 820, 200)))
        val b1 = stuckHandler.processAdTick(fbSvc, blankBmp, stuckOcr)
        assertTrue("第 1 次應派發 META_POST_SKIP_STUCK 安全返回: $b1", b1 is AdStepResult.WatchdogBackTriggered)
        verify(exactly = 1) { fbSvc.safeNavigateBack(any(), any(), true) }

        lastBackMsField.setLong(stuckHandler, 0L)
        val b2 = stuckHandler.processAdTick(fbSvc, blankBmp, stuckOcr)
        assertTrue("第 2 次應派發返回鍵: $b2", b2 is AdStepResult.WatchdogBackTriggered)

        lastBackMsField.setLong(stuckHandler, 0L)
        val b3 = stuckHandler.processAdTick(fbSvc, blankBmp, stuckOcr)
        assertTrue("吞鍵 2 次後應提前強退 META_POST_SKIP_STUCK 而非苦等 65 秒 Watchdog: $b3", b3 is AdStepResult.ForceBringGameToFront)
        assertTrue((b3 as AdStepResult.ForceBringGameToFront).reason.startsWith("META_POST_SKIP_STUCK"))
    }

    @Test
    fun test03_cornerOcrXRepeatHistoryIsolatedFromPriorSkipAndStillBlacklistsAfterTwoRealXClicks() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val svc = createMockService("com.linecorp.LGWKTW")
        val blankBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }

        adCloser.onEnterAdMode()
        val startField = AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
        val lastBackMsField = AdCloserHandler::class.java.getDeclaredField("lastBackActionTimeMs").apply { isAccessible = true }

        // 1. 前階段點擊 OCR[Skip] @ (929, 192)
        startField.setLong(adCloser, System.currentTimeMillis() - 16_000L)
        val skipClick = adCloser.processAdTick(svc, blankBmp, listOf(OcrItem("Skip", Rect(890, 170, 968, 214))))
        assertTrue(skipClick is AdStepResult.ClickedCloseOrSkip)

        // 2. 後階段首次點擊 OCR-角落[X] @ (985, 193)（距 (929, 192) 僅 56px < 64.8px 半徑），絕不可在首次點擊即誤封自身！
        startField.setLong(adCloser, System.currentTimeMillis() - 32_000L)
        lastBackMsField.setLong(adCloser, 0L)
        val firstXClick = adCloser.processAdTick(svc, blankBmp, listOf(OcrItem("X", Rect(965, 173, 1005, 213))))
        assertTrue(firstXClick is AdStepResult.ClickedCloseOrSkip)
        assertEquals("OCR-角落[X]", (firstXClick as AdStepResult.ClickedCloseOrSkip).sourceLabel)
        assertFalse("首次點擊 OCR-角落[X] 不得被先前 Skip 歷史連坐封鎖", adCloser.isInvalidOrBlacklisted(985, 193))
        assertNull("首次點擊不應產生 [黑名單] 事件", adCloser.consumeLastBlacklistEventDiag())

        // 3. 連續第 2 次真實點擊同一無效 OCR-角落[X] @ (985, 193) -> 必須正確觸發 repeat=2 封鎖（維持 v1.15.90 合約）
        val secondXClick = adCloser.processAdTick(svc, blankBmp, listOf(OcrItem("X", Rect(965, 173, 1005, 213))))
        assertTrue(secondXClick is AdStepResult.ClickedCloseOrSkip)
        assertTrue("連點 2 次無效 OCR-角落[X] 必須納入黑名單", adCloser.isInvalidOrBlacklisted(985, 193))
        val diag = adCloser.consumeLastBlacklistEventDiag()
        assertNotNull(diag)
        assertTrue("診斷事件應記錄 repeat=2: $diag", diag!!.contains("repeat=2"))
    }

    @Test
    fun test04_nextAdPodGrantsBoundedWatchdogExtensionAndClearsClickHistory() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2640
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val svc = createMockService("com.linecorp.LGWKTW")
        val blankBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }

        adCloser.onEnterAdMode()
        assertEquals(65, adCloser.getEffectiveWatchdogLimitSec(65))

        val startField = AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
        val wasLoadingField = AdCloserHandler::class.java.getDeclaredField("wasAdLoading").apply { isAccessible = true }
        val clickedHistoryField = AdCloserHandler::class.java.getDeclaredField("clickedHistory").apply { isAccessible = true }
        val cornerHistoryField = AdCloserHandler::class.java.getDeclaredField("cornerOcrXClickHistory").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (clickedHistoryField.get(adCloser) as MutableList<Point>).add(Point(985, 193))
        @Suppress("UNCHECKED_CAST")
        (cornerHistoryField.get(adCloser) as MutableList<Point>).add(Point(985, 193))

        // 1. 第 60 秒點擊左上角 OCR[Next Ad →] 切換下一段廣告
        startField.setLong(adCloser, System.currentTimeMillis() - 60_000L)
        val res = adCloser.processAdTick(
            svc,
            blankBmp,
            listOf(OcrItem("Next Ad →", Rect(60, 160, 260, 214)))
        )
        assertTrue("應點擊 Next Ad 換卡: $res", res is AdStepResult.ClickedCloseOrSkip)

        // 2. 限額獲得 +15 秒寬限 (65 -> 80)；即使同時 wasAdLoading=true 亦鎖定總上限 +20 秒 (65 -> 85)
        assertEquals(80, adCloser.getEffectiveWatchdogLimitSec(65))
        wasLoadingField.setBoolean(adCloser, true)
        assertEquals(85, adCloser.getEffectiveWatchdogLimitSec(65))

        // 3. 前一段點擊歷史必須被清除，確保第二段廣告不被汙染
        @Suppress("UNCHECKED_CAST")
        assertTrue((clickedHistoryField.get(adCloser) as List<*>).isEmpty())
        @Suppress("UNCHECKED_CAST")
        assertTrue((cornerHistoryField.get(adCloser) as List<*>).isEmpty())
    }

    @Test
    fun test05_nonSponsoredLeftGeoXBlocksStatusBarYAndRecentsLogPrioritizesLineWalkCard() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ocr = OcrRecognizer()
        val sw = 1080
        val sh = 2340

        // 1. 非 Sponsored 廣告於頂部狀態列安全線上方 (79, 62 | y=2.6%) 的幾何 X 雜訊，Step 7A3 絕不可誤點
        val adCloser = AdCloserHandler(ocr, NodeInspector(), TemplateMatcher(), AppConfig(ctx))
        val svc = createMockService("com.linecorp.LGWKTW")
        val statusNoiseBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 30, 35))
            drawWhiteGeometricX(this, 79, 62, arm = 12)
        }
        adCloser.onEnterAdMode()
        AdCloserHandler::class.java.getDeclaredField("adStartTimeMs").apply { isAccessible = true }
            .setLong(adCloser, System.currentTimeMillis() - 20_000L)

        val geoRes = adCloser.processAdTick(
            svc,
            statusNoiseBmp,
            listOf(OcrItem("基金投資風險", Rect(200, 300, 600, 360)))
        )
        val clickedStatusBarGeoX = (geoRes as? AdStepResult.ClickedCloseOrSkip)?.let {
            it.sourceLabel == "左上角幾何X" && it.bounds.centerY() < (sh * 0.036f).toInt()
        } ?: false
        assertFalse("非 Sponsored 廣告嚴禁點擊 y < 3.6% 狀態列區之左上角幾何X: $geoRes", clickedStatusBarGeoX)

        // 2. Level 3 describeRecentsCardsForLog 必須過濾系統介面雜訊並將《LINE 散步趣》置頂保留
        fun mockNode(label: String, cx: Int, cy: Int): AccessibilityNodeInfo {
            return mockk(relaxed = true) {
                every { isVisibleToUser } returns true
                every { text } returns label
                every { contentDescription } returns null
                every { packageName } returns "com.sec.android.app.launcher"
                every { childCount } returns 0
                every { getBoundsInScreen(any()) } answers {
                    val r = firstArg<Rect>()
                    r.set(cx - 50, cy - 30, cx + 50, cy + 30)
                }
            }
        }

        val children = listOf(
            mockNode("更多選項", 980, 300),
            mockNode("4 個運作中的應用程式", 220, 300),
            mockNode("關閉全部", 540, 2100),
            mockNode("側螢幕面板", 1040, 800),
            mockNode("Chrome", 180, 420),
            mockNode("YouTube", 360, 420),
            mockNode("Settings", 520, 420),
            mockNode("Gmail", 660, 420),
            mockNode("Calendar", 790, 420),
            mockNode("LINE 散步趣", 990, 420)
        )
        val rootNode = mockk<AccessibilityNodeInfo>(relaxed = true) {
            every { isVisibleToUser } returns false
            every { packageName } returns "com.sec.android.app.launcher"
            every { childCount } returns children.size
            every { getChild(any()) } answers { children[firstArg()] }
        }
        val spiedSvc = spyk(AutoAdAccessibilityService()) {
            every { getSafeRootNode() } returns rootNode
            every { windows } returns emptyList()
        }
        val summary = spiedSvc.describeRecentsCardsForLog(sw, sh)
        assertTrue("多工診斷摘要必須優先保留 LINE 散步趣: $summary", summary.contains("LINE 散步趣"))
        assertFalse("不應被系統『更多選項』占滿前排: $summary", summary.contains("更多選項"))
        assertFalse("不應被系統『關閉全部』占滿前排: $summary", summary.contains("關閉全部"))
        assertFalse("不應被系統『側螢幕面板』占滿前排: $summary", summary.contains("側螢幕面板"))
    }
}
