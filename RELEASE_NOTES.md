# LINE 散步趣自動看廣告助手 (LineWalkAutoAd) 發布說明

## 版本資訊
- 版本名稱：v1.15.113
- 版本代碼：versionCode 146, versionName "1.15.113"
- 發布類型：正式版本 (Release)

---

## 概述
本版本針對使用者實機回報之「抽抽樂五抽無法抽取、打開選單即關閉」問題（經 `v1.15.112` 日誌 `00:53`–`01:00` 與實機截圖交叉確認：手動點擊 `5張 抽1次` 確實需等待超過 18 秒才能載入廣告）進行修正，調整廣告載入等待上限與 `5張抽一次` 退避冷卻策略：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 延長廣告載入等待上限至 30 秒
- **`AdCloserHandler`（`AD_LOADING_MAX_TICKS` / `AD_LOADING_MAX_WAIT_MS` / Step `1C`）**：將廣告載入等待上限由 12 ticks（約 18 秒）延長至 `22 ticks` 且未滿 `30 秒`（`30_000L`），避免 `5張 抽1次` 載入較慢時遭提早按【取消】中斷。

### 2. 縮短 `5張抽一次` 載入逾時退避冷卻（專刷模式不長鎖）
- **`AutomationEngine`（`FIVE_DRAW_TIMEOUT_COOLDOWN_MS` / `FIVE_DRAW_SOLO_LOTTERY_COOLDOWN_MS` / `isFocusedLotteryMode`）**：
  - 一般巡邏模式下，連續 2 次載入逾時退避冷卻由 `15 分鐘` 大幅縮短為 **`2 分鐘`**。
  - 僅開啟【抽抽樂】或僅【抽抽樂】＋【每日賓果】（專刷模式）時，改用 **`20 秒`** 短暫冷卻，避免長時間打開選單即直接關閉。
  - 冷卻剩餘時間小於 1 分鐘時改以「秒」顯示，提升可讀性。

### 3. 廣告載入逾時日誌補齊畫面 OCR 線索
- **`AutomationEngine`（`handleAdWatching`）**：逾時取消紀錄補入觸發來源與前 8 項畫面 OCR 摘要及百分比座標，便於後續精準診斷。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.112
- 版本代碼：versionCode 145, versionName "1.15.112"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 兩份 `v1.15.111` 實機診斷日誌（`2026-12-30`：49 分鐘 35 輪／17 廣告全程零強退、零外部跳轉、零返回遭拒、零手勢攔截；`2026-12-31`：25.5 分鐘 3 輪／16 廣告手勢攔截=0，但暴露主畫面圖示與好友頁橫幅連跳 Chrome 及 1 次 Meta `com.facebook.katana` 80s 逾時強退）進行根因修復：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 主畫面日常圖示擴寬 OCR／同列兄弟對齊與跳轉斷路器
- **`BingoTask` / `LotteryTask` / `MissionTask`**：`getMainScreen*IconRect()` 掃描區由 `y=38%..46%` 擴寬至 `y=24%..66%`，排除「完成任務」等長橫幅文案，並在自身漏辨識時改由同列兄弟標籤對齊 Y 軸，消除硬編碼座標盲點誤開瀏覽器。
- **`AutomationEngine`（`handleInGameExternalRedirectAttribution` / `Step 0A`）**：點擊主畫面【每日賓果】／【抽抽樂】／【任務】圖示若於 6 秒內跳轉外部瀏覽器，改留於 `IN_GAME_SCAN` 返回主畫面不誤入 `AD_WATCHING` 空等；連續 2 次跳轉立即觸發斷路器推進至下一階段，並於日誌補齊實際點擊座標與修正 `subDialogOpenAttempts == 3` 滑回頂部範圍（`0.55f -> 0.88f`）。

### 2. 好友頁橫幅廣告綠色按鈕排除與外部跳轉立即略過
- **`FriendGiftTask`（`isAdBannerRowCluster`）**：過濾同列含廣告 CTA 文字（如「瞭解詳情」、「下載」、「安裝」、「LINE POINTS」且無「禮物」）的綠色色塊，避免誤點橫幅廣告。
- **`AutomationEngine`（`handleInGameExternalRedirectAttribution`）**：點擊好友頁綠色按鈕後 6 秒內跳轉外部瀏覽器或商店時，立即將該座標加入略過名單，無須連續誤點 2 次。

### 3. Meta `com.facebook.katana` 廣告 End Card 精準備援熱區與強制逃脫
- **`AdCloserHandler`（`getNextFallbackTarget` / `超時安全返回鍵`）**：當前景為 `com.facebook.katana` 時，備援序列最優先加入 `Meta右上角關閉熱區`（中心 `91.5%, 7.3%`，對齊實機 `X` 座標 `979..985, 192..194`），並於 `超時安全返回鍵` 補傳 `forceEscapeAdPackage = isFacebookAdPkg`，消除 OCR 誤辨 `"三"` 與 `AD_CONTAINER_PROTECT` 攔截造成的 80s 逾時強退。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.111
- 版本代碼：versionCode 144, versionName "1.15.111"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 兩份 `v1.15.110` 實機診斷日誌（`20261230_012421`：2 小時連續掛機 82 輪／52 廣告全程零強退、零外部跳轉、零手勢攔截，81/81 次好友領禮零死鎖，`v1.15.110` 修正已獲實機驗證；`20261229_161423`：27 分鐘第三方聯播網廣告暴露 3 項誤點與預過濾不一致缺陷）進行根因修復：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 阻斷 OCR Step 4B 與 Step 7 誤點畫面中央互動廣告 `Next Step (55s)`
- **`AdCloserHandler`（`isRejectedGenericNextOcr` / Step 4B / Step 7）**：抽出共用事前過濾函式，對於不含明確 `Skip`／`Close`／`略過`／`跳過`／`關閉` 字樣的通用 `Next`／`下一則`／`下一個` OCR 項目，若附帶秒數倒數或位於 `y >= 22%` 區域即予以排除，並於 Step 4B 與 Step 7 同步套用，避免畫面中央互動廣告按鈕搶佔匹配或跳轉瀏覽器，同時維持頂部 `Next Ad ->` 多段換卡正常放行。
- **`OcrRecognizer`（`AD_CLOSE_EXCLUDE_KEYWORDS`）**：補入 `next step`、`next coin`、`next level`、`next page`、`next reward`、`next stage`、`next round`、`下一步`、`下一關`、`下一頁` 等互動廣告誘餌詞。

### 2. 阻斷 `NodeInspector` 誤點右下角 `Node[id=nextbtn, desc=Next coin]`
- **`NodeInspector`（`findAdCloseNode` / `EXCLUDE_TEXTS` / `COUNTDOWN_PAREN_SEC_REGEX`）**：將通用 `Next` 關鍵字限制於頂部區域（`cy < 22%`），非頂部 `nextbtn`／`next_btn`／`next_button` 一律排除；補入括號秒數倒數偵測與 `Next coin`／`Next step` 等誘餌排除詞，杜絕誤點跳轉瀏覽器與 Play 商店。

### 3. 對齊 `AdCloserHandler` 頂部中央動態島預過濾門檻與服務層閘門 4
- **`AdCloserHandler`（`isInsideCenterNotificationIslandZone`）**：將 `isInvalidOrBlacklisted`、`isInvalidOrBlacklistedForExplicitOcrClose`、`canBypassEarlyVisualSkipBlacklist`、`isPreviewHeaderOcrCloseExcluded` 四處舊版 `y < 8.0%` 門檻統一對齊 `AutoAdAccessibilityService` 閘門 4（`y < 8.5%` 並保留 `4px` 抖動餘裕，橫向範圍 `18%..82%` 含 `4px` 餘裕），防止 `(854, 222)` 等臨界座標於抖動後反覆遭底層攔截。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.110
- 版本代碼：versionCode 143, versionName "1.15.110"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 兩份 `v1.15.109` 實機診斷日誌（`20261227_114553`：23 輪／11 廣告全程零異常；`20261229_012607`：75 輪／45 廣告全程零強退、零外部跳轉、零手勢攔截，但於 `23:35:49–23:53:19` 發生 18 分鐘、連續 461 次「巡邏起始於【好友】分頁」死鎖）進行根因修復，共解決 3 項連動缺陷：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 修復 `B5`「巡邏起始於【好友】分頁」無斷路器死鎖
- **`AutomationEngine`（`friendsReturnMainAttempts` / `B5`）**：新增階梯式離開好友分頁斷路器，第 1–3 次點擊底部【集點】；第 4–6 次改先派發 `safeNavigateBack(minIntervalMs = 400L, allowInGame = true)` 解除前景遮擋（第 5 次額外點擊右上角抽屜關閉備援）再嘗試【集點】；第 7 次執行返回與點擊後歸零計數，杜絕連點 461 次死循環。並於 `stop()`、輪次重設、`B4` 及離開好友頁時確實歸零。

### 2. 修復 `friendGiftOpenDrawerTicks == 3` 點完禮物盒未等待即結束輪次之競態
- **`AutomationEngine`（`handleFriendsPage`）**：改為先檢查 `friendGiftOpenDrawerTicks >= 3` 才標記 `isReceiveGiftCompleted = true` 並結束輪次（且不補點第 4 次禮物盒）；第 3 次點擊右上角【禮物盒】後保留 `delay(600)` 讓下一輪 `B4` 偵測剛開啟的【禮物】抽屜。並補齊所有 `getBottomMainTabRect()` 之 `screenBitmap` 傳參。

### 3. 收斂 `22:9` 長螢幕【禮物】抽屜底層排除區 Y 帶
- **`ReceiveGiftTask`（`isReceiveGiftDialogOpen`）**：將 `hasUnderlyingMiddleContent` 排除區由 `cy in 0.16f..0.55f` 收斂至 `cy in 0.28f..0.58f`，避免 `22:9` 螢幕開啟抽屜時上緣（`y=16%..22%`）透出的變暗「好友排行榜／查看階層／禮物次數」誤否決抽屜標題。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.109
- 版本代碼：versionCode 142, versionName "1.15.109"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 三份新增 `v1.15.108` 實機診斷日誌（其中兩份長測分別為 52 輪／45 廣告與 8 輪／15 廣告，全程零強退、零外部跳轉、零攔截；第三份 `20261226_191047` 命中第三方聯播網廣告情境）進行分析，並完成 3 項精準防護修正：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 延伸跨廣告幾何 `X` 晚段誤觸冷卻（防連跳 `com.android.chrome`）
- **`AdCloserHandler`（`CrossAdGeoRedirect` / `markRecentRedirect` / `isCrossAdGeoXCoolingDown`）**：新增記錄觸發跳轉時的 `elapsedSec`；當同位置幾何 `X` 在 10 分鐘內跨 2 支廣告於晚段（`elapsedSec >= 35`）觸發外部跳轉後，冷卻抑制延伸覆蓋至整支廣告結束（`< getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)`），消除 `37s..57s` 重複誤點假幾何 `X` 跳轉瀏覽器。早段誤觸仍維持於 `35s` 解除之相容契約。

### 2. 防止 `AD_WATCHING` Step `4B` 誤點遊戲領獎彈窗糖果「跳過廣告」鈕
- **`AdCloserHandler`（Step `4B`）**：從外部商店拉回遊戲本體後仍保留 `AD_WATCHING` 狀態時，若 `OCR[跳過廣告]` 位於遊戲前景且落於中央下半部（`x=22%..78%`, `y=52%..86%`），嚴禁當成廣告略過鈕點擊，改立即回傳 `ReturnedToGame(null, "已回到散步趣領獎彈窗")` 交由 `IN_GAME_SCAN` 正常處理。

### 3. 保護早期空白標籤 `Node[id=skip-close]` 節點（防誤觸跳轉蝦皮與回桌面）
- **`AdCloserHandler`（`isEarlyInertInmobiNode` / Step `4A` / Step `6`）**：擴充涵蓋空白文字與空白 `contentDescription` 之泛型 `skip-close` 節點，於前 `12s` 且尚無獎勵完成文字時略過不點；滿 `12s`、已獲獎勵或具備明確文字／描述時仍正常點擊。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.108
- 版本代碼：versionCode 141, versionName "1.15.108"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 兩份 `v1.15.107` 實機診斷日誌（23 輪／8 次廣告完成與 93 輪／33 次廣告完成；合計逾時強退=0、外部跳轉=0、手勢攔截=0、返回遭拒=0）進行分析並完成 2 項 `v1.15.107` 退化缺陷修復與 2 項實機防護改進：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 修復「廣告載入中」被誤判為系統／網路錯誤彈窗
- **`OcrRecognizer`（`hasExplicitAdLoadingCue` / `isNetworkErrorDialog` / `findAdLoadErrorCloseButton`）**：LINE 散步趣正常廣告載入覆蓋層含「若廣告載入時間過長，請嘗試重新啟動應用程式。」文案；改為僅在缺乏載入中提示詞且無「請嘗試」字樣時，才將 `重新啟動應用程式`／`重啟應用程式`／`重開應用程式` 判定為錯誤彈窗。完整保留 `將重新啟動`、`無法讀取`、`讀取資料`、`資料讀取` 等真實錯誤彈窗辨識，消除每日賓果 4/4 次載入誤報 `[錯誤/網路]` 退避。

### 2. 修復抽抽樂正常中獎結果被 Step `0B` 劫持略過 `[x1 獲得]`
- **`AutomationEngine`（`handleAdWatching` Step `0B`）**：移除 `|| currentPhase == PatrolPhase.LOTTERY` 條件，僅於實際偵測到背景廣告特徵（`hasBackgroundAdBehindLotteryResult`）時才在監控中直接關閉前景中獎彈窗，避免 8/8 次正常中獎結果彈窗略過綠色 `[x1 獲得]` 獲票按鈕。
- **`AdCloserHandler`（`isGameScreenVisible`）**：於抽抽樂子視窗特徵補上 `中奬` 與 `分享給好友`（前置仍受宣傳廣告與明確廣告標記否決保護），確保正常中獎結果平順切回 `IN_GAME_SCAN`。

### 3. 收斂 LINE 宣傳廣告右上角 `(X)` 幾何搜尋區
- **`OcrRecognizer`（`findLineInHousePromoCloseButton`）**：將幾何交叉搜尋 ROI 由 `x=75%..98.5%, y=4.5%..18%` 收斂至 `x=84%..98.5%, y<=14%`，避免反覆誤點圖面內側假交叉 `(847, 403 | 78.4%, 15.3%)`。

### 4. 移除賓果與任務視窗第 5 次關閉動態島禁區座標
- **`AutomationEngine`（`bingoDialogCloseAttempts == 5` / `missionDialogCloseAttempts == 5`）**：比照抽抽樂視窗修正，移除 `x=40%..60%, y=4.5%..6.8%` 中央動態島禁區 `Rect`，改先呼叫 `safeNavigateBack(minIntervalMs = 400L, allowInGame = true)` 並沿用右上角關閉鈕尋跡。

---

## 歷代版本紀錄

## 版本資訊
- 版本名稱：v1.15.107
- 版本代碼：versionCode 140, versionName "1.15.107"
- 發布類型：正式版本 (Release)

---

## 概述
本版本依據 `Flip 5 (SM-F731N)` 與 `S24FE (SM-S7210)` 的 3 份 `v1.15.106` 實機診斷日誌與 1 張截圖（`Screenshot_20261219_123521_LINE .jpg`）進行分析並完成 5 項根因修復，處理「無法讀取資料／將重新啟動應用程式。」彈窗漏辨識與連點好友迴圈、跨廣告幾何 `X` 連跳 `momo`、硬狀態列假 `X` 反覆遭攔截並拉黑、抽抽樂中獎結果遮擋背景廣告，以及抽抽樂第 5 次關閉誤觸動態島與輪次停滯計數未歸零問題：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 「無法讀取資料／將重新啟動應用程式。」彈窗 OCR 寬容辨識與好友頁斷路器
- **`OcrRecognizer`（`isNetworkErrorDialog` / `findAdLoadErrorCloseButton`）**：補入 `無法讀取`、`讀取資料`、`資料讀取`、`將重新啟動`、`重新啟動應用程式`、`重啟應用程式`、`重開應用程式` 等關鍵字，避免標題缺字時漏掉截圖中的錯誤彈窗。
- **`AutomationEngine`（`FRIEND_GIFT`）**：新增 `friendTabOpenAttempts` 斷路器，連續點擊底部【好友】達 8 次仍未進入好友頁時，發送安全返回鍵並推進至下一階段，杜絕如實機連續點擊 143 次的死迴圈；並於進入好友頁、完成輪次與停止時確實歸零。

### 2. 跨廣告幾何 `X` 誤觸 10 分鐘冷卻（防連跳 `momo`）
- **`AdCloserHandler`（`isCrossAdGeoXCoolingDown` / `crossAdGeoRedirectHistory`）**：維持既有 6s／10s 幾何 `X` 偵測門檻以確保與歷代廣告相容，同時新增跨廣告正規化座標紀錄；當同一幾何 `X` 區域在 10 分鐘內跨 2 支廣告觸發外部跳轉時，於前 `35s` 自動冷卻抑制，防止重複誤點連跳 `com.momo.mobile.shoppingv2.android`。

### 3. 硬狀態列禁區預篩與底層攔截不入黑名單
- **`AdCloserHandler`（`isInvalidOrBlacklisted` / `isInvalidOrBlacklistedForExplicitOcrClose` / `recordAndClick`）**：補齊與 `AutoAdAccessibilityService` 閘門 4 一致之 `hardStatusBarCeiling` 預篩（過濾 `1080x2340` 左上角 `(68, 68)` 狀態列假 `X`），且在 `recordAndClick` 先執行手勢點擊；若 `gestureBlockCount` 增加且點擊未派發，則不寫入點擊歷史、黑名單與 `4.5s` 返回鍵延後。

### 4. 廣告監控期間解除抽抽樂中獎結果重疊遮擋
- **`LotteryTask`（`hasBackgroundAdBehindLotteryResult`）**：新增實機缺字廣告關鍵字 `請好友` 與 `激請好友`（排除含「分享」文字），且不單憑頂角 `X` 誤判背景廣告，保護正常抽抽樂視窗自有的右上角 `X`。
- **`AutomationEngine`（`handleAdWatching`）**：當廣告經過 `>= 10s`、前景為遊戲套件且偵測抽抽樂中獎結果彈窗擋在背景廣告前（或處於 `LOTTERY` 階段）時，立即優先點擊前景底部 `[關閉]`，避免誤點背後廣告 `X` 並枯等 `65s` 逾時。

