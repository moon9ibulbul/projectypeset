package com.astral.typer.utils

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.ceil
import kotlin.math.max

object NoiseHelper {

    private const val MAX_NOISE_DIM = 512

    val NOISE_TYPE_NAMES = listOf(
        "OpenSimplex2",
        "OpenSimplex2S",
        "Cellular",
        "Perlin",
        "ValueCubic",
        "Value"
    )

    val FRACTAL_TYPE_NAMES = listOf(
        "None",
        "FBm",
        "Ridged",
        "PingPong",
        "DomainWarpProgressive",
        "DomainWarpIndependent"
    )

    val CELLULAR_DISTANCE_NAMES = listOf(
        "Euclidean",
        "EuclideanSq",
        "Manhattan",
        "Hybrid"
    )

    val CELLULAR_RETURN_NAMES = listOf(
        "CellValue",
        "Distance",
        "Distance2",
        "Distance2Add",
        "Distance2Sub",
        "Distance2Mul",
        "Distance2Div"
    )

    val DOMAIN_WARP_TYPE_NAMES = listOf(
        "OpenSimplex2",
        "OpenSimplex2Reduced",
        "BasicGrid"
    )

    fun calculateNoiseHash(
        w: Float,
        h: Float,
        seed: Int,
        frequency: Float,
        noiseType: Int,
        fractalType: Int,
        fractalOctaves: Int,
        fractalLacunarity: Float,
        fractalGain: Float,
        fractalWeightedStrength: Float,
        fractalPingPongStrength: Float,
        cellularDistanceFunction: Int,
        cellularReturnType: Int,
        cellularJitter: Float,
        domainWarpType: Int,
        domainWarpAmp: Float,
        noiseColor: Int,
        noiseOpacity: Float,
        noiseThreshold: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): Int {
        var result = w.toInt()
        result = 31 * result + h.toInt()
        result = 31 * result + seed
        result = 31 * result + frequency.toBits()
        result = 31 * result + noiseType
        result = 31 * result + fractalType
        result = 31 * result + fractalOctaves
        result = 31 * result + fractalLacunarity.toBits()
        result = 31 * result + fractalGain.toBits()
        result = 31 * result + fractalWeightedStrength.toBits()
        result = 31 * result + fractalPingPongStrength.toBits()
        result = 31 * result + cellularDistanceFunction
        result = 31 * result + cellularReturnType
        result = 31 * result + cellularJitter.toBits()
        result = 31 * result + domainWarpType
        result = 31 * result + domainWarpAmp.toBits()
        result = 31 * result + noiseColor
        result = 31 * result + noiseOpacity.toBits()
        result = 31 * result + noiseThreshold.toBits()
        result = 31 * result + offsetX.toInt()
        result = 31 * result + offsetY.toInt()
        return result
    }

    fun generateNoiseBitmap(
        w: Float,
        h: Float,
        seed: Int,
        frequency: Float,
        noiseType: Int,
        fractalType: Int,
        fractalOctaves: Int,
        fractalLacunarity: Float,
        fractalGain: Float,
        fractalWeightedStrength: Float,
        fractalPingPongStrength: Float,
        cellularDistanceFunction: Int,
        cellularReturnType: Int,
        cellularJitter: Float,
        domainWarpType: Int,
        domainWarpAmp: Float,
        noiseColor: Int,
        noiseOpacity: Float,
        noiseThreshold: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): Bitmap? {
        val rawW = ceil(w.toDouble()).toInt().coerceAtLeast(1)
        val rawH = ceil(h.toDouble()).toInt().coerceAtLeast(1)

        val maxDim = max(rawW, rawH)
        val scale = if (maxDim > MAX_NOISE_DIM) MAX_NOISE_DIM.toFloat() / maxDim.toFloat() else 1f
        val bmpW = (rawW * scale).toInt().coerceAtLeast(1)
        val bmpH = (rawH * scale).toInt().coerceAtLeast(1)
        val invScale = 1f / scale

        val generator = FastNoiseLite(seed)
        generator.SetFrequency(frequency)

        val noiseTypes = FastNoiseLite.NoiseType.values()
        generator.SetNoiseType(noiseTypes[noiseType.coerceIn(0, noiseTypes.lastIndex)])

        val fractalTypes = FastNoiseLite.FractalType.values()
        generator.SetFractalType(fractalTypes[fractalType.coerceIn(0, fractalTypes.lastIndex)])
        generator.SetFractalOctaves(fractalOctaves.coerceIn(1, 5))
        generator.SetFractalLacunarity(fractalLacunarity)
        generator.SetFractalGain(fractalGain)
        generator.SetFractalWeightedStrength(fractalWeightedStrength)
        generator.SetFractalPingPongStrength(fractalPingPongStrength)

        val distFunctions = FastNoiseLite.CellularDistanceFunction.values()
        generator.SetCellularDistanceFunction(
            distFunctions[cellularDistanceFunction.coerceIn(0, distFunctions.lastIndex)]
        )

        val returnTypes = FastNoiseLite.CellularReturnType.values()
        generator.SetCellularReturnType(
            returnTypes[cellularReturnType.coerceIn(0, returnTypes.lastIndex)]
        )
        generator.SetCellularJitter(cellularJitter)

        val warpTypes = FastNoiseLite.DomainWarpType.values()
        generator.SetDomainWarpType(warpTypes[domainWarpType.coerceIn(0, warpTypes.lastIndex)])
        generator.SetDomainWarpAmp(domainWarpAmp)

        val applyWarp = domainWarpAmp != 0f
        val coord = FastNoiseLite.Vector2(0f, 0f)

        val rgb = noiseColor and 0x00FFFFFF
        val baseColorAlpha = Color.alpha(noiseColor) / 255f
        val effectiveOpacity = noiseOpacity.coerceIn(0f, 1f) * baseColorAlpha
        val threshold = noiseThreshold.coerceIn(0f, 0.99f)
        val invRange = 1f / (1f - threshold)

        val pixels = IntArray(bmpW * bmpH)
        var idx = 0
        for (y in 0 until bmpH) {
            val sampleY = offsetY + y * invScale
            for (x in 0 until bmpW) {
                val sampleX = offsetX + x * invScale
                val rawNoise = if (applyWarp) {
                    coord.x = sampleX
                    coord.y = sampleY
                    generator.DomainWarp(coord)
                    generator.GetNoise(coord.x, coord.y)
                } else {
                    generator.GetNoise(sampleX, sampleY)
                }

                // Map [-1, 1] -> [0, 1]
                val fraction = ((rawNoise + 1f) * 0.5f).coerceIn(0f, 1f)
                if (fraction <= threshold) {
                    pixels[idx++] = 0
                } else {
                    val norm = ((fraction - threshold) * invRange).coerceIn(0f, 1f)
                    val a = (norm * effectiveOpacity * 255f + 0.5f).toInt().coerceIn(0, 255)
                    pixels[idx++] = (a shl 24) or rgb
                }
            }
        }

        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        return bmp
    }
}
