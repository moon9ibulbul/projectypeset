package com.astral.typer.utils

import kotlin.math.abs

/**
 * Mathematical utilities for tensor-product Bezier warp meshes:
 * - Exact degree elevation when increasing rows/cols (preserves the Bezier surface identically).
 * - Endpoint-constrained L2-optimal degree reduction when decreasing rows/cols (preserves corners
 *   and minimizes geometric deviation from the original Bezier surface).
 * - Bernstein basis helpers for direct surface-handle manipulation.
 */
object BezierWarpHelper {

    fun bernstein(n: Int, i: Int, t: Float): Float {
        if (i < 0 || i > n) return 0f
        var coeff = 1.0
        for (k in 1..i) {
            coeff = coeff * (n - k + 1) / k
        }
        val td = t.toDouble()
        val oneMinusT = 1.0 - td
        var powT = 1.0
        for (k in 0 until i) powT *= td
        var powOneMinusT = 1.0
        for (k in 0 until (n - i)) powOneMinusT *= oneMinusT
        return (coeff * powT * powOneMinusT).toFloat()
    }

    /**
     * Returns the Bernstein basis weight of control point (r, c) evaluated at its
     * corresponding grid intersection u = c / cols, v = r / rows.
     */
    fun controlPointWeightAtGridNode(rows: Int, cols: Int, r: Int, c: Int): Float {
        val u = if (cols > 0) c.toFloat() / cols else 0f
        val v = if (rows > 0) r.toFloat() / rows else 0f
        return bernstein(rows, r, v) * bernstein(cols, c, u)
    }

    /**
     * Resamples a (oldRows + 1) x (oldCols + 1) Bezier control mesh to
     * (newRows + 1) x (newCols + 1) while preserving the rendered Bezier surface shape.
     */
    fun resampleBezierMesh(
        oldMesh: FloatArray,
        oldRows: Int,
        oldCols: Int,
        newRows: Int,
        newCols: Int
    ): FloatArray {
        val expectedOldSize = (oldRows + 1) * (oldCols + 1) * 2
        if (oldRows < 1 || oldCols < 1 || newRows < 1 || newCols < 1 || oldMesh.size < expectedOldSize) {
            return oldMesh.copyOf()
        }
        if (oldRows == newRows && oldCols == newCols) {
            return oldMesh.copyOf(expectedOldSize)
        }

        // Step 1: Resample along columns (each row r in 0..oldRows: degree oldCols -> newCols)
        val midStride = newCols + 1
        val mid = FloatArray((oldRows + 1) * midStride * 2)
        val colReduceWeights = if (newCols < oldCols) buildL2ReductionMatrix(oldCols, newCols) else null

        val rowInX = DoubleArray(oldCols + 1)
        val rowInY = DoubleArray(oldCols + 1)
        for (r in 0..oldRows) {
            val rowBase = r * (oldCols + 1) * 2
            for (c in 0..oldCols) {
                rowInX[c] = oldMesh[rowBase + c * 2].toDouble()
                rowInY[c] = oldMesh[rowBase + c * 2 + 1].toDouble()
            }
            val outX = resample1D(rowInX, oldCols, newCols, colReduceWeights)
            val outY = resample1D(rowInY, oldCols, newCols, colReduceWeights)
            val midBase = r * midStride * 2
            for (c in 0..newCols) {
                mid[midBase + c * 2] = outX[c].toFloat()
                mid[midBase + c * 2 + 1] = outY[c].toFloat()
            }
        }

        // Step 2: Resample along rows (each col c in 0..newCols: degree oldRows -> newRows)
        val result = FloatArray((newRows + 1) * midStride * 2)
        val rowReduceWeights = if (newRows < oldRows) buildL2ReductionMatrix(oldRows, newRows) else null

        val colInX = DoubleArray(oldRows + 1)
        val colInY = DoubleArray(oldRows + 1)
        for (c in 0..newCols) {
            for (r in 0..oldRows) {
                val idx = (r * midStride + c) * 2
                colInX[r] = mid[idx].toDouble()
                colInY[r] = mid[idx + 1].toDouble()
            }
            val outX = resample1D(colInX, oldRows, newRows, rowReduceWeights)
            val outY = resample1D(colInY, oldRows, newRows, rowReduceWeights)
            for (r in 0..newRows) {
                val idx = (r * midStride + c) * 2
                result[idx] = outX[r].toFloat()
                result[idx + 1] = outY[r].toFloat()
            }
        }

        return result
    }