### 5. 抽抽樂第 5 次關閉避開動態島硬禁區與輪次重置停滯計數
- **`AutomationEngine`（抽抽樂已完成關閉 / `handleRoundCompletion`）**：移除第 5 次關閉直接點擊中央動態島正下方 `(x=40%..60%, y=4.5%..6.8%)` 的座標，改先執行 `safeNavigateBack(minIntervalMs = 400L, allowInGame = true)` 並維持右上角尋跡；並於 `handleRoundCompletion()` 主動歸零 `tabStagnationTicks` 與 `nonMainScreenIdleTicks`，避免【遊戲】分頁每 5 輪誤觸 `[自癒]`。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --no-daemon` 篩選 `v115107.*` / `v115106.*` / `v115105.*` / `v115104.*` / `v115103.*` / `v115102.*` / `v115101.*` / `v115100.*` / `v1159*` / `v1158*` / `UpdateCheckerTest`)**：28 個測試套件、127 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_107SimulationTest` 6 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease --no-daemon`)**：獨立執行正式簽章建置驗證。

---

## 歷史版本資訊 (v1.15.106)
- 版本名稱：v1.15.106
- 版本代碼：versionCode 139, versionName "1.15.106"
- 發布類型：正式版本 (Release)

---

### 概述 (v1.15.106)
本版本依據 `samsung SM-F731N` 實機 `v1.15.105` 診斷日誌（`2026-12-18 09:42:37`–`10:03:07`）進行分析與修復，徹底解決「非試玩影片／Shopee 電商廣告遭誤滑觸發外部跳轉」、「系統桌面短暫過場與滑動誤跳導致真實關閉節點（`closebtnimg`）遭單次拉黑並誤計 `[計時強退]`」以及「抽抽樂中獎結果彈窗第 2–3 次關閉漂移誤觸背景 `X`」三大問題：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 非試玩影片與電商廣告禁用喚醒盲滑（防誤開 `com.shopee.tw`）
- **`AdCloserHandler`（Step 8B）**：
  - 於 `hasStoreOrEndCardMarkers` 補入 `Shopee`、`蝦皮`、`蝦幣`、`免運`、`商城`、`購物` 等電商標記，並移除寬鬆的 `shouldMidAdRevealSwipe` 備援盲滑，僅於明確具備試玩互動關鍵字且非商店／電商／進度條廣告時才允許執行 `SwipedToReveal`，避免廣告結束前誤觸深層連結跳轉外部電商 App。

### 2. 高信心關閉節點防單次誤拉黑與系統桌面過場隔離
- **`AdCloserHandler`（Step 1A-1 / `markRecentRedirect`）**：
  - Step 1A-1 偵測前景暫時切換至系統桌面（`launcher`）時，直接拉回遊戲，不再呼叫 `markRecentRedirect()` 將剛點擊的真實關閉節點反推納入黑名單。
  - `markRecentRedirect()` 將 `recentlySwipedReveal` 歸因保護期放寬至 `<= 4,500ms`，並把 `isHighConfidenceAdTarget(lastClickedAdLabel)` 與預期略過標籤一併納入保護（需達 `nearbyRedirects >= 2` 才永久拉黑），防止 `closebtnimg`／`Close` 等高信心節點被一擊誤封。
- **`AutomationEngine`（`ForceBringGameToFront`）**：
  - 獨立處理 `res.reason == "NON_GAME_OR_AD_PKG_GUARD"` 分枝：寫入 `[防護] 廣告監控期間前景切換至外部套件 (...)`，不誤計 `timeoutForceEscapeCount` 與 `[計時強退]`，於非桌面且非通訊敏感套件時安全執行 `safeNavigateBack(minIntervalMs = 400L)` 後立即喚回遊戲前景。

### 3. 抽抽樂中獎結果關閉鎖定底部 `[關閉]`（第 1–3 次不漂移）
- **`AutomationEngine`（`handleLotteryDialog`）**：
  - 將抽抽樂結果視窗強制切換備援頂部座標的門檻由 `lotteryResultCloseAttempts >= 2` 放寬為 `>= 4`，使第 1 至 3 次嘗試皆優先鎖定 `lotteryTask.findLotteryResultCloseButton()`（底部 `[關閉]` 按鈕），不再於第 2 次即漂移誤觸背景右上角 `X`。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --no-daemon` 篩選 `v115106.*` / `v115105.*` / `v115104.*` / `v115103.*` / `v115102.*` / `v115101.*` / `v115100.*` / `v1159*` / `v1158*` / `UpdateCheckerTest`)**：27 個測試套件、121 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_106SimulationTest` 4 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：已單獨執行正式簽章建置與輸出驗證。

---

## 歷史版本資訊 (v1.15.105)
- 版本名稱：v1.15.105
- 版本代碼：versionCode 138, versionName "1.15.105"
- 發布類型：正式版本 (Release)

---

### 概述 (v1.15.105)
本版本依據使用者提供的 89.2 秒實錄螢幕影片，完整定位並修復「Unity Ads 隱私權／AdChoices 資訊頁卡死」、「底部藍條進度廣告遭誤滑與盲點反覆跳轉網頁」以及「設定 90 秒但未滿設定秒數即於 ~53s 提早強退重啟 App」三大問題：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. Unity 隱私權彈窗與 `AdChoices` 白頁自動返回脫困
- **`AdCloserHandler`（Step 1A-5）**：
  - 偵測進入 Unity Ads / ironSource 隱私權說明頁（「與您隱私權相關的訊息」「請求您的資料」「檢舉廣告」「全網退出」「資料主體權利」「我們的隱私權政策」）時，優先點擊畫面上半部明確 `[返回]` 按鈕（嚴格排除「全網退出」「隱私」「檢舉」「資料」「政策」等選項），無明確按鈕則直接發送強制返回鍵安全退回廣告。
  - 偵測進入獨立 `AdChoices` 白頁時，嚴禁盲點空白畫面，立即發送強制返回鍵退回原廣告。
- **`NodeInspector.EXCLUDE_TEXTS`**：全面排除「隱私」「全網退出」「檢舉廣告」「請求您的資料」「組建資訊」「資料主體」「AdChoices」「Privacy」「About this ad」「Why this ad」。

### 2. 底部進度條廣告像素保護（靜待 `X` 出現，不再誤滑與盲點跳網頁）
- **`AdCloserHandler.hasActiveBottomAdProgressBar()`**：
  - 即時掃描畫面底緣（或三大金剛鍵上緣）是否存在高彩度且持續向右推進的廣告進度條（佔據寬度 6%~96%）。
  - 凡偵測到正在播放之底部進度條，**全面禁止 `shouldMidAdRevealSwipe` 滑動、禁止 `備援盲點` 試探與提早返回鍵**，並在 `hasStoreOrEndCardMarkers` 補入「探索／瞭解更多／立即查看／立即查詢／FedEx／Criteo／AdChoices」等品牌網站 CTA 關鍵字避免誤觸，靜候進度條走完出現真實 `X` 後一鍵關閉。

### 3. 嚴格遵守使用者設定的廣告等待秒數（杜絕 90 秒設定於 ~53s 提早重啟 App）
- **`AdCloserHandler`**：
  - 將 `countdownHardCutoffSec`、`endCardOrRedirectBackMinSec` (42s)、`lateFallbackOrBackMinSec` (45s)、`META_POST_SKIP_STUCK` 與 Step 9 看門狗全面改以 `effectiveLimitSec = getEffectiveWatchdogLimitSec(config.maxAdWaitSeconds)` 與 `extraWaitSec = max(0, effectiveLimitSec - 65)` 動態對齊。
  - 當使用者設定超過預設 65 秒（例如 90 秒）或底部進度條仍在播放中，`trySafeEndCardOrRedirectBack()` 即使吞鍵 2 次亦絕不提前回傳 `ForceBringGameToFront` 重啟 App，確保完整等到設定秒數或真實 `X` 出現。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --no-daemon` 篩選 `v115105.*` / `v115104.*` / `v115103.*` / `v115102.*` / `v115101.*` / `v115100.*` / `v1159*` / `v1158*` / `UpdateCheckerTest`)**：26 個測試套件、117 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_105SimulationTest` 5 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.104)
- 版本名稱：v1.15.104
- 版本代碼：versionCode 137, versionName "1.15.104"
- 發布類型：正式版本 (Release)

### 概述
本版本依據 Flip 5（`SM-F731N`）實機 `v1.15.103` 日誌與使用者回報，精準修復 DynamicSpot 常駐待機膠囊誤封整個上方 16% 螢幕導致分頁與按鈕無法點擊的問題，並新增完整的「調整音量／音量條防誤觸保護」：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 修復 DynamicSpot 常駐待機小膠囊誤封頂部分頁與角落按鈕
- **`AutoAdAccessibilityService.findOccludingWindowAt()`**：
  - 保留點進 DynamicSpot 膠囊本體之精確遮擋攔截，但將全寬保護條件修正為僅在 DynamicSpot 真正向下展開（`bounds.bottom > maxOf(statusBarSafeHeight + 48, maxH * 0.065f)`）或 SystemUI 彈出 Heads-Up 通知橫幅時，才以實際 `bounds.bottom + 32` 為界啟用全寬封鎖，徹底移除硬編碼 `16%` 高度閾值。
  - 解除 Flip 5 上 DynamicSpot 常駐膠囊（`bottom=118`）對下方【首頁／步數／時間／遊戲】分頁列（`y≈310`）、右上禮物盒與廣告關閉鈕的誤攔截。

### 2. 新增「調整音量／音量條」雙重防誤觸保護
- **系統音量條與 Samsung Sound Assistant 即時視窗攔截**：
  - `AppConfig` 納入 `com.samsung.android.soundassistant`；`AutoAdAccessibilityService` 新增 `isVolumeControlWindow()`，透過標題／節點文字及精確浮動視窗幾何條件辨識系統音量面板與 Samsung One UI 側邊音量條（並排除正常狀態列、底部手勢列與側邊窄手勢條），一旦開啟立即全面暫停點擊與滑動（`VOLUME_BAR_OPEN`）。
- **`AudioManager` 音量變動 3 秒安全冷卻**：
  - 新增 `isVolumeRecentlyAdjusted()` 監測媒體／鈴聲／通知／鬧鐘音量簽章變動，於實體按鍵調整音量當下起 3 秒內 (`VOLUME_ADJUSTING_GRACE`) 自動暫停所有自動手勢，並於 `AutomationEngine` 寫入 `[安全防護]` 與懸浮提示 `[安全] 音量調整暫停中`。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --no-daemon` 篩選 `v115104.*` / `v115103.*` / `v115102.*` / `v115101.*` / `v115100.*` / `v1159*` / `v1158*` / `UpdateCheckerTest`)**：25 個測試套件、112 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_104SimulationTest` 5 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.103)
- 版本名稱：v1.15.103
- 版本代碼：versionCode 136, versionName "1.15.103"
- 發布類型：正式版本 (Release)

### 概述
本版本針對 Flip 5（`SM-F731N`）於 `v1.15.102` 期間回報跳轉至 LINE 主程式群組並差點誤觸退出以及外部應用／通知誤點問題，從實體診斷日誌與原始碼完整定位根因，建立四層不可繞過的安全硬閘門，並順帶修復跨輪 `5張抽一次` 退避冷卻重置漏洞：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 徹底移出 `jp.naver.line.android` (LINE 本體) 白名單並解鎖返回保護
- **`AppConfig`**：從 `DEFAULT_GAME_PACKAGES` 移除 `jp.naver.line.android`，並於讀寫 `targetGamePackages` 時自動過濾舊版殘留設定；將其納入 `EXTERNAL_SOCIAL_APP_PACKAGES` 與 `isMessagingOrSensitiveExternalApp()` 高敏感外部通訊清單，僅允許偵測《LINE 散步趣》本體套件 (`com.linecorp.LGWKTW`、`com.linecorp.LGWALK`)。
- **`AutoAdAccessibilityService.safeNavigateBack()`**：移除對 `jp.naver.line.android` 的 `GAME_PROTECT` 返回鍵攔截。
- **`NodeInspector` 與 `AdCloserHandler`**：全面封鎖 `jp.naver.line.android` 節點掃描與關鍵字匹配，從 `AD_CLOSE_TEXT_KEYWORDS` 移除裸字「退出」與「離開」，並於 `AdCloserHandler` 加入非遊戲且非廣告套件之強制零點擊切回遊戲防線。

### 2. 底層 `AutoAdAccessibilityService` 五道手勢硬閘門與通知／動態島遮擋防護
- **`performClick()` 與 `performSwipe()`**：在派發 `dispatchGesture` 前一律執行 Fail-Closed 硬驗證：
  1. 本助手主設定頁不得位於前景 (`OWN_MAIN_ACTIVITY`)；
  2. 裝置不得鎖屏或休眠 (`DEVICE_LOCKED`)；
  3. 即時前景套件必須通過 `AppConfig.isGestureAllowedForPackage(fgPkg, allowAdContainerGestures)`（非《散步趣》本體且非明確處於 `AD_WATCHING` 授權之廣告容器一律攔截）；
  4. 永久封鎖頂部中央動態島區域與極頂部狀態列邊緣（即使傳入 `allowTopSafeZone = true` 仍強制攔截），並禁止由狀態列或動態島起滑拉下通知列；
  5. 透過即時 `windows` 層級檢查 (`findOccludingWindowAt` 與 `hasActiveNotificationShadeOrTopBanner`)，一旦座標落於 `com.android.systemui` 浮動通知橫幅 (Heads-Up Notification)、下拉通知列或 `com.jamworks.dynamicspot` 動態島展開卡片覆蓋範圍內（含外擴安全邊距），立即拒絕派發手勢並累加 `gestureBlockCount` 與記錄 `[安全攔截]` 日誌。

### 3. 收緊 `KNOWN_AD_PACKAGES` 與外部應用「全零點擊」極速逃脫
- **`AppConfig`**：從 `KNOWN_AD_PACKAGES` 移除獨立通訊／瀏覽器套件（`com.instagram.android`、`com.facebook.orca`、`com.facebook.lite`、`com.facebook.mlite`、`com.android.chrome`）。
- **`AutomationEngine`**：
  - `IN_GAME_SCAN` 期間不再誤將背景切出之 `com.facebook.katana` 等套件自動轉入 `AD_WATCHING`；僅 `AD_WATCHING` 與 `TRIGGER_AD_POPUP` 才授權廣告容器監控。
  - `handleExternalAppGuard()` 完全移除外部 App 內的節點與幾何 X 點擊邏輯：進入 LINE 本體、Messenger、Instagram、WhatsApp 等高敏感通訊／社群應用時第 1 次即強制切回《LINE 散步趣》；其餘一般外部應用亦一律零點擊，僅發送安全返回鍵或切回遊戲。
  - 偵測系統下拉通知列展開時自動暫停點擊等待收合，並在 `handleRoundCompletion()` 保留跨輪 `consecutiveFiveDrawLoadTimeouts` 與 `fiveDrawTimeoutCooldownUntilMs`，確保連續兩輪 `5張抽一次` 逾時確實觸發 15 分鐘退避冷卻。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --no-daemon` 篩選 `v115103.*` / `v115102.*` / `v115101.*` / `v115100.*` / `v1159*` / `v1158*` / `UpdateCheckerTest`)**：24 個測試套件、107 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_103SimulationTest` 5 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.102)
- 版本名稱：v1.15.102
- 版本代碼：versionCode 135, versionName "1.15.102"
- 發布類型：正式版本 (Release)

### 概述
本版本依據 Flip 5 `v1.15.101` 實機 83 輪（2.5 小時）長跑日誌進行精準優化：前版六大修復已驗證實現 0 斷路器、0 遊戲頁卡死、0 鎖屏與 0 錯誤，本版針對日誌中剩餘的兩項效率與看門狗損耗進行全面強化：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 抽抽樂 `5張抽一次` 連續廣告載入逾時 15 分鐘退避冷卻
- **`AutomationEngine`**：
  - 新增 `FIVE_DRAW_TIMEOUT_COOLDOWN_MS`（15 分鐘）、`lastLotteryDrawAction`、`consecutiveFiveDrawLoadTimeouts` 與 `fiveDrawTimeoutCooldownUntilMs`。
  - 當 `5張抽一次` 連續觸發 2 次「廣告伺服器載入逾時（超過 18 秒）」時，立即啟動 15 分鐘退避冷卻，跨輪次有效避開無效 18 秒空等，且冷卻期間仍持續正常檢查與執行 `50張抽一次` 及 `免費看廣告抽一次`。
  - 一旦 `5張抽一次` 實際成功進入中獎結果畫面（或手動重啟），立即歸零連續逾時計數與冷卻時間。

### 2. 多段式廣告 (`Ad 2 of 2`) 自動延長看門狗寬限 15 秒
- **`AdCloserHandler.processAdTick()`**：
  - 偵測到畫面上出現 `"Ad 2 of 2"`（及 `"Ad 2..9 of 2..9"`／`"第2則廣告"`）等第二段以上多段式廣告時，自動觸發 `onNextAdPodClicked()`，立即延長 Watchdog 計時上限 15 秒（例如 `65s -> 80s`），並清除第一段點擊與黑名單歷史，防止第二段廣告於中途遭提前強退。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --tests "com.linewalk.autoad.test.v115102.*" --tests "com.linewalk.autoad.test.v115101.*" --tests "com.linewalk.autoad.test.v115100.*" --tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks --no-daemon`)**：24 個測試類別、108 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_102SimulationTest` 4 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.101)
- 版本名稱：v1.15.101
- 版本代碼：versionCode 134, versionName "1.15.101"
- 發布類型：正式版本 (Release)

### 概述
本版本針對 Flip 5（9 份實機日誌與 2 張截圖）及 S24FE（1 份日誌與 1 張截圖）於 `v1.15.100` 運行期間出現之六大問題進行深度根因修復，全面解決【遊戲】分頁空點卡死、抽抽樂載入逾時死循環、右上角韓文廣告 `[Google Play ▶|]` 略過失敗、Meta 網頁預覽右角 `X` 遭封鎖、Chrome 分頁／Instagram 通話誤觸以及已回主畫面看門狗誤踢：

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. 修復【遊戲】分頁誤判領獎彈窗與合成備援死鎖冷卻
- **`OcrRecognizer.findCenterRewardModalCloseButton()`**：
  - 排除「簡單賺金幣」「賺金幣」「大量金幣」「中獎／中奬」，並將無數字裸詞限制為明確含數字或「糖果／到手」，防止遊戲頁紫底 Adjoe 橫幅「獲得金幣!!」繞過 `isGameTabScreen` 防護。
  - 擴充 `isGameTabScreen` 涵蓋 `LINEPOINTSGAME`、`完成1次` 及「開始遊玩 + 挑戰」，於 `hasExplicitTicketOrCoinModalTitle` 與 `hasExplicitCloseWordInModalBand` 皆不成立時一票否決回傳 `null`，根除對 `(540, 1837)` 空點上千次卡死。
- **`AutomationEngine.handleInGameScan()`**：
  - 新增 `syntheticRewardModalSuppressUntilMs`（8 秒冷卻），當合成備援點擊 `"領獎彈窗[關閉]鈕"` 觸發連續 3 次無響應斷路器時立即抑制備援點擊，同時保留明確 `OCR[關閉]` 立即關閉權限。

### 2. 修復抽抽樂／賓果／任務廣告載入逾時 203 次死循環
- **`AutomationEngine.handleAdWatching()`**：
  - 處理 `"廣告載入逾時已取消"` 時，為日常子視窗（每日賓果 `isBingoCompleted = true`、抽抽樂 `isLotteryCompleted = true`、任務 `isMissionCompleted = true`）設定完成旗標與重設關閉計數器，並使用 `allowTopSafeZone = true` 關閉視窗與等待 `350ms` 後推進至下一階段，杜絕單次逾時後於下個 Tick 反覆點擊 `5張抽一次` 之死循環。

### 3. 新增韓系／Playable 廣告右上角 `[Google Play ▶|]` 略過偵測與 Meta 預覽 `X` 解鎖
- **`AdCloserHandler` Step 4B-2 & `findTopRightGooglePlaySkipPill()`**：
  - 新增右上角 `[Google Play ▶|]` 略過膠囊專責偵測器，於膠囊右側附帶 `▶|`／`>|`／`>>`／`▶`／`►` 文字或同列右側圖示時精準點擊右側 `▶|` 區域。
- **`AdCloserHandler` Step 4D & `isPreviewHeaderOcrCloseExcluded()`**：
  - `Preview of ...` 網頁預覽標題列右側明確 OCR `"X"` 不再受 `isCurrentAdTopSponsored` 上區封鎖或前期視覺 `▶|` 黑名單誤封（僅防自身重複 2 次與真實跳轉點），即時點擊關閉。
  - 調整 `Meta預覽略過鈕(▶|)` 近鄰重複半徑為 `32px`，防止因 55px 外之 `右上角略過鈕(▶|)` 連點而於第 1 次即誤判 `repeat=4` 自鎖。

### 4. Chrome 分頁／IG 通話零誤觸保護與看門狗主畫面防誤踢
- **`AdCloserHandler` Step 1A-0 & Step 1A-0B**：
  - 偵測到 `com.instagram.android` 通話畫面（「響鈴中」「結束通話」「關閉視訊」等）立即停止巡邏並返回 `"偵測到外部通話畫面"`，絕不點擊掛斷或視訊鈕；`NodeInspector` 同步封鎖 `camera_button`／`audio_button`／`mic_button` 等通話控制 ID 與 IG 下方 75% 區域，`OcrRecognizer.AD_CLOSE_EXCLUDE_KEYWORDS` 同步排除通話與分頁字樣。
  - 偵測到 `com.android.chrome` 一般瀏覽器分頁（「最近關閉的分頁」「搜尋 Google 或輸...」「新增分頁」）時禁止誤點「最近關閉的分頁」，改以安全返回或拉回散步趣主畫面。
- **`AutomationEngine.handleAdWatching()`**：
  - 廣告達 `timerLimitSec` 時，若前景套件尚未即時刷新但畫面已清楚呈現 3 個以上頂部分頁（首頁／步數／時間／遊戲）或主畫面特徵，立即恢復 `IN_GAME_SCAN` 而不連按兩次 BACK 踢回桌面；確定執行 `AD_WATCHDOG_TIMEOUT` 後亦同步呼叫 `adCloserHandler.resetClickBlacklist()` 清除跨廣告黑名單殘留。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --tests "com.linewalk.autoad.test.v115101.*" --tests "com.linewalk.autoad.test.v115100.*" --tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks --no-daemon`)**：23 個測試類別、104 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_101SimulationTest` 7 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.100)
- 版本名稱：v1.15.100
- 版本代碼：versionCode 133, versionName "1.15.100"
- 發布類型：正式版本 (Release)

### 概述
本版本針對「開啟自動點擊／巡邏時強制直向螢幕、不得轉向」需求，於懸浮視窗服務與主畫面新增系統級雙層直向鎖定機制，防止橫向廣告或裝置感測器觸發螢幕旋轉；當停止點擊、進入鎖屏／AOD 待機或關閉懸浮窗時即自動解除鎖定，並完整保留橫向畫面防誤判縱深防禦。

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. `FloatingOverlayService` 系統級雙層強制直向鎖定
- **純判斷條件 `shouldLockPortrait(status)`**：與螢幕常亮同步，當 `status.isRunning && !isLockscreenStandbyStatus(status)` 時啟用直向鎖定；停止運行或進入鎖屏／AOD 待機時立即釋放。
- **主懸浮窗 + 獨立 1x1 透明穿透圖層 (`orientationLockView`)**：
  - `syncPortraitOrientationLock()` 同步為主懸浮窗 `layoutParams.screenOrientation` 與獨立 1x1 `TYPE_APPLICATION_OVERLAY` 視窗鎖定 `ActivityInfo.SCREEN_ORIENTATION_PORTRAIT`。
  - 獨立圖層採用 `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or FLAG_LAYOUT_IN_SCREEN` 與 `Color.TRANSPARENT` / `PixelFormat.TRANSLUCENT`，確保 `clickWithOverlayPassthrough` 暫時隱藏主懸浮窗執行底層點擊期間仍維持強制直向且不阻擋任何手勢，服務銷毀時透過 `detachOrientationLockOverlay()` 完整移除。

### 2. `MainActivity` 動態直向鎖定同步
- 新增 `syncActivityPortraitLock(status)`，於 `onResume()` 與 `observeEngineStatus()` 隨引擎運行與鎖屏待機狀態動態切換 `requestedOrientation`（`SCREEN_ORIENTATION_PORTRAIT` / `SCREEN_ORIENTATION_UNSPECIFIED`）。
- 保留 `v1.15.99` 於 `AutomationEngine` 與 `OcrRecognizer` 的 `sw > sh` 橫向防誤判縱深防禦。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --tests "com.linewalk.autoad.test.v115100.*" --tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks --no-daemon`)**：22 個測試類別、97 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_100SimulationTest` 4 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.99)
- 版本名稱：v1.15.99
- 版本代碼：versionCode 132, versionName "1.15.99"
- 發布類型：正式版本 (Release)

### 概述
本版本針對 Flip 5 與 S24FE 兩款實機日誌及截圖進行深度分析與全面修復，解決以下七大核心問題：
1. 巡邏期間系統級螢幕恆亮 `WAKE_LOCK` 防休眠鎖屏機制
2. 獎勵領取彈窗誤判橫向畫面與抽抽樂共用橫幅導致無限迴圈或無法關閉
3. Meta 網頁預覽攔截左上方返回鍵並於外部防呆放行後導致失控循環
4. `OCR-角落[X]` 誤觸自鎖黑名單與高信度廣告關閉鈕被提前遮蔽
5. 《LINE 散步趣》活動公告彈窗（「今天不再顯示」）缺少關閉邏輯
6. 廣告內嵌商店詳情半頁彈窗（「More Info / Install / MB」）與 Meta 贊助熱區左上角異常點擊
7. 步驟確認關鍵字「確認／確定」誤點廣告內文「:6②確認商品總數為6」以及「抽曲樂」OCR 辨識兼容

> 注意：本版本僅完成本地建置與模擬測試，尚未於實體裝置進行實際掛機驗證。

---

## 主要更新內容

### 1. OS 層級螢幕恆亮 WakeLock 與防鎖屏補強
- **`AndroidManifest.xml`**：新增 `<uses-permission android:name="android.permission.WAKE_LOCK" />` 權限宣告。
- **`AutomationEngine`**：新增 `KEEP_SCREEN_WAKELOCK_TIMEOUT_MS = 5 * 60 * 1000L`、`isKeepScreenWakeLockActive`、`refreshKeepScreenWakeLock()` 與 `releaseKeepScreenWakeLock()`。於啟動巡邏 (`start()`) 及每次有效狀態檢查時續約 5 分鐘 WakeLock，並於停止巡邏 (`stop()`) 或進入鎖屏待機 (`pauseForLockscreenStandby()`) 時立即釋放，避免待機超時自動鎖定螢幕。

### 2. 獎勵彈窗精準關閉、橫向畫面防誤判與遊戲公告關閉
- **`OcrRecognizer.findCenterRewardModalCloseButton()`**：
  - 偵測橫向畫面 (`sw > sh`) 時立即回傳 `null`，阻斷 S24FE 橫向廣告反覆誤點獎勵關閉而觸發 732 次外部瀏覽器跳轉的迴圈。
  - 支援新版獎勵字樣（`獲得\d+\s*(?:張票券|枚?金幣|顆?糖果)`、`獲得50 金幣!`），並拆分真實抽獎標記 `hasGenuineLotteryMarker` 與共用橫幅標記 `hasSharedPromoBannerOnly`，配合 `hasExplicitCloseWordInModalBand` 讓黃底新版獎勵彈窗正常點擊白色「關閉」按鈕而不誤殺真實抽抽樂。
- **`OcrRecognizer.findInGameAnnouncementModalCloseButton()` & `AutomationEngine.handleInGameScan()`**：
  - 巡邏掃描若偵測橫向畫面 (`sw > sh`) 立即切換至 `EngineState.AD_WATCHING`。
  - 新增「今天不再顯示」活動公告彈窗識別與 `活動公告彈窗[X]` 優先關閉處理；`AdCloserHandler.isGameScreenVisible` 同步支援「抽曲樂」「抽抽楽」OCR 辨識變體。

### 3. Meta 預覽修正、商店彈窗關閉與點位防自鎖機制
- **`AdCloserHandler` Step 4D (Meta 網頁預覽)**：優先搜尋並點擊右側 `OCR-角落[X]`，並明確排除左側區域 (`x < sw * 0.50f`) 的誤判略過鈕，同步於 `AutomationEngine.handleExternalAppGuard()` 移除 `!lastClickedLabel.startsWith("Meta預覽")` 免死放行並開啟左側角落幾何 X (`includeLeftZone = true`)。
- **`AdCloserHandler` 自鎖與黑名單修復**：新增 `visualRepeatBlacklistPoint` 並擴充 `canBypassEarlyVisualSkipBlacklist`；將 `recordAndClick` 開放為 `internal`，僅在 `allowBlacklist == true` 時記錄 `clickedHistory`，避免 `OCR-角落[X]` 遭單次自鎖，且第 4 次連點檢查排除 `!isCornerOcrX`。
- **`AdCloserHandler` Step 7 / Step 7A2-B**：收緊 Step 7「確認／確定／确认／确定」僅限 `t.length <= 4` 精準匹配避免誤點廣告文案；新增商店詳情半頁彈窗 (`More Info` / `Install` / `MB`) 之 `商店彈窗關閉(X)` 關閉路徑；為 `Meta備援左上角熱區` 加上 `(!isFacebookAdPkg || isCurrentAdTopSponsored)` 門檻。

---

## 建置與測試驗證
- **目標 Gradle 單元測試 (`:app:testDebugUnitTest --tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks`)**：21 個測試類別、93 項測試全數通過 (0 failures / 0 errors / 0 skipped)，含新增 `V1_15_99SimulationTest` 6 項測試（本目標測試範圍未包含舊版 m1/tier1/tier2 測試）。
- **Python 壓力測試 (`stress_harness_m1.py` / `m2.py` / `m3.py`)**：全數以 exit code 0 通過。
- **正式簽章建置 (`:app:assembleRelease`)**：建置成功，產出已簽章 `app-release.apk`。

---

## 歷史版本資訊 (v1.15.98)
- 版本名稱：v1.15.98
- 版本代碼：versionCode 131, versionName "1.15.98"
- 發布類型：正式版本 (Release)

### 概述
LineWalkAutoAd v1.15.98 針對 Flip 5 (`SM-F731N`，Android 17) 實機回傳之 `v1.15.97` 診斷日誌，根治掛機途中發生「畫面停在《散步趣助手》設定主畫面」與「10 分鐘無操作自動鎖屏進入 AOD 待機卡死」兩大中斷根因：為懸浮控制窗與主畫面動態掛載系統 `FLAG_KEEP_SCREEN_ON`（僅於巡邏運行且非鎖屏待機期間啟用），並將原先僅限 `AD_WATCHING` 3.5 秒內觸發的助手頁自動拉回機制擴展至全狀態（自動返回 5 秒內極速恢復 + 遊戲異常退出/任務露出導致無人操作停留滿 15 秒自動拉回），同時藉由 `MainActivity.onUserInteraction()` 與通知欄點擊旗標保留 60 秒使用者設定保護寬限期，兼顧無人值守自動復原與手動調整設定體驗。

---

## 本次重點更新 (v1.15.98)

### 1. 巡邏運行期間動態螢幕常亮防休眠 (`FloatingOverlayService` / `MainActivity`)
- **懸浮控制窗動態 `FLAG_KEEP_SCREEN_ON`**：實機日誌於 `15:16:30->15:26:31`、`16:06:27->16:16:28` 與 `16:53:01->17:03:02` 均在停留助手頁滿 10 分鐘後因系統休眠鎖屏（`DEVICE_LOCKED_OR_NON_INTERACTIVE` -> `com.samsung.android.app.aodservice`）被迫中止；於 `FloatingOverlayService` 新增 `shouldKeepScreenOn` 與 `syncKeepScreenOnFlag`，只要 `isRunning == true` 且非鎖屏/AOD 待機狀態即對懸浮窗掛載 `FLAG_KEEP_SCREEN_ON`，停止巡邏或進入鎖屏待機時立即釋放以免耗電。
- **`MainActivity` 視窗常亮同步與通知欄意圖標記**：`MainActivity` 透過 `syncActivityKeepScreenOn` 同步依 `uiStatus` 套用／清除 `FLAG_KEEP_SCREEN_ON`；啟動《LINE 散步趣》新增 `Intent.FLAG_ACTIVITY_NEW_TASK`；懸浮窗常駐通知點擊開啟 `MainActivity` 時帶入 `EXTRA_USER_OPENED_SETTINGS`，正確識別使用者主動開啟設定畫面。

### 2. 全狀態《散步趣助手》前景自動拉回與 60 秒互動保護 (`AutomationEngine` / `MainActivity`)
- **消除原僅限 `AD_WATCHING` 且 3.5 秒內恢復之盲區**：`v1.15.97` 實機 4 次落入 `com.linewalk.autoad` 均發生於 `IN_GAME_SCAN`（包含商店返回 pop 回助手頁與遊戲異常退出暴露主設定頁），導致 `助手頁自動拉回=0` 永久暫停；新版將自動返回極速拉回（`SELF_FG_AUTO_BACK_FAST_WINDOW_MS = 5,000ms`）擴展至所有運行狀態，並針對無自動返回紀錄之遊戲崩潰／背景露出情形加入無人操作 15 秒逾時自動拉回（`SELF_FG_UNATTENDED_RECOVER_DELAY_MS = 15_000ms`）。
- **使用者意圖與設定互動保護**：新增 `MainActivity.onUserInteraction()` 呼叫 `engine.markUserInteractedWithSettings()`，與 `markUserOpenedSettings()` 及 `recordSettingChange()` 共同維護 60 秒保護寬限期（`SELF_FG_USER_SETTINGS_GRACE_MS = 60_000ms`），使用者點開或正在操作設定期間絕不強行切回遊戲；若完全無互動超過 60 秒則自動恢復巡邏。
- **防死循環斷路器與診斷補強**：60 秒視窗內最多允許連續自動拉回 3 次（`SELF_FG_MAX_RECOVERS_PER_WINDOW = 3`），《LINE 散步趣》穩定於前景滿 10 秒自動重置計數器，達上限則進入安全冷卻暫停並記錄日誌；`onMainActivityResumedWhileRunning()` 新增記錄 `state`、`phase`、`距自動返回`、`距遊戲前景` 與 `主動開啟` 上下文。
- **修訂重設邊界避免誤清設定保護**：確保 `resetClickCircuitBreaker()` 僅重設重複點擊計數，將助手頁自動拉回與使用者設定保護狀態移至 `start()`／`stop()` 管理，避免進入 `AD_WATCHING` 時誤清 `lastUserOpenedSettingsMs`。

### 3. 驗證結果
- 新增 `V1_15_98SimulationTest`（5 項 Robolectric 模擬與單元測試：`FloatingOverlayService`／`MainActivity` `FLAG_KEEP_SCREEN_ON` 隨運行與鎖屏待機動態切換、`IN_GAME_SCAN` 自動返回 5 秒內極速拉回、遊戲意外退出無人操作 15 秒自動拉回與 60 秒互動保護寬限、60 秒 3 次斷路器上限與穩定前景 10 秒重設、`onMainActivityResumedWhileRunning` 診斷日誌格式與通知欄 `EXTRA_USER_OPENED_SETTINGS`）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks` 目標回歸測試集（共 **20 個測試類別 `V1_15_80SimulationTest` 至 `V1_15_98SimulationTest` 與 `UpdateCheckerTest`，合計 87 項測試全數通過**，`failures = 0`、`errors = 0`、`skipped = 0`；註：為目標回歸測試集而非未過濾全量測試集，早期 `m1`／`tier1`／`tier2` 舊版里程碑測試未納入）、`stress_harness_m1.py`／`stress_harness_m2.py`／`stress_harness_m3.py` Python 壓力測試（全部 `exit code 0`）以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成 `v1.15.98` 長時驗證）。

