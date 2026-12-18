package com.linewalk.autoad.test.v115106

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
import io.mockk.slot
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.15.106 Robolectric 模擬驗證測試（針對 SM-F731N v1.15.105 實機日誌三大問題修復）：
 * 1. 非試玩影片與 Shopee 電商廣告不觸發 SwipedToReveal 盲滑，真實試玩關鍵字廣告仍可正常滑動。
 * 2. 系統桌面短暫過場 (`com.sec.android.app.launcher`) 與高信心關閉節點 (`closebtnimg` / `Close`) 單次事件不被拉黑。
 * 3. `NON_GAME_OR_AD_PKG_GUARD` 觸發外部套件拉回時不計入 `timeoutForceEscapeCount` 與 `[計時強退]`。
 * 4. 抽抽樂中獎結果畫面關閉第 1–3 次維持鎖定底部 `[關閉]` 按鈕，不漂移至背景右上角。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_106SimulationTest {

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

    private fun getEngineField(engine: AutomationEngine, name: String): Any? {
        val field = AutomationEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
        return field.get(engine)
    }

    @Suppress("UNCHECKED_CAST")
    private fun serviceFlow(): MutableStateFlow<AutoAdAccessibilityService?> {
        val field = AutoAdAccessibilityService::class.java.getDeclaredField("_instance").apply { isAccessible = true }
        return field.get(null) as MutableStateFlow<AutoAdAccessibilityService?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    @Test
    fun test01_nonPlayableVideoAndShopeeAdNeverTriggersRevealSwipeWhilePlayableStillWorks() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            // 1. Shopee 電商影片廣告（即使出現類似試玩字眼或單純電商優惠文案）於 22s 絕不觸發 SwipedToReveal
            val shopeeHandler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val shopeeSvc = createMockService("com.linecorp.LGWKTW")
            shopeeHandler.onEnterAdMode()
            setHandlerField(shopeeHandler, "adStartTimeMs", System.currentTimeMillis() - 22_000L)

            val shopeeOcr = listOf(
                OcrItem("Shopee 蝦皮商城", Rect(160, 420, 720, 490)),
                OcrItem("領取免運券", Rect(220, 1200, 760, 1280)),
                OcrItem("限時蝦幣回饋", Rect(240, 1340, 740, 1410))
            )
            val shopeeRes = shopeeHandler.processAdTick(shopeeSvc, bmp, shopeeOcr)
            assertFalse("Shopee 廣告不得觸發 SwipedToReveal", shopeeRes is AdStepResult.SwipedToReveal)
            coVerify(exactly = 0) { shopeeSvc.performSwipe(any(), any(), any(), any(), any()) }

            // 2. 無試玩關鍵字的純影片廣告於 24s 同樣不得觸發 SwipedToReveal
            val videoHandler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val videoSvc = createMockService("com.linecorp.LGWKTW")
            videoHandler.onEnterAdMode()
            setHandlerField(videoHandler, "adStartTimeMs", System.currentTimeMillis() - 24_000L)

            val plainVideoOcr = listOf(
                OcrItem("品牌限時活動", Rect(220, 540, 820, 620)),
                OcrItem("精選商品特賣", Rect(240, 1180, 780, 1250))
            )
            val videoRes = videoHandler.processAdTick(videoSvc, bmp, plainVideoOcr)
            assertFalse("無試玩關鍵字影片廣告不得觸發 SwipedToReveal", videoRes is AdStepResult.SwipedToReveal)
            coVerify(exactly = 0) { videoSvc.performSwipe(any(), any(), any(), any(), any()) }

            // 3. 明確具備試玩關鍵字（如「試玩」且無商店/電商標記）於 22s 仍正常觸發 SwipedToReveal
            val playableHandler = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val playableSvc = createMockService("com.linecorp.LGWKTW")
            playableHandler.onEnterAdMode()
            setHandlerField(playableHandler, "adStartTimeMs", System.currentTimeMillis() - 22_000L)

            val playableOcr = listOf(
                OcrItem("立即試玩體驗", Rect(300, 1200, 780, 1280))
            )
            val playableRes = playableHandler.processAdTick(playableSvc, bmp, playableOcr)
            assertTrue("明確試玩廣告於 22s 應維持可觸發 SwipedToReveal", playableRes is AdStepResult.SwipedToReveal)
            coVerify(exactly = 1) { playableSvc.performSwipe(any(), any(), any(), any(), any()) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test02_launcherTransitionAndHighConfidenceCloseNodeNeverBlacklistedOnSingleEvent() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(ctx).apply { maxAdWaitSeconds = 65 }
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            // A. 點擊高信心節點 closebtnimg 後，短暫過場切到系統桌面 (launcher) 絕不可反推將 (987,165) 拉黑
            val handlerA = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val launcherSvc = createMockService("com.sec.android.app.launcher")
            handlerA.onEnterAdMode()
            setHandlerField(handlerA, "adStartTimeMs", System.currentTimeMillis() - 26_000L)

            val closeRect = Rect(950, 125, 1025, 205) // center (987, 165)
            handlerA.recordAndClick(launcherSvc, closeRect, label = "Node[id=closebtnimg, txt=, desc=Close]")

            val res = handlerA.processAdTick(launcherSvc, bmp, emptyList())
            assertTrue("過場切換至系統桌面應回傳 ForceBringGameToFront", res is AdStepResult.ForceBringGameToFront)
            assertFalse(
                "系統桌面過場絕不可把 closebtnimg (987,165) 寫入無效座標黑名單",
                handlerA.isInvalidOrBlacklisted(987, 165)
            )

            // B. SwipedToReveal 後 4.5s 內外部跳轉只歸因於該次試玩滑動，不誤拉黑先前高信心關閉節點
            val handlerB = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            val adSvcB = createMockService("com.linecorp.LGWKTW")
            handlerB.onEnterAdMode()
            handlerB.recordAndClick(adSvcB, closeRect, label = "Node[id=closebtnimg, txt=, desc=Close]")
            setHandlerField(handlerB, "lastRevealSwipeTimeMs", System.currentTimeMillis() - 2_000L)
            handlerB.markRecentRedirect(clickedPoint = null, fromExternalApp = true)
            assertFalse(
                "滑動揭露 4.5 秒內之外部跳轉不得拉黑先前點擊座標",
                handlerB.isInvalidOrBlacklisted(987, 165)
            )

            // C. 高信心節點即使發生 1 次獨立外部跳轉（非預期 Skip 標籤也需 >= 2 次才拉黑），推過 3.5s 短暫冷卻後仍保留信任，不被永久拉黑
            val handlerC = AdCloserHandler(OcrRecognizer(), NodeInspector(), TemplateMatcher(), config)
            handlerC.onEnterAdMode()
            handlerC.recordAndClick(adSvcB, closeRect, label = "Node[id=closebtnimg, txt=, desc=Close]")
            handlerC.markRecentRedirect(Point(987, 165), fromExternalApp = true)
            setHandlerField(handlerC, "lastRedirectReturnTimeMs", System.currentTimeMillis() - 4_000L)
            assertFalse(
                "高信心 Close 節點單次跳轉不得一擊永久拉黑",
                handlerC.isInvalidOrBlacklisted(987, 165)
            )

            // 同一高信心位置第 2 次無效跳轉才永久納入黑名單（即使超過 3.5s 冷卻仍維持封鎖）
            handlerC.recordAndClick(adSvcB, closeRect, label = "Node[id=closebtnimg, txt=, desc=Close]")
            handlerC.markRecentRedirect(Point(987, 165), fromExternalApp = true)
            setHandlerField(handlerC, "lastRedirectReturnTimeMs", System.currentTimeMillis() - 4_000L)
            assertTrue(
                "高信心節點連續 2 次引發跳轉後才應永久納入黑名單",
                handlerC.isInvalidOrBlacklisted(987, 165)
            )
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun test03_nonGamePkgGuardPullsBackWithoutCountingAsWatchdogTimeout() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.clearFullLogs()
        engine.timeoutForceEscapeCount = 0

        val mockSvc = createMockService("com.shopee.tw")
        val bmp = Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

        try {
            val handler = getEngineField(engine, "adCloserHandler") as AdCloserHandler
            handler.onEnterAdMode()
            setHandlerField(handler, "adStartTimeMs", System.currentTimeMillis() - 22_000L)
            setEngineField(engine, "lastActiveGamePackage", "com.linecorp.LGWKTW")
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING)

            engine.handleAdWatching(mockSvc, bmp, emptyList())

            assertEquals("外部套件拉回不得累計 timeoutForceEscapeCount", 0, engine.timeoutForceEscapeCount)
            assertEquals("觸發外部套件拉回後應恢復 IN_GAME_SCAN", EngineState.IN_GAME_SCAN, engine.uiStatus.value.state)

            verify(atLeast = 1) { mockSvc.safeNavigateBack(minIntervalMs = 400L) }
            verify(atLeast = 1) { mockSvc.bringAppToFront("com.linecorp.LGWKTW") }

            val logs = engine.getFullLogsFormatted()
            assertTrue(
                "日誌應寫入 [防護] 廣告監控期間前景切換至外部套件 (com.shopee.tw |",
                logs.contains("[防護] 廣告監控期間前景切換至外部套件 (com.shopee.tw |")
            )
            assertFalse("外部套件拉回不可寫入誤導性 [計時強退]", logs.contains("[計時強退]"))
        } finally {
            bmp.recycle()
            engine.stop("測試清理")
        }
    }

    @Test
    fun test04_lotteryResultCloseKeepsTargetingBottomCloseOnAttempts1To3() = runTest(timeout = 30.seconds) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        engine.clearFullLogs()

        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        val ocrField = AutomationEngine::class.java.getDeclaredField("ocrRecognizer").apply { isAccessible = true }
        val origOcr = ocrField.get(engine)

        val clickedRects = mutableListOf<Rect>()
        val mockSvc = createMockService("com.linecorp.LGWKTW")
        coEvery { mockSvc.captureScreenBitmap() } answers {
            Bitmap.createBitmap(1080, 2640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        }
        val rectSlot = slot<Rect>()
        coEvery { mockSvc.clickRect(capture(rectSlot), any(), any()) } answers {
            clickedRects.add(Rect(rectSlot.captured))
            true
        }

        val lotteryWinOcr = listOf(
            OcrItem("10獎", Rect(430, 620, 650, 690)),
            OcrItem("中獎囉！", Rect(360, 720, 720, 780)),
            OcrItem("獲得 1 枚金幣", Rect(340, 820, 740, 880)),
            OcrItem("X", Rect(940, 290, 1020, 365)),
            OcrItem("關閉", Rect(160, 2010, 920, 2130)) // cy = 2070 (0.784f of 2640)
        )
        val spiedOcr = spyk(OcrRecognizer()).apply {
            coEvery { recognize(any()) } returns lotteryWinOcr
            every { findCenterRewardModalCloseButton(any(), any()) } returns null
            every { findInGameAnnouncementModalCloseButton(any(), any()) } returns null
        }

        try {
            svcFlow.value = mockSvc
            ocrField.set(engine, spiedOcr)
            setEngineField(engine, "hasClickedLotteryAdReward", true)
            setEngineField(engine, "lotteryResultCloseAttempts", 0)
            setEngineField(engine, "lotteryResultRewardWaitTicks", 0)
            statusFlowOf(engine).value = EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN)

            repeat(3) {
                engine.executeSingleTick()
            }

            assertEquals("連續執行 3 次 Tick 應點擊 3 次結果關閉鈕", 3, clickedRects.size)
            clickedRects.forEachIndexed { idx, rect ->
                assertTrue(
                    "第 ${idx + 1} 次關閉應鎖定底部 [關閉] (cy >= 1900)，實際 cy=${rect.centerY()}",
                    rect.centerY() >= 1900
                )
                assertFalse(
                    "第 ${idx + 1} 次關閉絕不可漂移點擊背景右上角 X (cy=${rect.centerY()})",
                    rect.centerY() < 600
                )
            }
            assertEquals(3, getEngineField(engine, "lotteryResultCloseAttempts"))
        } finally {
            ocrField.set(engine, origOcr)
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }
}
