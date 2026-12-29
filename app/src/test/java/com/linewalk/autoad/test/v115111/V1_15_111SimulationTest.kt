package com.linewalk.autoad.test.v115111

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
import kotlin.time.Duration.Companion.seconds

/**
 * v1.15.111 Robolectric 模擬驗證測試（針對 Flip 5 v1.15.110 實機診斷日誌 log_v115110_20261229_161423.txt）：
 * 1. Step 4B 拒絕畫面中央互動廣告 OCR[Next Step (55s)] 與非頂部無倒數 OCR[Next]，同時維持頂部左上角 OCR[Next Ad ->] 放行。
 * 2. NodeInspector 拒絕右下角 Node[id=nextbtn, desc=Next coin] 與非頂部通用 Next 節點，同時放行頂部 Next Ad -> 與 Close 節點。
 * 3. AdCloserHandler 頂部中央動態島預過濾對齊閘門 4 (y < 8.5% + 抖動餘裕)，預先擋下 (854, 222) 且不影響真實左右上角按鈕。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_111SimulationTest {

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

    private fun createVisibleNode(
        pkg: String,
        viewId: String,
        text: String?,
        desc: String?,
        bounds: Rect
    ): AccessibilityNodeInfo {
        return mockk(relaxed = true) {
            every { isVisibleToUser } returns true
            every { packageName } returns pkg
            every { viewIdResourceName } returns viewId
            every { this@mockk.text } returns text
            every { contentDescription } returns desc
            every { childCount } returns 0
            every { getBoundsInScreen(any()) } answers {
                firstArg<Rect>().set(bounds)
            }
        }
    }

    @Test
    fun test01_step4bRejectsMidScreenNextStepCountdownAndNonTopNextWhileAllowingTopNextAd() = runTest(timeout = 30.seconds) {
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
            val svc = createMockService("com.linecorp.LGWKTW")

            // 1. 畫面中央互動廣告 OCR[Next Step (55s)] @ (531, 1661) 嚴禁點擊
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 8_000L)
            val midCountdownRes = handler.processAdTick(
                svc,
                bmp,
                listOf(OcrItem("Next Step (55s)", Rect(400, 1620, 662, 1702)))
            )
            assertFalse("不得點擊畫面中央 Next Step (55s): $midCountdownRes", midCountdownRes is AdStepResult.ClickedCloseOrSkip)
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }

            // 2. 畫面中央無倒數 OCR[Next] @ (530, 1660) 亦嚴禁點擊
            val midBareNextRes = handler.processAdTick(
                svc,
                bmp,
                listOf(OcrItem("Next", Rect(460, 1620, 600, 1700)))
            )
            assertFalse("不得點擊非頂部通用 Next: $midBareNextRes", midBareNextRes is AdStepResult.ClickedCloseOrSkip)
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }

            // 3. 頂部左上角多段換卡 OCR[Next Ad ->] 應維持正常放行
            val topNextAdRes = handler.processAdTick(
                svc,
                bmp,
                listOf(OcrItem("Next Ad ->", Rect(60, 160, 260, 214)))
            )
            assertTrue("頂部左上角 Next Ad -> 應正常點擊: $topNextAdRes", topNextAdRes is AdStepResult.ClickedCloseOrSkip)
            coVerify(exactly = 1) { svc.clickRect(match { it.centerX() == 160 && it.centerY() == 187 }, any(), any()) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_nodeInspectorRejectsBottomNextCoinAndNonTopGenericNextWhileAllowingTopNextAdAndClose() = runTest(timeout = 30.seconds) {
        val inspector = NodeInspector()
        val sw = 1080
        val sh = 2640
        val adPkg = "com.linecorp.LGWKTW"

        val bottomNextCoin = createVisibleNode(
            pkg = adPkg,
            viewId = "$adPkg:id/nextbtn",
            text = "",
            desc = "Next coin",
            bounds = Rect(940, 2200, 1052, 2308)
        )
        assertNull(
            "右下角 Node[id=nextbtn, desc=Next coin] 必須拒絕",
            inspector.findAdCloseNode(bottomNextCoin, sw, sh, isFullScreenAd = true)
        )

        val bottomGenericNext = createVisibleNode(
            pkg = adPkg,
            viewId = "$adPkg:id/cta_btn",
            text = "",
            desc = "Next",
            bounds = Rect(900, 2100, 1040, 2220)
        )
        assertNull(
            "非頂部通用 Next 節點必須拒絕",
            inspector.findAdCloseNode(bottomGenericNext, sw, sh, isFullScreenAd = true)
        )

        val topNextAd = createVisibleNode(
            pkg = adPkg,
            viewId = "$adPkg:id/pod_btn",
            text = "Next Ad ->",
            desc = "",
            bounds = Rect(40, 160, 240, 220)
        )
        val matchedTopNext = inspector.findAdCloseNode(topNextAd, sw, sh, isFullScreenAd = true)
        assertNotNull("頂部 Next Ad -> 節點應正常命中", matchedTopNext)
        assertEquals("Next Ad ->", matchedTopNext?.text)

        val closeNode = createVisibleNode(
            pkg = adPkg,
            viewId = "$adPkg:id/close_btn",
            text = "",
            desc = "Close",
            bounds = Rect(950, 170, 1030, 250)
        )
        val matchedClose = inspector.findAdCloseNode(closeNode, sw, sh, isFullScreenAd = true)
        assertNotNull("右上角 Close 節點應正常命中", matchedClose)
        assertEquals("Close", matchedClose?.contentDesc)
    }

    @Test
    fun test03_dynamicIslandPreFilterMatchesGate4CeilingAndKeepsRealCornersAllowed() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx)
        val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
        val sw = 1080
        val sh = 2640
        setHandlerField(handler, "currentScreenWidth", sw)
        setHandlerField(handler, "currentScreenHeight", sh)

        assertTrue("實機 (854, 222) 應遭一般預過濾擋下", handler.isInvalidOrBlacklisted(854, 222))
        assertTrue("實機 (854, 222) 應遭明確 OCR 預過濾擋下", handler.isInvalidOrBlacklistedForExplicitOcrClose(854, 222))
        assertTrue(
            "實機 (854, 222) 應遭預覽頂欄 OCR 關閉排除",
            handler.isPreviewHeaderOcrCloseExcluded(854, 222, emptyList(), sw, sh, previewHeaderMaxY = 400)
        )
        assertFalse(
            "實機 (854, 222) 不得繞過早期視覺黑名單",
            handler.canBypassEarlyVisualSkipBlacklist(854, 222, elapsedSec = 20)
        )

        assertFalse("真實右上角 (960, 192) 應正常放行", handler.isInvalidOrBlacklisted(960, 192))
        assertFalse("真實左上角 (85, 192) 應正常放行", handler.isInvalidOrBlacklisted(85, 192))
    }
}