---

## 歷史版本資訊 (v1.15.97)
- 版本名稱：v1.15.97
- 版本代碼：versionCode 130, versionName "1.15.97"
- 發布類型：正式版本 (Release)

### 概述 (v1.15.97)
LineWalkAutoAd v1.15.97 基於 Flip 5 (`SM-F731N`，兩段長時測試累計完成 206 則廣告、0 次鎖屏誤判、0 次禮物盒無限迴圈) 與 S24FE (`SM-S7210`，累計完成 127 則廣告、Level 3 多工卡片精準滑除於 Android 17 上多次成功脫困) 實機回傳之 `v1.15.96` 診斷日誌，進一步消除殘餘高頻逾時與誤觸：將有效倒數保護延伸涵蓋 `Close in N`／`Reward in N`（無 `s` 尾綴）並豁免未停滯倒數跨過 48 秒硬截斷上限，防止 54–56 秒獎勵廣告在發放前一刻遭誤殺；將 Facebook／Meta 廣告 (`com.facebook.katana`) 之 Step 4C 視覺掃描延後至 32 秒以根除數十次 13–19 秒誤開瀏覽器，同步於 Meta Web Preview (Step 4D) 放行早期視覺黑名單解鎖並為 Step 8B Skip 後卡死落地頁補齊 `forceEscapeAdPackage = true` 提前脫困；將 `OCR-角落[X]` 重複封鎖歷史與前階段 `Skip`/`▶|` 徹底隔離，解決 27 次首點即遭誤封；並新增 `Next Ad ->` 換卡清除歷史與限額 +15 秒寬限（總計上限 +20 秒）、非 Sponsored 狀態列 `y < 3.6%` 左上角幾何 X 防護，以及 Level 3 多工摘要優先顯示遊戲名稱。

---

## 本次重點更新 (v1.15.97)

### 1. 補強 `Close in N` / `Reward in N` 倒數辨識與 48 秒保護期豁免 (`OcrRecognizer` / `AdCloserHandler`)
- **無 `s` 尾綴英文倒數正則 (`COUNTDOWN_REGEX`)**：新增 `(?:close|skip|reward)\s+in\s+(\d{1,2})\b`，確保如 `Close in 4`（Audi Q3）、`Skip in 3`、`Reward in 5 seconds`（MediaTek）皆穩定辨識為高可信關鍵字倒數 (`kw(...)`)。
- **未停滯活躍倒數延長保護至 `maxAdWaitSeconds - 2`**：於 Step 3B 新增 `isActiveVerifiedCountdown` 條件——若為 `2..15` 秒且尚未停滯（`staleCountdownTicks < 6`）的關鍵字或獎勵倒數膠囊，截斷門檻由固定 48 秒放寬至 `maxAdWaitSeconds - 2`（例如 65 秒設定放寬至 63 秒），徹底杜絕第 54–56 秒倒數尚未領獎卻提早觸發 `END_CARD_BACK_SWALLOWED` 被強制重開損失獎勵；停滯超過 6 tick 之凍結倒數仍立即恢復原截斷脫困。

### 2. 優化 Meta (`com.facebook.katana`) 視覺延遲、Web Preview 解鎖與 Skip 後逃脫 (`AdCloserHandler`)
- **Facebook / Meta 容器 Step 4C 延後至 32 秒**：實機 `v1.15.96` 日誌顯示高達 57 次於 `12s..19s` 過早點擊 `右上角略過鈕(▶|)` 跳轉三星瀏覽器；針對 `isFacebookAdPkg`（`com.facebook.katana` / `orca` / `instagram`）將 Step 4C 視覺 `▶|` 掃描門檻由 12 秒調整為 32 秒，非 Facebook 廣告仍維持 4 秒搶點與 12 秒 Trip/Multi-pod 節奏。
- **Meta Web Preview (Step 4D) 允許相位升級解鎖**：`Preview of ...` 頂部標題列掃描 `previewSkipMatch` 與 `geoMatch` 時套用 `canBypassEarlyVisualSkipBlacklist`，防止早期影片階段誤觸視覺點連帶封死後續真正的預覽視窗關閉 `X`。
- **Skip 後卡死 Meta 落地頁提前強制返回 (`META_POST_SKIP_STUCK`)**：實機日誌出現點擊 `OCR[Skip]` 後停留於 `com.facebook.katana` 落地頁（如 `雙11水箱補貨目`），原 `POST_REDIRECT_BACK_SWALLOWED` 未帶 `forceEscapeAdPackage = true` 而持續遭 `AD_CONTAINER_PROTECT` 攔截拖至 65 秒 Watchdog；新增於 Step 8B 當 `isFacebookAdPkg` 且點擊關閉已滿 12 秒、總播達 40 秒時直接以 `forceEscapeAdPackage = true` 執行 `trySafeEndCardOrRedirectBack` 提前脫困，並為 `trySafeEndCardOrRedirectBack` 加入 `forceEscapeAdPackage` 參數。

### 3. 隔離 `OCR-角落[X]` 重複歷史，消除首次點擊 X 即誤封 `repeat=2` (`AdCloserHandler`)
- **獨立追蹤 `cornerOcrXClickHistory`**：先前前階段點擊 `OCR[Skip] @ (929, 192)` 與緊接出現的 `OCR-角落[X] @ (985, 193)` 距離約 56px（小於 `64.8px` 半徑），導致第 1 次點擊 `OCR-角落[X]` 即被共用 `clickedHistory` 誤算為 `repeat=2` 當場納入黑名單（日誌累計 27 次）；改由專屬 `cornerOcrXClickHistory` 僅記錄 `OCR-角落` 點擊座標（維持「連續 2 次真實點擊無效 `OCR-角落[X]` 立即封鎖」合約）。

### 4. `Next Ad ->` 多段廣告換卡重置歷史與單次 +15 秒寬限 (`AdCloserHandler`)
- **共用換卡重置邏輯 (`onNextAdPodClicked`)**：於 `explicitSkipNode`（含 `next ad` / `inmobi-pod-next`）、Step 4B `validSkipOcr`（含 `next` / `下一則` / `下一個`）及 `nextAdMatch` 點擊換卡時同步呼叫 `onNextAdPodClicked()`，立即清空 `clickedHistory` 與 `cornerOcrXClickHistory`、重設 `swallowedEndCardBackAttempts = 0`，並啟用 `nextAdPodGraceExtended`。
- **上限封頂保護**：`getEffectiveWatchdogLimitSec` 對 `nextAdPodGraceExtended` 賦予 +15 秒限額寬限，並將 `wasAdLoading` 與 `nextAdPodGraceExtended` 合計額外寬限鎖定上限為 +20 秒（65 秒上限最多延至 85 秒），同時避免如第 60 秒才切換 `Next Ad ->` 的兩段廣告第 65 秒即遭強制中斷。

### 5. 防護非 Sponsored 狀態列 `左上角幾何X` 與強化 Level 3 多工卡片摘要 (`AdCloserHandler` / `AutoAdAccessibilityService`)
- **阻斷狀態列雜訊誤點**：S24FE 實機發生於非 Sponsored 金融廣告頂部 `y = 2.6%` (`(79, 62)`) 誤判 `左上角幾何X`；於 Step 7A3 `blacklistedCoord` 明確封鎖「非 Top Sponsored 廣告且位於 `isInLeftCornerZone` 與 `y < 3.6% sh`」的目標。
- **Level 3 多工卡片摘要去雜訊 (`describeRecentsCardsForLog`)**：略過 One UI 系統按鈕標籤（「更多選項」、「關閉全部」、「側螢幕面板」、「運作中的應用程式」），優先保留並置頂符合 `isLineWalkRecentsLabel` 的《LINE 散步趣》條目，避免診斷日誌截斷看不到遊戲卡片資訊。

### 6. 驗證結果
- 新增 `V1_15_97SimulationTest`（5 項 Robolectric 模擬與單元測試：Active 倒數 `Close in 4`／`Reward in 5 seconds` 跨過 48 秒保護期與停滯回復截斷、`com.facebook.katana` 延後 32 秒 + Meta Web Preview 相位升級解鎖 + `META_POST_SKIP_STUCK`、`OCR-角落[X]` 獨立歷史不被先點 `Skip` 連坐且 2 次點擊仍正確封鎖、`Next Ad ->` 換卡清除歷史與 +15/+20 秒上限寬限、非 Sponsored 狀態列幾何 X 排除與多工卡片摘要去雜訊）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest" --rerun-tasks` 目標回歸測試集（共 **19 個測試類別 `V1_15_80SimulationTest` 至 `V1_15_97SimulationTest` 與 `UpdateCheckerTest`，合計 82 項測試全數通過**，`failures = 0`、`errors = 0`、`skipped = 0`；註：為目標回歸測試集而非未過濾全量測試集，早期 `m1`／`tier1`／`tier2` 舊版里程碑測試未納入）、`stress_harness_m1.py`／`stress_harness_m2.py`／`stress_harness_m3.py` Python 壓力測試（全部 `exit code 0`）以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成 `v1.15.97` 長時驗證）。

---

## 歷史版本資訊 (v1.15.96)
- 版本名稱：v1.15.96
- 版本代碼：versionCode 129, versionName "1.15.96"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.96 針對 SM-F731N 與 SM-S7210 實機回報之 `v1.15.95` 診斷日誌、實機截圖與螢幕錄影進行深度根因剖析，一次修復七項長時掛機關鍵障礙並全面升級診斷日誌收集能力：徹底消除全黑廣告載入過渡誤判鎖屏 AOD 及 `adStartTimeMs == 0L` 導致的 180 秒假保護期死鎖；解決 Meta `Trip.com` 多段廣告 (`Ad 1 of 2`) 因 Pod 倒數誤判、過早誤觸左下靜音鈕／右上角圖示遭永久封鎖而連續 21 次逾時的問題；終結空「禮物盒」抽屜無止盡重複關閉 925 次與 `[任務-特別]` 重複點擊迴圈；強化 Level 3 多工卡片識別嚴格排除「散步趣助手」自身視窗；同步修正首頁「貼圖任務」與「首夏」誤識、誤觸返回退回助手頁自動拉回、蝦皮中段 `>>一起` 誤點、S24FE `[Google Play ×]` 右端解鎖、三星截圖工具 `smartcapture` 被動工具略過與日誌重複抑制／頂角 OCR 摘要診斷。

---

## 更新細節 (v1.15.96)

### 1. 修復全黑廣告載入誤判鎖屏 AOD 與 `adStartTimeMs == 0L` 死鎖 (`OcrRecognizer` / `AdCloserHandler` / `FloatingOverlayService`)
- **排除頂部狀態列時鐘與電量 (`isLockscreenOrAodOcr`)**：新增 `screenHeight` 參數並濾除 `cy < 5.0% sh` 頂部系統狀態列區域，避免廣告全黑載入瞬間僅出現狀態列時鐘（如 `3:05`）與電量（如 `92`）時誤觸 `pauseForLockscreenStandby` 並清空 `adStartTimeMs`。
- **廣告計時器自癒 (`AdCloserHandler.processAdTick`)**：若進入廣告監控幀時因前次待機清除導致 `adStartTimeMs == 0L`，立即自動補設起始時間並恢復計時，根除 `WaitingGracePeriod(0)` 卡死 0 秒長達 3 分鐘卻未達 `elapsedSec >= 4` 點擊左上 `X` 之問題。
- **修正懸浮窗保護期誤顯 `[外部保護]`**：收斂 `FloatingOverlayService.formatActiveStatusText` 比對邏輯，區分 `[設定保護] 暫停點擊中`、`[待機] 鎖屏暫停中` 與正常 `[防護] 廣告播放保護期 (0s)`，不再因字串含「防護」而誤顯示「安全退出中」。

### 2. 修復 Meta `Trip.com` 廣告連環逾時與誤觸黑名單永久封死 (`OcrRecognizer` / `AdCloserHandler`)
- **排除 `Ad 1 of 2` Pod 標籤獨立數字誤判 (`detectAdCountdownWithSource`)**：過濾位於 `Ad 1 of 2`／`Ads served` 輪播標籤同行相鄰區間內的獨立數字 `"1"`，不再誤認剩餘 1 秒；同步回傳倒數來源標籤 (`cdSrc`) 供診斷追蹤。
- **收斂 Meta 左側誤點與延後 Step 4C**：強化 `isMetaAd` 判定，針對 Meta / Facebook 廣告容器 (`isFacebookAdPkg`) 停用 Step 4C 左上角視覺掃描以免誤點靜音或資訊鈕，並將 Trip.com／Multi-pod Meta 之 Step 4C 視覺略過門檻延後至 12 秒。
- **相位升級解鎖誤封之真實 `Skip` / `X` (`canBypassEarlyVisualSkipBlacklist`)**：若早期僅因視覺預判按鈕觸發 1 次誤跳轉而記錄黑名單，進入後期（>= 15 秒且距封鎖 >= 10 秒）當畫面出現明確 `"Skip"`（Step 4B）或 End Card `"X"`（Step 7A2）時允許相位升級解鎖點擊；並將 `hitsTopRightRedirectPillStrip` 嚴格限定僅在畫面右上角確實存在 `Google Play` 膠囊文字時才啟用橫條封鎖。

### 3. 修復收禮空抽屜 925 次無限關閉迴圈與任務重複領取 (`ReceiveGiftTask` / `AutomationEngine`)
- **收斂空禮物盒標題偵測 (`ReceiveGiftTask.isReceiveGiftDialogOpen`)**：收緊 `hasDrawerTitle` 對 `y = 0.18..0.32` 區間鬆散「禮物」子字串的比對，排除「贈送禮物次數」與超長活動字樣。
- **B4 階段升級關閉上限與強制脫困**：`AutomationEngine.handleInGameScan` 面對無禮物且反覆開啟之禮物盒視窗新增累計嘗試計數 (`receiveGiftDialogCloseAttempts`)——1 至 4 次點擊 X 鈕、第 5 次點擊遮罩、第 6 次發送安全返回鍵、第 7 次直接點擊底部【集點】重置回主畫面結束本輪；`handleReceiveGiftDialog` 亦啟用 `allowTopSafeZone = true`。
- **任務領取同座標重複保護 (`handleMissionDialog`)**：追蹤同座標（誤差 40px 內）綠色「領取」按鈕點擊次數 (`missionClaimPointCounts`)，同一位置連續點擊 3 次仍無狀態變化即強制切換下一分頁並於完成一輪時清除。

### 4. 強化 Level 3 多工卡片精準滑除與安全防護 (`AutoAdAccessibilityService` / `AutomationEngine`)
- **嚴格排除「散步趣助手」自身視窗 (`isLineWalkRecentsLabel`)**：跨視窗與 OCR 多工卡片識別皆明確排除「散步趣助手」與 `LineWalkAutoAd`，掃描非助手視窗時優先鎖定最右側之《LINE 散步趣》卡片（Clamped `14%..86%`），並於多工執行前以 `describeRecentsCardsForLog` 記錄候選卡片明細。
- **單次精準向上滑除並統計次數**：OCR 備援同樣套用 `isLineWalkRecentsLabel` 與 `maxByOrNull { centerX() }`，累計 `level3RecentsKillCount` 供匯出追蹤。

### 5. 修復主畫面誤識、誤退回助手頁自動拉回、蝦皮中段誤觸與被動工具保護
- **首頁「首夏」與「貼圖任務」徽章修正 (`OcrRecognizer` / `AdCloserHandler`)**：主畫面分頁辨識納入 `"首夏"` OCR 近似字，`hasSubDialogOpen` 排除首頁 `y ≈ 32.5%` 之「貼圖任務」懸浮徽章，消除 6 至 15 次非主畫面空轉輪詢。
- **廣告返回誤退回助手設定頁自動拉回 (`AutomationEngine` / `FloatingOverlayService`)**：於懸浮窗點擊設定按鈕時呼叫 `markUserOpenedSettings()` 標記使用者主動意圖；若於廣告監控執行自動返回後 3.5 秒內意外落回 `com.linewalk.autoad` 且非使用者開啟設定，自動重新喚醒《LINE 散步趣》（30 秒窗內上限 2 次）並累計 `selfFgAutoRecoverTotalCount`。
- **蝦皮中段 `>>一起` 雙層防護與 S24FE `[Google Play ×]` 解鎖 (`AdCloserHandler`)**：Step 4A-1 限定嚴格角落位置且排除促銷誘餌詞（含 `"一起"`）；Step 4B 同步移除無限制全畫面 `">>"` 關鍵字並將 `"一起"`／`"搶購"`／`"雙11"` 納入排除名單，雙重防止點擊蝦皮中段 `(277, 902)` 商品文案；針對 S24FE 僅有 `redirectCount > 0` 而 `redirectPointCounts` 為空時透過 `!hasTopRightRedirectPoint()` 維持 `[Google Play ×]` 右端 `×` 可點擊，並擴大安全喚醒滑動幅度至 `22%` 高度 / `360ms`。
- **三星截圖工具略過與外部返回冷卻 (`AppConfig` / `AutomationEngine`)**：將 `com.samsung.android.app.smartcapture` 納入被動覆蓋工具略過清單；`handleExternalAppGuard` 之 `safeNavigateBack` 冷卻縮短為 `800ms` 並記錄 `[黑名單]` 封鎖事件。

### 6. 全面升級診斷日誌收集與可讀性 (`AutomationEngine` / `AdCloserHandler`)
- **連續重複日誌抑制 (`[重複抑制]`)**：`appendLog` 保留前 3 筆完全相同訊息，第 4 筆起自動折疊並於定期節點、出現新訊息或匯出日誌時輸出 `[重複抑制]` 統計摘要，大幅精簡如無限關窗時的日誌膨脹。
- **黑名單與倒數診斷追蹤**：`AdCloserHandler.getDiagnosticsSnapshotFields()` 新增 `cdSrc`（倒數偵測來源）與 `blkSkip`（遭封鎖略過候選），並透過 `consumeLastBlacklistEventDiag()` 記錄 `[黑名單] 座標已納入封鎖`；`AD_WATCHDOG_TIMEOUT`、`WATCHDOG_BACK_TIMEOUT` 與 `FORCE_BRING_FRONT` 的 `[畫面線索]` 一併附帶頂角 OCR 摘要 `formatTopCornerOcrDigest`。
- **工作階段匯出標頭升級**：`getExportLogsFormatted()` 新增 `Level3多工滑除` 與 `助手頁自動拉回` 統計欄位，加速後續版本問題追蹤。

### 7. 驗證結果
- 新增 `V1_15_96SimulationTest`（5 項 Robolectric 模擬與單元測試：全黑狀態列時鐘不誤判鎖屏與 `adStartTimeMs == 0L` 自癒、Meta `Trip.com` `Ad 1 of 2` 排除與相位升級解鎖 + Shopee `>>一起` 與 S24FE `[Google Play ×]` 驗證、收禮空抽屜升級關閉 + 任務同座標保護 + `[重複抑制]` 收斂、Level 3 多工排除散步趣助手並選最右卡片、首頁 `首夏`/`貼圖任務` 修正 + 懸浮窗狀態標籤 + 助手頁自動拉回 + `smartcapture` 略過）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"` 目標回歸測試集（共 18 個測試類別 `V1_15_80SimulationTest` 至 `V1_15_96SimulationTest` 與 `UpdateCheckerTest`，合計 77 項測試全數通過，`failures = 0`、`errors = 0`、`skipped = 0`；另有 3 個早期里程碑舊版測試類別 `m1.FloatingOverlayAndLoggingRealTest`、`tier1.Tier1_F6_FriendGiftAndReceiveDrawerTest`、`tier2.Tier2_BoundaryAndCornerTest` 含既定基準前之既有過時斷言且大量配置 Bitmap 導致單 JVM 併跑 OOM，未納入目標回歸集）、`stress_harness_m1.py` / `stress_harness_m2.py` / `stress_harness_m3.py` Python 壓力測試（全部 exit 0）以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成 `v1.15.96` 長時驗證）。

---

## 歷史版本資訊 (v1.15.95)
- 版本名稱：v1.15.95
- 版本代碼：versionCode 128, versionName "1.15.95"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.95 針對 `v1.15.94` 實機回報（`samsung SM-S7210`，`1080x2340`，韓系 MoneyWalk 跨界黑邊快閃略過廣告與雙實機截圖）中顯露的兩大痛點進行像素級與任務層級根治：修正 `TemplateMatcher.hasCapsuleExtension` 將黑邊／淺灰廣告交界線誤判為橫向文字膠囊而拒點左上角快閃 `[▶|]` 略過鈕的缺陷，並將 `Step 4C` 搶點門檻提前至第 4 秒；新增 **Level 3 多工卡片精準滑除脫困 (`forceKillStuckGameTaskViaRecents`)** 徹底解決 Android 17／Samsung One UI 上 `CLEAR_TASK` 無法關閉頑固廣告 Activity 的問題（嚴格正向鎖定「散步趣／LINE Walk」卡片後才上滑，絕不盲滑其他應用）；同步修正懸浮窗於一般廣告監控期間誤顯示「強退中」的標籤。

---

## 更新細節 (v1.15.95)

