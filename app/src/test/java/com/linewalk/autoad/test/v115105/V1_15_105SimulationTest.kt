package com.linewalk.autoad.test.v115105

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import io.mockk.verify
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
 * v1.15.105 Robolectric 模擬驗證測試（針對實錄影片 `other_1797337196637.mp4` 之三大根因修復）：
 * 1. Unity Ads 隱私權彈窗（「與您隱私權相關的訊息」「全網退出」「檢舉廣告」）優先點擊左上 [返回]，無鈕時強制安全返回鍵，絕不點擊「全網退出」。
 * 2. 獨立 `AdChoices` 白頁直接發送強制返回鍵退回廣告，嚴禁誤點空白內容。
 * 3. 底部具藍色進度條之品牌廣告（FedEx）在播放期間絕不觸發 `SwipedToReveal`、`備援盲點` 或提早強退，並於 `X` 出現時秒點關閉。
 * 4. 使用者自訂 90 秒 (`maxAdWaitSeconds = 90`) 時，`46s`–`75s` 絕不提前觸發盲點或 `ForceBringGameToFront` 重啟 App，直到 `>= 90s` 才啟動看門狗。
 * 5. `NodeInspector` 全面排除「全網退出」「檢舉廣告」「AdChoices」「隱私權政策」等陷阱節點。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_105SimulationTest {

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        } catch (_: Throwable) {
        }
    }

    private fun createMockService(fgPkg: String = "com.unity3d.ads"): AutoAdAccessibilityService {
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

    private fun setHandlerField(handler: AdCloserHandler, name: String, value: Any?) {
        val field = AdCloserHandler::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(handler, value)
    }

    private fun paintBottomBlueProgressBar(bmp: Bitmap, fillRatio: Float = 0.35f) {
        val w = bmp.width
        val h = bmp.height
        val barTop = (h - 12).coerceAtLeast(0)
        val fillEndX = (w * fillRatio).toInt().coerceIn(0, w)
        val blue = Color.rgb(30, 175, 240)
        val track = Color.rgb(70, 75, 80)
        for (y in barTop until h) {
            for (x in 0 until w) {
                bmp.setPixel(x, y, if (x < fillEndX) blue else track)
            }
        }
    }

    @Test
    fun test01_unityPrivacySheetClicksTopLeftBackAndNeverClicksOptOut() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 90 }
        try {
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val svc = createMockService("com.linecorp.LGWKTW")
            val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

            val privacyOcr = listOf(
                OcrItem("返回", Rect(55, 420, 180, 495)),
                OcrItem("與您隱私權相關的訊息", Rect(240, 820, 920, 960)),
                OcrItem("請求您的資料", Rect(360, 1120, 720, 1200)),
                OcrItem("檢舉廣告", Rect(160, 1260, 420, 1340)),
                OcrItem("全網退出", Rect(90, 1780, 320, 1860)),
                OcrItem("我們的隱私權政策", Rect(90, 2240, 480, 2320)),
                OcrItem("Unity Ads", Rect(420, 2420, 660, 2490))
            )

            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 8_000L)
            val res1 = handler.processAdTick(svc, bmp, privacyOcr)
            assertTrue("應點擊隱私權彈窗左上角 [返回], got=$res1", res1 is AdStepResult.ClickedCloseOrSkip)
            assertEquals("隱私權頁面[返回]", (res1 as AdStepResult.ClickedCloseOrSkip).sourceLabel)
            coVerify(exactly = 1) { svc.clickRect(match { it.centerX() < 200 && it.centerY() < 600 }, any(), any()) }

            // 若無明確「返回」文字按鈕時，應直接安全返回且絕不點擊「全網退出」
            val svcNoBtn = createMockService("com.unity3d.ads")
            val privacyNoBackOcr = privacyOcr.drop(1)
            val res2 = handler.processAdTick(svcNoBtn, bmp, privacyNoBackOcr)
            assertTrue("無返回按鈕時應發送安全返回鍵, got=$res2", res2 is AdStepResult.WatchdogBackTriggered)
            coVerify(exactly = 0) { svcNoBtn.clickRect(any(), any(), any()) }
            verify(exactly = 1) { svcNoBtn.safeNavigateBack(any(), true, true) }
        } finally {
            config.maxAdWaitSeconds = 65
        }
    }

    @Test
    fun test02_adChoicesWhiteScreenNavigatesBackWithoutClick() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 90 }
        try {
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val svc = createMockService("com.unity3d.ads")
            val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val adChoicesOcr = listOf(
                OcrItem("AdChoices", Rect(360, 140, 680, 230))
            )

            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 55_000L)
            val res = handler.processAdTick(svc, bmp, adChoicesOcr)
            assertTrue("AdChoices 白頁應立即發送強制安全返回鍵, got=$res", res is AdStepResult.WatchdogBackTriggered)
            assertEquals("AdChoices頁面安全返回鍵", (res as AdStepResult.WatchdogBackTriggered).actionLabel)
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }
            verify(exactly = 1) { svc.safeNavigateBack(any(), true, true) }
        } finally {
            config.maxAdWaitSeconds = 65
        }
    }

    @Test
    fun test03_fedExProgressBarAdNeverSwipesOrBlindTapsAndClicksXWhenReady() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 90 }
        try {
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val svc = createMockService("com.unity3d.ads")
            val sw = 1080
            val sh = 2640
            val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(65, 25, 115))
                paintBottomBlueProgressBar(this, fillRatio = 0.35f)
            }
            assertTrue("底部藍色進度條應被像素偵測器識別", handler.hasActiveBottomAdProgressBar(bmp, sw, sh))

            val fedExOcr = listOf(
                OcrItem("FedEx", Rect(160, 320, 340, 380)),
                OcrItem("清關不再是迷宮，FedEx 助您輕鬆通關", Rect(400, 120, 980, 480)),
                OcrItem("立即探索 ->", Rect(380, 2340, 700, 2450))
            )

            handler.onEnterAdMode()
            for (sec in listOf(15L, 49L, 73L)) {
                setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - sec * 1000L)
                val res = handler.processAdTick(svc, bmp, fedExOcr)
                assertTrue("${sec}s 底部進度條廣告不可滑動、盲點或提早強退, got=$res", res is AdStepResult.ScanningAd)
            }
            coVerify(exactly = 0) { svc.performSwipe(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { svc.clickRect(any(), any(), any()) }
            verify(exactly = 0) { svc.safeNavigateBack(any(), any(), any()) }

            // 78s 時右上出現真實關閉 X，應立即點擊關閉
            val xOcr = fedExOcr + OcrItem("X", Rect(960, 140, 1020, 200))
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 78_000L)
            val finishRes = handler.processAdTick(svc, bmp, xOcr)
            assertTrue("78s 出現 X 後應立即點擊關閉, got=$finishRes", finishRes is AdStepResult.ClickedCloseOrSkip)
        } finally {
            config.maxAdWaitSeconds = 65
        }
    }

    @Test
    fun test04_custom90SecondTimerRespectsFullBudgetWithoutEarlyAppRestart() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 90 }
        try {
            val handler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val svc = createMockService("com.linecorp.LGWKTW")
            val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
            val staticOcr = listOf(OcrItem("FedEx Logistics", Rect(300, 1200, 780, 1280)))

            handler.onEnterAdMode()
            // 46s 與 55s (< 45 + 25 = 70s) 不得觸發任何盲點或返回鍵強退
            for (sec in listOf(46L, 55L)) {
                setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - sec * 1000L)
                val res = handler.processAdTick(svc, bmp, staticOcr)
                assertTrue("設定 90s 時於 ${sec}s 不應觸發盲點或強退, got=$res", res is AdStepResult.ScanningAd)
            }

            // 75s (< 90s) 就算吞鍵達 2 次，仍不可提早升級 ForceBringGameToFront 重啟 App
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 75_000L)
            setHandlerField(handler, "swallowedEndCardBackAttempts", 2)
            setHandlerField(handler, "lastBackActionTimeMs", 0L)
            setHandlerField(handler, "lastFallbackCornerTimeMs", System.currentTimeMillis()) // 剛點過冷卻中，進返回鍵檢查
            val res75 = handler.processAdTick(svc, bmp, staticOcr)
            assertFalse("未滿 90s 前絕不可 ForceBringGameToFront 重啟 App: $res75", res75 is AdStepResult.ForceBringGameToFront)

            // 滿 91s (>= 90s) 時，看門狗應正常啟動強制退出
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 91_000L)
            setHandlerField(handler, "lastBackActionTimeMs", 0L)
            setHandlerField(handler, "watchdogForceBackAttempts", 2)
            val res91 = handler.processAdTick(svc, bmp, staticOcr)
            assertTrue("超過 90s 後 Watchdog 應啟動強制逃脫, got=$res91", res91 is AdStepResult.ForceBringGameToFront)
        } finally {
            config.maxAdWaitSeconds = 65
        }
    }

    @Test
    fun test05_nodeInspectorExcludesPrivacyAndAdChoicesTrapNodes() {
        val inspector = NodeInspector()
        val trapTexts = listOf("全網退出", "檢舉廣告", "AdChoices", "隱私權政策", "請求您的資料")
        for (txt in trapTexts) {
            val trapNode = mockk<AccessibilityNodeInfo>(relaxed = true) {
                every { isVisibleToUser } returns true
                every { packageName } returns "com.unity3d.ads"
                every { viewIdResourceName } returns "com.unity3d.ads:id/close_option"
                every { text } returns txt
                every { contentDescription } returns txt
                every { childCount } returns 0
                every { getBoundsInScreen(any()) } answers {
                    firstArg<Rect>().set(120, 1200, 620, 1300)
                }
            }
            assertNull("陷阱節點 ($txt) 必須被排除", inspector.findAdCloseNode(trapNode, 1080, 2640, isFullScreenAd = true))
        }
    }
}
