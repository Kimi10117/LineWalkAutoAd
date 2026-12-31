package com.linewalk.autoad.tasks

import android.graphics.Bitmap
import android.graphics.Rect
import com.linewalk.autoad.config.AppConfig
import com.linewalk.autoad.vision.OcrItem
import com.linewalk.autoad.vision.OcrRecognizer
import com.linewalk.autoad.vision.ScreenViewportCalibrator
import com.linewalk.autoad.vision.TemplateMatcher

/**
 * 每日賓果任務 (BingoTask)：
 * - 判斷「每日賓果」彈窗是否開啟
 * - 檢查是否有「立即開啟賓果格」按鈕
 * - 檢查是否有連線獎勵按鈕「Get / ▶ Get / 領取」
 * - 提供右上角 (X) 關閉按鈕座標
 */
class BingoTask {

    fun isEnabled(config: AppConfig): Boolean = config.enableBingoTask

    fun isBingoDialogOpen(ocrItems: List<OcrItem>, sh: Int = 10000): Boolean {
        // 0. 嚴格一票否決：排除好友分頁、送禮彈窗、抽抽樂與任務視窗！
        val hasExclusionFeature = ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val notInBottomNav = if (sh < 10000) cy < sh * 0.88f else true
            val t = item.text.replace(" ", "")
            notInBottomNav && (
                t.contains("排行榜") || t.contains("好友清單") || t.contains("散步趣好友") ||
                t.contains("編輯好友") || t.contains("也送給自己") || t.contains("送給自己") ||
                t.contains("剩餘贈送次數") || t.contains("贈送金幣") || t.contains("贈送完畢") ||
                (t.contains("已贈送") && t.contains("金幣")) ||
                (t.contains("要向") && t.contains("金幣")) ||
                t.contains("50張") || t.contains("BIG抽抽樂") || t.contains("免費抽") ||
                t.contains("中獎囉")
            )
        }
        if (hasExclusionFeature) return false

        // 多維特徵比對：
        // 1. 標題特徵 (「每日賓果」、「今日賓果」、「BINGO」)
        // 2. 開格按鈕特徵 (「立即開啟賓果格」、「開啟賓果格」、「立即開啟」)
        // 3. 冷卻倒數特徵 (「距離下次抽選還有」、「距離下次」、「抽選還有」)
        // 4. 今日上限特徵 (「今日上限」、「已達到今日上限」、「9/9」、「已全數開啟」)
        // 5. 連線達成標籤特徵 (「1BINGO」、「3BINGO」、「5BINGO」、「8BINGO」等)
        var hasTitleFeature = false
        var hasOpenCellOrCooldownFeature = false
        var hasConnectionFeature = false

        for (item in ocrItems) {
            val cy = item.bounds.centerY()
            val t = item.text.replace(" ", "")

            // 標題特徵 (頂部 y < 0.28f)
            if (t.contains("每日賓果") || t.contains("今日賓果") ||
                (cy < (if (sh < 10000) sh * 0.28f else 600f) && (
                    t.equals("BINGO", ignoreCase = true) ||
                    (t.contains("每日") && t.contains("賓果")) ||
                    (cy > (if (sh < 10000) sh * 0.08f else 100f) && t == "賓果")
                ))
            ) {
                hasTitleFeature = true
            }

            // 開格 / 冷卻 / 上限特徵
            if (t.contains("立即開啟賓果格") || t.contains("開啟賓果格") ||
                (t.contains("開啟") && t.contains("賓果")) ||
                (t.contains("立即開啟") && cy > (if (sh < 10000) sh * 0.40f else 600f)) ||
                t.contains("距離下次抽選還有") || t.contains("距離下次") || t.contains("抽選還有") ||
                t.contains("下次抽選") ||
                (cy in (if (sh < 10000) (sh * 0.40f).toInt()..(sh * 0.85f).toInt() else 600..1800) && (
                    t.contains("今日上限") || t.contains("已達到今日上限") || t.contains("9/9") || t.contains("已全數開啟")
                ))
            ) {
                hasOpenCellOrCooldownFeature = true
            }

            // 連線門檻 / 獎勵標籤特徵
            if (t.contains("1BINGO") || t.contains("1 BINGO") ||
                t.contains("3BINGO") || t.contains("3 BINGO") ||
                t.contains("5BINGO") || t.contains("5 BINGO") ||
                t.contains("8BINGO") || t.contains("8 BINGO") ||
                (cy in (if (sh < 10000) (sh * 0.70f).toInt()..(sh * 0.95f).toInt() else 1200..2000) && hasTitleFeature && (
                    t.contains("Get", ignoreCase = true) || t.contains("Cet", ignoreCase = true) || t.contains("Qet", ignoreCase = true)
                ))
            ) {
                hasConnectionFeature = true
            }
        }

