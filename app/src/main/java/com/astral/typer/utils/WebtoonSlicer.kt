package com.astral.typer.utils

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Slices tall webtoon canvases into manageable strips along uniform panel gutters
 * (white/black/solid rows) so speech bubbles are not cut in half, with an overlap fallback
 * and cross-strip deduplication for seamless vertical panels.
 */
object WebtoonSlicer {

    data class StripSlice(
        val index: Int,
        val rect: Rect,
        val isCleanGutterEnd: Boolean
    )

    fun sliceBitmap(
        bitmap: Bitmap,
        targetStripHeight: Int = 1800,
        minStripHeight: Int = 900,
        maxStripHeight: Int = 2400,
        overlapPx: Int = 240
    ): List<StripSlice> {
        val w = bitmap.width
        val h = bitmap.height
        if (h <= maxStripHeight) {
            return listOf(StripSlice(0, Rect(0, 0, w, h), true))
        }

        val slices = mutableListOf<StripSlice>()
        var y = 0
        var idx = 0
        val rowPixels = IntArray(w)
        val sampleStep = max(1, w / 160) // Fast horizontal sampling

        while (y < h) {
            val remaining = h - y
            if (remaining <= maxStripHeight) {
                slices.add(StripSlice(idx, Rect(0, y, w, h), true))
                break
            }

            val idealEnd = y + targetStripHeight
            val searchStart = max(y + minStripHeight, idealEnd - 360)
            val searchEnd = min(h - 1, min(y + maxStripHeight, idealEnd + 360))

            var bestGutterY = -1
            var bestScore = Double.MAX_VALUE

            // Scan every 4px for a uniform horizontal gutter row
            var scanY = searchStart
            while (scanY <= searchEnd) {
                bitmap.getPixels(rowPixels, 0, w, 0, scanY, w, 1)
                val variance = computeRowColorVariance(rowPixels, sampleStep)
                if (variance < 18.0) {
                    // Prefer gutters closer to idealEnd and with lower variance
                    val distPenalty = abs(scanY - idealEnd) * 0.02
                    val score = variance + distPenalty
                    if (score < bestScore) {
                        bestScore = score
                        bestGutterY = scanY
                    }
                }
                scanY += 4
            }

            if (bestGutterY > y + minStripHeight) {
                slices.add(StripSlice(idx, Rect(0, y, w, bestGutterY), true))
                y = bestGutterY
            } else {
                val endY = min(h, idealEnd)
                slices.add(StripSlice(idx, Rect(0, y, w, endY), false))
                y = max(y + minStripHeight, endY - overlapPx)
            }
            idx++
        }

        return slices
    }

    private fun computeRowColorVariance(row: IntArray, step: Int): Double {
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var count = 0
        var x = 0
        while (x < row.size) {
            val p = row[x]
            sumR += (p shr 16) and 0xFF
            sumG += (p shr 8) and 0xFF
            sumB += p and 0xFF
            count++
            x += step
        }
        if (count == 0) return 255.0
        val meanR = sumR / count
        val meanG = sumG / count
        val meanB = sumB / count

        var varSum = 0.0
        x = 0
        while (x < row.size) {
            val p = row[x]
            val dr = ((p shr 16) and 0xFF) - meanR
            val dg = ((p shr 8) and 0xFF) - meanG
            val db = (p and 0xFF) - meanB
            varSum += (dr * dr + dg * dg + db * db) / 3.0
            x += step
        }
        return kotlin.math.sqrt(varSum / count)
    }

    /**
     * Removes duplicate translated regions caused by overlap between adjacent strips.
     */
    fun deduplicateGlobalRegions(
        regions: List<OpenAiTranslateClient.TranslatedRegion>
    ): List<OpenAiTranslateClient.TranslatedRegion> {
        if (regions.size <= 1) return regions
        val kept = mutableListOf<OpenAiTranslateClient.TranslatedRegion>()

        for (candidate in regions) {
            var isDup = false
            for (i in kept.indices) {
                val existing = kept[i]
                val iou = calculateIoU(candidate.rect, existing.rect)
                val ios = calculateIoS(candidate.rect, existing.rect)
                val sameText = normalizeText(candidate.translatedText) == normalizeText(existing.translatedText)
                if (iou > 0.35f || (ios > 0.65f && sameText) || (iou > 0.15f && sameText)) {
                    // Keep whichever has the larger/cleaner bounding box
                    val candArea = candidate.rect.width() * candidate.rect.height()
                    val existArea = existing.rect.width() * existing.rect.height()
                    if (candArea > existArea && candidate.translatedText.length >= existing.translatedText.length) {
                        kept[i] = candidate
                    }
                    isDup = true
                    break
                }
            }
            if (!isDup) kept.add(candidate)
        }
        return kept
    }

    private fun normalizeText(s: String): String =
        s.lowercase().replace(Regex("\\s+"), " ").trim()

    private fun calculateIoU(a: RectF, b: RectF): Float {
        val l = max(a.left, b.left)
        val t = max(a.top, b.top)
        val r = min(a.right, b.right)
        val bo = min(a.bottom, b.bottom)
        if (r <= l || bo <= t) return 0f
        val inter = (r - l) * (bo - t)
        val union = a.width() * a.height() + b.width() * b.height() - inter
        return if (union <= 0f) 0f else inter / union
    }

    private fun calculateIoS(a: RectF, b: RectF): Float {
        val l = max(a.left, b.left)
        val t = max(a.top, b.top)
        val r = min(a.right, b.right)
        val bo = min(a.bottom, b.bottom)
        if (r <= l || bo <= t) return 0f
        val inter = (r - l) * (bo - t)
        val minArea = min(a.width() * a.height(), b.width() * b.height())
        return if (minArea <= 0f) 0f else inter / minArea
    }
}
