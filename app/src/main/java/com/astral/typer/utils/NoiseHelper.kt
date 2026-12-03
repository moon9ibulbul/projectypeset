package com.astral.typer.utils

import android.graphics.Bitmap
import android.graphics.Color
import com.astral.typer.models.StylableLayer
import kotlin.math.ceil
import kotlin.math.max

data class NoiseEffectModel(
    val noiseType: Int? = 0,
    val noiseSeed: Int? = 1337,
    val noiseFrequency: Float? = 0.05f,
    val noiseColor: Int? = Color.BLACK,
    val noiseOpacity: Float? = 1.0f,
    val noiseThreshold: Float? = 0.35f,
    val noiseDensity: Float? = 0.6f,
    val noiseFractalType: Int? = 0,
    val noiseFractalOctaves: Int? = 3,
    val noiseFractalLacunarity: Float? = 2.0f,
    val noiseFractalGain: Float? = 0.5f,
    val noiseFractalWeightedStrength: Float? = 0.0f,
    val noiseFractalPingPongStrength: Float? = 2.0f,
    val noiseCellularDistanceFunction: Int? = 1,
    val noiseCellularReturnType: Int? = 1,
    val noiseCellularJitter: Float? = 1.0f,
    val noiseDomainWarpType: Int? = 0,
    val noiseDomainWarpAmp: Float? = 0.0f
) {
    fun applyTo(layer: StylableLayer) {
        noiseType?.let { layer.noiseType = it }
        noiseSeed?.let { layer.noiseSeed = it }
        noiseFrequency?.let { layer.noiseFrequency = it }
        noiseColor?.let { layer.noiseColor = it }
        noiseOpacity?.let { layer.noiseOpacity = it }
        noiseThreshold?.let { layer.noiseThreshold = it }
        noiseDensity?.let { layer.noiseDensity = it }
        noiseFractalType?.let { layer.noiseFractalType = it }
        noiseFractalOctaves?.let { layer.noiseFractalOctaves = it }
        noiseFractalLacunarity?.let { layer.noiseFractalLacunarity = it }
        noiseFractalGain?.let { layer.noiseFractalGain = it }
        noiseFractalWeightedStrength?.let { layer.noiseFractalWeightedStrength = it }
        noiseFractalPingPongStrength?.let { layer.noiseFractalPingPongStrength = it }
        noiseCellularDistanceFunction?.let { layer.noiseCellularDistanceFunction = it }
        noiseCellularReturnType?.let { layer.noiseCellularReturnType = it }
        noiseCellularJitter?.let { layer.noiseCellularJitter = it }
        noiseDomainWarpType?.let { layer.noiseDomainWarpType = it }
        noiseDomainWarpAmp?.let { layer.noiseDomainWarpAmp = it }
    }

    companion object {
        fun fromLayer(layer: StylableLayer): NoiseEffectModel = NoiseEffectModel(
            noiseType = layer.noiseType,
            noiseSeed = layer.noiseSeed,
            noiseFrequency = layer.noiseFrequency,
            noiseColor = layer.noiseColor,
            noiseOpacity = layer.noiseOpacity,
            noiseThreshold = layer.noiseThreshold,
            noiseDensity = layer.noiseDensity,
            noiseFractalType = layer.noiseFractalType,
            noiseFractalOctaves = layer.noiseFractalOctaves,
            noiseFractalLacunarity = layer.noiseFractalLacunarity,
            noiseFractalGain = layer.noiseFractalGain,
            noiseFractalWeightedStrength = layer.noiseFractalWeightedStrength,
            noiseFractalPingPongStrength = layer.noiseFractalPingPongStrength,
            noiseCellularDistanceFunction = layer.noiseCellularDistanceFunction,
            noiseCellularReturnType = layer.noiseCellularReturnType,
            noiseCellularJitter = layer.noiseCellularJitter,
            noiseDomainWarpType = layer.noiseDomainWarpType,
            noiseDomainWarpAmp = layer.noiseDomainWarpAmp
        )
    }
}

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
        noiseDensity: Float = 0.6f,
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
        result = 31 * result + noiseDensity.toBits()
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
        noiseDensity: Float = 0.6f,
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

        val density = noiseDensity.coerceIn(0f, 1f)
        if (density <= 0.001f) {
            return Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        }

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

        // Secondary low-frequency mask creates organic sparse and dense patches driven by the seed
        val densityMaskGen = FastNoiseLite(seed xor 0x5A3C9E17)
        densityMaskGen.SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2)
        densityMaskGen.SetFractalType(FastNoiseLite.FractalType.FBm)
        densityMaskGen.SetFractalOctaves(2)
        val maskFreq = (2.4f / maxDim.coerceAtLeast(1).toFloat()).coerceIn(0.0015f, 0.025f)
        densityMaskGen.SetFrequency(maskFreq)
        val patchSpread = 1.15f * (1f - density * 0.6f)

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

                // Map [-1, 1] -> [0, 1] and modulate by spatial density envelope
                val fraction = ((rawNoise + 1f) * 0.5f).coerceIn(0f, 1f)
                val maskVal = ((densityMaskGen.GetNoise(sampleX, sampleY) + 1f) * 0.5f).coerceIn(0f, 1f)
                val spatialFactor = (density + (maskVal - 0.5f) * patchSpread).coerceIn(0f, 1.35f)
                val effectiveVal = (fraction * spatialFactor).coerceIn(0f, 1f)

                if (effectiveVal <= threshold) {
                    pixels[idx++] = 0
                } else {
                    val norm = ((effectiveVal - threshold) * invRange).coerceIn(0f, 1f)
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