        // 當具備強賓果特徵（標題、開格/冷卻/上限、連線標籤任二，或強確定性標題/開格按鈕）時判定為開啟
        val hasStrongBingoSignature = (hasTitleFeature && (hasOpenCellOrCooldownFeature || hasConnectionFeature)) ||
            (hasOpenCellOrCooldownFeature && hasConnectionFeature) ||
            ocrItems.any { item ->
                val t = item.text.replace(" ", "")
                t.contains("每日賓果") || t.contains("今日賓果") ||
                t.contains("立即開啟賓果格") || t.contains("開啟賓果格") ||
                t.contains("距離下次抽選還有") ||
                t.contains("1BINGO") || t.contains("3BINGO") || t.contains("5BINGO") || t.contains("8BINGO")
            }

        if (hasStrongBingoSignature) {
            return true
        }

        // 若無強特徵，檢查主畫面分頁（若處於主畫面則一票否決）
        val hasMainTabs = ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val inRange = if (sh < 10000) cy in (sh * 0.08f).toInt()..(sh * 0.18f).toInt() else false
            val t = item.text
            inRange && (t.contains("首頁") || t.contains("步數") || t.contains("時間") || t.contains("遊戲"))
        }
        if (hasMainTabs) return false

        // 弱特徵兜底比對
        return ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val t = item.text.trim()
            (cy < (if (sh < 10000) sh * 0.28f else 450f) && (
                t.contains("每日賓果") || t.contains("今日賓果") || t == "賓果"
            )) || (cy in (if (sh < 10000) (sh * 0.35f).toInt()..(sh * 0.92f).toInt() else 400..1200) && (
                t.contains("BINGO") || t.contains("OPEN") || t.contains("今日上限") ||
                t.contains("已達到今日上限") || t.contains("COMPLETE")
            ))
        }
    }

    data class BingoRewardTarget(
        val columnIndex: Int,
        val label: String,
        val bounds: Rect
    )

    /**
     * 檢查每日賓果開格是否處於 30 分鐘冷卻中：
     * 特徵：頂部綠色橫幅出現「距離下次抽選還有」、「距離下次」、「抽選還有」，或「\d+分鐘」
     */
    fun isBingoCoolingDown(ocrItems: List<OcrItem>): Boolean {
        return ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("距離下次") || t.contains("下次抽選") || t.contains("下次抽") ||
            t.contains("抽選還有") || t.contains("抽籤還有") ||
            (t.contains("距離") && (t.contains("抽選") || t.contains("還有") || t.contains("分") || t.contains("秒"))) ||
            (t.contains("分鐘") && t.contains("秒") && (t.contains("還有") || t.contains("距離") || t.contains("抽") || t.contains("下次"))) ||
            (t.contains("還有") && (t.contains("分") || t.contains("秒")) && (t.contains("抽") || t.contains("選")))
        }
    }

    /**
     * 尋找每日賓果右上角關閉 (X) 按鈕 OCR
     */
    fun findCloseButton(ocrItems: List<OcrItem>, sw: Int, sh: Int): Rect? {
        val ocrX = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY().toFloat() / sh
            val cx = item.bounds.centerX().toFloat() / sw
            val t = item.text.trim()
            val hasBait = OcrRecognizer.AD_BAIT_PROMO_KEYWORDS.any { k ->
                t.replace(" ", "").contains(k.replace(" ", ""), ignoreCase = true)
            }
            !hasBait && cy in 0.08f..0.18f && cx > 0.80f && (
                t.equals("X", ignoreCase = true) ||
                t.equals("×") ||
                t.equals("x") ||
                t.contains("關閉")
            )
        }
        return ocrX?.bounds
    }

    /**
     * 尋找「立即開啟賓果格」橘色按鈕 (y ≈ 0.635f)
     */
    fun findOpenCellButton(
        screenBitmap: Bitmap,
        ocrItems: List<OcrItem>,
        templateMatcher: TemplateMatcher
    ): Rect? {
        val sh = screenBitmap.height
        val sw = screenBitmap.width
        val vp = ScreenViewportCalibrator.detectViewport(sw, sh, screenBitmap, ocrItems)

        // 0A. 若已出現「今日上限」、「已達到今日上限」、「9/9」，代表今日無法再開啟賓果格
        val hasReachedLimit = ocrItems.any { item ->
            val t = item.text.replace(" ", "")
            t.contains("今日上限") || t.contains("已達到今日上限") || t.contains("9/9") || t.contains("已全數開啟")
        }
        if (hasReachedLimit) return null

        val standardTimeRegex = Regex("""\d{1,2}:\d{2}""")
        val chineseTimeRegex = Regex("""\d+\s*小時|\d+\s*分鐘|\d+\s*分|\d+\s*秒""")

        // 1. OCR 搜尋「立即開啟」/「開啟賓果格」/「開啟賓果」
        // 注意：頂部綠色橫幅 (y < 0.35f) 的「距離下次抽選還有 XX 分鐘 XX 秒」為 30 分鐘新票券定時器，
        // 絕不可作為按鈕冷卻的一票否決條件！只要畫面上存在有效橘色按鈕且非禁用灰色，優先回傳開格！
        val match = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY()
            val t = item.text.replace(" ", "")
            val hasBait = OcrRecognizer.AD_BAIT_PROMO_KEYWORDS.any { k ->
                t.contains(k.replace(" ", ""), ignoreCase = true)
            }
            !hasBait && cy in vp.mapContentY(0.54f)..vp.mapContentY(0.74f) &&
            (t.contains("立即開啟") || t.contains("開啟賓果格") || t.contains("開啟賓果") || t.contains("立即開")) &&
            !t.contains("還有") && !standardTimeRegex.containsMatchIn(t) && !chineseTimeRegex.containsMatchIn(t) &&
            !t.contains("今日上限") && !t.contains("9/9")
        }
        if (match != null) {
            val cy = match.bounds.centerY()
            if (!templateMatcher.isPopupButtonDisabledGray(screenBitmap, cy)) {
                return match.bounds
            }
        }

        // 2. 2D 亮橘色長條按鈕區塊聚類偵測 (#FF8C00 ~ #FFA500: r > 190 && g in 100..195 && b < 70)
        // 搜尋 y in 0.56f..0.72f, x in 0.16f..0.84f
        val orangePts = mutableListOf<android.graphics.Point>()
        val yStart = vp.mapContentY(0.56f)
        val yEnd = vp.mapContentY(0.72f)
        val xStart = vp.mapContentX(0.16f)
        val xEnd = vp.mapContentX(0.84f)
        val scanStep = maxOf(2, vp.contentWidth / 360)

        for (y in yStart..yEnd step scanStep) {
            for (x in xStart..xEnd step scanStep) {
                val c = screenBitmap.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (r > 190 && g in 100..195 && b < 70) {
                    orangePts.add(android.graphics.Point(x, y))
                }
            }
        }

        if (orangePts.size >= 80) {
            val minX = orangePts.minOf { it.x }
            val maxX = orangePts.maxOf { it.x }
            val minY = orangePts.minOf { it.y }
            val maxY = orangePts.maxOf { it.y }
            val btnW = maxX - minX
            val btnH = maxY - minY
            val minBtnH = maxOf(4, (vp.contentHeight * 0.006f).toInt())
            val maxBtnH = (vp.contentHeight * 0.12f).toInt()
            val yMargin = maxOf(2, (vp.contentHeight * 0.004f).toInt())
            if (btnW > vp.contentWidth * 0.35f && btnH in minBtnH..maxBtnH) {
                val cy = (minY + maxY) / 2
                // 檢查按鈕本體區域內是否有冷卻倒數文字覆蓋
                val hasCooldownOnButton = ocrItems.any { item ->
                    val icy = item.bounds.centerY()
                    val t = item.text.replace(" ", "")
                    icy in (minY - yMargin)..(maxY + yMargin) && (
                        chineseTimeRegex.containsMatchIn(t) ||
                        standardTimeRegex.containsMatchIn(t) ||
                        t.contains("還有") || t.contains("回復") || t.contains("還需")
                    )
                }
                if (!hasCooldownOnButton && !templateMatcher.isPopupButtonDisabledGray(screenBitmap, cy)) {
                    return Rect(minX, minY, maxX, maxY)
                }
            }
        }

        return null
    }

    /**
     * 尋找可領取的賓果連線獎勵按鈕 (1 BINGO: 18%, 3 BINGO: 39%, 5 BINGO: 61%, 8 BINGO: 82%)：
     * 排除已在當前輪次領取過的直欄 (claimedColumns)。
     * 偵測特徵：
     * 1. 該欄下半部 (y in 0.74f..0.90f) 出現紅色 [▶ Get] 膠囊按鈕
     * 2. 該欄下半部 OCR 出現「Get」/「GET」/「Cet」/「領取」/「▶」
     */
    fun findNextClaimableReward(
        screenBitmap: Bitmap,
        ocrItems: List<OcrItem>,
        claimedColumns: Set<Int> = emptySet()
    ): BingoRewardTarget? {
        val sh = screenBitmap.height
        val sw = screenBitmap.width
        val vp = ScreenViewportCalibrator.detectViewport(sw, sh, screenBitmap, ocrItems)

        // 0. 若畫面上明確顯示「0 BINGO」（代表目前達成連線數為 0），100% 無任何連線獎勵可領！
        val isZeroBingo = ocrItems.any { item ->
            val cy = item.bounds.centerY()
            val t = item.text.replace(" ", "").uppercase()
            cy in vp.mapContentY(0.45f)..vp.mapContentY(0.68f) && (t == "0BINGO" || t.startsWith("0BINGO"))
        }
        if (isZeroBingo) return null

        val colCenters = listOf(0.18f, 0.39f, 0.61f, 0.82f)
        val scanStep = maxOf(1, vp.contentWidth / 540)

        for ((colIndex, cx) in colCenters.withIndex()) {
            if (colIndex in claimedColumns) continue

            val x1 = vp.mapContentX((cx - 0.10f).coerceAtLeast(0f))
            val x2 = vp.mapContentX((cx + 0.10f).coerceAtMost(1f)).coerceAtLeast(x1 + 1)
            val y1 = vp.mapContentY(0.74f)
            val y2 = vp.mapContentY(0.90f).coerceAtLeast(y1 + 1)

            // 1. 檢查該欄是否有鮮紅/珊瑚粉紅 [▶ Get] 膠囊按鈕 (嚴格排除米黃色/淺粉紅糖果與金幣圖示 r≈250, g≈210, b≈160)
            val redPoints = mutableListOf<android.graphics.Point>()
            var y = y1
            while (y < y2) {
                var x = x1
                while (x < x2) {
                    val c = screenBitmap.getPixel(x, y)
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    if (r > 185 && g < 128 && b < 135 && (r - g) > 75 && (r - b) > 70) {
                        redPoints.add(android.graphics.Point(x, y))
                    }
                    x += scanStep
                }
                y += scanStep
            }

            if (redPoints.size >= 18) {
                val minX = redPoints.minOf { it.x }
                val maxX = redPoints.maxOf { it.x }
                val minY = redPoints.minOf { it.y }
                val maxY = redPoints.maxOf { it.y }
                val minBtnH = maxOf(3, (vp.contentHeight * 0.0033f).toInt())
                val maxBtnH = (vp.contentHeight * 0.085f).toInt()
                if (maxX - minX >= (vp.contentWidth * 0.06f).toInt() && maxY - minY in minBtnH..maxBtnH) {
                    return BingoRewardTarget(colIndex, "紅色獎勵鈕(欄${colIndex + 1})", Rect(minX, minY, maxX, maxY))
                }
            }

            // 2. 檢查該欄 OCR 是否包含 Get / 領取 / ▶（必須同時具備至少 8 個珊瑚粉紅像素點，嚴格排除已領取後的「綠旗黑字 Get」！）
            val colOcr = ocrItems.firstOrNull { item ->
                val icx = item.bounds.centerX()
                val icy = item.bounds.centerY()
                val hasBait = OcrRecognizer.AD_BAIT_PROMO_KEYWORDS.any { k ->
                    item.text.replace(" ", "").contains(k.replace(" ", ""), ignoreCase = true)
                }
                !hasBait && icx in x1..x2 && icy in y1..y2 && (
                    item.text.contains("Get", ignoreCase = true) ||
                    item.text.contains("Cet", ignoreCase = true) ||
                    item.text.contains("Qet", ignoreCase = true) ||
                    item.text.contains("6et", ignoreCase = true) ||
                    item.text.contains("OGet", ignoreCase = true) ||
                    item.text.contains("領取") ||
                    item.text.contains("▶")
                ) && !item.text.contains("今日上限") && !item.text.contains("開啟")
            }
            if (colOcr != null && redPoints.size >= 8) {
                return BingoRewardTarget(colIndex, "OCR[${colOcr.text}](欄${colIndex + 1})", colOcr.bounds)
            }
        }

        return null
    }

    /**
     * 向下相容舊版介面
     */
    fun findConnectionRewardButton(
        screenBitmap: Bitmap,
        ocrItems: List<OcrItem>
    ): Rect? {
        return findNextClaimableReward(screenBitmap, ocrItems, emptySet())?.bounds
    }

    /**
     * 賓果彈窗右上角關閉 (X) 按鈕熱區（支援像素級白底面板頂部邊界與 (X) 筆畫中心尋跡，自適應 22:9/21:9/16:9 與三大金剛鍵）
     */
    fun getCloseButtonBounds(
        sw: Int,
        sh: Int,
        ocrItems: List<OcrItem> = emptyList(),
        screenBitmap: Bitmap? = null,
        attempt: Int = 1
    ): Rect {
        return ScreenViewportCalibrator.findSubDialogCloseButtonBounds(
            sw = sw,
            sh = sh,
            ocrItems = ocrItems,
            screenBitmap = screenBitmap,
            exactHeaderTitles = listOf("每日賓果"),
            defaultYRatio22to9 = 0.121f,
            attempt = attempt
        )
    }

    /**
     * 主畫面上的「賓果」圖示按鈕熱區 (第 1 顆，y ≈ 0.42f)
     */
    fun getMainScreenBingoIconRect(
        sw: Int,
        sh: Int,
        ocrItems: List<OcrItem>,
        screenBitmap: Bitmap? = null
    ): Rect {
        val vp = ScreenViewportCalibrator.detectViewport(sw, sh, screenBitmap, ocrItems)
        val yMin = vp.mapContentY(0.24f)
        val yMax = vp.mapContentY(0.66f)
        val match = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY()
            val t = item.text.trim().replace(" ", "")
            cy in yMin..yMax &&
                item.bounds.centerX() < vp.mapContentX(0.28f) &&
                (t == "賓果" || t == "宾果" || (t.length <= 3 && t.contains("賓果")))
        }
        if (match != null) return match.bounds

        val sibling = ocrItems.firstOrNull { item ->
            val cy = item.bounds.centerY()
            val cx = item.bounds.centerX()
            val t = item.text.trim().replace(" ", "")
            cy in yMin..yMax && (
                (cx in vp.mapContentX(0.24f)..vp.mapContentX(0.52f) && (t == "抽抽樂" || (t.length <= 5 && t.contains("抽抽樂")))) ||
                (cx in vp.mapContentX(0.48f)..vp.mapContentX(0.76f) && (t == "糖果" || (t.length <= 3 && t.contains("糖果")))) ||
                (cx > vp.mapContentX(0.72f) && (t == "任務" || t == "任务"))
            )
        }
        if (sibling != null) {
            val iconCy = (sibling.bounds.centerY() - (vp.contentHeight * 0.02f).toInt()).coerceIn(0, sh - 1)
            val halfH = (vp.contentHeight * 0.03f).toInt()
            return Rect(
                vp.mapContentX(0.05f),
                (iconCy - halfH).coerceIn(0, sh - 1),
                vp.mapContentX(0.20f),
                (iconCy + halfH).coerceIn(0, sh - 1)
            )
        }
        return Rect(
            vp.mapContentX(0.05f),
            vp.mapContentY(0.38f),
            vp.mapContentX(0.20f),
            vp.mapContentY(0.46f)
        )
    }
}