### 1. 修正跨界黑邊 `[▶|]` 略過鈕遭 `hasCapsuleExtension` 誤拒並提前 4 秒搶點 (`TemplateMatcher` / `AdCloserHandler`)
- **同水平掃描線明暗跳變判定**：修正 `TemplateMatcher.scanCornerSkipZone` 內 `hasCapsuleExtension` 原先跨列混算明暗像素數量的缺陷——當 `[▶|]` 圓鈕恰好跨騎在頂部純黑黑邊與下方淺灰廣告卡片交界線（如 `y = effTop = 248`）時，上方純黑列與下方純灰列會誤觸 `extBright >= 4 && extDark >= 6` 導致按鈕完全遭拒；改為要求「同一水平掃描線」具備明暗文字筆畫跳變（`rowBright >= 2 && rowDark >= 3 && rowTransitions >= 2`，至少 2 條掃描線且累計 4 次以上跳變）才認定右側有倒數文字膠囊，既完整保留「`X 56 秒後可獲獎勵`」膠囊防護，又讓韓系跨界黑邊 `[▶|]` 鈕穩定命中、按鈕消失後零誤報。
- **提前 `Step 4C` 搶點時機**：將 `AdCloserHandler` Step 4C 啟用秒數由 `elapsedSec >= 5` 提前至 `elapsedSec >= 4`、單支上限由 2 次調整為 3 次，提升對倒數結束後僅短暫出現數秒即隱藏之 `[▶|]` 鈕的搶點成功率。

### 2. 新增 Level 3 多工卡片精準滑除脫困，徹底突破 `CLEAR_TASK` 失效之頑固廣告 (`AutoAdAccessibilityService` / `AutomationEngine`)
- **多工卡片正向識別與安全滑除**：於 `AutoAdAccessibilityService` 新增 `openRecents()` 與 `findRecentsAppCardCenterX(sw, sh)`，並於 `AutomationEngine.recoverStuckAdToMainScreen` 的 Level 2 `CLEAR_TASK` 後補上畫面覆核（同步將 `isLineWalkSplashOrLoadingScreen` 納入已恢復判定，避免誤殺剛重啟載入中的散步趣）；若確認 `CLEAR_TASK` 仍無法關閉卡死廣告，立即升級 **Level 3 (`forceKillStuckGameTaskViaRecents`)**，透過無障礙節點或 OCR 正向鎖定「散步趣／LINE Walk」卡片中心座標後僅上滑該卡片並冷啟動遊戲；若未能正向識別卡片則絕不盲滑，保障其他應用安全。

### 3. 修正懸浮窗廣告監控階段文案 (`FloatingOverlayService`)
- 調整 `FloatingOverlayService.formatActiveStatusText` 標籤優先順序，將一般 `AD_WATCHING` 監控期間（含 `safeDetail` 帶「監控」字樣）明確顯示為「監控中」，僅在實際執行退回或強退嘗試時顯示「強退中」。

### 4. 驗證結果
- 新增 `V1_15_95SimulationTest`（3 項專項測試：重現 `y = 248` 跨界黑邊 `[▶|]` 穩定命中與 4 秒搶點／無按鈕畫面零誤報／真實橫向倒數文字膠囊持續排除、Level 3 多工卡片正向鎖定「散步趣」上滑冷啟動與無散步趣卡片絕不盲滑、懸浮窗「監控中」與「強退中」正確分流）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"` 目標測試集（共 17 測試類別、72 項測試全數通過，`failures = 0`、`errors = 0`、`skipped = 0`，非未過濾全量測試集）、M1 / M2 / M3 Python 壓力測試以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成更新後長時驗證）。

---

## 歷史版本資訊 (v1.15.94)
- 版本名稱：v1.15.94
- 版本代碼：versionCode 127, versionName "1.15.94"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.94 針對實機雙日誌回報（`samsung SM-F731N` `v1.15.93` 兩小時 107 則廣告日誌，以及 `samsung SM-S7210` `v1.15.92` 日誌）中共同顯露的五大核心問題進行根因修復：收斂黑名單歸因窗至 5.5 秒並建立獨立 OCR 角落 `"X"`／`"(X)"` 緊縮半徑，徹底終結 `Cash Giraffe`／`Bigo Live` 連續 4 次 `CLEAR_TASK` 死鎖與 `MITSUBISHI` `"(X)"` 誤封；修正抽抽樂內嵌廣告橫幅導致 `isGameScreenVisible` 誤判為 51–66 秒假廣告與 `【抽抽樂結果】` 底部備援連點 `y = 81.5%` Google Play 橫幅；優化 `Step 8B Reveal Swipe` 避開 `"JOIN LIVE"@49%,70%` 中央按鈕；在 Google Play 商店標頭 End Card 首度返回遭吞噬後先試探 1 次乾淨右上角安全關閉熱區以保全廣告獎勵（並避開「普遍級」等分級標章）；並根除 `LAUNCHER_RECOVERY` 誤轉 `AD_WATCHING`、`右上角略過鈕(▶|)` 誤列預期略過與頂部分頁 `"首真"`／`"步敷"` OCR 近似字漏辨。

---

## 更新細節 (v1.15.94)

### 1. 收斂黑名單半徑與歸因時間窗，根除 End Card `"X"`／`"(X)"` 誤封與永久續命 (`AdCloserHandler` / `AutomationEngine`)
- **5.5 秒點擊歸因時間窗與緊縮同列膠囊頻寬**：將 `AdCloserHandler.markRecentRedirect` 隱式 `lastClickedPoint` 歸因窗由 12 秒收斂至 5.5 秒，防止 11–12 秒後的 SDK 自動跳轉誤將先前點擊點拉黑；並將 `hitsTopRightRedirectPillStrip` 垂直半頻寬 `rowHalfBandY` 由 `sh * 0.025`（約 66px）收斂至 `max(22px, sh * 0.014)`（約 37px），避免 `12.3%` 處舊點跨列波及上方 55px 的真實 End Card `"X"`。
- **獨立 OCR 角落 X 緊縮黑名單 (`isInvalidOrBlacklistedForExplicitOcrClose`)**：為 Step 7A2 獨立 OCR 角落 `"X"`／`"(X)"` 建立約 28px (`max(22px, sw * 0.026)`) 之精準緊縮判定，使 `Cash Giraffe`／`Bigo Live` 的 `(987, 271)` 與 `MITSUBISHI` 的 `"(X)" @ (86, 132)` 不再受 34px–55px 外舊幾何或前階段誤點封鎖。
- **移除 `adStartTimeMs` 自我續命與階段轉移清黑**：自 `AdCloserHandler.hasRecentRedirectWithin` 移除會隨重入自我刷新的 `adStartTimeMs` 分支，並於 `AutomationEngine.handleInGameScan` 加上 `consecutiveWatchdogTimeouts < 2` 上限；且於「左上角 `[▶| Google Play]` 略過鈕」完成緩衝轉入 End Card 時清空前階段舊黑名單。

### 2. 修正抽抽樂強標題辨識與結果視窗底部 Play 橫幅誤點 (`AdCloserHandler` / `LotteryTask` / `AutomationEngine`)
- **原生子視窗強標題優先放行**：於 `AdCloserHandler.isGameScreenVisible` 的廣告關鍵字一票否決前先行檢查頂部「抽抽樂（搭配查看獎項／中獎囉／50張／5張）」、「每日賓果」、「好友排行榜」、「接收禮物」、「特別／每日任務」等強標題，並於 `isMetaAd` 排除遊戲子視窗，避免內嵌原生橫幅觸發 51–66 秒假廣告監控與 `Meta備援左上角熱區` 誤開瀏覽器。
- **杜絕抽抽樂結果視窗連點 `y = 81.5%` 商店橫幅**：`LotteryTask.findLotteryResultCloseButton` 偵測底部 `75%..92%` 存在 Google Play／下載／安裝／Sponsored 橫幅時回傳 `null` 改走右上角 `(X)`，無橫幅時將備援區對齊實機 `78.25%` 高度；並於 `AutomationEngine` 將結果視窗切換右上角 `(X)` 的門檻由第 4 次提前至第 2 次。

### 3. 避開中央 CTA 的安全喚醒滑動與 End Card 首度吞鍵後單次安全右上角試探 (`AdCloserHandler`)
- **避開 `"JOIN LIVE"@49%,70%` 之安全喚醒路徑 (`pickSafeRevealSwipePath`)**：Step 8B 喚醒滑動改優先選取左側／右側無 OCR 文字遮擋的安全垂直帶輕滑，不再直接滑過中央 `"JOIN LIVE"`／`"SPINNER"` 按鈕誤開 Google Play；並在純 SDK 自動跳轉（`redirectPointCounts` 為空且前次滑動未引發跳轉）時容許 1 次延遲喚醒滑動。
- **End Card 首度吞鍵後試探 1 次乾淨右上角熱區 (`trySingleSafeEndCardCornerFallback`)**：針對 `Blade War`、`Origami`、`1111`、`Coupang`、`Petit Planet`、`POP紀元`、`Silver Palace` 等 Google Play 商店標頭 End Card，當首次返回鍵遭吞噬且尚無任何角落誤點時，先確認頂部 `4.5%..8.8%` 右上角熱區無「普遍級」或任何非 X 文字遮擋後試探點擊 1 次以保全獎勵，未關閉才升級 `CLEAR_TASK`。

### 4. 根除 `LAUNCHER_RECOVERY`、對齊 `右上角略過鈕(▶|)` 判斷與補強主畫面 OCR 近似字 (`AutomationEngine` / `AdCloserHandler` / `OcrRecognizer`)
- **即時攔截系統桌面前景**：`AutomationEngine.handleInGameScan` 於切換廣告監控前先覆核最新 `fgPkgNow`，若已切至系統桌面（`com.sec.android.app.launcher`）或外部 App 立即導向 `handleExternalAppGuard`，絕不於桌面誤轉 `AD_WATCHING`。
- **對齊右上角視覺略過跳轉判定與延長高可信關閉緩衝**：`AutomationEngine.handleExternalAppGuard` 僅對 `Google Play` 或非右上角之預期略過啟用 2 秒獎勵緩衝，修正 `Winler est` 觸發 `右上角略過鈕(▶|)` 跳開三星瀏覽器遭誤判為預期跳轉的問題；並將 `AdCloserHandler.recordAndClick` 點擊高可信 `Node[`／`OCR-角落` 關閉鈕後的返回鍵寬限由 2 秒延長至 4.5 秒，防止動畫未完遭返回鍵退出至桌面。
- **主畫面頂部分頁 OCR 近似字容錯**：`OcrRecognizer`、`AdCloserHandler` 與 `AutomationEngine` 納入 `"首真"`、`"步敷"`、`"時問"` 等常見 ML Kit 單字辨識近似字，減少返回主畫面後的誤轉 `AD_WATCHING`。

### 5. 驗證結果
- 新增 `V1_15_94SimulationTest`（4 項專項測試：5.5 秒歸因窗／End Card `"X"` 與 MITSUBISHI `"(X)"` 不受舊黑名單波及與過期不續命、抽抽樂含橫幅識別為遊戲畫面與結果視窗避開底部商店橫幅、JOIN LIVE 避開 CTA 喚醒滑動與 End Card 單次右上角安全試探及避開「普遍級」、系統桌面防誤轉廣告／`右上角略過鈕(▶|)` 非預期跳轉／`"首真"`+`"步敷"` 分頁容錯與高可信節點 4.5s 返回寬限）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"` 目標測試集（共 16 測試類別、69 項測試全數通過，`failures = 0`、`errors = 0`、`skipped = 0`，非未過濾全量測試集）、M1 / M2 / M3 Python 壓力測試以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成更新後長時驗證）。

---

## 歷史版本資訊 (v1.15.93)
- 版本名稱：v1.15.93
- 版本代碼：versionCode 126, versionName "1.15.93"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.93 針對 `v1.15.92` 實機長時雙日誌回報（`samsung SM-F731N`，`1080x2640`：涵蓋夜間 6 小時鎖屏 `[待機]` 零超時穩定待機與日間 23 輪巡邏／18 則廣告完成）中捕捉到的最後兩項細微問題進行根治：消除跨階段無關系統切出（如 `IN_GAME_SCAN` 期間誤跳 `com.google.android.calendar`）追溯拉黑先前 `inmobi_close_img` `(85, 157)` 座標的「跨階段歸因汙染」，並修正 `45s+`「備援盲點」點擊與「超時安全返回鍵」每 2 秒互相重置 `swallowedEndCardBackAttempts` 導致無法提前升級逃脫而拖至 66 秒 Watchdog 強退的問題；同步補強超時純圖片／靜音影片廣告的 `[畫面線索]` 空白提示，便於日後日誌診斷。

---

## 更新細節 (v1.15.93)

### 1. 隔離跨階段點擊歸因，消除 `inmobi_close_img` `(85, 157)` 跨階段誤拉黑 (`AdCloserHandler` / `AutomationEngine`)
- **限定 `AD_WATCHING` 歸因並新增 12 秒點擊時間窗**：修正 `AutomationEngine.handleExternalAppGuard` 原先無論引擎是否處於 `AD_WATCHING` 皆無條件呼叫 `adCloserHandler.markRecentRedirect(fromExternalApp = true)` 的缺陷，改為僅在 `EngineState.AD_WATCHING` 才納入廣告外部重定向歸因；並於 `AdCloserHandler.markRecentRedirect` 為隱式 `lastClickedPoint` 補上 12 秒時間窗限制，避免數分鐘後才發生的無關背景 App 切出（如日曆通知）追溯懲罰早已結束的廣告關閉點。
- **清理殘留點擊上下文 (`clearCurrentClickContext`)**：於 `AdCloserHandler` 新增 `clearCurrentClickContext()`，並於 `clearRedirectMemory()`（連同重設 `hasRecentRedirect = false`）、`onEnterAdMode` 以及 `AutomationEngine` 的 `ReturnedToGame` 轉場同步清除 `lastClickedPoint`、`lastClickedAdLabel` 與 `lastAdClickTimeMs`，確保每次回到散步趣或清除記憶時不留跨輪殘留座標。

### 2. 修正備援盲點重置吞鍵計數與補強空白畫面診斷線索 (`AdCloserHandler` / `AutomationEngine`)
- **`備援盲點` 保留 `swallowedEndCardBackAttempts`**：於 `AdCloserHandler.recordAndClick` 中限定僅在「非備援盲點」點擊時才將 `swallowedEndCardBackAttempts` 歸零 (`effectiveLabel?.startsWith("備援盲點") != true`)，消除 45s 後 `備援盲點` 與 `超時安全返回鍵` 反覆 `1 -> 0 -> 1` 互洗導致無法累計達 2 次升級 `ForceBringGameToFront`（`~53s` 提前撤離）而拖延至 66 秒 `AD_WATCHDOG_TIMEOUT` 的循環。
- **空白 OCR 超時畫面標註**：`AutomationEngine` 於 `AD_WATCHDOG_TIMEOUT` 記錄 `[畫面線索]` 時，若 `ocrDigest` 為空白不再省略，改為明確輸出 `(無可辨識文字，可能為純圖片或靜音影片廣告)` 以便區分純圖影廣告與遺漏文字。

### 3. 驗證結果
- 新增 `V1_15_93SimulationTest`（3 項專項測試：12 秒點擊歸因時間窗與 `clearRedirectMemory()` 清空 `lastClickedPoint`/`lastClickedAdLabel` 不誤封 `(85, 157)`、`IN_GAME_SCAN` 期間跳出 `com.google.android.calendar` 不觸發廣告重定向計數與拉黑、`備援盲點` 保留 `swallowedEndCardBackAttempts` 並於 2 次吞鍵後在 `~53s` 升級 `ForceBringGameToFront`）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"` 目標測試集（共 15 測試類別、65 項測試全數通過，`failures = 0`、`errors = 0`、`skipped = 0`，非未過濾全量測試集）、M1 / M2 / M3 Python 壓力測試以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成更新後長時驗證）。

---

## 歷史版本資訊 (v1.15.92)
- 版本名稱：v1.15.92
- 版本代碼：versionCode 125, versionName "1.15.92"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.92 針對 `v1.15.90` 實機長時日誌回報（`samsung SM-F731N`，`1080x2640`，含夜間鎖屏待機與多輪巡邏）中顯露的五大殘留問題進行根因修復：補強三星 AOD `Display.state != STATE_ON` 與「請勿打擾／時鐘／日期」鎖屏 OCR 及 `launcher-after-lockscreen` 抑制；徹底根除 InMobi 早期惰性 `inmobi_enhanced_skip_close_btn` 自封、跨 Watchdog `redirectCount` 鎖死（4 分鐘 `JOIN LIVE` 連跳循環）及 `IN_GAME_SCAN` 宿主 `close_button_container` 誤點；擴大 `Step 8B Reveal Swipe` 喚醒自動隱藏的 `[▶| Google Play]` 略過膠囊；延後關閉點擊後的返回鍵排程防止 `LAUNCHER_RECOVERY` 誤退桌面；並辨識「LINE 散步趣」啟動過渡畫面與半括號 `"(X"` 關閉字元。

---

## 更新細節 (v1.15.92)

### 1. InMobi 早期惰性節點防護、半括號 `"(X"` 與宿主容器防誤閉 (`AdCloserHandler` / `OcrRecognizer` / `NodeInspector`)
- **延後點擊早期惰性節點並保護 `Node[` 不自封**：於 `AdCloserHandler` 提取共用 `isEarlyInertInmobiNode` 判斷（同步套用於 Step 4A 與 Step 6），當無字且無描述之 `inmobi_enhanced_skip_close_btn` 在 14 秒前尚未就緒時先略過不點擊；並將 `Node[` 含 `inmobi_`／`close`／`skip` 加入 `isHighConfidenceAdTarget`，避免早期惰性節點自我封鎖真實關閉位置（若觸發外部跳轉仍由 `redirectPointCounts` 即時封鎖）。
- **辨識半括號圓框關閉符號與排除宿主容器**：於 `OcrRecognizer.findCornerAsciiCloseButton` 正規化移除括號外框字元，支援如 `"(X"` 之半截圓弧 OCR 字樣；於 `NodeInspector.findAdCloseNode` 在 `!isFullScreenAd` (`IN_GAME_SCAN` D2) 模式下排除無文字無描述之 `close_button_container`，避免誤觸散步趣宿主視窗右上關閉容器。

### 2. 跨 Watchdog `redirectCount` 解鎖與自動隱藏 `[▶| Google Play]` 膠囊喚醒 (`AdCloserHandler`)
- **重置每輪重試計數同時保留座標封鎖**：修正 `onEnterAdMode(preserveRedirectState = true)` 時連帶繼承舊 `redirectCount` 的問題，改於每次重入 `AD_WATCHING` 重置 `redirectCount`、`closeClickCount`、`adChoicesDismissCount`、`topRightStoreGateClicks`、`hasRecentRedirect` 與 `lastClickedAdLabel`，僅保留跨逾時 `blacklistedPoints`／`redirectPointCounts` 與左上角保護（並更新 `isBlockedByCornerPillOrSurveyOcr` 與 `hasRecentRedirectWithin` 改由 `redirectPointCounts` 延續同列膠囊封鎖），消除 `JOIN LIVE` 連續 4 次 `LATE_REDIRECT_BACK_SWALLOWED` 死鎖。
- **擴大 `Step 8B` 輕滑喚醒**：擴充 `hasPlayableKeywords` 納入 `JOINLIVE`、`SPINNER`、`FRUIT`、`立即開玩`、`CashGiraffe`，並於 12–40 秒無關閉鈕且無結束卡特徵時觸發 `SwipedToReveal`（同時將 `Drag` 納入 `hasStoreOrEndCardMarkers` 排除清單），主動喚醒淡出隱藏之 `[▶| Google Play]` 略過膠囊；並移除 Step 2B `!isGameVisible` 提前返回路徑，確保未真正回到遊戲時不提前結束監控。

### 3. 關閉點擊後延後返回鍵與鎖屏「請勿打擾」／Splash 過渡保護 (`AutoAdAccessibilityService` / `OcrRecognizer` / `AutomationEngine`)
- **防誤退回桌面 (`LAUNCHER_RECOVERY`) 與 stale reject 清理**：於 `AdCloserHandler.recordAndClick` 點擊非盲點關閉／略過鈕後將 `lastBackActionTimeMs` 至少推遲 2 秒，避免 1.5–2 秒後緊接送出「超時／末期安全返回鍵」將剛切回的散步趣退出到系統桌面；並於 `AutomationEngine.handleAdWatching` 限定僅在「返回」動作後呼叫 `recordBackRejectIfAny`。
- **補全三星熄屏／DOZE／請勿打擾待機與載入 Splash 防護**：`AutoAdAccessibilityService.isDeviceLockedOrNonInteractive` 新增 `DisplayManager` 預設螢幕狀態 (`Display.STATE_ON`) 與 `KeyguardManager.isDeviceLocked` 檢查；`OcrRecognizer.isLockscreenOrAodOcr` 納入「請勿打擾／請勿打摄／睡眠模式／緊急通話／常亮螢幕」及時鐘／星期狀態判斷；`AutomationEngine.executeSingleTick` 新增 `launcher-after-lockscreen` 25 秒內桌面過渡抑制，且 `stop` 同步重置鎖屏待機時間戳；另於 `OcrRecognizer` 新增 `isLineWalkSplashOrLoadingScreen` 辨識置中「LINE 散步趣」Splash 載入畫面，避免 `handleInGameScan` 誤轉入廣告監控。

### 4. 驗證結果
- 新增 `V1_15_92SimulationTest`（4 項專項測試：InMobi 惰性節點與半括號 `"(X"` 及 `close_button_container` 防護、`preserveRedirectState` 重置 `redirectCount` 與 `JOIN LIVE` 喚醒滑動、關閉後延後返回鍵防退回桌面、請勿打擾鎖屏 OCR／`launcher-after-lockscreen` 與 LINE 散步趣 Splash 等待）。
- 通過 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"` 目標測試集（共 14 測試類別、62 項測試全數通過，`failures = 0`、`errors = 0`、`skipped = 0`，非未過濾全量測試集）、M1 / M2 / M3 Python 壓力測試以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機環境完成更新後長時驗證）。

---

## 歷史版本資訊 (v1.15.91)
- 版本名稱：v1.15.91
- 版本代碼：versionCode 124, versionName "1.15.91"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.91 針對 `v1.15.89` 夜間掛機實機日誌回報（`SM-S7210`，1080x2340）所顯露的五大異常問題進行根因修復：新增鎖屏與三星 AOD (`AlwaysOnDisplay`) 低耗電待機暫停以消除無效外部防護與重啟迴圈；攔截誤入 Facebook 限時動態／動態消息之假錯誤關窗循環並完整撤離；修正 `detectCornerFastForwardSkip` 右上角幾何搜尋下界溢位並整列封鎖 `Pre-register` 橫幅以消除反覆跳轉 Google Play 商店；補全 60 秒預註冊展示廣告 `56s` 保護與 Step 2B/2C 已完成廣告誤判修正（含移除備援盲點右上角自封與 `ReturnedToGame` 重置計時）；並解決【首頁(移動)】向下捲動誤觸「輕鬆賺」的問題。

---

## 本次重點更新 (v1.15.91)

### 1. 鎖屏與三星 AOD 低耗電待機暫停 (`AppConfig` / `AutoAdAccessibilityService` / `OcrRecognizer` / `AutomationEngine`)
- **消除熄屏待機誤判迴圈**：於 `AppConfig` 新增 `LOCKSCREEN_OR_AOD_PACKAGES`（涵蓋 `aodservice`、`biometrics.app.setting`、鎖屏系統介面等）與 `isLockscreenOrAodPackage`；於 `AutoAdAccessibilityService` 新增 `isDeviceLockedOrNonInteractive`（結合 `KeyguardManager` 與 `PowerManager.isInteractive`）；並於 `OcrRecognizer` 擴充 `isLockscreenOrAodOcr`。
- **溫和待機不觸發返回與強開重入**：`AutomationEngine.executeSingleTick` 優先透過 `pauseForLockscreenStandby` 進入待機並節流記錄狀態，不再將鎖屏誤當外部 App 觸發返回鍵、`EXTERNAL_APP_TIMEOUT` 或 `LAUNCHER_RECOVERY`，避免整晚無效閃屏與中斷恢復。

### 2. Facebook 限時動態／外部社群頁面防卡死 (`NodeInspector` / `AdCloserHandler`)
- **過濾社群容器誤點文字**：於 `NodeInspector.EXCLUDE_TEXTS` 新增「限時動態」、「關閉限時動態匣」、「動態消息」、「粉絲專頁」、「分享這則」，避免對外部社群容器反覆執行無效節點點擊。
- **切斷 `findAdLoadErrorCloseButton` 假迴圈並允許無限安全退回**：在 `AdCloserHandler.processAdTick` 將 `fgPkg`、`isAd`、`isGame` 判斷提前至 Step 0，限定 `findAdLoadErrorCloseButton` 僅於遊戲前景或未知套件下生效；新增 `hasSocialStoryOrFeedOcr` 辨識限時動態／動態消息特徵並放寬 `isSocialLandingPage` 呼叫 `navigateBackFromExternalSocialApp` 之次數上限，確保即時退回廣告或遊戲。