    private fun resample1D(
        pts: DoubleArray,
        oldN: Int,
        newN: Int,
        reduceWeights: Array<DoubleArray>?
    ): DoubleArray {
        if (newN == oldN) return pts.copyOf()
        if (newN > oldN) return elevate1D(pts, oldN, newN)

        // Endpoint-constrained L2-optimal degree reduction (newN < oldN)
        val out = DoubleArray(newN + 1)
        out[0] = pts[0]
        out[newN] = pts[oldN]
        if (newN == 1 || reduceWeights == null) return out

        for (a in 1 until newN) {
            val wRow = reduceWeights[a - 1]
            var sum = 0.0
            for (j in 0..oldN) {
                sum += wRow[j] * pts[j]
            }
            out[a] = sum
        }
        return out
    }

    /**
     * Exact Bezier degree elevation from degree oldN to newN (newN > oldN).
     */
    private fun elevate1D(pts: DoubleArray, oldN: Int, newN: Int): DoubleArray {
        var cur = pts
        var d = oldN
        while (d < newN) {
            val next = DoubleArray(d + 2)
            next[0] = cur[0]
            val denom = (d + 1).toDouble()
            for (i in 1..d) {
                val alpha = i / denom
                next[i] = alpha * cur[i - 1] + (1.0 - alpha) * cur[i]
            }
            next[d + 1] = cur[d]
            cur = next
            d++
        }
        return cur
    }

    /**
     * Builds the (newN - 1) x (oldN + 1) linear operator W mapping old degree-oldN control points
     * to the interior control points Q_1..Q_{newN-1} of the endpoint-constrained L2-optimal
     * degree-newN Bezier approximation (with Q_0 = P_0 and Q_{newN} = P_{oldN}).
     */
    private fun buildL2ReductionMatrix(oldN: Int, newN: Int): Array<DoubleArray>? {
        val k = newN - 1
        if (k <= 0) return null

        val cols = oldN + 1
        // Augmented matrix [A | RHS] of size k x (k + cols)
        val aug = Array(k) { DoubleArray(k + cols) }
        for (a in 1..k) {
            val row = aug[a - 1]
            for (b in 1..k) {
                row[b - 1] = bernsteinGram(newN, a, newN, b)
            }
            val gA0 = bernsteinGram(newN, a, newN, 0)
            val gAm = bernsteinGram(newN, a, newN, newN)
            for (j in 0..oldN) {
                var rhs = bernsteinGram(newN, a, oldN, j)
                if (j == 0) rhs -= gA0
                if (j == oldN) rhs -= gAm
                row[k + j] = rhs
            }
        }

        // Gauss-Jordan elimination with partial pivoting
        for (i in 0 until k) {
            var pivot = i
            var maxAbs = abs(aug[i][i])
            for (r in (i + 1) until k) {
                val v = abs(aug[r][i])
                if (v > maxAbs) {
                    maxAbs = v
                    pivot = r
                }
            }
            if (maxAbs < 1e-15) return null
            if (pivot != i) {
                val tmp = aug[i]
                aug[i] = aug[pivot]
                aug[pivot] = tmp
            }

            val diag = aug[i][i]
            val pivRow = aug[i]
            for (c in i until (k + cols)) {
                pivRow[c] /= diag
            }
            for (r in 0 until k) {
                if (r != i) {
                    val factor = aug[r][i]
                    if (factor != 0.0) {
                        val targetRow = aug[r]
                        for (c in i until (k + cols)) {
                            targetRow[c] -= factor * pivRow[c]
                        }
                    }
                }
            }
        }

        return Array(k) { r ->
            DoubleArray(cols) { j -> aug[r][k + j] }
        }
    }

    /**
     * Exact L2 inner product integral_0^1 B_a^p(t) * B_b^q(t) dt.
     */
    private fun bernsteinGram(p: Int, a: Int, q: Int, b: Int): Double {
        return (binomial(p, a) * binomial(q, b)) / ((p + q + 1).toDouble() * binomial(p + q, a + b))
    }

    private fun binomial(n: Int, k: Int): Double {
        if (k < 0 || k > n) return 0.0
        val kk = minOf(k, n - k)
        var res = 1.0
        for (i in 1..kk) {
            res = res * (n - kk + i) / i
        }
        return res
    }
}
