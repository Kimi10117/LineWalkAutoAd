package com.linewalk.autoad.test.v115103

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.engine.PatrolPhase
import com.linewalk.autoad.service.AutoAdAccessibilityService
import com.linewalk.autoad.vision.NodeInspector
import com.linewalk.autoad.vision.OcrItem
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.15.103 Robolectric 模擬驗證測試（嚴格防誤點外部 App、通知橫幅與動態島四層安全把關）：
 * 1. 徹底將 `jp.naver.line.android` (LINE 本體) 移出所有白名單、`safeNavigateBack` 與 `NodeInspector`，並於進入時零點擊極速切回散步趣。
 * 2. 底層 `AutoAdAccessibilityService.performClick` 與 `performSwipe` 建立前景套件硬閘門（非散步趣且非授權廣告模式一律封鎖）。
 * 3. 即時視窗層級遮擋檢查與永久動態島／極頂部狀態列防護（即使 `allowTopSafeZone = true` 仍嚴格攔截通知橫幅、DynamicSpot 與下拉通知列）。
 * 4. `IN_GAME_SCAN` 期間不再誤將 Facebook 自動切入 `AD_WATCHING`，獨立社群／Chrome App 全面移出 `KNOWN_AD_PACKAGES`。
 * 5. `startNextRound()` 保留「5張抽一次」跨輪連續逾時計數與 15 分鐘退避冷卻。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_103SimulationTest {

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
            every { hasActiveNotificationShadeOrTopBanner() } returns null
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

    private fun buildSpiedRealService(fgPkg: String, activeWindows: List<AccessibilityWindowInfo> = emptyList()): AutoAdAccessibilityService {
        val realSvc = Robolectric.buildService(AutoAdAccessibilityService::class.java).create().get()
        realSvc.lastCapturedWidth = 1080
        realSvc.lastCapturedHeight = 2640
        return spyk(realSvc) {
            every { isOwnMainActivityForeground() } returns false
            every { isDeviceLockedOrNonInteractive() } returns false
            every { getForegroundPackageName() } returns fgPkg
            every { windows } returns activeWindows
            every {
                dispatchGesture(any<GestureDescription>(), any<AccessibilityService.GestureResultCallback>(), any())
            } answers {
                val cb = secondArg<AccessibilityService.GestureResultCallback?>()
                cb?.onCompleted(firstArg())
                true
            }
        }
    }

    private fun mockWindow(
        pkg: String,
        type: Int,
        layer: Int,
        rect: Rect,
        isActive: Boolean = false
    ): AccessibilityWindowInfo {
        val rootNode = mockk<AccessibilityNodeInfo>(relaxed = true) {
            every { packageName } returns pkg
        }
        return mockk(relaxed = true) {
            every { this@mockk.type } returns type
            every { this@mockk.layer } returns layer
            every { this@mockk.isActive } returns isActive
            every { this@mockk.root } returns rootNode
            every { getBoundsInScreen(any()) } answers {
                firstArg<Rect>().set(rect)
            }
        }
    }

    @Test
    fun test01_lineMessengerBannedFromAllWhitelistsAndImmediatelyEscapesWithoutClick() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // 1. AppConfig 即使預存舊版偏好，仍會自動清除 jp.naver.line.android
        val prefs = ctx.getSharedPreferences("line_walk_auto_ad_prefs", Context.MODE_PRIVATE)
        prefs.edit().putStringSet("target_game_packages", setOf("com.linecorp.LGWKTW", "jp.naver.line.android")).commit()
        val config = AppConfig(ctx)
        assertFalse(config.targetGamePackages.contains("jp.naver.line.android"))
        assertTrue(config.targetGamePackages.contains("com.linecorp.LGWKTW"))
        assertFalse(AppConfig.DEFAULT_GAME_PACKAGES.contains("jp.naver.line.android"))
        assertFalse(AppConfig.isGamePackage("jp.naver.line.android"))
        assertTrue(AppConfig.isExternalSocialAppPackage("jp.naver.line.android"))
        assertTrue(AppConfig.isMessagingOrSensitiveExternalApp("jp.naver.line.android"))

        // 2. safeNavigateBack 不再對 jp.naver.line.android 觸發 GAME_PROTECT
        val realSvc = Robolectric.buildService(AutoAdAccessibilityService::class.java).create().get()
        val lineSvc = spyk(realSvc) {
            every { getForegroundPackageName() } returns "jp.naver.line.android"
            every { performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) } returns true
        }
        assertTrue("前景為 LINE 本體時不得被 GAME_PROTECT 拒絕", lineSvc.safeNavigateBack(minIntervalMs = 0L, allowInGame = false))
        assertNotEquals("GAME_PROTECT(jp.naver.line.android)", lineSvc.lastBackRejectReason)

        // 3. NodeInspector 徹底拒絕 jp.naver.line.android 內的「退出 / 離開 / 關閉 / X」節點
        val sw = 1080
        val sh = 2640
        val inspector = NodeInspector()
        for (dangerText in listOf("退出", "離開", "關閉", "X")) {
            val lineChatNode = mockk<AccessibilityNodeInfo>(relaxed = true) {
                every { isVisibleToUser } returns true
                every { packageName } returns "jp.naver.line.android"
                every { viewIdResourceName } returns "jp.naver.line.android:id/btn_leave_group"
                every { text } returns dangerText
                every { contentDescription } returns dangerText
                every { childCount } returns 0
                every { getBoundsInScreen(any()) } answers {
                    firstArg<Rect>().set(360, 1400, 720, 1520)
                }
            }
            assertNull("LINE 本體節點 ($dangerText) 必須一律拒絕", inspector.findAdCloseNode(lineChatNode, sw, sh, isFullScreenAd = true))
            assertNull("LINE 本體關鍵字節點 ($dangerText) 必須一律拒絕", inspector.findNodeByKeywords(lineChatNode, listOf(dangerText), sw, sh))
        }

        // 4. handleExternalAppGuard 遇到 jp.naver.line.android 零點擊立即切回 LINE 散步趣
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        val guardSvc = createMockService("jp.naver.line.android")
        svcFlow.value = guardSvc
        statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)
        try {
            engine.clearFullLogs()
            engine.handleExternalAppGuard(guardSvc, "jp.naver.line.android")
            coVerify(exactly = 0) { guardSvc.clickRect(any(), any(), any()) }
            verify(exactly = 1) { guardSvc.bringAppToFront("com.linecorp.LGWKTW") }
            assertTrue(engine.getFullLogsFormatted().contains("嚴禁點擊任何畫面，立即強制切回"))
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test02_hardwareGestureGatekeeperBlocksNonGamePackagesForClickAndSwipe() = runTest {
        val blockedPkgs = listOf(
            "jp.naver.line.android",
            "com.instagram.android",
            "com.facebook.orca",
            "com.android.chrome",
            "com.android.vending"
        )
        for (pkg in blockedPkgs) {
            val svc = buildSpiedRealService(pkg)
            svc.allowAdContainerGestures = true // 即使誤開啟廣告容器旗標，非廣告 App 仍必須全部攔截
            assertFalse("$pkg 不可允許 performClick", svc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = true))
            assertFalse("$pkg 不可允許 performSwipe", svc.performSwipe(540f, 1600f, 540f, 800f, 250L))
            assertEquals(2, svc.gestureBlockCount)
            verify(exactly = 0) { svc.dispatchGesture(any(), any(), any()) }
        }

        // com.facebook.katana 在非廣告模式 (allowAdContainerGestures = false) 下亦必須封鎖
        val fbNonAdSvc = buildSpiedRealService("com.facebook.katana")
        fbNonAdSvc.allowAdContainerGestures = false
        assertFalse(fbNonAdSvc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = true))
        verify(exactly = 0) { fbNonAdSvc.dispatchGesture(any(), any(), any()) }

        // 前景套件未知 (null) 時採 Fail-Closed 原則一律封鎖
        val nullFgSvc = spyk(Robolectric.buildService(AutoAdAccessibilityService::class.java).create().get()) {
            every { isOwnMainActivityForeground() } returns false
            every { isDeviceLockedOrNonInteractive() } returns false
            every { getForegroundPackageName() } returns null
        }
        nullFgSvc.lastCapturedWidth = 1080
        nullFgSvc.lastCapturedHeight = 2640
        assertFalse(nullFgSvc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = true))

        // 合法《LINE 散步趣》前景正常放行點擊與滑動
        val gameSvc = buildSpiedRealService("com.linecorp.LGWKTW")
        assertTrue(gameSvc.performClick(540f, 1200f, jitterPx = 0, allowTopSafeZone = false))
        assertTrue(gameSvc.performSwipe(540f, 1600f, 540f, 900f, 250L))
        verify(exactly = 2) { gameSvc.dispatchGesture(any(), any(), any()) }
    }

    @Test
    fun test03_dynamicIslandAndHeadsUpNotificationHardBlockedEvenWhenAllowTopSafeZoneTrue() = runTest {
        val fullScreenGameWin = mockWindow(
            pkg = "com.linecorp.LGWKTW",
            type = AccessibilityWindowInfo.TYPE_APPLICATION,
            layer = 1,
            rect = Rect(0, 0, 1080, 2640),
            isActive = true
        )
        val normalStatusBarWin = mockWindow(
            pkg = "com.android.systemui",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 5,
            rect = Rect(0, 0, 1080, 96)
        )

        // 1. 即使 allowTopSafeZone = true，頂部中央動態島 (540, 120) 與極頂部狀態列 (990, 40) 仍永久攔截
        val cleanGameSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, normalStatusBarWin))
        assertFalse("動態島中央區域永久封鎖", cleanGameSvc.performClick(540f, 120f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse("極頂部狀態列永久封鎖", cleanGameSvc.performClick(990f, 40f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse("禁止從狀態列頂部起滑下拉通知列", cleanGameSvc.performSwipe(540f, 40f, 540f, 800f, 250L))
        assertTrue("僅一般狀態列且在安全右側廣告關閉鈕 (990, 243) 應放行", cleanGameSvc.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true))

        // 2. 系統彈出 Heads-Up 浮動通知橫幅 [0, 0, 1080, 320] 時，右上角 (990, 243) 必須遭視窗層級遮擋攔截
        val headsUpBannerWin = mockWindow(
            pkg = "com.android.systemui",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 10,
            rect = Rect(0, 0, 1080, 320)
        )
        val headsUpSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, headsUpBannerWin))
        assertFalse(
            "Heads-Up 通知橫幅覆蓋時必須封鎖 (990, 243)",
            headsUpSvc.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true)
        )
        assertTrue(headsUpSvc.lastGestureBlockReason.contains("com.android.systemui"))

        // 3. DynamicSpot 展開卡片 [120, 40, 960, 280] 覆蓋頂部時，(540, 260) 與右側邊緣 (990, 243) 皆封鎖
        val dynamicSpotWin = mockWindow(
            pkg = "com.jamworks.dynamicspot",
            type = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
            layer = 12,
            rect = Rect(120, 40, 960, 280)
        )
        val dsSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, dynamicSpotWin))
        assertFalse(dsSvc.performClick(540f, 260f, jitterPx = 0, allowTopSafeZone = true))
        assertFalse(dsSvc.performClick(990f, 243f, jitterPx = 0, allowTopSafeZone = true))

        // 4. 系統下拉通知列展開 [0, 0, 1080, 2200] 時，連畫面中央點擊與巡邏都要阻擋
        val shadeWin = mockWindow(
            pkg = "com.android.systemui",
            type = AccessibilityWindowInfo.TYPE_SYSTEM,
            layer = 15,
            rect = Rect(0, 0, 1080, 2200)
        )
        val shadeSvc = buildSpiedRealService("com.linecorp.LGWKTW", listOf(fullScreenGameWin, shadeWin))
        assertEquals("SYSTEMUI_SHADE_OPEN", shadeSvc.hasActiveNotificationShadeOrTopBanner())
        assertFalse(shadeSvc.performClick(540f, 1300f, jitterPx = 0, allowTopSafeZone = false))
    }

    @Test
    fun test04_inGameScanNeverAutoEntersAdModeOnFacebookAndBlocksStandaloneSocialBrowsers() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        // 1. 獨立通訊／瀏覽器不再被視為合法廣告容器
        assertFalse(AppConfig.isAdPackage("com.instagram.android"))
        assertFalse(AppConfig.isAdPackage("com.facebook.orca"))
        assertFalse(AppConfig.isAdPackage("com.facebook.lite"))
        assertFalse(AppConfig.isAdPackage("com.android.chrome"))
        assertTrue(AppConfig.isAdPackage("com.facebook.katana"))

        // 2. 非廣告觀看狀態下遇到 Facebook，必須視為外部應用並強制安全退出
        val nonAdDecision = engine.evaluateForegroundPackage("com.facebook.katana", isWatchingAd = false)
        assertTrue(nonAdDecision.isExternal)
        assertFalse(nonAdDecision.regularClicksAllowed)
        assertEquals(AutomationEngine.GuardAction.SAFE_BACK_NAVIGATION, nonAdDecision.recommendedAction)

        // 3. 實際廣告觀看狀態下遇到 Meta Audience Network (com.facebook.katana) 才允許監控
        val adDecision = engine.evaluateForegroundPackage("com.facebook.katana", isWatchingAd = true)
        assertFalse(adDecision.isExternal)
        assertTrue(adDecision.regularClicksAllowed)

        // 4. executeSingleTick 於 IN_GAME_SCAN 遇到 com.facebook.katana 絕不可自動進入 AD_WATCHING 點擊畫面
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        val fbSvc = createMockService("com.facebook.katana")
        svcFlow.value = fbSvc
        statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true, state = EngineState.IN_GAME_SCAN)
        try {
            engine.executeSingleTick()
            assertNotEquals("IN_GAME_SCAN 期間遇到 Facebook 不可自動轉入 AD_WATCHING", EngineState.AD_WATCHING, engine.uiStatus.value.state)
            coVerify(exactly = 0) { fbSvc.clickRect(any(), any(), any()) }
            verify(exactly = 1) { fbSvc.bringAppToFront("com.linecorp.LGWKTW") }
        } finally {
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }

    @Test
    fun test05_fiveDrawTimeoutCooldownPersistsAcrossNextRound() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        engine.stop("測試前置重設")

        val sw = 1080
        val sh = 2640
        val gameSvc = createMockService("com.linecorp.LGWKTW")
        val svcFlow = serviceFlow()
        val origSvc = svcFlow.value
        svcFlow.value = gameSvc

        val config = AppConfig(ctx)
        val adCloserField = AutomationEngine::class.java.getDeclaredField("adCloserHandler").apply { isAccessible = true }
        val adCloser = adCloserField.get(engine) as com.linewalk.autoad.engine.AdCloserHandler
        val setHasShown = adCloser.javaClass.getDeclaredField("hasAdActuallyShown").apply { isAccessible = true }
        val setLoadingTicks = adCloser.javaClass.getDeclaredField("adLoadingTicks").apply { isAccessible = true }
        val setLoadStartedAt = adCloser.javaClass.getDeclaredField("adLoadStartedAtMs").apply { isAccessible = true }
        val currentPhaseField = AutomationEngine::class.java.getDeclaredField("currentPhase").apply { isAccessible = true }
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val loadingOcr = listOf(
            OcrItem("抽抽樂", Rect(420, 320, 660, 390)),
            OcrItem("載入中...", Rect(420, 1280, 660, 1350)),
            OcrItem("取消", Rect(460, 2380, 620, 2460))
        )

        try {
            config.apply {
                enableStepBottleTask = false
                enableMoveGaugeTask = false
                enableIdleRewardTask = false
                enableGachaTask = false
                enableBingoTask = false
                enableLotteryTask = true
                enableDailyMissionTask = false
                enableFriendGiftTask = false
                enableReceiveGiftTask = false
            }
            engine.startPatrol(resetRound = true)
            // 第 1 次 5張抽一次逾時
            engine.lastLotteryDrawAction = "5張抽一次"
            currentPhaseField.set(engine, PatrolPhase.LOTTERY)
            engine.isLotteryCompleted = false
            statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true, state = EngineState.AD_WATCHING)
            adCloser.onEnterAdMode()
            setHasShown.setBoolean(adCloser, false)
            setLoadingTicks.setInt(adCloser, 12)
            setLoadStartedAt.setLong(adCloser, System.currentTimeMillis() - 18_500L)
            engine.handleAdWatching(gameSvc, bmp, loadingOcr)
            assertEquals(1, engine.consecutiveFiveDrawLoadTimeouts)
            assertEquals(0L, engine.fiveDrawTimeoutCooldownUntilMs)

            // 跨入下一輪後，第 1 次的逾時計數不得被歸零
            statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true)
            engine.handleRoundCompletion(gameSvc)
            assertEquals("跨輪後連續 5張抽逾時計數必須保留", 1, engine.consecutiveFiveDrawLoadTimeouts)

            // 第 2 次 5張抽一次逾時即觸發 15 分鐘冷卻
            engine.lastLotteryDrawAction = "5張抽一次"
            currentPhaseField.set(engine, PatrolPhase.LOTTERY)
            engine.isLotteryCompleted = false
            statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true, state = EngineState.AD_WATCHING)
            adCloser.onEnterAdMode()
            setHasShown.setBoolean(adCloser, false)
            setLoadingTicks.setInt(adCloser, 12)
            setLoadStartedAt.setLong(adCloser, System.currentTimeMillis() - 18_500L)
            engine.handleAdWatching(gameSvc, bmp, loadingOcr)
            assertEquals(2, engine.consecutiveFiveDrawLoadTimeouts)
            assertTrue("跨輪連續第 2 次逾時必須啟動 15 分鐘退避冷卻", engine.fiveDrawTimeoutCooldownUntilMs > System.currentTimeMillis())

            // 再進入下一輪時，冷卻截止時間仍必須完整保留
            val savedCooldown = engine.fiveDrawTimeoutCooldownUntilMs
            statusFlowOf(engine).value = statusFlowOf(engine).value.copy(isRunning = true)
            engine.handleRoundCompletion(gameSvc)
            assertEquals("跨輪後 15 分鐘退避冷卻時間不可被清空", savedCooldown, engine.fiveDrawTimeoutCooldownUntilMs)
            assertFalse(config.enableStepBottleTask)
        } finally {
            config.enableStepBottleTask = true
            config.enableMoveGaugeTask = true
            config.enableIdleRewardTask = true
            config.enableGachaTask = true
            config.enableBingoTask = true
            config.enableDailyMissionTask = true
            config.enableFriendGiftTask = true
            config.enableReceiveGiftTask = true
            svcFlow.value = origSvc
            engine.stop("測試清理")
        }
    }
}