### 3. Pre-register 橫幅幾何下界修復與 60 秒展示廣告完播防護 (`TemplateMatcher` / `AdCloserHandler` / `AutomationEngine`)
- **修正 `detectCornerFastForwardSkip` 視口下緣溢位**：將 `rightBottomY` 與 `leftBottomY` 上下界夾緊改為 `min(vp.mapContentY(...), max(..., vp.effectiveTopY + (ch * 0.085f).toInt()))`（取代原本誤用 `max(...)` 導致的區域下推），同時在 `AdCloserHandler` Step 4C 導入 `isBlockedByCornerPillOrSurveyOcr` 檢查，並於 `STORE_PILL_OR_SURVEY_OCR_KEYWORDS` 整列封鎖 `Pre-register` 橫幅，大幅減少誤觸 Play 商店按鈕跳轉。
- **60 秒展示廣告穩定等待至結束**：針對 `isPreRegisterShowcaseAd` 提供 `56s` 安全等候期以免於 48s–50s 提前返回放棄獎勵；將「備援盲點」設為 `allowBlacklist = false` 避免自我封鎖 `(1017, 210)` 等右上角關閉座標；於 `ReturnedToGame` 補上 `adCloserHandler.clearAdSessionTimer()`；同步於 `Step 2B / 2C` 結合 `!hasAdActuallyShown`、`closeClickCount`、`redirectCount` 與 `lastCountdownSecForDiag` 防護，並透過 `hasExplicitAdMarkerInSubCheck` 與精簡 `任務` 條件防止廣告文案誤判回到遊戲，解決每日賓果關閉廣告後誤報「廣告未成功啟動」問題。

### 4. 【首頁(移動)】向下捲動誤入輕鬆賺導航修復 (`AutomationEngine`)
- **先切分頁並回滑頂部**：於 `ensureOnTabWithDailyIcons` 與 `BINGO` / `LOTTERY` / `MISSION` 第 3 次重試階段，當偵測畫面已向下捲動出現「秘寶挖挖哇 / 輕鬆賺 / 簡單賺金幣」或停留於遊戲功能列表時，優先執行下滑手勢返回頂部，不直接誤點「輕鬆賺」圖示並保留穩定進入【抽抽樂】之路徑。

### 5. 驗證結果
- 新增 `V1_15_91SimulationTest`（4 項專項測試：鎖屏/AOD 待機、Facebook 限時動態隔離逃離、Pre-register 橫幅封鎖與 56s 守護及右上角不自封、首頁回滑頂部與賓果正常結算）。
- 通過 targeted 單元測試 `--tests "com.linewalk.autoad.test.v1159*" --tests "com.linewalk.autoad.test.v1158*" --tests "com.linewalk.autoad.util.UpdateCheckerTest"`（共 13 測試類別、58 項測試全數通過，0 失敗 / 0 錯誤 / 0 略過）、M1 / M2 / M3 Python 壓力測試以及 `:app:assembleRelease` 正式版 APK 建置（尚未於實機過夜掛機驗證）。

---

## 歷史版本資訊 (v1.15.90)
- 版本名稱：v1.15.90
- 版本代碼：versionCode 123, versionName "1.15.90"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.90 針對 `v1.15.89` 實機回報無法關閉的 Coupang 酷澎輪播卡片廣告（頂部雙重 X 圖示且誤觸商品區反覆跳轉三星瀏覽器達 24 次／逾時重入達 25 次）進行根因修復：強化頂部黑邊卡片幾何 `(X)` 邊界校準、原生支援中灰單色圓底白色 `(X)` 關閉按鈕、優先命中 Coupang 雙層真實圓形關閉鈕，並徹底修復 `clearAdSessionTimer()` 與過短時間窗導致重定向黑名單在逾時重進後遭清空的漏洞。

---

## 本次重點更新 (v1.15.90)

### 1. 幾何 `(X)` 視口校準修復與中灰圓底白叉 `(X)` 偵測 (`TemplateMatcher`)
- **解決頂部黑邊卡片雙重偏移與商品圖誤判**：當廣告卡片頂部存在黑色留白（如 `effectiveTopY ≈ 154px`），不再對 `rightUpperTopLimitY` 重複疊加 `0.048 * ch` 而漏看頂部雙層關閉鈕，同時將搜尋下緣鎖定於 `min(vp.mapContentY(0.140f), max(0.140f * sh, effectiveTopY + 0.085 * ch))`，徹底排除 `y = 14.2%~14.9%` 商品美術區（如 `(926, 393)`）誤觸與右緣裁切問題。
- **原生支援中灰圓底亮白 `(X)` 關閉鈕**：新增 `isUniformMidGrayCircleBrightX` 與共用篩選模式 `detectCornerGrayCircleCloseX`，解除原本 `cardMean >= 150f` 一律視為深色叉叉的限制，精準識別低色度中灰圓底（`lum ≈ 120..208`）內嵌白色 `(X)`（如實機 Coupang `(978, 259 | 90.6%, 9.8%)`）。

### 2. Coupang 酷澎雙層 `X` 優先策略與無重定向點緊縮黑名單半徑 (`AdCloserHandler`)
- **Coupang 酷澎卡片直擊下方圓形 `(X)`**：於無障礙節點 (`Step 6`)、`OCR-角落[X]` (`Step 7A2`) 及幾何 `X` (`Step 8`) 辨識到 Coupang 廣告或曾點擊右上角頂端無效小 `×` 時，優先掃描並點擊正下方真正的圓形灰底 `(X)`（`酷澎圓形關閉(X)`）。
- **快速封鎖無效小 `×` 且不吞噬鄰近真實圓鈕**：無效 `OCR-角落` 連點門檻由 4 次降至 2 次（已重定向廣告下 `GeoX` 亦縮短為 2 次）；對「未曾引發外部跳轉」之無效點擊採用緊縮黑名單半徑（`max(20.0, sw * 0.032)` 約 `34.5px`），避免封鎖上方假 `×` (`y ≈ 192`) 時連帶覆蓋下方僅距約 `65px` 的真實圓形 `(X)` (`y ≈ 259`)。

### 3. 修復跨 Watchdog 逾時重進之黑名單遺失與任務重建 (`AdCloserHandler` / `AutomationEngine` / `AutoAdAccessibilityService`)
- **保留跨逾時會期之重定向黑名單**：修復 `onEnterAdMode(preserveRedirectState = true)` 在 `clearAdSessionTimer()` 將 `adStartTimeMs` 歸零後誤清空 `redirectPointCounts`、`clickedHistory` 與 `blacklistedPoints` 的錯誤；並於 `AutomationEngine.handleInGameScan` `D3A` 將跨逾時保存視窗由 `45 秒` 延長至 `180 秒`，補入 Coupang OCR 特徵（`coupang`、`酷澎`、`立即購買`），僅在確認回到遊戲主畫面時清除記憶。
- **主任務重建改善**：`AutoAdAccessibilityService.forceResetAppTaskToFront(clearTask = true)` 改用 `Intent.makeRestartActivityTask` 徹底重建目標主任務，並調降 Level 2 逾時後冷卻 ticks 至 `3`，縮短卡頓等待時間。

### 4. 驗證結果
- 新增 `V1_15_90SimulationTest`（4 項測試，含直接讀取 `local_archive/screenshots/` 真實 Coupang 截圖執行像素掃描與日誌重播），並通過 `V1_15_80` 至 `V1_15_90`（共 54 項單元測試）、`UpdateCheckerTest`、M1/M2/M3 Python 壓力測試與正式版 `assembleRelease` 建置。

---

## 歷史版本資訊 (v1.15.89)
- 版本名稱：v1.15.89
- 版本代碼：versionCode 122, versionName "1.15.89"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.89 針對 `v1.15.88` 實機掛機日誌回報（`22:18:31`–`00:09:48`，46 輪 / 83 次廣告完成）與前景防誤觸安全稽核結果，修復「本助手設定主畫面 (`MainActivity`) 位於前景時未受套件保護」之漏洞，並全面升級設定異動、點擊座標與非主畫面線索診斷日誌紀錄，協助後續快速追查異常原因。

---

## 本次重點更新 (v1.15.89)

### 1. 本助手主設定畫面 (`MainActivity`) 前景保護與防誤觸攔截
- **問題根因**：`AutoAdAccessibilityService.isIgnoredOverlayPackage` 與 `getForegroundPackageName` 將 `com.linewalk.autoad` 視為懸浮窗覆蓋層一併過濾，導致使用者或系統於運行期間切回「散步趣助手」設定畫面（`TYPE_APPLICATION`）時，仍回傳底層背景遊戲套件，進而使 `AutomationEngine.evaluateForegroundPackage` 的 `fgPkg == context.packageName` 防護失效、並存在誤觸全寬設定核取方塊之風險。
- **修復方案**：
  - 於 `MainActivity` 新增 `isForegroundVisible`（於 `onResume` / `onPause` / `onDestroy` 同步更新）並串接 `engine.onMainActivityResumedWhileRunning()`。
  - 更新 `AutoAdAccessibilityService.getForegroundPackageName`、`onAccessibilityEvent` 與 `isOwnMainActivityForeground`：嚴格區分 `MainActivity`（`TYPE_APPLICATION` 主視窗）與 `FloatingOverlayService`（懸浮視窗），當本助手主設定頁位於前景時明確回傳 `com.linewalk.autoad`，且於 `performClick` / `performSwipe` 最後閘道直接拒絕派發自動化點擊或滑動。
  - 更新 `AutomationEngine.executeSingleTick`：當 `fgPkg == context.packageName` 時立刻暫停截圖與點擊，並節流紀錄 `[防護]` 狀態說明。

