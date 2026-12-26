package com.linewalk.autoad.test.v115109

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AdCloserHandler
import com.linewalk.autoad.engine.AdStepResult
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.MatchedNode
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.TemplateMatchResult
import com.linewalk.autoad.vision.TemplateMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
 * v1.15.109 Robolectric 模擬驗證測試（針對 Flip 5 v1.15.108 實機診斷日誌 log_20261226_191047.txt）：
 * 1. 跨廣告幾何 X 晚段誤觸（>=35s 觸發外部跳轉達 2 次）於整支廣告期間持續冷卻，同時維持早段誤觸於 35s 解除之相容契約。
 * 2. AD_WATCHING Step 4B 嚴禁誤點《LINE 散步趣》領獎彈窗中央下半部的糖果「跳過廣告」鈕（554, 1693），同時放行右上角真實略過鈕。
 * 3. 空白標籤之泛型 `skip-close` 節點在 12s 前且無獎勵提示時忽略，滿 12s、已有獎勵文字或具文字/描述時正常點擊。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_109SimulationTest {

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

    @Test
    fun test01_latePhaseCrossAdGeoRedirectCoolsDownBeyond35sWhileEarlyRedirectStillReleasesAt35s() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val matcher = mockk<TemplateMatcher>(relaxed = true) {
                coEvery { detectCornerFastForwardSkip(any(), any(), any()) } returns null
                coEvery { detectCornerGrayCircleCloseX(any(), any()) } returns null
                coEvery { detectCornerGeometricX(any(), any(), any(), any()) } answers {
                    val blacklist = secondArg<(Int, Int) -> Boolean>()
                    when {
                        !blacklist(139, 234) -> TemplateMatchResult(0.9f, Rect(115, 210, 163, 258), "左上角幾何X")
                        !blacklist(958, 152) -> TemplateMatchResult(0.9f, Rect(934, 128, 982, 176), "右上角幾何X")
                        else -> null
                    }
                }
            }
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), matcher, config)
            val svc = createMockService("com.linecorp.LGWKTW")
            setHandlerField(handler, "currentScreenWidth", 1080)
            setHandlerField(handler, "currentScreenHeight", 2640)

            val leftGeoRect = Rect(115, 210, 163, 258)
            val rightGeoRect = Rect(934, 128, 982, 176)

            // 1. 模擬 2 支廣告於晚段 (51s / 54s) 在 (139,234) 與 (958,152) 觸發外部跳轉
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 51_000L)
            handler.recordAndClick(svc, leftGeoRect, label = "左上角幾何X")
            handler.markRecentRedirect(Point(139, 234), fromExternalApp = true)

            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 54_000L)
            handler.recordAndClick(svc, rightGeoRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(958, 152), fromExternalApp = true)

            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 51_000L)
            handler.recordAndClick(svc, leftGeoRect, label = "左上角幾何X")
            handler.markRecentRedirect(Point(139, 234), fromExternalApp = true)

            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 54_000L)
            handler.recordAndClick(svc, rightGeoRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(958, 152), fromExternalApp = true)

            // 2. 第 3 支廣告在 37s 與 52s 仍應抑制晚段假幾何 X，到達 65s 解除
            handler.onEnterAdMode()
            assertTrue("晚段連跳後 37s 應持續冷卻左上角幾何X", handler.isCrossAdGeoXCoolingDown(139, 234, elapsedSec = 37))
            assertTrue("晚段連跳後 52s 應持續冷卻右上角幾何X", handler.isCrossAdGeoXCoolingDown(958, 152, elapsedSec = 52))
            assertFalse("到達上限 65s 應解除冷卻", handler.isCrossAdGeoXCoolingDown(139, 234, elapsedSec = 65))
            assertFalse("到達上限 65s 應解除冷卻", handler.isCrossAdGeoXCoolingDown(958, 152, elapsedSec = 65))

            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 37_000L)
            val tickRes = handler.processAdTick(svc, bmp, emptyList())
            assertFalse("冷卻期間 37s 不應點擊假幾何X: $tickRes", tickRes is AdStepResult.ClickedCloseOrSkip)

            // 3. 早段 (10s) 連跳 2 次之座標仍維持 15s 冷卻、35s 解除之相容行為
            val earlyRect = Rect(875, 415, 925, 465)
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 10_000L)
            handler.recordAndClick(svc, earlyRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(900, 440), fromExternalApp = true)

            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 10_000L)
            handler.recordAndClick(svc, earlyRect, label = "右上角幾何X")
            handler.markRecentRedirect(Point(900, 440), fromExternalApp = true)

            assertTrue("早段連跳後 15s 應冷卻", handler.isCrossAdGeoXCoolingDown(900, 440, elapsedSec = 15))
            assertFalse("早段連跳後 35s 應解除冷卻", handler.isCrossAdGeoXCoolingDown(900, 440, elapsedSec = 35))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_adWatchingStep4BNeverClicksGameCandySkipButtonAtCenterLowerBand() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val matcher = mockk<TemplateMatcher>(relaxed = true) {
                coEvery { detectCornerFastForwardSkip(any(), any(), any()) } returns null
                coEvery { detectCornerGrayCircleCloseX(any(), any()) } returns null
                coEvery { detectCornerGeometricX(any(), any(), any(), any()) } returns null
                every { findCoralPinkButton(any(), any(), any(), any()) } returns null
                every { findPopupBonusBadgeAdButton(any()) } returns null
            }
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), matcher, config)
            val svc = createMockService("com.linecorp.LGWKTW")
            setHandlerField(handler, "currentScreenWidth", 1080)
            setHandlerField(handler, "currentScreenHeight", 2640)

            // 1. 中央下半部 (554, 1693) 之遊戲糖果「跳過廣告」鈕不得被 Step 4B 誤點
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 41_000L)
            val candySkipOcr = listOf(OcrItem("跳過廣告", Rect(460, 1660, 648, 1726)))
            val candyRes = handler.processAdTick(svc, bmp, candySkipOcr)

            assertTrue("應辨識已回到散步趣領獎彈窗: $candyRes", candyRes is AdStepResult.ReturnedToGame)
            assertEquals("已回到散步趣領獎彈窗", (candyRes as AdStepResult.ReturnedToGame).label)
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }

            // 2. 右上角真實廣告略過鈕 (900, 190)「跳過廣告」仍應正常點擊
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 12_000L)
            val realAdSkipOcr = listOf(OcrItem("跳過廣告", Rect(820, 160, 980, 220)))
            val realRes = handler.processAdTick(svc, bmp, realAdSkipOcr)

            assertTrue("右上角真實略過鈕應正常點擊: $realRes", realRes is AdStepResult.ClickedCloseOrSkip)
            assertEquals("OCR[跳過廣告]", (realRes as AdStepResult.ClickedCloseOrSkip).sourceLabel)
            coVerify(exactly = 1) { svc.clickRect(any(), any(), any()) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test03_earlyBlankSkipCloseNodeIgnoredBefore12sAndClickedAfter12sOrWithReward() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val matcher = mockk<TemplateMatcher>(relaxed = true) {
                coEvery { detectCornerFastForwardSkip(any(), any(), any()) } returns null
                coEvery { detectCornerGrayCircleCloseX(any(), any()) } returns null
                coEvery { detectCornerGeometricX(any(), any(), any(), any()) } returns null
            }
            val blankSkipNode = MatchedNode(
                label = "Node[id=skip-close, txt=, desc=]",
                bounds = Rect(950, 134, 1012, 196),
                viewId = "com.example.ads:id/skip-close",
                text = "",
                contentDesc = ""
            )
            val labeledSkipNode = MatchedNode(
                label = "Node[id=skip-close, txt=, desc=Close]",
                bounds = Rect(950, 134, 1012, 196),
                viewId = "skip-close",
                text = "",
                contentDesc = "Close"
            )
            var currentNode: MatchedNode = blankSkipNode
            val nodeInspector = mockk<NodeInspector>(relaxed = true) {
                every { findAdCloseNode(any(), any(), any(), any(), any()) } answers { currentNode }
            }
            val handler = AdCloserHandler(OcrRecognizer(), nodeInspector, matcher, config)
            val svc = createMockService("com.linecorp.LGWKTW")
            setHandlerField(handler, "currentScreenWidth", 1080)
            setHandlerField(handler, "currentScreenHeight", 2640)

            // 1. 5s 且無獎勵文字 -> 忽略空白 skip-close 節點
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 5_000L)
            val earlyRes = handler.processAdTick(svc, bmp, emptyList())
            assertFalse("12s 前不應點擊空白 skip-close 節點: $earlyRes", earlyRes is AdStepResult.ClickedCloseOrSkip)

            // 2. 12s -> 放行空白 skip-close 節點
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 12_000L)
            val matureRes = handler.processAdTick(svc, bmp, emptyList())
            assertTrue("12s 起應放行 skip-close 節點: $matureRes", matureRes is AdStepResult.ClickedCloseOrSkip)

            // 3. 6s 但已出現「已獲得獎勵」OCR -> 放行空白 skip-close 節點
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 6_000L)
            val rewardedOcr = listOf(OcrItem("已獲得獎勵", Rect(40, 80, 320, 140)))
            val rewardRes = handler.processAdTick(svc, bmp, rewardedOcr)
            assertTrue("已獲得獎勵時應放行 skip-close 節點: $rewardRes", rewardRes is AdStepResult.ClickedCloseOrSkip)

            // 4. 6s 無獎勵文字但節點具 contentDescription="Close" -> 立即放行
            currentNode = labeledSkipNode
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 6_000L)
            val descRes = handler.processAdTick(svc, bmp, emptyList())
            assertTrue("具明確 Close 描述的 skip-close 節點應立即放行: $descRes", descRes is AdStepResult.ClickedCloseOrSkip)
        } finally {
            bmp.recycle()
        }
    }
}
