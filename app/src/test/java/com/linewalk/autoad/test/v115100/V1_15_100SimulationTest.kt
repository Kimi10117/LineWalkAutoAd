package com.linewalk.autoad.test.v115100

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.linewalk.autoad.engine.AutomationEngine
import com.linewalk.autoad.engine.EngineState
import com.linewalk.autoad.engine.EngineUiStatus
import com.linewalk.autoad.ui.FloatingOverlayService
import com.linewalk.autoad.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * v1.15.100 Robolectric 模擬驗證測試（開啟點擊時強制直向螢幕，不得轉向）：
 * 1. `FloatingOverlayService.shouldLockPortrait` 於運行中且非鎖屏／AOD 待機回傳 true，停止或鎖屏待機回傳 false。
 * 2. `FloatingOverlayService.syncPortraitOrientationLock` 同步主懸浮窗與 1x1 透明穿透強制直向圖層，並具冪等與潔淨卸除特性。
 * 3. `clickWithOverlayPassthrough` 暫時隱藏主懸浮窗期間，`orientationLockView` 仍保持可見且維持直向鎖定；`onDestroy` 完全清理。
 * 4. `MainActivity.syncActivityPortraitLock` 隨 `EngineUiStatus` 動態鎖定與解除 `SCREEN_ORIENTATION_PORTRAIT`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1_15_100SimulationTest {

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        } catch (_: Throwable) {
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun statusFlowOf(engine: AutomationEngine): MutableStateFlow<EngineUiStatus> {
        val field = AutomationEngine::class.java.getDeclaredField("_uiStatus").apply { isAccessible = true }
        return field.get(engine) as MutableStateFlow<EngineUiStatus>
    }

    @Test
    fun test01_shouldLockPortraitMatchesRunningAndStandbyStates() {
        assertFalse(
            "未啟動點擊時不應強制直向",
            FloatingOverlayService.shouldLockPortrait(
                EngineUiStatus(isRunning = false, state = EngineState.IDLE)
            )
        )
        assertTrue(
            "遊戲巡邏運行中應強制直向",
            FloatingOverlayService.shouldLockPortrait(
                EngineUiStatus(isRunning = true, state = EngineState.IN_GAME_SCAN, statusDetail = "巡邏中")
            )
        )
        assertTrue(
            "廣告監控中應強制直向防止橫向廣告轉向",
            FloatingOverlayService.shouldLockPortrait(
                EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING, statusDetail = "[廣告] 播放中")
            )
        )
        assertTrue(
            "設定保護暫停點擊但仍為開啟狀態時應維持直向",
            FloatingOverlayService.shouldLockPortrait(
                EngineUiStatus(
                    isRunning = true,
                    state = EngineState.IN_GAME_SCAN,
                    statusDetail = "[等待] 位於助手主畫面，已暫停點擊保護設定...",
                    overlaySafeDetail = "[等待] 保護設定暫停中"
                )
            )
        )
        assertFalse(
            "螢幕鎖定或 AOD 待機時應解除直向鎖定",
            FloatingOverlayService.shouldLockPortrait(
                EngineUiStatus(
                    isRunning = true,
                    state = EngineState.IN_GAME_SCAN,
                    statusDetail = "[待機] 螢幕鎖定/AOD 待機中，暫停操作...",
                    overlaySafeDetail = "[待機] 螢幕鎖定暫停中"
                )
            )
        )
    }

    @Test
    fun test02_overlaySyncsPortraitOrientationAndDedicatedLockViewLifecycle() {
        val serviceController = Robolectric.buildService(FloatingOverlayService::class.java).create()
        val overlaySvc = serviceController.get()
        try {
            val rootLp = overlaySvc.layoutParams!!
            assertFalse(overlaySvc.isPortraitLockActive)
            assertNull(overlaySvc.orientationLockView)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, rootLp.screenOrientation)

            overlaySvc.syncPortraitOrientationLock(true)
            assertTrue("開啟點擊後 isPortraitLockActive 應為 true", overlaySvc.isPortraitLockActive)
            assertEquals(
                "主懸浮窗應同步鎖定直向",
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                rootLp.screenOrientation
            )
            val firstLockView = overlaySvc.orientationLockView
            val firstLockLp = overlaySvc.orientationLockParams
            assertNotNull("應建立 1x1 系統級強制直向圖層", firstLockView)
            assertNotNull(firstLockLp)
            assertEquals(1, firstLockLp!!.width)
            assertEquals(1, firstLockLp.height)
            assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, firstLockLp.type)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, firstLockLp.screenOrientation)
            assertTrue((firstLockLp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
            assertTrue((firstLockLp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0)
            assertTrue((firstLockLp.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0)

            // 重複呼叫應具冪等性，不重複疊加視窗
            overlaySvc.syncPortraitOrientationLock(true)
            assertSame(firstLockView, overlaySvc.orientationLockView)

            // 停止或進入鎖屏待機應立即解除直向鎖定
            overlaySvc.syncPortraitOrientationLock(false)
            assertFalse(overlaySvc.isPortraitLockActive)
            assertNull(overlaySvc.orientationLockView)
            assertNull(overlaySvc.orientationLockParams)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, rootLp.screenOrientation)
        } finally {
            serviceController.destroy()
        }
    }

    @Test
    fun test03_passthroughHideKeepsDedicatedPortraitLockViewActiveAndDestroyCleansUp() = runTest {
        val serviceController = Robolectric.buildService(FloatingOverlayService::class.java).create()
        val overlaySvc = serviceController.get()
        try {
            overlaySvc.syncPortraitOrientationLock(true)
            Shadows.shadowOf(overlaySvc.mainLooper).idle()
            val rootView = overlaySvc.rootView!!
            FloatingOverlayService.overlayScreenBounds.set(0, 0, 200, 200)

            var rootVisibleDuringClick = true
            var lockViewVisibleDuringClick = false
            var lockOrientationDuringClick = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

            val job = launch(Dispatchers.Default) {
                FloatingOverlayService.clickWithOverlayPassthrough(Rect(20, 20, 60, 60)) {
                    rootVisibleDuringClick = (rootView.visibility == View.VISIBLE)
                    lockViewVisibleDuringClick = (overlaySvc.orientationLockView?.visibility == View.VISIBLE)
                    lockOrientationDuringClick =
                        overlaySvc.orientationLockParams?.screenOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            while (job.isActive) {
                Shadows.shadowOf(overlaySvc.mainLooper).idle()
                Thread.sleep(20L)
            }
            job.join()

            assertFalse("點擊穿透期間主懸浮窗應暫時隱藏", rootVisibleDuringClick)
            assertTrue("點擊穿透期間獨立強制直向圖層必須維持可見", lockViewVisibleDuringClick)
            assertEquals(
                "點擊穿透期間必須持續維持 SCREEN_ORIENTATION_PORTRAIT",
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                lockOrientationDuringClick
            )
            assertEquals(View.VISIBLE, rootView.visibility)
        } finally {
            FloatingOverlayService.overlayScreenBounds.setEmpty()
            serviceController.destroy()
            assertNull("銷毀服務後必須清理強制直向圖層", overlaySvc.orientationLockView)
            assertFalse(overlaySvc.isPortraitLockActive)
        }
    }

    @Test
    fun test04_mainActivityTracksPortraitOrientationWithEngineStatus() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val engine = AutomationEngine.getInstance(ctx)
        val statusFlow = statusFlowOf(engine)
        val origStatus = statusFlow.value

        val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = activityController.get()
            statusFlow.value = EngineUiStatus(isRunning = false, state = EngineState.IDLE)
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)

            statusFlow.value = EngineUiStatus(isRunning = true, state = EngineState.AD_WATCHING, statusDetail = "[廣告] 播放中")
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(
                "開啟點擊時 MainActivity 必須鎖定 SCREEN_ORIENTATION_PORTRAIT",
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                activity.requestedOrientation
            )

            statusFlow.value = EngineUiStatus(
                isRunning = true,
                state = EngineState.IN_GAME_SCAN,
                statusDetail = "[待機] 螢幕鎖定/AOD 待機中，暫停操作...",
                overlaySafeDetail = "[待機] 螢幕鎖定暫停中"
            )
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(
                "進入鎖屏待機時 MainActivity 應解除直向鎖定",
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                activity.requestedOrientation
            )

            statusFlow.value = EngineUiStatus(isRunning = false, state = EngineState.IDLE)
            Shadows.shadowOf(activity.mainLooper).idle()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
        } finally {
            statusFlow.value = origStatus
            activityController.pause().stop().destroy()
        }
    }
}