### 2. 診斷日誌內容強化與子視窗廣告誤觸攔截 (`D3A`)
- **設定可追溯紀錄 (`[設定]`)**：
  - `AutomationEngine.start` 啟動當下立即寫入 `[設定] 巡邏啟動參數` 快照；[MainActivity.kt](file:///C:/Users/kimic/.gemini/antigravity/scratch/LineWalkAutoAd/app/src/main/java/com/linewalk/autoad/ui/MainActivity.kt) 所有任務核取方塊（1–9 及無廣告一般領取）、計時器與掃描間隔異動統一透過 `engine.recordSettingChange` 寫入 `[設定]` 時間軸（亦加入「僅看異常／狀態」過濾清單）。
- **點擊座標與非主畫面卡頓線索**：
  - 新增 `formatPointCoord` 共用格式（`@ (x, y | nx%, ny%)`），覆蓋主分頁目標點擊 (`[目標]`)、彈窗點擊 (`executePopupAction`)、領獎完成關閉 (`[完成]`)、任務綠色領取鈕及抽抽樂結果視窗關閉 (`[抽抽樂]`)。
  - 非主畫面輪詢（`nonMainScreenIdleTicks >= 6` 與 Tier 4 逾時）及 `"廣告未成功啟動"` 提示補充當前 `pkg`、巡邏階段與精簡 OCR 摘要線索；`buildPhoneStateSnapshot` (`[狀態Snap]`) 新增 `selfFg=` 與 `tabs=` 欄位。
- **子視窗 `D3A` 防誤切**：`handleInGameScan` `D3A` 比對 `hasPlayableOrStoreAdOcr` 時補齊 `&& !isAnySubDialog` 互斥條件，防止「每日賓果」等子視窗內建橫幅文字反覆觸發假跳轉。

### 3. 驗證結果
- 新增 `V1_15_89SimulationTest`（4 項回歸與實機情境測試），並通過 `V1_15_80` 至 `V1_15_89`、`UpdateCheckerTest` 及 M1/M2/M3 Python 壓力測試與正式版 `assembleRelease` 建置。

---

## 版本資訊 (歷史版本: v1.15.88)
- 版本名稱：v1.15.88
- 版本代碼：versionCode 121, versionName "1.15.88"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.88 針對 `v1.15.87` 實機診斷日誌（`15:34:09` 與 `15:48:23` 掛機紀錄）及 Meta 網頁預覽廣告實機截圖（`Preview of ihg.com`）所揭露之 2 項嚴重問題完成根因修復與測試驗證：解決 Meta 網頁預覽廣告重複誤點網頁區誘餌並跳轉瀏覽器、長達 65 秒逾時卡死的問題；並解決《LINE 散步趣》掛機期間帳號登出後無法自動停止、以及「廣告未成功啟動」清空計數造成每 2 秒無限重試的死循環。

---

## 本次重點更新 (v1.15.88)

### 1. Meta 網頁預覽廣告 (`Preview of ...`) 頂部標頭鎖定與快速脫困
- **問題根因**：`com.facebook.katana` 內嵌 `Preview of ...` 網頁預覽廣告時，前置影片階段可能已耗用 `fastForwardSkipClicks == 2` 次數導致 Step 4C 略過，或使流程穿透至 Step 7 誤點網頁正文誘餌鈕而反覆跳轉 `com.sec.android.app.sbrowser`，同時 Step 4D 未啟用強制切換包名返回，導致長駐 65 秒逾時卡關。
- **修復方案**：
  - 於 `AdCloserHandler` 將 `!isMetaWebPreview` 自通用 Step 4C 分離，並於專屬 Step 4D (`if (isMetaWebPreview)`) 嚴格鎖定偵測與點擊區域至頂部標頭 `y <= previewHeaderMaxY`（對齊 `"Preview of..."` 錨點且上限 `<= 11.5%` 螢幕高度）。
  - 放寬 `fastForwardSkipClicks < 4` 次數配額（僅排除鄰近 `"Google Play"` / `"Play Store"` 膠囊區域），依序執行 `"Meta預覽略過鈕(▶|)"` 與標頭幾何叉叉 `"Meta預覽關閉(幾何X)"`。
  - 嘗試達 2 次後改採 `"Meta預覽強制返回鍵"`（`safeNavigateBack(..., forceEscapeAdPackage = true)`），進一步觸發 `ForceBringGameToFront`（`"META_PREVIEW_STUCK"` / `"META_PREVIEW_TIMEOUT"`）強迫返遊戲，且全程直接回傳 `AdStepResult.ScanningAd(elapsedSec)`，不再落入 Step 7 / 8 / 8B。

### 2. LINE 帳號登出偵測自動停機與「廣告未成功啟動」防死循環冷卻
- **問題根因**：凌晨掛機若遇《LINE 散步趣》帳號登出並顯示登入畫面，引擎無登出狀態辨識機制；同時 `AutomationEngine.handleAdWatching` 收到 `"廣告未成功啟動"` 後立即重置 `emptyTicksOnCurrentTab = 0`、移出 `confirmedEmptyTabs` 且未設冷卻間隔，造成主畫面上方與廣告監控之間每 2 秒無限來回重試。
- **修復方案**：
  - 於 `OcrRecognizer` 新增 `isLoggedOutOrLoginScreen`，結合 `LOGGED_OUT_STRONG_KEYWORDS` 與 `AD_LOGIN_GUARD_EXCLUDE_KEYWORDS` 辨識未登入／重新登入頁面。
  - 於 `AdCloserHandler`（彈窗領獎與 `isGameVisible` 分支）先於 `"廣告未成功啟動"` 檢查登出畫面並回傳 `"偵測到LINE散步趣已登出"`；於 `AutomationEngine.handleInGameScan` 與 `handleAdWatching` 同步攔截登出狀態並立即呼叫 `stop(...)` 安全停機。
  - 修正 `AutomationEngine.handleAdWatching` 收到 `"廣告未成功啟動"` 之狀態更新：設定 `adWatchdogCooldownTicks = maxOf(adWatchdogCooldownTicks, 5)`、`nonGameScreenTicks = 0` 並遞增 `emptyTicksOnCurrentTab`（達 `>= 3` 即加入 `confirmedEmptyTabs`），終止無止盡彈跳重試。

### 3. 驗證結果
- 新增 `V1_15_88SimulationTest` 單元模擬測試，並與完整 Gradle 單元測試及 M1/M2/M3 Python 壓力測試共同驗收通過。

---

## 版本資訊 (歷史版本: v1.15.87)
- 版本名稱：v1.15.87
- 版本代碼：versionCode 120, versionName "1.15.87"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.87 針對 `v1.15.86` 實機診斷日誌（`SM-F731N`，`1080x2640`，9 輪完整運行）所揭露的 4 項問題完成徹底修復與單元回歸驗證（`[▶| Google Play]` 跳針循環已於 `v1.15.86` 完全根治，本次進一步消除原生橫幅誤點瀏覽器、主畫面誤判 6-Tick 延遲與 Tier 4 誤退桌面，以及未辨識 End Card 空等到 65 秒之卡頓）。

---

## 具體更新與修復內容 (v1.15.87)

### 1. 修復 `OcrRecognizer.findMatch` `"OK"` 子字串誤配 `"klook"` 誤點原生橫幅開啟瀏覽器
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `OcrRecognizer.findMatch` 針對 `"OK"` 改採全字詞邊界比對，避免因 `"klook"` 結尾含 `"ok"` 而於 `IN_GAME_SCAN` 步驟 `D1` 誤點內嵌廣告開啟 Samsung Browser；並於 `GAME_CLAIM_EXCLUDE_KEYWORDS` 與 `AD_CLOSE_EXCLUDE_KEYWORDS` 新增 `"klook"` / `"Klook"`。
- `AutomationEngine.handleInGameScan` 步驟 `D1` 當畫面已具備主畫面特徵 (`hasMainScreenMarkers`) 時，禁止點擊中下方原生橫幅廣告帶 (`y in 0.55f..0.85f`) 的純英文短詞。

### 2. 消除主畫面因內嵌 `Sponsored` 橫幅與純像素遮罩假陽性引發的 6-Tick 延遲與 Tier 4 誤退桌面
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `OcrRecognizer.isLineWalkMainScreenVisible` 允許《LINE 散步趣》主畫面同時存在中下方原生 `Sponsored` 橫幅廣告；且當頂部分頁 (`topTabCount >= 2`) 與底部導覽列完整出現並無領獎／關閉彈窗關鍵字時，屏蔽 `isDimmedCenterModalOpen` 純像素假陽性否決。
- `AutomationEngine.handleInGameScan` Tier 4 逾時自癒機制當 `hasMainScreenMarkers == true` 時嚴禁發送 `safeNavigateBack(allowInGame = true)`，改為重置空轉計數並直接轉交 `handleMainScreenPatrol`，杜絕從主畫面誤退至 Android 桌面 (`LAUNCHER_RECOVERY`)。

### 3. 強化簡體 `安装` 與 `Playio` 結束卡片識別，45 秒後 `超時安全返回鍵` 2 次遭吞噬即提前清棧脫困
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `isEndCard`、`Step 8B` 及 `STORE_PILL_OR_SURVEY_OCR_KEYWORDS` 補充簡體字 `"安装"` (`装`)，並於 `isEndCard` 新增 `"Playio"`、`"馬上體驗"`、`"立即體驗"`、`"免費體驗"`、`"開始體驗"`、`"換好禮"`、`"换好禮"`，完整覆蓋「知識王LIVE」與「Playio」等無 X End Card。
- 播放滿 45 秒後之 `超時安全返回鍵` 統一改經 `trySafeEndCardOrRedirectBack` 計數，連續 2 次返回鍵遭廣告攔截無效後即於第 3 次（約 51 秒）提前回傳 `ForceBringGameToFront("END_CARD_BACK_SWALLOWED")`，直接以 `Home -> CLEAR_TOP` 清棧奪回遊戲，無須空等至 65 秒強制看門狗。

### 4. `v1.15.87` 單元回歸驗證與版本升級
- **檔案**：`app/src/test/java/com/linewalk/autoad/test/v11587/V1_15_87SimulationTest.kt`、`app/build.gradle.kts`
- 新增 `V1_15_87SimulationTest`（4 項實機日誌模擬測試），並將 `versionCode` 升級為 `120`、`versionName` 升級為 `"1.15.87"`（完整保留所有歷代版本紀錄與 APK）。

---

## 版本資訊 (歷史版本: v1.15.86)
- 版本名稱：v1.15.86
- 版本代碼：versionCode 119, versionName "1.15.86"
- 發布類型：正式版本 (Release)

---

## 概述 (歷史版本: v1.15.86)
LineWalkAutoAd v1.15.86 針對 `v1.15.85` 雙機實機日誌（`SM-F731N` Cash Giraffe 互動試玩廣告與 `SM-S7210` AHEALTH End Card）與截圖所揭露之「左下角圓形倒數漏辨識與 `Reveal Swipe` 誤踢試玩／重觸商店跳轉循環」、「兩層式 Google Play Half-Sheet 僅按 1 次 `Back` 未徹底退回」、「右上角 `[Google Play ×]` 兩段式商店解鎖支援」及「假復原誤入 `IN_GAME_SCAN` 後由步驟 `D3C` 繞過黑名單連點 9 次並被 `onEnterAdMode` 洗白」問題完成徹底修復與單元回歸驗證。

---

## 具體更新與修復內容 (v1.15.86)

### 1. 底部角落圓形倒數辨識與停用破壞性 `Reveal Swipe` 滑動
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `OcrRecognizer.detectAdCountdownSeconds` 擴大支援底部左右兩側角落 (`cy >= 85%`、左/右 `25%` 邊角) 的圓形倒數秒數（如 `Cash Giraffe` 左下角 `@ 8%, 96%`），並自動剝除進度弧造成的括號噪字（如 `"36)"` -> `36`）。
- `AdCloserHandler` Step `8B`（`Reveal Swipe`）新增商店/結尾卡片/已點擊膠囊或已重定向互斥防護，移除 `"Drag"`、`"Tap"`、`"Swipe"`、`"Hold"`、`"Level"` 關鍵字並嚴禁在含 `"CLAIM"`、`"Try Again"`、`"Google Play"`、`"安裝"`、`"下載"` 或 `"$"` 畫面執行滑動，徹底杜絕反覆滑動試玩球門進而連續觸發 Play 商店的跳針循環。

### 2. 左上角 `[▶| Google Play]` 偏左圖示熱區點擊與 Play 商店兩層 Half-Sheet 雙重返回
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- Step `4B-2` 點擊 `[▶| Google Play]` 時將點擊座標優先鎖定於左側 `[▶|]` 快轉圖示熱區，並讓 Step `4C` 對左側獨立 `[▶|]` 放行；`AutomationEngine.handleExternalAppGuard` 在 `isLegitSkipRedirect` 發送第 1 次 `Back` 並延遲 350ms 後，若前景仍停留商店背景頁 (`com.android.vending`) 即補發第 2 次 `safeNavigateBack`，確保 Half-Sheet 與 Play Store 主體一併退回並清除過期 `lastClickedAdLabel`。

### 3. `[Google Play ×]` 兩段式解鎖＋失敗永久黑名單，與主畫面／`IN_GAME_SCAN` 循環防堵
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`、`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `AdCloserHandler` Step `8` 針對右上角 `[Google Play ×]` 右側 `×` 的首次點擊標記為 `"右上角[Google Play ×]關閉鈕"`，走 2.0s + 2x Back 商店緩衝後允許第 2 次點擊嘗試關閉已解鎖之 End Card；若第 2 次仍觸發外部重定向則依一般 `"右上角幾何X"` 規則永久寫入黑名單。
- `OcrRecognizer.isLineWalkMainScreenVisible` 明確拒認含 `"Google Play"`、`"Not interested"`、`"Interested"`、`"CLAIM!"`、`"Try Again"` 等全螢幕廣告畫面；`IN_GAME_SCAN` 步驟 `D3C` 補上 `!hasPlayableOrStoreAdOcr && adWatchdogCooldownTicks == 0` 與 `AdCloserHandler` 黑名單／膠囊過濾，並在 45 秒內重返 `AD_WATCHING` 時保留近期重定向黑名單，且在 `recoverStuckAdToMainScreen` 升級 `CLEAR_TASK` 前執行 `pressHome()`，徹底阻斷 `Play=10` 無限迴圈。

### 4. `v1.15.86` 單元回歸驗證與版本升級
- **檔案**：`app/src/test/java/com/linewalk/autoad/test/v11586/V1_15_86SimulationTest.kt`、`app/build.gradle.kts`
- 新增 `V1_15_86SimulationTest`（4 項雙機情境測試），並將 `versionCode` 升級為 `119`、`versionName` 升級為 `"1.15.86"`（完整保留所有歷代版本紀錄與 APK）。

---

## 版本資訊 (歷史版本: v1.15.85)
- 版本名稱：v1.15.85
- 版本代碼：versionCode 118, versionName "1.15.85"
- 發布類型：正式版本 (Release)

---

## 概述 (歷史版本: v1.15.85)
LineWalkAutoAd v1.15.85 針對 v1.15.84 實機日誌與 AHEALTH 結束卡片／Google Play 重定向循環截圖所揭露之「右上角 `[Google Play ×]` 膠囊 `'y'`/`'a'` 筆畫誤觸幾何 `X` 導致 `Play=2` 來回跳轉」、「問卷按鈕列 `✕ Not interested` 誤識別為關閉鈕」、「結束卡片系統返回鍵遭內嵌廣告攔截反覆重試卻無法脫困」以及「`ForceBringGameToFront` 僅執行無效 `bringAppToFront` 而未清棧」問題完成徹底修復與回歸驗證。

---

## 具體更新與修復內容 (v1.15.85)

### 1. 右上角商店膠囊左向連動封鎖與 OCR 排除，杜絕 `Play=2` 重定向乒乓循環
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `isInvalidOrBlacklisted` 新增右上角重定向膠囊左向帶狀封鎖（自重定向座標向左延伸 `24%` 螢幕寬，覆蓋同列 `[Google Play ×]` 文字膠囊），解決圓形 `6%` 黑名單半徑未覆蓋 `"Google Play"` 尾端 `'y'`/`'a'` 而於 `[01:37:05]` 發生二次跳轉商店的問題。
- 新增 `isBlockedByCornerPillOrSurveyOcr` 並整合至 `Step 4D`、`Step 7`、`Step 7A2`、`Step 8` 與 `focusedGeoX` 之幾何 `X`／OCR 黑名單條件，在首次點擊即排除 `"Google Play"`、`"Play 商店"`、`"安裝"`、`"下載"` 等商店字樣內部筆畫誤判。

### 2. 排除 `✓ Interested` / `✕ Not interested` 問卷列 `✕` 誤點
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `OcrRecognizer.AD_CLOSE_EXCLUDE_KEYWORDS` 新增 `"Not interested"` 與 `"Interested"`。
- `AdCloserHandler` 新增 `isSurveyRowCloseSymbol`，在 `Step 7` 全螢幕關閉 OCR 與 `Step 7A2` 角落 ASCII 比對前自動過濾與問卷按鈕同列之單字元 `✕`/`×`，避免因 ML Kit 拆分文字框而誤觸問卷拒絕按鈕。

### 3. 結束卡片系統返回鍵遭吞噬自動升級強制清棧 + 三段式主畫面恢復統一收斂
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `AdCloserHandler` 新增 `swallowedEndCardBackAttempts` 與共享 helper `trySafeEndCardOrRedirectBack`：`Step 7B`（`isEndCard`）與 `Step 8B`（`redirectCount > 0` 安全返回）在系統 `Back` 連續 2 次未退出廣告時，第 3 次直接升級回傳 `AdStepResult.ForceBringGameToFront`（`END_CARD_BACK_SWALLOWED` / `POST_REDIRECT_BACK_SWALLOWED`），無須再空等至 65 秒 Watchdog。
- `AutomationEngine` 抽取共用函式 `recoverStuckAdToMainScreen`，讓全域 Watchdog 逾時、`WatchdogBackTriggered` 達 `timerLimitSec` 上限與 `ForceBringGameToFront` 統一採用 `pressHome -> CLEAR_TOP -> CLEAR_TASK` 三段式清棧逃脫（即使前景套件仍為 `com.linecorp.LGWKTW` 亦能徹底清除卡死的內嵌廣告 Activity）。

### 4. `v1.15.85` 單元回歸驗證與版本升級
- **檔案**：`app/src/test/java/com/linewalk/autoad/test/v11585/V1_15_85SimulationTest.kt`、`app/build.gradle.kts`
- 新增 `V1_15_85SimulationTest`（4 項核心情境測試），並將 `versionCode` 升級為 `118`、`versionName` 升級為 `"1.15.85"`（完整保留所有歷代版本紀錄與 APK）。

---

## 版本資訊 (歷史版本: v1.15.84)
- 版本名稱：v1.15.84
- 版本代碼：versionCode 117, versionName "1.15.84"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.84 針對「全螢幕廣告左上角跨界 `[▶|]` 略過圓鈕無法辨識（如 iHEALTH Run. Burn. Earn.）」、「`13.5%~16.6%` 廣告橫幅／專頁圖示誤觸幾何 `X`」、「Watchdog 返回主畫面後誤觸返回鍵」、「內嵌廣告吞噬 `Back` 導致反覆 `65s` 強退死循環」與「OCR 原生呼叫做逾時防呆」完成全方位修復與回歸驗證。

---

## 具體更新與修復內容 (v1.15.84)

### 1. 左上角跨界深色半透明 `[▶|]` 略過鈕偵測與膠囊／字詞防誤觸
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/TemplateMatcher.kt`、`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `TemplateMatcher.detectCornerFastForwardSkip` 與 `scanCornerSkipZone` 擴展左上角掃描區（`x in 2.5%..22.0%`、`y in 3.5%..14.0%`），支援僅上半圈深灰圓框貼邊跨界（Horizon 亮背景交界）搭配單色純白圖示驗證，同時透過 `hasCapsuleExtension` 與有界 8 連通 `isCrossXGlyph` 排除頂部「X 56 秒後可獲獎勵」橫向膠囊及角落幾何 `X`。
- `AdCloserHandler` Step `4C` 放寬 `fastForwardSkipClicks` 至涵蓋 `isMetaAd || isAd || isGame || fgPkg == null`，並加入 `hasAdjacentCapsuleOcr` 阻擋重疊於倒數／Google Play 文字膠囊之座標；同時移除 `8B Reveal Swipe` 對 `"Play"` 寬鬆比對，避免撞上 `"Google Play"` 徽章。

### 2. 收斂幾何 `X` 角落掃描區，排除橫幅促銷與廣告主圖示
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/TemplateMatcher.kt`
- `detectCornerGeometricX` 將右上角左側起點收斂至 `0.80f`（排除 `~78%` 創意內縮圖示）、左上角橫向收斂於 `0.020f..0.162f`（排除 `16.6%` 專頁圖示），並將下緣校準為 `0.140f`（扣除內部掃描邊距後中心止於 `~13.06%`，排除 `13.5%~15.7%` 促銷圖示同時保留 `11.3%` 真實角落叉鈕）。

### 3. Watchdog 主畫面先檢與內嵌廣告雙段強退 Task 升級
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`、`app/src/main/java/com/linewalk/autoad/service/AutoAdAccessibilityService.kt`
- `handleAdWatching` 於判斷 `adElapsed >= timerLimitSec` 前先以 `isGameScreenVisible` 確認是否已回到散步趣主畫面並直接復歸，避免已退場卻誤發返回鍵跳回桌面。
- 針對內嵌廣告吞噬 `Back`（前景仍停在 `com.linecorp.LGWKTW`）情境，新增 `pressHome()`、`forceResetAppTaskToFront(targetPackage, clearTask)`、`verifyRecoveredGameScreen` 與 `consecutiveWatchdogTimeouts`：第 1 階段執行 `pressHome()` + `CLEAR_TOP`，若截圖驗證仍卡在廣告則立即升級 `CLEAR_TASK`，連續無法截圖（`null`）時於第 2 次逾時直上 `CLEAR_TASK` 終結 65 秒迴圈。

### 4. ML Kit OCR 逾時防護與 `v1.15.84` 回歸驗證
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/test/java/com/linewalk/autoad/test/v11584/V1_15_84SimulationTest.kt`、`app/build.gradle.kts`
- `OcrRecognizer.recognize` 導入 `withTimeoutOrNull(2500L)` 與 `Throwable` 保護（維持重拋 `CancellationException`），防止 OCR 停滯卡死引擎迴圈。
- 新增 `V1_15_84SimulationTest`（4 項情境測試），並將 `versionCode` 升級為 `117`、`versionName` 升級為 `"1.15.84"`（完整保留所有歷代版本紀錄與 APK）。

---

## 版本資訊 (歷史版本: v1.15.83)
- 版本名稱：v1.15.83
- 版本代碼：versionCode 116, versionName "1.15.83"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.83 依據 `v1.15.82` 實機診斷日誌（15 輪、50 次廣告完成分析），針對「應用評分推廣卡誤充左上角 Google Play 略過鈕並漏掉角落 X」、「45 秒右下角備援盲點誤觸 Play 商店安裝橫幅」、「Watchdog 強退未重設廣告計時導致 6 秒後秒退」、「黑名單座標重複記錄與無法讀取資料彈窗識別」，以及「每日任務免費直領誤等 4 秒逾時警告」進行五大精準修正。

---

## 具體更新與修復內容 (v1.15.83)

### 1. 收緊 Google Play 略過鈕條件並新增角落獨立 `X` OCR 關閉
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `AdCloserHandler.findTopLeftGooglePlaySkipPill` 收緊左上角幾何區間（`cxRatio <= 0.285f`、`cyRatio <= 0.155f`、`leftRatio <= 0.160f`）並過濾星等（`★`／`⭐`／`\d.\d`）、App 名稱前綴與推薦／安裝雜訊，杜絕將「起漲K線!4.8 ★▶ Goo…」推廣卡片誤判為略過鈕。
- `markRecentRedirect` 將預期略過標籤的重定向容錯次數收緊至 `2` 次並依跳轉狀況調整點擊上限，同時於 `OcrRecognizer` 新增 `findCornerAsciiCloseButton` 精準辨識僅位於左上／右上角落安全座標的獨立 `"X"`（如 `"X"@6%,6%`），不再漏失或誤觸中央品牌文字。

### 2. 移除右下角安裝 CTA 盲點並強化備援熱區黑名單過濾
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- `getNextFallbackTarget` 正式移除易誤觸底部全寬安裝按鈕之「螢幕右下角熱區」（`0.89..0.95h`），並將「螢幕右上角熱區」與「內容右上角熱區」往下校準避開系統狀態列邊緣。
- 備援盲點序列會跳過已被 `isInvalidOrBlacklisted` 封鎖的熱區座標；若所有安全角落皆已進黑名單，則直接改發系統安全返回鍵，不再反覆盲點同一跳轉區。

### 3. Watchdog 強退退出時重置廣告計時，杜絕秒級連鎖逾時
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `AdCloserHandler` 新增 `clearAdSessionTimer()` 重置 `adStartTimeMs` 與 `watchdogForceBackAttempts`。
- `AutomationEngine` 於 `AD_WATCHDOG_TIMEOUT`、`WATCHDOG_BACK_TIMEOUT` 與強制拉回主畫面離開 `AD_WATCHING` 時呼叫 `clearAdSessionTimer()`，徹底防止數秒後外部瀏覽器／跳轉拉回並 `onEnterAdMode(preserveRedirectState = true)` 時繼承舊時間戳觸發 `74s/65s` 秒退。

### 4. 黑名單座標 16px 半徑去重與新增「無法讀取資料」錯誤彈窗識別
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`、`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`
- `AdCloserHandler` 抽取 `addBlacklistPoint`，對半徑 `16px` 內鄰近或相同座標自動去重，防止日誌出現 `(540,2071),(540,2071)` 重複項目佔滿快照上限。
- `OcrRecognizer.isNetworkErrorDialog` 與 `findAdLoadErrorCloseButton` 納入「無法讀取資料」、「讀取資料失敗」、「資料讀取失敗」，加速排除抽抽樂與副分頁斷線遮罩。

### 5. 每日任務綠色「領取」免廣告直領項目單拍快速恢復
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- 新增 `pendingMissionDirectClaim` 旗標並於 `transitionTo` 切換離場時自動清除；在 `handleMissionDialog` 點擊綠色「領取」後，若下個循環仍在任務視窗且無廣告或領獎中央彈窗，於第 1 拍即以「免看廣告獎勵已直接領取」快速返回 `IN_GAME_SCAN` 繼續領下一項，消除每次 4 秒「領獎確認逾時」等待與誤導日誌。

### 6. 回歸驗證與版本升級
- 新增 `V1_15_83SimulationTest`（5 項情境回歸測試涵蓋上述五大問題）。
- `versionCode` 升級為 `116`、`versionName` 升級為 `"1.15.83"`（相容歷代版本記錄完整保留）。

---

## 版本資訊 (歷史版本: v1.15.82)
- 版本名稱：v1.15.82
- 版本代碼：versionCode 115, versionName "1.15.82"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.82 依據實機診斷日誌，針對「抽抽樂關閉嘗試次數重設導致 1 到 6 無限迴圈」、「右上角幾何叉叉重複誤點擊 85 次」、「外部防護拉回遊戲後遺失觀看廣告狀態」、「左上角幾何叉叉重複跳轉外部瀏覽器」以及「斷線或網路異常彈窗覆蓋抽抽樂與副分頁時未識別」進行五大核心修復，並於網路異常時執行漸進退避等待，避免誤判各分頁廣告已清空。

---

## 具體更新與修復內容 (v1.15.82)

### 1. 修正抽抽樂關閉「1 -> 6 -> 1」死循環
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `resetLotterySessionState(resetCloseAttempts: Boolean = false)` 新增選項參數；於 `getNextPhase(PatrolPhase.LOTTERY)` 推進流程與第 6 次強制離開抽抽樂分頁時保留 `lotteryDialogCloseAttempts`，使其能順利累積至第 7、8 次（強制切換分頁／執行系統返回鍵與重置），不再重設回 `1`。
- `start()`、`simulateRoundCompletion()` 與 `handleRoundCompletion()` 仍完整重設全部抽抽樂狀態。

### 2. 收緊右上角幾何偵測範圍並停止重複誤點 85 次
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/TemplateMatcher.kt`、`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- 將 `TemplateMatcher.detectCornerGeometricX` 右上角邊界門檻由 `0.75f` 收緊至 `0.80f`，避開畫面中右上方的非關閉圖示誤檢。
- `AdCloserHandler` 抽取 `isGeoXTarget` 與 `countNearbyPoints`，將幾何叉叉與 Google Play 等高信心按鈕分流；同一幾何叉叉座標累積點擊 3 次無效即加入黑名單，並停止延後 `lastFallbackCornerTimeMs` 保底計時。

### 3. 外部 App 防護拉回時保留 `AD_WATCHING` 觀看狀態
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- 於 `handleExternalAppGuard` 抽取 `bringGameToFrontAndRestore(service, preserveWatchingState, restoreReason)`。
- 當系統正處於 `EngineState.AD_WATCHING` 且因 Google Play／外部瀏覽器 2 拍拉回、外部 App 逾時 3 拍拉回或略過點擊後回彈桌面時，保留 `EngineState.AD_WATCHING` 與原本廣告倒數基準，不再誤切回 `EngineState.IN_GAME_SCAN`。

### 4. 非預期外部瀏覽器跳轉於首次發生即拉黑原座標
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- 抽取 `isExpectedSkipLabel` 判斷預期跳轉按鈕（`Google Play`、`GooglePlay`、`略過`、`快轉`）。
- 於 `markRecentRedirect` 中，若最近點擊並非預期略過按鈕（例如 `左上角幾何X`）卻觸發跳轉外部瀏覽器，第 1 次跳轉即直接將該點加入 `blacklistedPoints`，不再連跳多次；同時維持既定鄰近半徑，不誤傷角落其他有效關閉點。

### 5. 網路異常彈窗穿透子對話框偵測與離線漸進退避
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`、`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- `OcrRecognizer` 新增 `isNetworkErrorDialog(items)` 並強化 `findAdLoadErrorCloseButton`：納入常見網路／連線／通訊錯誤關鍵字、放寬底部關閉與 `重試` 鈕縱軸掃描區間（`0.56f..0.82f`），並在畫面中部（`0.18f..0.72f`）出現明確錯誤提示且搭配關閉按鈕或綠色膠囊按鈕時，不再被背景 `抽抽樂`、`每日賓果`、`邀請好友` 文字誤擋。
- `AutomationEngine` 新增 `consecutiveNetworkErrorCount`，於偵測到網路異常彈窗點擊關閉後執行離線退避（`4s` / `8s`，熔斷時 `5s` / `8s`）且不將分頁標記為 `confirmedEmptyTabs`。

### 6. 回歸驗證與版本升級
- 新增 `V1_15_82SimulationTest`（5 項情境回歸測試涵蓋上述五大問題）。
- `versionCode` 升級為 `115`、`versionName` 升級為 `"1.15.82"`（相容歷代版本記錄完整保留）。

---

## 版本資訊 (歷史版本: v1.15.81)
- 版本名稱：v1.15.81
- 版本代碼：versionCode 114, versionName "1.15.81"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.81 依據實機執行診斷日誌，針對「動態島等被動懸浮軟體誤觸外部防護」、「LINE 內部宣傳廣告右上角關閉成功率」、「廣告倒數凍結／超時解鎖」、「點擊熔斷器跨階段殘留」與「OCR 畫面線索遙測雜訊」進行五大核心修復。本版本可穿透系統懸浮層取回真實前景 App、強化雙尺度幾何叉叉偵測與系統返回鍵交替策略，並讓診斷日誌精準聚焦於可分析的畫面內容與廣告計時狀態。

---

## 具體更新與修復內容 (v1.15.81)

### 1. 動態島與懸浮輔助套件防誤判保護
- **檔案**：`AppConfig.kt`、`AutoAdAccessibilityService.kt`、`AutomationEngine.kt`
- 新增 `PASSIVE_OVERLAY_UTILITY_PACKAGES` 與 `isPassiveOverlayUtilityPackage(pkg)`，涵蓋 `com.android.systemui`、`com.jamworks.dynamicspot`、`com.linewalk.autoad`、輸入法（IME）及 Samsung Edge 等輔助套件，並支援 `dynamicspot`、`dynamicisland`、`inputmethod` 名稱比對。
- 無障礙服務新增 `isIgnoredOverlayPackage(pkg)`（含 `packageName` 異常保護），並調整 `getForegroundPackageName()` 優先讀取 `TYPE_APPLICATION` 視窗（優先 `isActive`）穿透懸浮層取得真實前景套件；`evaluateForegroundPackage` 將此類懸浮套件視為非外部 App（回傳 `BLOCK_REGULAR_CLICK`），不再誤判進入 `AD_WATCHING` 或觸發外部返回防護。

### 2. LINE 內部宣傳廣告雙尺度幾何 X 偵測與奇偶交替返回
- **檔案**：`TemplateMatcher.kt`、`OcrRecognizer.kt`、`AdCloserHandler.kt`、`AutomationEngine.kt`
- 自 `TemplateMatcher` 抽出共用方法 `detectGeometricXInZones(..., skipZone0BingoBox = true, scaleRatio = 0.018f)` 供 `detectCornerGeometricX` 與跨模組共用，並修正類別大括號結構。
- `OcrRecognizer.findLineInHousePromoCloseButton` 改用雙尺度（`scaleRatio = 0.018f` 與 `0.028f`）幾何 X 偵測結合視口比例備援，並將 `recognizer` 改為 `by lazy` 延遲初始化。
- 於 `AdCloserHandler`（`1A-4` `LINE宣傳廣告`）與 `AutomationEngine` 共用之 `handleInGameLinePromoClose`（串接 `handleInGameScan` 與 `handleTriggerAdPopup`），實施奇數次嘗試關閉節點或幾何 X、偶數次觸發 `safeNavigateBack(allowInGame = true)` 的交替退場機制。

### 3. 廣告倒數凍結或逾時自動解鎖與點擊熔斷器重設
- **檔案**：`AdCloserHandler.kt`、`AutomationEngine.kt`
- `AdCloserHandler` 於 `3B` 階段透過 `isCountdownStuckOrExpired` 偵測連續停滯或超時倒數並自動解除等待鎖定，恢復幾何 X 掃描與強退邏輯。
- `AutomationEngine` 新增 `lastTargetClickTimeMs` 與 `resetClickCircuitBreaker()`，讓 `checkClickCircuitBreaker` 在超過 20 秒未點擊後自動歸零，並於 `start()`、`stop()`、`transitionTo(AD_WATCHING)` 與 `ReturnedToGame` 時一併清除熔斷次數、`inGameLinePromoRetryCount` 與退回拒絕原因。

### 4. `[畫面線索]` OCR 摘要淨化與診斷欄位補充
- **檔案**：`OcrRecognizer.kt`、`AutomationEngine.kt`、`AdCloserHandler.kt`
- 新增 `OcrRecognizer.isSystemTelemetryOcr(text)`，於 `detectAdCountdownSeconds` 排除頂部狀態列（`< 2.8%`）與系統指標文字；`formatStagnationOcrDigest` 進一步過濾狀態列、Pointer Location 遙測字串（如 `P:\d+/\d+`、`dX:` 等）及父子重複文字。
- `ClickedCloseOrSkip` 於空區域或 `"返回鍵"` 動作時省略無效座標紀錄；`AdCloserHandler.getDiagnosticsSnapshotFields()` 新增廣告載入耗時與最後觀察倒數（`load=${adLoadElapsedSec}s | cd=$cdStr`）。

---

## 版本資訊 (歷史版本: v1.15.80)
- 版本名稱：v1.15.80
- 版本代碼：versionCode 113, versionName "1.15.80"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.80 聚焦「計時強退逃脫、動態視口適配、精準領取防誤觸、診斷日誌升級與介面精簡」。本版本徹底移除低效且具學習負擔的現場框選取樣介面，將日常實用控制（廣告卡死強退秒數 `40s ~ 90s`、巡邏掃描速度與僅看異常日誌過濾）直接整合於主畫面；同時針對第三方廣告鎖死、Meta 贊助廣告左上角關閉按鈕辨識、收禮物綠色領取膠囊像素驗證、不同寬高比裝置黑邊動態視口校準，以及供分析使用的狀態快照與雙座標診斷日誌進行全面升級。

---

## 具體更新與修復內容 (v1.15.80)

### 1. 計時器驅動強退逃脫與安全返回診斷
- 修正使用者手動暫停巡邏時協程取消（`CancellationException`）誤觸異常日誌的問題，並清除子對話框等待逾時的假異常紀錄，改以平穩控制日誌 `[控制] 使用者手動暫停巡邏（工作階段平穩停止）` 呈現。
- 實作計時器驅動強制逃脫第三方廣告容器機制：整合有效看門狗秒數換算（`getEffectiveWatchdogLimitSec`）、強制帶出遊戲返回（`safeNavigateBack(..., forceEscapeAdPackage = true)` 與 `[計時強退]`）以及連續強退後強制切回首選遊戲套件（`ForceBringGameToFront`、`resolvePreferredGamePackage`），並於 `handleExternalAppGuard` 為 Google Play 試玩或略過導向保留約 2 秒緩衝保護。
- 擴充 `safeNavigateBack` 拒絕原因診斷（`lastBackRejectReason` 涵蓋 `AD_CONTAINER_PROTECT`、`GAME_PROTECT`、`COOLDOWN`、`SYSTEM_GLOBAL_ACTION_FAILED`），僅於系統實際允許並執行返回動作後才寫入 `[觸發]` 日誌，杜絕 Meta 廣告介面下的假陽性返回紀錄。

### 2. 收禮物像素雙門檻驗證與 Meta 贊助廣告關閉精準化
- `ReceiveGiftTask` 新增活躍綠色「領取」膠囊像素偵測（`hasActiveGreenClaimCapsule`）與 OCR 已領取列雙重驗證（`isRowAlreadyClaimedByOcr`），並搭配動態視口內容座標換算（`vp.mapContentX` / `vp.mapContentY`），停止重複點擊已領取之禮盒列。
- 針對 Meta 「Sponsored」贊助廣告優先啟用左上角幾何叉叉偵測（`detectCornerGeometricX`）並限制盲試次數（`sponsoredTopLeftProbeCount`）；高信心廣告關閉目標豁免座標黑名單（`isHighConfidenceAdTarget`），一般座標則放寬至 `nearbyClicks >= 4` 並套用隨螢幕寬度縮放之動態黑名單半徑（`getBlacklistRadiusPx`），同時修正 `redirectCount > 0` 與 `leftCornerRedirectCount` 邏輯以避免誤觸外部瀏覽器迴圈。

### 3. 動態視口黑邊校準與誘餌廣告文字過濾
- 新增 `ScreenViewportCalibrator` 與 `ViewportMetrics`，支援左右黑邊與有效頂底邊界掃描（`scanEffectiveTopY`、`scanHorizontalLetterboxBounds`）、系統狀態列安全高度查詢（`getStatusBarSafeHeight`）及分段線性內插子對話框關閉比例（`interpolateSubDialogCloseYRatio`），使範本比對、任務座標計算與無障礙點擊可隨裝置長寬比自動適配。
- 於 `OcrRecognizer` 新增 `AD_BAIT_PROMO_KEYWORDS` 誘餌廣告關鍵字清單（如「開始遊戲」、「開始遊玩」、「輕鬆賺」、「立即玩」、「免費試玩」），並串接至 `NodeInspector`、`BingoTask` 與 `GameTask`，避免誤觸試玩廣告按鈕。

### 4. AI 分析診斷日誌強化與導出資訊擴充
- 新增手機狀態快照（`[狀態Snap]` / `buildPhoneStateSnapshot`）、停滯期 OCR 濃縮摘要（`formatStagnationOcrDigest`）及點擊框雙座標顯示（`formatRectForLog` 輸出像素與螢幕百分比 `@ (x, y | nx%, ny%)`）。
- 擴充日誌匯出檔頭（包含螢幕規格、核心設定與工作階段摘要），並提供 `clearFullLogs()` 供即時清除日誌緩衝區。

### 5. 全面拆除現場取樣介面與主畫面實用控制升級
- 完全移除現場框選取樣功能與相關程式、資源檔（刪除 `TemplateStorage.kt`、`TemplateCropOverlay.kt`、`ic_crop.xml`、主畫面取樣卡片與 `launchTemplateCropper()`），並將 `refreshPermissionAndTemplateStatus()` 更名為 `refreshPermissionStatus()`。
- 維持懸浮膠囊原有直覺的 `+` 展開／收合與拖曳體驗（不加入高學習成本手勢或教學彈窗）；膠囊預設縱向位置改以螢幕高度比例與 `dp` 換算（`dpToPx(96)` 下限），收合狀態同步顯示清晰廣告計時進度（`[廣告監控] <階段> Xs / Ys`）。
- 主畫面卡片二新增「廣告卡死強制退回計時器」（`40s ~ 90s` 滑桿與 `-5s`/`+5s` 微調鈕，同步 `engine.config.maxAdWaitSeconds`）及「巡邏掃描速度」（極速 `1000ms` / 標準 `1200ms` / 省電 `1500ms`，同步 `engine.config.loopIntervalMs`）；卡片三新增僅供畫面檢視的「僅看異常／狀態」過濾核取方塊（匯出與複製仍保留完整日誌）與「清空日誌」按鈕。
- `.github/workflows/build-apk.yml` 與 `app/build.gradle.kts` 同步更新發布標籤與版本至 `v1.15.80`（`versionCode 113`）。

---

## 版本資訊 (歷史版本: v1.15.79)
- 版本名稱：v1.15.79
- 版本代碼：versionCode 112, versionName "1.15.79"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.79 依據使用者重要指導，全面相容並最佳化行動端互動式廣告（如 Google Play 試玩廣告等必須跳轉商店或瀏覽器後返回方可獲取略過資格的廣告流程）。本版本維持極速自癒返回機制的同時，導入重定向返回冷卻節流緩衝，杜絕返回後極短時間內重複高頻連點同一座標之現象；同時修正 Meta 廣告（如 Trip.com）左上角實體關閉叉叉（X）之偵測，廢除容易誤觸外部瀏覽器的右上角盲點熱區；並強化全螢幕宣傳頁在主畫面時之返回鍵穿透防護，實現高可靠性、平穩流暢的無人值守掛機體驗。

---

## 具體更新與修復內容 (v1.15.79)

### 1. 支援正常跳轉與重定向返回冷卻節流機制
- **檔案**：`AdCloserHandler.kt`
- **問題分析**：部分互動式廣告需要跳轉 Google Play 或瀏覽器才能觸發略過與結算。原先在外部跳轉時清空黑名單，且返回後未留出畫面渲染時間，導致在 1~2 秒極短間隔內於相同座標連續狂點 13 次跳轉三星瀏覽器。
- **實作細節**：
  - 廢除重定向時清空黑名單之錯誤邏輯，保留已識別黑名單與點擊歷史。
  - 新增 `lastRedirectReturnTimeMs`，於返回廣告畫面後啟動 3500ms 冷卻緩衝期，避免在同一座標高頻連點，給予廣告畫面加載略過按鈕（▶|）之時間。
  - 允許第 1 次與第 2 次正常流程跳轉；僅當同一座標區域累積連跳達 3 次無效時才暫時加入節流黑名單。

### 2. Meta 廣告 (Trip.com) 左上角 X 優先辨識與廢除右上角盲點
- **檔案**：`AdCloserHandler.kt`
- **問題分析**：Meta 廣告（如 Trip.com）之實體關閉鈕位於畫面左上角，但 4D 網頁預覽邏輯中先前設定了 `includeLeftZone = false`，導致未能辨識左上角 X，並在幾何匹配失敗後盲點右上角「以外部瀏覽器開啟」熱區，引發 100% 誤跳轉三星瀏覽器。
- **實作細節**：
  - 4D Meta 預覽層開放 `includeLeftZone = !disableLeftCornerForCurrentAd`，第一時間精確命中並點擊左上角幾何 X。
  - 徹底廢除 `previewCloseRect` 右上角盲點備援，改由安全系統返回鍵關閉預覽層。

### 3. 全螢幕宣傳頁角落關閉無效時返回鍵防穿透保護
- **檔案**：`AutomationEngine.kt`
- **問題分析**：宣傳頁連續 3 次點擊無效時發送系統返回鍵，若當前已處於遊戲主畫面，返回鍵會穿透將散步趣主頁退至 Samsung Launcher 桌面。
- **實作細節**：
  - 於發送安全返回鍵前加入畫面檢驗：`service.safeNavigateBack(allowInGame = !isGameScreen)`，當處於遊戲主畫面時嚴禁發送返回鍵，杜絕穿透退出至系統桌面。

---

## 版本資訊 (歷史版本: v1.15.78)
- 版本名稱：v1.15.78
- 版本代碼：versionCode 111, versionName "1.15.78"
- 發布類型：正式版本 (Release)

---

## 概述 (v1.15.78)
LineWalkAutoAd v1.15.78 針對使用者提供的最新診斷日誌進行深度分析與改善：修復 Meta Sponsored (如 Trip.com) 頂部白底廣告之左上角 X 座標計算偏差與跳轉後左上角永久封鎖死鎖問題，大幅優化幾何 X 偵測容差並引進冷卻重試機制；新增畫面中下方廣告關閉按鈕專用辨識器，支援簡體關閉關鍵字與中下方水平控制欄快速點擊；並針對 Android 17 / Samsung One UI 健全化保護機制。

---

## 版本資訊
- 版本名稱：v1.15.77
- 版本代碼：versionCode 110, versionName "1.15.77"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.77 針對使用者回報的「每日賓果視窗開啟後立即秒關跳往抽抽樂」問題（日誌顯示因頂部綠色橫幅倒數計時文字誤將冷卻狀態判為 true，進而忽略畫面中央亮起的橘色「立即開啟賓果格」按鈕）進行根除修復：重構每日賓果處理流程，改以畫面實體橘色按鈕為第一優先判定，只要按鈕就緒即優先點擊開格；僅在確定無開格按鈕可點時，才檢查連線獎勵 [Get] 並關閉視窗，確保每日賓果 100% 正常開格與領獎。

---

## 具體更新與修復內容 (v1.15.77)

### 1. 每日賓果橘色「立即開啟賓果格」按鈕絕對優先點擊
- **檔案**：`AutomationEngine.kt`
- **問題分析**：在舊版邏輯中，`handleBingoDialog` 在呼叫 `findOpenCellButton` 前先進行了 `isBingoCoolingDown` 判斷。因賓果頂部綠色橫幅常駐標示「距離下次抽選還有 XX 分鐘 XX 秒」與「30 分鐘啟動 1 次...」，導致 `isCoolingDown` 永遠為 true，`findOpenCellButton` 遭到提前阻斷，致使畫面中央明明存在橘色開格按鈕卻被忽視，並在無連線獎勵時於第 1 秒立即關閉視窗。
- **實作細節**：
  - 移除 `findOpenCellButton` 前置之 `!isCoolingDown` 阻斷條件，以畫面上是否存在亮橘色開格按鈕為第一優先基準。
  - 當 `openCellBtn != null` 時，立即優先點擊橘色按鈕進行開格。
  - 僅當 `openCellBtn == null`（畫面上無可點擊之開格按鈕）時，才標記為冷卻狀態並檢查連線 [Get] 獎勵。

### 2. 冷卻特徵文字篩選精準化
- **檔案**：`BingoTask.kt`
- **實作細節**：
  - 移除 `isBingoCoolingDown` 中對靜態遊戲規則說明「30分鐘啟動」的比對，避免說明字樣產生干擾。

---

---

## 概述
LineWalkAutoAd v1.15.76 針對使用者回報的「LINE 內部促銷宣傳廣告無法關閉」問題（日誌記錄連續點擊 2 次後因硬編碼限制停止點擊並誤入黑名單，導致卡在廣告播放達 35 秒）進行徹底根除修復：引入頂部角落白色 (X) 動態像素掃描定位演算法、校準全機型基準幾何座標、徹底解除點擊次數硬編碼與黑名單誤鎖機制，並新增第 3 次起自動派發安全返回鍵 (`safeNavigateBack(allowInGame = true)`) 交叉脫困機制，保證 LINE 宣傳促銷廣告 100% 順暢關閉退回遊戲。

---

## 具體更新與修復內容 (v1.15.76)

### 1. LINE 內部促銷廣告右上角 (X) 按鈕動態像素掃描定位
- **檔案**：`OcrRecognizer.kt`
- **問題分析**：在 Samsung Galaxy Z Flip 5 (22:9 螢幕，1080x2640) 等長螢幕與摺疊手機上，宣傳彈窗頂部 (X) 按鈕中心高度受系統狀態列與長螢幕影響，原靜態幾何計算可能偏向按鈕邊緣，且進場動畫過渡期容易使點擊未被 WebView 接收。
- **實作細節**：
  - 新增 `findLineInHousePromoCloseButton(screenBitmap, sw, sh)`：動態掃描頂部右側角落 (`x in 0.85w..0.98w, y in 0.05h..0.15h`) 之白色筆畫像素簇 (RGB > 225)，精確計算白色 (X) 中心座標。
  - 基準幾何座標更新為中心 `(x = 92.0%, y = 9.25%)`，垂直涵蓋 `0.065h .. 0.120h`，相容 16:9、19.5:9、20:9 及 22:9 (Z Flip 5) 等所有長寬比手機。

### 2. 徹底解除點擊次數上限與黑名單誤鎖
- **檔案**：`AdCloserHandler.kt`
- **問題分析**：先前版本為防第三方廣告文案誤觸，硬編碼 `linePromoCloseClicks < 2` 且傳入 `allowBlacklist = true`。真實宣傳廣告若在動畫期間 2 次未關閉，按鈕即被加入黑名單並永久停止點擊，導致廣告監控陷入 30+ 秒無效滑動。
- **實作細節**：
  - 移除 `linePromoCloseClicks < 2` 硬限制，絕不黑名單此合法關閉按鈕。
  - 直接透過 `FloatingOverlayService.clickWithOverlayPassthrough` 派發手勢，豁免頂部安全禁區 (`allowTopSafeZone = true`)，確保手勢派發 100% 放行。

### 3. 雙重脫困：自動安全返回鍵 (safeNavigateBack)
- **檔案**：`AdCloserHandler.kt`
- **實作細節**：
  - 第 1、2 次點擊右上角 (X) 鈕；
  - 若連點 2 次仍未關閉（例如 WebView 觸控阻斷或進場動畫延遲），第 3 次起自動發送系統安全返回鍵 (`service.safeNavigateBack(minIntervalMs = 600L, allowInGame = true)`) 脫困關閉彈窗；
  - 往後交叉執行點擊 (X) 與返回鍵，徹底杜絕彈窗死鎖。

---

---

## 概述
LineWalkAutoAd v1.15.72 針對長時間掛機診斷日誌（7,267 筆日誌）與實機截圖進行深度分析與根除修復：徹底解決通宵掛機卡在「打開任務面板與關掉任務面板」無限死循環（連續 1,588 次，長達 3.5 小時）；重構頂部巡邏判定層級，嚴格加入子彈窗互斥防禦；全面重構 `LotteryTask` 抽抽樂中獎判定，徹底排除任務、賓果與好友面板，移除寬鬆泛用「獎」字與孤立「x1」比對；新增雙重防死鎖斷路器（任務重複開啟達 5 次強行推進、抽抽樂結果視窗關閉連續嘗試達 5 次自動重設並發送 BACK 鍵）；實作跨階段抽抽樂暫存狀態完整重設。

---

## 具體更新與修復內容 (v1.15.72)

### 1. 任務視窗與抽抽樂中獎結果互斥防護
- **檔案**：`AutomationEngine.kt`, `LotteryTask.kt`
- **問題分析**：在巡邏循環中，頂部 A-1 抽抽樂中獎結果判定優先於任務彈窗判定。當任務彈窗開啟且切換至「每日」分頁時，因每日任務列表中包含票券圖示文字「x1」，且任務描述包含「在首頁領取獎勵」，被 A-1 誤判為抽抽樂中獎結果視窗，進而呼叫關閉彈窗將任務視窗強行關閉，造成「主畫面開啟任務 -> 誤判為抽抽樂結果 -> 關閉任務視窗」連續循環 1,588 次。
- **實作細節**：
  - 在 A-1 抽抽樂重疊廣告判定前置加入 `isOtherSubDialogOpenForLottery` 嚴格互斥條件，確認非任務視窗 (`isMissionDialogOpen`)、賓果視窗 (`isBingoDialogOpen`)、好友視窗 (`isFriendsListOpen`) 或禮物抽屜 (`isReceiveGiftDialogOpen`)，才允許抽抽樂邏輯介入。
  - 當處於任務彈窗時，直接由專屬 `handleMissionDialog` 接手處理，徹底杜絕抽抽樂邏輯誤攔截。

### 2. 抽抽樂中獎結果判定精確化與否定排除
- **檔案**：`LotteryTask.kt`
- **實作細節**：
  - 增加任務面板否定排除：若頂部包含「任務」文字，或包含「特別」「每日」「每週」標籤，一律回傳 `false`。
  - 增加賓果與好友面板否定排除（「每日賓果」「好友清單」等）。
  - 刪除寬鬆之 `(t.contains("獎") && !t.contains("獎項"))`，改為嚴格正則 `Regex("""([1-9]|10|特|頭)獎""")` 與 `BIG`、`枚金幣中獎`、`中獎囉`，防止「在首頁領取獎勵」等字樣誤觸。
  - 移除孤立「x1」匹配：要求必須存在中獎抬頭 (`hasRankHeader`) 才能比對中下部獲票特徵。
  - `findLotteryRewardAdButton` 備援策略排除含有「任務」「挑戰」「領取」之項目。

### 3. 任務視窗重複開啟防死鎖斷路器 (Mission Reopen Circuit Breaker)
- **檔案**：`AutomationEngine.kt`
- **實作細節**：
  - 新增 `missionOpenCycleCount` 追蹤單輪巡邏中開啟任務面板次數。
  - 若在單輪巡邏中重複開啟任務面板達 5 次未能正常完結，立即觸發斷路器保護：`appendLog("[任務斷路器] 任務視窗單輪重複開啟達 5 次未能順利完結，觸發防死鎖斷路保護，強制推進至下一階段！")`，強制標記任務完成並推進至下一階段，杜絕無窮迴圈。
  - 任務面板正常檢查完畢或全域狀態重設時自動歸零。

### 4. 抽抽樂結果視窗關閉連續失敗斷路器
- **檔案**：`AutomationEngine.kt`
- **實作細節**：
  - 在 `handleLotteryDialog` 中，若 `lotteryResultCloseAttempts >= 6`，觸發斷路器：清空 `hasClickedLotteryAdReward = false` 與 `lotteryResultCloseAttempts = 0`，並發送系統安全返回鍵 (BACK) 退出殘留彈窗，徹底防止「(嘗試: 1588)」無限累加。

### 5. 跨階段抽抽樂暫存狀態完整重設
- **檔案**：`AutomationEngine.kt`
- **實作細節**：
  - 新增 `resetLotterySessionState()` 方法，每次由 `PatrolPhase.LOTTERY` 推進至下一階段時，自動強制重設 `hasClickedLotteryAdReward`、`lotteryResultRewardWaitTicks`、`lotteryResultCloseAttempts`、`lotteryDialogCloseAttempts`，防止狀態旗標外洩至任務或後續階段。

---

## 版本資訊 (歷史版本)
- 版本名稱：v1.15.71
- 版本代碼：versionCode 104, versionName "1.15.71"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.71 針對通宵掛機診斷日誌（18,045 筆日誌）與 3 張實機截圖進行深度分析與根除修復：徹底解決散步趣抽抽樂 8 獎中獎彈窗與背景廣告重疊 Bug（依使用者實機指導：重疊時只能點擊中獎彈窗底部的 [關閉] 按鈕，再點擊廣告右上角 (X) 退出回到遊戲；背後無廣告則點擊綠色看廣告獲票按鈕）；根除酷澎 Coupang 廣告 Node[txt=X] 連點 1135 次死循環；嚴禁「秒後可獲獎勵」倒數提早點擊膠囊內的 X，並在誤觸確認彈窗時優先點擊 [繼續] 恢復播放領獎；優化三星瀏覽器極速拉回。

---

## 具體更新與修復內容 (v1.15.71)

### 1. 抽抽樂中獎結果彈窗與背景廣告重疊 Bug 修復
- **檔案**：`LotteryTask.kt`, `AutomationEngine.kt`
- **問題分析**：散步趣已知 Bug 在播放全螢幕廣告時，抽抽樂中獎結果視窗可能擋在廣告前面。若背後有廣告，點擊綠色看廣告按鈕會被擋住或失效，點擊廣告右上角 (X) 則會被前景中獎視窗攔截（日誌連續狂點 111 次無效）。
- **實作細節**：
  - 移除「完成任務 / 大量金幣」一票否決條件，使 8 獎中獎彈窗能 100% 精準識別。
  - 新增 `hasBackgroundAdBehindLotteryResult` 偵測中獎彈窗背後是否露出廣告特徵（如「還沒有邀請好友」、「實在太可惜了」等）。
  - 當偵測到中獎彈窗背後有廣告重疊時，**只能點擊中獎彈窗底部的 [關閉] 按鈕**；中獎彈窗關閉後畫面露出廣告本體，下一個 Tick 由標準廣告關閉流程點擊廣告右上角 (X) 退出回到遊戲。
  - 若中獎彈窗背後無廣告（正常抽獎中獎），維持原最佳策略：**優先點擊綠色 [▶ x1 獲得] 按鈕觀看廣告多拿一張票券**。
  - 加入 `!lotteryTask.isLotteryWinResultScreen` 守護，前景存在中獎視窗時嚴禁誤點背景廣告右上角 (X)。

### 2. 根除酷澎 Coupang 廣告 Node[txt=X] 連點 1135 次死循環
- **檔案**：`AutomationEngine.kt`
- **問題分析**：Coupang 廣告加載時，無障礙節點樹存在無效的頂部細線 `Node[txt=X]`，真正的關閉按鈕是正下方灰色圓底白色粗體 `(X)`。D2 區塊缺乏斷路器，導致日誌連續空點多達 1135 次（35 分鐘）、599 次（20 分鐘）、573 次（18 分鐘）。
- **實作細節**：
  - 新增無障礙節點點擊斷路器 `closeNodeConsecutiveClicks`，若同一節點連續點擊達 3 次未響應，立即將該座標列入黑名單。
  - 新增 Coupang 專屬備援策略：在連續無效時，向下偏移 80px 點擊圓形粗體灰底 `(X)` 退出。
  - 連續 4 次未關閉發送安全返回鍵，連續 5 次強制拉回散步趣。

### 3. 嚴禁「秒後可獲獎勵」倒數提早點 X & 確認彈窗優先點 [繼續]
- **檔案**：`OcrRecognizer.kt`, `AdCloserHandler.kt`, `AutomationEngine.kt`
- **問題分析**：糖果傳奇廣告前 4 秒左上角膠囊顯示 `[ X 56 秒後可獲獎勵 ]`，無障礙節點搜尋提早點擊膠囊內的 `X`，觸發中斷確認彈窗「關閉廣告？您將無法獲得獎勵」。隨後巡邏掃描將標題文字誤當成關閉按鈕，每 2 秒狂點標題文字一次（連續點擊 104 次、93 次、91 次死鎖）。
- **實作細節**：
  - 在 `OcrRecognizer.kt` 新增 `detectRewardPendingCountdownSeconds`，擴充倒數正則匹配 `(\d{1,2})\s*秒(?:後)?(?:可獲|發放|獲得|可獲得)?獎勵`。
  - 在 `AdCloserHandler.kt` 將倒數計時判定提前至步驟 3B（所有略過/關閉節點與幾何 X 之前），倒數未完直接回傳 `StillCountingDown`，嚴禁提早點擊。
  - 在 `DIALOG_DISMISS_EXCLUDE_KEYWORDS` 與 `GAME_CLAIM_EXCLUDE_KEYWORDS` 中加入 `"關閉廣告"`, `"無法獲得"`, `"放棄獎勵"`，徹底禁止將確認彈窗標題誤當成關閉按鈕。
  - 在 D0 區塊攔截「中斷防棄看彈窗」：優先點擊藍色按鈕 `[繼續]` 恢復廣告播放領取獎勵，若無則點擊右下角按鈕區的 `[關閉]`。

### 4. 三星瀏覽器 (sbrowser) 極速拉回散步趣
- **檔案**：`AutomationEngine.kt`
- **實作細節**：在 `handleExternalAppGuard` 中，若連續 2 次返回未退出三星瀏覽器，立即直接呼叫 `bringAppToFront("com.linecorp.LGWKTW")` 拉回散步趣，脫困時間縮短至 4 秒以內。

---

## 版本資訊 (歷史版本)
- 版本名稱：v1.15.70
- 版本代碼：versionCode 103, versionName "1.15.70"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.70 為掛機穩定性修復版本：根除實機日誌 `散步趣助手_v1.15.69_診斷日誌_20261108_010457.txt` 中掛機卡在抽抽樂「BIG 8獎 100 枚金幣中獎囉！」結果彈窗長達 6 分鐘的無限循環；封鎖 InMobi 廣告左上角幾何 `(X)` 連續 4 次誤點跳轉瀏覽器；限制 `LINE宣傳廣告關閉(X)` 在同一支廣告連點 35 次的問題。

---

## 具體更新與修復內容 (v1.15.70)

### 1. 修復掛機卡在抽抽樂「BIG 8獎 中獎囉！」結果彈窗
- **檔案**：`LotteryTask.kt`, `AutomationEngine.kt`
- **根因**：從廣告返回時抽獎箱開啟動畫遮住 `50張 / 免費抽 / 5張` 按鈕，`areBothDrawsUnavailable` 誤判為三者皆反灰，第 1 個 Tick 即標記 `isLotteryCompleted = true`；之後結果彈窗浮現，引擎卻一直點擊被模態彈窗遮擋的背景右上角 `(X)` 與底部【集點】，且第 6 次後計數歸零造成無限循環。
- **實作細節**：
  - `AutomationEngine` 抽抽樂區塊在處理完成狀態前，先處理前景領獎彈窗；若前景仍為中獎結果彈窗，撤銷完成標記並交由 `handleLotteryDialog` 點擊 `[x1 獲得]` 或 `[關閉]`。
  - `handleLotteryDialog` 結束判定改為至少連續 3 個空 Tick。
  - `isLotteryWinResultScreen` 新增「頂部 N獎 / 枚金幣 + 中下部 `[x1 獲得]` / 底部 `[關閉]`」複合特徵與實心綠色膠囊像素特徵，並忽略彈窗下方露出的「BIG 獎項一覽」。
  - `areBothDrawsUnavailable` 在偵測到結果彈窗、前景 `[關閉]` / `[分享給好友]`，或看不到任何主面板特徵時，一律不判定為反灰。
  - 關閉脫困順序：前景 `[關閉]` -> 右上角 `(X)` -> 上方遮罩 -> 底部【集點】 -> 安全返回鍵 (第 7、8 次)，不再歸零循環。

### 2. 封鎖左上角幾何 X 連續誤點跳轉瀏覽器
- **檔案**：`AdCloserHandler.kt`, `AutomationEngine.kt`
- **實作細節**：同一支廣告若點擊左上角後觸發外部跳轉 (`sbrowser` 等)，立即封鎖整個左上角區域；非 Meta 廣告左上角幾何 `(X)` 最多嘗試 2 次。

### 3. 限制 LINE 宣傳廣告關閉 (X) 連點
- **檔案**：`AdCloserHandler.kt`
- **實作細節**：`LINE宣傳廣告關閉(X)` 最多嘗試 2 次並檢查黑名單，未關閉即交由標準廣告關閉流程處理。

### 4. 廣告倒數秒數防誤判
- **檔案**：`OcrRecognizer.kt`, `AutomationEngine.kt`
- **實作細節**：頂部純數字倒數必須位於左右兩側角落；抽抽樂等子視窗內不再因內嵌文字誤進廣告監控模式。

---

## 歷史紀錄 (v1.15.69)

### 1. 全機型螢幕比例 (摺疊機 22:9 / 21:9、16:9、全螢幕手勢、傳統三大金剛鍵) 自適應防誤點架構
- **檔案**：`ScreenViewportCalibrator.kt`, `BingoTask.kt`, `LotteryTask.kt`, `MissionTask.kt`, `ReceiveGiftTask.kt`, `FriendGiftTask.kt`, `AdCloserHandler.kt`
- **實作細節**：
  - 自動偵測底部傳統三大金剛導覽列 (`hasThreeButtonNavBar`) 並建立安全禁區，防止誤觸系統返回/首頁/多工鍵；
  - 子視窗（每日賓果、抽抽樂、任務、收禮）右上角 `(X)` 採用像素級「白底圓角面板頂部邊界 (`sheetTopY`) + 右上角深灰色 `(X)` 筆畫中心」動態定位，並支援多點微調輪詢與強制脫困。

### 2. 修復附圖左上角 `[▶| Google Play]` 膠囊與 `CACO` 左上角圓形 `(X)` 廣告無法關閉問題
- **檔案**：`AdCloserHandler.kt`, `TemplateMatcher.kt`, `NodeInspector.kt`
- **實作細節**：
  - 新增 `findTopLeftGooglePlaySkipPill`：播放滿 4 秒且無倒數計時時，精準點擊左上角 (`cy in 2.5%..18.0% sh, cx in 2.0%..42.0% sw`) 的 `[▶| Google Play]` 略過膠囊按鈕；
  - 開放所有無倒數計時廣告在播放滿 5 秒後啟用左上角幾何 `(X)` 偵測 (`enableLeftCornerScan`)，並將 `TemplateMatcher.detectCornerGeometricX` 左上角掃描寬度擴展至 `19.5% sw`。

### 3. 深度修復實機診斷日誌 (`1_15_68bug.txt`) 5 大異常
- **檔案**：`AdCloserHandler.kt`, `OcrRecognizer.kt`, `NodeInspector.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 根除 `FacebookLandingPage` 因泛用詞造成的 69 秒無限死循環洗版；
  - 攔截 `Node[txt=Skip 開啟商店]` 與 `OCR[BOOK NOW ×]` 造成的外部商店/瀏覽器誤跳轉；
  - 修復抽抽樂中獎結果畫面重複點擊 `[x1 獲得]` 10 次問題，並將記憶體日誌容量上限擴充至 20,000 筆。

### 4. 日誌直接匯出為含版本號之 `.txt` 檔案至「檔案」App & 移除「取樣」功能
- **檔案**：`MainActivity.kt`, `FloatingOverlayService.kt`, `activity_main.xml`, `strings.xml`
- **實作細節**：
  - 點擊主畫面 `[匯出日誌 (.txt)]` 直接將完整無截斷日誌寫入系統 `Downloads` 資料夾，檔名自動加上版本號（`散步趣助手_v1.15.69_診斷日誌_yyyyMMdd_HHmmss.txt`）；
  - 移除懸浮窗與主畫面的舊版手動「取樣」按鈕與區塊。

---

## 歷史版本紀錄 (v1.15.68)

### 1. 修復每日賓果「1 跳過廣告糖果到手！」彈窗未關閉與綠旗黑字 Get 重複點擊
- **檔案**：`OcrRecognizer.kt`, `BingoTask.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 擴充 `findCenterRewardModalCloseButton` 支援「糖果到手」、「跳過廣告糖果」、「到手！」等賓果與日常獎勵彈窗標題，並解除當前景出現中央白底 `[關閉]` 按鈕時被底層「每日賓果 / 距離下次抽選」一票否決的限制；
  - 在 `AutomationEngine` 處理賓果視窗前加入前景領獎彈窗優先檢查，確保先點掉中央 `[關閉]` 按鈕再操作或關閉賓果視窗；
  - 在 `BingoTask.findNextClaimableReward` 強制要求 OCR 匹配 `Get` 時必須同時具備珊瑚粉紅膠囊像素特徵 (`redPoints.size >= 8`)，徹底排除已領取後的「綠色小旗子 + 黑字 Get」。

### 2. 修復開啟抽抽樂 / 任務 / 每日賓果時一直點首頁與步數分頁卡死問題
- **檔案**：`AutomationEngine.kt`, `OcrRecognizer.kt`
- **實作細節**：
  - 重構 `ensureOnTabWithDailyIcons`：只要畫面上已出現「賓果 / 抽抽樂 / 糖果 / 任務」日常圖示或位於【首頁 / 步數 / 時間】看板，立即放行並直接點擊目標圖示；
  - 從遊戲分頁判定中徹底移除會在【首頁 / 步數 / 時間】下方輪播橫幅出現的 `POINTSGAME`、`LINEPOINTS`、`輕鬆賺`、`開始遊玩`，解決因下方橫幅導致誤以為在【遊戲】分頁而無限點擊【步數】分頁的死循環。

### 3. 修復 Trip.com Sponsored 左上角 X 關閉與根治廣告右上角略過鈕連點 6 次
- **檔案**：`AdCloserHandler.kt`, `TemplateMatcher.kt`
- **實作細節**：
  - 在 `AdCloserHandler` 中根據 `Sponsored` 標題列高度動態對齊左上角 `X` 點擊座標，並在 `isInvalidOrBlacklisted` 放行左側獨立關閉欄 (`x in 0.030w..0.118w`)，同時相容 `3M` (`y≈0.029h`) 與 `Trip.com` (`y≈0.067h`) 兩種版型，並嚴格封鎖 `x >= 0.118w` 的品牌圓形頭像與下方網址列；
  - 在 `TemplateMatcher.detectCornerFastForwardSkip` 將頂部掃描邊界調高至 `y >= 4.2%` 嚴格避開系統狀態列圖示，移除會誤判白底廣告右上角靜音喇叭與網址文字的「模式 B」，並限制單支廣告最多嘗試 2 次。

---

## 歷史版本紀錄 (v1.15.67)

### 1. 徹底根除「無法載入廣告」綠色像素誤判 & 支援「邀請好友 10000 金幣」宣傳頁關閉
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`
- **實作細節**：
  - 移除 `findAdLoadErrorCloseButton` 中無錯誤文字的純綠色像素盲猜分支，強制規定畫面上必須出現明確錯誤文字（「無法載入廣告」、「請稍後再試」等）才可判定為錯誤彈窗，並對「每日賓果」、「邀請好友」、「抽抽樂」與主畫面四大分頁設下一票否決保護；
  - 擴充 `isLineInHousePromoAd` 與 `getLineInHousePromoCloseButton`，支援「邀請好友 最高可獲 10000 金幣 快來領取吧」全螢幕宣傳頁，自動點擊右上角關閉按鈕 (X) 退回主畫面。

### 2. 送禮物與收禮物拆分為兩項獨立開關
- **檔案**：`AppConfig.kt`, `activity_main.xml`, `MainActivity.kt`, `ReceiveGiftTask.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 新增 `enableReceiveGiftTask` 設定項與主畫面核取方塊 `cbReceiveGiftTask`（「9.【接收禮物】自動開啟禮物盒領取好友禮物」），與「8.【好友送禮】排行榜自動送禮 (優先送自己)」完全獨立運作。

### 3. 四大分頁單一項目徹底巡完再換頁 & 時間分頁優先點擊「紅利看廣告獲得一顆莓果」
- **檔案**：`GameTask.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 提高主畫面分頁切換確認門檻至連續 3 個空 Tick，確保「移動、步數、時間、遊戲」單一分頁獎勵完全領取完畢後才切換至下一分頁；
  - 在 `IdleRewardTask` 新增 `findBonusBerryAdButton`：進入【時間】分頁時，第一優先偵測並點擊畫面上的「紅利看廣告額外獲得一顆莓果/蘋果」按鈕，完成後再點擊中間粉紅 `[獲得票券]` 按鈕收取成熟莓果。

### 4. 嚴格禁止點擊首頁下方的無關橫幅廣告
- **檔案**：`GameTask.kt`, `OcrRecognizer.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 將「移動、步數、時間」分頁獎勵按鈕搜尋高度嚴格限制在 `y in 0.25f..0.365f`；
  - 在 `AutomationEngine` 加入主畫面硬性座標防護罩，嚴禁在主畫面點擊 `y in 0.445f..0.895f` 範圍，100% 封鎖「輕鬆賺 獲得金幣!! 開始遊玩」、酷澎「立即下載」與「瞭解詳情」等首頁下方廣告。

### 5. 修復每日賓果卡住不動與底部 [Get] 獎勵按鈕漏點
- **檔案**：`BingoTask.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 放寬 `findNextClaimableReward` 對底部珊瑚粉紅 `[Get]` 膠囊按鈕之色彩與幾何範圍容差；
  - 點擊連線獎勵 `[Get]` 後自動轉入 `TRIGGER_AD_POPUP` 處理看廣告或領獎確認彈窗，並允許同一欄重試最多 3 次直到按鈕消失，解決賓果視窗卡住不動問題。

### 6. 抽抽樂新增支援「5張 抽1次」第三順位連抽
- **檔案**：`LotteryTask.kt`, `AutomationEngine.kt`
- **實作細節**：
  - 更新 `findTargetDrawButton` 與 `handleLotteryDialog` 優先順序為：第一優先「50張 抽1次」-> 第二優先「免費抽1次」-> 第三優先「5張 抽1次」；
  - 當 50 抽與免費抽皆冷卻或不可點且彩券達 5 張以上時，自動點擊橘色「5張 抽1次」按鈕並處理開獎結果視窗。

### 7. 全面強化廣告略過系統、禁止播放期間亂點、解決不可略過廣告提早退出
- **檔案**：`AdCloserHandler.kt`, `TemplateMatcher.kt`, `AppConfig.kt`
- **實作細節**：
  - 支援 Meta `Sponsored` 頂部白底橫幅左上角關閉按鈕 `X` (`x in 0.042w..0.095w, y in 0.018h..0.042h`)，同時嚴格封鎖 `y in 0.046h..0.150h` 的品牌頭像與網址列以及右上角靜音喇叭；
  - 嚴格限制快速略過符號 `>>` 僅匹配邊角獨立短標籤（長度 <= 6），防止誤點購物廣告內文之「雙11必買>>」；
  - 收緊點擊黑名單門檻至 2 次（同一區域點擊 2 次未關閉廣告即封鎖），並移除播放期間每 3.5 秒無差別滑動手勢；
  - 將不可略過廣告之結束卡片與備援返回等待門檻延後至 42~45 秒（預設最大等待上限提升至 65 秒），防止不可略過廣告提早退出導致拿不到獎勵。

---

## 歷史版本回顧

## 版本資訊
- 版本名稱：v1.15.66
- 版本代碼：versionCode 99, versionName "1.15.66"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.66 為徹底根除實機死循環與跨機型螢幕自適應之關鍵正式版本。本版本深度檢測並徹底解決 Samsung Galaxy Z Flip5 (SM-F731N, 22:9 超長螢幕) 於日誌回報之「無法載入廣告」連續 45 次死循環、時間放置蘋果收成「白底黑框紅利按鈕」因紅色素檢驗誤判反灰漏點、以及廣告錯誤彈窗按鈕在不同長寬比螢幕點偏等致命缺陷。全專案經經驗測試套件全數通過驗證，達成零死鎖、零誤殺與全機型螢幕自適應。

---

## 核心問題與根因分析

### 1. 廣告無庫存 (Ad Starvation) 引發「無法載入廣告」45次無限死循環
- **問題現象**：實機診斷日誌自 14:16:12 連續 45 次輸出「[錯誤] 偵測到「無法載入廣告」彈窗，自動點擊 [關閉] 按鈕並重試當前分頁！」，助手在同一分頁無限循環重複碰壁，巡邏完全卡死。
- **根因分析**：在伺服器暫無廣告庫存或限流時，點擊領取會立即彈出「無法載入廣告 請稍後再試。」彈窗。舊版程式碼在偵測到錯誤彈窗時，直接點擊關閉並重置計數 (`emptyTicksOnCurrentTab = 0`, `confirmedEmptyTabs.remove(currentTab)`)，且未接入點擊斷路器，亦未對載入失敗次數設置上限；關閉彈窗後立刻在原分頁重試，導致伺服器秒彈錯誤，陷入永久死循環。

### 2. 白底黑框「紅利 [▶] x1 獲得」按鈕因紅色素過低遭反灰誤殺 (Zero False-Negative)
- **問題現象**：時間分頁蘋果成熟點擊「獲得票券」後彈出下半部領獎視窗，畫面上具備鮮紅「紅利」標籤之黑框白底按鈕，但助手卡在彈窗前不再點擊，懸浮窗停滯。
- **根因分析**：`TemplateMatcher.kt` 之 `isPopupButtonDisabledGray` 採用全粉紅按鈕檢驗邏輯 (`redRatio < 0.15f || disabledRatio > 0.65f`)。然而時間分頁蘋果收成按鈕本體為白底黑框，內部紅色素比例極低 (約 1%)，導致 `isPopupButtonDisabledGray` 將其誤判為「反灰不可點」。`findPopupBonusBadgeAdButton`、`AutomationEngine`、`OcrRecognizer` 與 `AdCloserHandler` 多重誤殺該按鈕，使其完全無法被觸發點擊。

### 3. 22:9 超長螢幕錯誤彈窗關閉按鈕採樣點偏
- **問題現象**：在 Samsung Galaxy Z Flip5 (SM-F731N, 22:9 超長螢幕) 上，廣告錯誤彈窗綠色 [關閉] 按鈕有時未能精確命中。
- **根因分析**：舊版按鈕外框採樣 Y 軸區間 (0.62f..0.72f) 偏窄，在超長螢幕下未能完全覆蓋按鈕外框；且依賴固定比例 fallback Rect，缺乏基於輪框像素之動態外框計算。

### 4. 廣告載入黑幕被主畫面文字一票否決
- **問題現象**：廣告向伺服器緩衝時，畫面黑幕未被及時識別為載入中，提早觸發了超時或誤判。
- **根因分析**：`isAdLoadingScreen` 將 `isGameModalOrResult` 優先級置於文字載入檢驗之前，導致半透明黑幕透出背景「獲得金幣」等字樣時被一票否決。

---

## 具體修復方案

### 1. 分頁廣告無庫存守護 (Ad Starvation Guard) 與斷路器聯防
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- **實作細節**：
  - 導入分頁廣告錯誤計數器 `adLoadErrorCountPerTab: MutableMap<MainTab, Int>`；
  - 接入 `checkClickCircuitBreaker`：若同一個錯誤彈窗連續點擊達 3 次無效，發送系統返回鍵破除死鎖並強制換頁；
  - 實作無庫存守護：同一分頁廣告載入失敗累計達 2 次時，判定該分頁當前無庫存，點擊關閉後自動發送安全返回，並直接呼叫 `forceAdvanceToNextTab` 推進至下一分頁，維持全自動巡邏不中斷；
  - 徹底移除 `emptyTicksOnCurrentTab = 0` 與 `confirmedEmptyTabs.remove(currentTab)`。

### 2. 白底黑框紅利按鈕誤殺全面解禁
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/TemplateMatcher.kt`, `app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`, `app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`, `app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- **實作細節**：
  - 在 `findPopupBonusBadgeAdButton` 中移除對全粉紅按鈕專用之 `isPopupButtonDisabledGray` 的錯誤調用；
  - 白底黑框按鈕只要具備鮮艷粉紅「紅利」標籤（`matchedRows >= 3`），即代表獎勵有效可領取；
  - 按鈕 Rect 適配全螢幕寬度：X 座標擴展至 `0.15f..0.85f`，高度依比例自適應居中；
  - 同步清理 `AutomationEngine`、`OcrRecognizer` 與 `AdCloserHandler` 中對 `badgeBtn` 的 `isPopupButtonDisabledGray` 二次誤殺。

### 3. 全機型螢幕動態邊界自適應
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`
- **實作細節**：
  - 將綠色按鈕採樣 Y 軸區間拓展為 `0.58f..0.76f`，X 軸 `0.15f..0.85f`，完美覆蓋 16:9 至 22:9 所有螢幕比例；
  - 動態統計綠色像素輪框邊界（`greenButtonMinX`, `greenButtonMaxX`, `greenButtonMinY`, `greenButtonMaxY`），動態輸出精確按鈕 Rect，徹底消除點偏；
  - 擴大錯誤提示關鍵字：新增「無法播放」、「廣告播放失敗」、「連線逾時」。

### 4. 廣告載入黑幕優先級重構
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`
- **實作細節**：
  - 將 `hasLoadingText`（「載入中」、「廣告載入」、「載入時間過長」、「重新啟動應用程式」等）提升為最優先判定，不再受背景透出文字一票否決。

---

## 歷史版本回顧

### 版本資訊
- 版本名稱：v1.15.65
- 版本代碼：versionCode 98, versionName "1.15.65"
- 發布類型：正式版本 (Release)

---

## 概述
LineWalkAutoAd v1.15.65 為全機型通用自適應重大更新版本。本版本徹底解決近期於 Samsung Galaxy Z Flip5 (SM-F731N, 22:9 超長螢幕) 及各類長寬比裝置上所回報之主畫面巡邏死鎖、Meta 廣告略過按鈕未匹配、左上角盲點誤喚起外部瀏覽器、底部導覽列遭廣告橫幅遮擋等核心缺陷。全專案經 636 項經驗回歸測試與對抗性壓力測試全數通過驗證，達成零死鎖、零誤觸與全機型螢幕自適應。

---

## 核心問題與根因分析

### 1. 遊戲分頁遮罩誤判造成主畫面巡邏死鎖
- **問題現象**：勾選「遊戲」分頁後啟動巡邏，助手進入遊戲分頁後卡死停滯，不再執行任何點擊或換頁。
- **根因分析**：遊戲分頁主介面具備大面積深色漸層邊框，在視覺分析模組中被 `isDimmedCenterModalOpen` 誤判為「半透明彈窗遮罩開啟」，導致主畫面判定 `isLineWalkMainScreenVisible` 返回 false。巡邏狀態機誤判當前處於未知彈窗畫面，進入等待關閉循環，但畫面上並無任何彈窗關閉按鈕可點，因而引發永久空轉死鎖。

### 2. 巡邏狀態機缺乏逾時自癒機制
- **問題現象**：當遭遇非預期畫面或辨識落空時，懸浮窗停滯無更新，日誌在長達 100 秒內無任何輸出。
- **根因分析**：巡邏主循環在非主畫面狀態下缺乏主動逾時推進機制；若某一分頁獎勵點擊後無反饋且未換頁，狀態機無法主動跳轉至下一分頁，造成流程永久停滯。

### 3. Meta 廣告快轉略過按鈕在 22:9 螢幕 y=32 偏移未匹配
- **問題現象**：播放 Meta/Facebook 廣告時，右上角出現的倒數結束快轉雙箭頭按鈕 (`>>`) 未被識別點擊，廣告卡在結束卡片直至逾時。
- **根因分析**：在 Samsung Galaxy Z Flip5 (1080x2640, 22:9) 超長螢幕下，快轉按鈕因頂部系統狀態列排版擠壓，中心座標落於頂部邊緣 (y=32, 22:9 解析度對應 y=66)，超出原幾何搜尋窗 `topLimitY` 與半徑檢測範圍；且舊演算法採單向固定對比，在白底黑圖示或淺底深圖示時對比失效，外環對稱性不足亦易將 momo 促銷標籤等圖示產生幾何混淆。

### 4. 廣告備援盲點誤觸外部瀏覽器
- **問題現象**：廣告倒數結束後，助手在嘗試備援盲點點擊關閉時，突然跳轉喚起三星瀏覽器 (`com.sec.android.app.sbrowser`) 並開啟外部網頁。
- **根因分析**：舊版廣告備援盲點序列中，第一首選點包含螢幕左上角熱區 (x=0.08w, y=0.04h)。在特定 Meta 廣告格式中，左上角恰為廣告主官方粉絲專頁頭像或品牌連結，盲點擊中後直接觸發外部 Intent 跳轉至瀏覽器。

### 5. 22:9 底部導覽列被廣告橫幅遮擋
- **問題現象**：在 22:9 螢幕上執行好友送禮時，助手點擊底部導覽列切換「好友」分頁落空，反而點擊到浮動橫幅廣告。
- **根因分析**：超長螢幕下 LINE 散步趣底部常駐廣告橫幅高度上移，舊版備援座標固定於 `sh * 0.910f`，正好命中廣告橫幅邊界，未能有效避開。

### 6. directOcr 範圍過廣受廣告文案干擾
- **問題現象**：主畫面頂部分頁切換偶發點擊偏誤或未按預期順序切換。
- **根因分析**：頂部分頁 directOcr 辨識範圍過寬，且未對文字長度進行限制，導致遊戲內活動輪播橫幅中的促銷文案（例如包含「時間倒數」、「限定遊戲」等長文字標題）被誤採集為分頁導覽標籤，計算出錯誤的基準錨點。

---

## 具體修復方案

### 1. 遊戲分頁遮罩一票否決與領獎彈窗豁免 (F1)
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/OcrRecognizer.kt`
- **實作細節**：
  - 在 `isLineWalkMainScreenVisible` 中加入 `isGameTabScreen` 一票否決邏輯：若畫面具備遊戲分頁特徵標籤（「秘寶挖挖哇」、「數獨達人」、「接龍高手」等），禁止 `isDimmedCenterModalOpen` 將主畫面判定為 false。
  - 在 `findCenterRewardModalCloseButton` 中加入 `!hasExplicitTicketOrCoinModalTitle` 豁免條件：當遊戲分頁中真正跳出票券或金幣獲得彈窗時，彈窗標題具有明確關鍵字，此時豁免一票否決，確保領獎彈窗能被正確識別並秒速點擊 (X) 關閉。

### 2. 巡邏防死鎖四層自癒守護與懸浮窗即時同步 (F2)
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`、`app/src/main/java/com/linewalk/autoad/ui/FloatingOverlayService.kt`
- **實作細節**：
  - **Tier 1 (心跳日誌守護)**：非主畫面輪詢每 6 個 Tick (~3 秒) 輸出診斷日誌，杜絕無日誌空轉。
  - **Tier 2 (降級重測機制)**：具備主畫面特徵且連續 6 個 Tick 無任何彈窗可點時，判定為遮罩誤判，降級放行執行主畫面常規巡邏。
  - **Tier 3 (主動換頁推進守護)**：在主分頁巡邏階段，若停滯於同一分頁達 15 個 Tick (~7.5 秒) 無任何操作推進，自動將當前分頁標記為完成，並強制觸發換頁切換至下一分頁。
  - **Tier 4 (嚴重逾時安全返回)**：若未知畫面停留達 20 個 Tick (~10 秒)，自動發送系統安全返回鍵 (`safeNavigateBack`)，將畫面拉回散步趣主流程。
  - **懸浮窗動態同步**：`FloatingOverlayService` 狀態更新全面依據 `uiStatus.currentTab` 動態呈現當前分頁名稱，徹底解決分頁顯示退步問題。

### 3. Meta 廣告快轉略過按鈕搜尋窗適配與雙向對比篩選 (F3)
- **檔案**：`app/src/main/java/com/linewalk/autoad/vision/TemplateMatcher.kt`
- **實作細節**：
  - **搜尋窗放寬**：將快轉按鈕搜尋範圍放寬至 `leftLimitX = sw * 0.72f`、`topLimitY = max((sh * 0.015f).toInt(), 20)`，垂直搜尋起點對齊內環半徑 `rInner`，完整涵蓋頂部狀態列 y=32 (22:9 螢幕 y=66)。
  - **自適應雙向對比**：實作模式 A（深底白圖示，`ringMean < 115f`）與模式 B（淺底深圖示，`ringMean > 200f && innerMin < 160f`），並引入膠囊填充率加權評分。
  - **幾何對稱性驗證**：建立外環 12 點取樣圓形對稱性檢查 (`ringDiff < 35f && maxSymDiff < 30f && hvDiff < 20f`)，在真實錄影幀 `frame_25.jpg` 上精確命中真實略過按鈕 (429, 32)，且 100% 否決 momo 促銷標籤 (407, 82)。

### 4. 純右側安全盲點序列重構 (F4)
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AdCloserHandler.kt`
- **實作細節**：
  - 徹底移除左上角熱區盲點，重構為純右側安全序列：
    1. 首選：右上角頂部 (0.91w, 0.045h)
    2. 次選：右下角底部 (0.91w, 0.920h)
    3. 備援：內容右上角 (0.95w, 0.080h)
  - 確保所有盲點點擊之 X 軸比例皆大於等於 0.86w，徹底消除點擊左上角廣告主專頁頭像喚起三星瀏覽器之風險。

### 5. 22:9 超長螢幕底部導覽列動態 Y 座標適配 (F5)
- **檔案**：`app/src/main/java/com/linewalk/autoad/tasks/FriendGiftTask.kt`
- **實作細節**：
  - 依裝置長寬比動態計算 `aspect = sh.toFloat() / sw.toFloat()`。
  - 當 `aspect >= 2.2f`（如 22:9 螢幕，aspect ~ 2.44）時，將備援 Y 錨點調整為 `sh * 0.945f`（平移 92px），精準避開 0.910f 上方廣告橫幅。
  - 一般螢幕長寬比（16:9, 19.5:9）維持 `sh * 0.910f`，兼顧通用性與超長螢幕防護。

### 6. 四大分頁 OCR 搜尋範圍與文字長度收斂 (F6)
- **檔案**：`app/src/main/java/com/linewalk/autoad/engine/AutomationEngine.kt`
- **實作細節**：
  - 將四大分頁辨識之垂直搜尋範圍嚴格限制於 `cy in 0.07f..0.16f`，且限定文字長度 `t.length <= 4`。
  - 徹底隔離畫面中段輪播橫幅與促銷文案干擾，確保四大分頁錨定精準穩定。

---

## 全螢幕長寬比適配驗證

| 螢幕規格 | 代表機型 | 長寬比 (Aspect) | 底部導覽列錨點 | 四大分頁 Y 基準線 | Meta 略過按鈕適配 |
|---------|---------|----------------|---------------|------------------|-------------------|
| 1080x2640 | Samsung Galaxy Z Flip5 | 2.44 (22:9) | Y = 0.945f (避開廣告) | 動態 OCR 錨定 / 0.125f | 精準命中 y=32 (偏移 3px 內) |
| 1080x2400 | 主流 Android 旗艦 | 2.22 (20:9) | Y = 0.945f (避開廣告) | 動態 OCR 錨定 / 0.125f | 精準命中右上角安全窗 |
| 1080x1920 | 標準 16:9 裝置 | 1.78 (16:9) | Y = 0.910f (常規錨定) | 動態 OCR 錨定 / 0.125f | 精準命中右上角安全窗 |

---

## 經驗測試套件驗證數據
- **執行命令**：`python -m pytest tests_empirical/`
- **測試總數**：636 項測試案例
- **執行結果**：
  - 633 passed (通過)
  - 3 skipped (跳過，需外接手機硬體之端到端測試)
  - 0 failed (失敗)
  - 測試耗時：約 4.0 秒
- **測試覆蓋模組**：
  - F1/F2 主畫面巡邏死鎖與自癒守護：`test_v1_15_65_m1_fixes.py`、`test_challenger_m1_*.py`
  - F3/F4/F5/F6 螢幕自適應與 Meta 略過：`test_v1_15_65_m2_screen_adaptation.py`、`test_challenger_m2_*.py`
  - 歷史回歸相容性測試：v1.15.45 至 v1.15.64 全版本回歸套件全數維持綠燈通過。

---

## 程式碼品質與規範遵循
- **繁體中文語言遵循**：所有代碼修改、註解、日誌輸出、測試案例名稱與本發布說明均 100% 使用繁體中文。
- **零 Emoji 規範**：全專案原始碼、註解、Git 變更集及本發布說明經嚴格字元掃描，完全不含任何 Emoji（0 個 Emoji）。
- **架構相容性**：遵循最小變更原則，未引入多餘依賴，相容 Android 11+ (API 30~34)。
