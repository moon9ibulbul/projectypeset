/*
 * ImageToolbox is an image editor for android
 * Copyright (c) 2026 T8RIN (Malik Mukhametzyanov)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * You should have received a copy of the Apache License
 * along with this program.  If not, see <http://www.apache.org/licenses/LICENSE-2.0>.
 */

package com.astral.typer.utils.textures

import kotlin.math.roundToInt

private val patternSeed = T8rinPatternParameter("seed", 0.0f, 0.0f..10000.0f, integer = true)

enum class T8rinPatternType(
    val parameters: List<T8rinPatternParameter>,
    val colorCount: Int,
    val defaultFrequency: Float,
    private val palette: List<Int>? = null,
    val placement: T8rinPatternPlacement = T8rinPatternPlacement.Canvas,
    val hasRotation: Boolean = true,
    val hasScale: Boolean = true
) {
    HatchPattern(
        listOf(
            T8rinPatternParameter("thickness", 0.5f, 0.02f..0.98f)
        ),
        colorCount = 2,
        defaultFrequency = 12f
    ),
    SmoothHatch(
        listOf(
            T8rinPatternParameter("hardness", 1.0f, 0.1f..8.0f),
            T8rinPatternParameter("balance", 0.5f, 0.01f..0.99f)
        ),
        colorCount = 2,
        defaultFrequency = 12f
    ),
    XorPattern(
        listOf(
            T8rinPatternParameter("intensity", 4.0f, 1.0f..16.0f, integer = true)
        ),
        colorCount = 2,
        defaultFrequency = 12f
    ),
    SquareSpiralPattern(
        listOf(
            T8rinPatternParameter("count", 4.0f, 1.0f..12.0f, integer = true),
            T8rinPatternParameter("thickness", 0.4f, 0.05f..0.95f)
        ),
        colorCount = 2,
        defaultFrequency = 3f
    ),
    CrossStitchPattern(
        listOf(
            T8rinPatternParameter("thickness", 0.65f, 0.1f..0.95f),
            T8rinPatternParameter("shadows", 0.6f, 0.0f..1.0f)
        ),
        colorCount = 3,
        defaultFrequency = 12f
    ),
    ChromaticPlaidPattern(
        listOf(
            patternSeed,
            T8rinPatternParameter("thickness", 0.45f, 0.05f..0.95f)
        ),
        colorCount = 4,
        defaultFrequency = 12f
    ),
    PlaidPattern(
        listOf(
            patternSeed,
            T8rinPatternParameter("thickness", 0.45f, 0.05f..0.95f)
        ),
        colorCount = 4,
        defaultFrequency = 12f
    ),
    GeneratedWaves(
        listOf(
            T8rinPatternParameter("variability", 0.5f, 0.0f..1.0f),
            patternSeed
        ),
        colorCount = 4,
        defaultFrequency = 12f
    ),
    VoronoiHatch(
        listOf(
            patternSeed,
            T8rinPatternParameter("thickness", 0.45f, 0.05f..0.95f),
            T8rinPatternParameter("variability", 1.0f, 0.0f..1.0f)
        ),
        colorCount = 2,
        defaultFrequency = 12f
    ),
    LoopPattern(
        listOf(
            T8rinPatternParameter("count", 8.0f, 1.0f..64.0f, integer = true),
            T8rinPatternParameter("radius", 0.15f, 0.01f..0.5f),
            T8rinPatternParameter("thickness", 0.1f, 0.01f..0.5f),
            patternSeed
        ),
        colorCount = 2,
        defaultFrequency = 1f
    ),
    ScintillatingGrid(
        listOf(
            T8rinPatternParameter("thickness", 0.08f, 0.01f..0.4f),
            T8rinPatternParameter("radius", 0.09f, 0.01f..0.4f)
        ),
        colorCount = 3,
        defaultFrequency = 12f
    ),
    CircleSpiralPattern(
        listOf(
            T8rinPatternParameter("count", 5.0f, 1.0f..24.0f, integer = true)
        ),
        colorCount = 2,
        defaultFrequency = 1f
    ),
    TestChart(emptyList(), colorCount = 2, defaultFrequency = 1f),
    BentRows(
        listOf(
            T8rinPatternParameter("offset", 0.2f, 0.0f..0.5f),
            T8rinPatternParameter("thickness", 0.04f, 0.005f..0.15f)
        ),
        colorCount = 3,
        defaultFrequency = 12f
    ),
    DiamondsIllusion(
        listOf(
            T8rinPatternParameter("count", 5.0f, 1.0f..16.0f, integer = true),
            T8rinPatternParameter("thickness", 0.5f, 0.05f..0.95f)
        ),
        colorCount = 2,
        defaultFrequency = 4f
    ),
    RandomTriangles(
        listOf(
            T8rinPatternParameter("count", 40.0f, 1.0f..100.0f, integer = true),
            patternSeed
        ),
        colorCount = 4,
        defaultFrequency = 1f
    ),
    HexCubePattern(
        listOf(
            T8rinPatternParameter("thickness", 0.03f, 0.0f..0.3f)
        ),
        colorCount = 4,
        defaultFrequency = 8f
    ),
    SquareLooper(
        listOf(
            T8rinPatternParameter("time", 0.0f, 0.0f..10.0f),
            T8rinPatternParameter("thickness", 0.15f, 0.01f..0.8f)
        ),
        colorCount = 2,
        defaultFrequency = 8f
    ),
    MoireInterference(
        listOf(
            T8rinPatternParameter("intensity", 30.0f, 1.0f..100.0f),
            T8rinPatternParameter("thickness", 0.5f, 0.05f..0.95f)
        ),
        colorCount = 2,
        defaultFrequency = 1f
    ),
    TruchetArcs(
        listOf(
            patternSeed,
            T8rinPatternParameter("thickness", 0.15f, 0.02f..0.45f)
        ),
        colorCount = 2,
        defaultFrequency = 8f
    ),
    CircuitPattern(
        listOf(
            patternSeed,
            T8rinPatternParameter("thickness", 0.05f, 0.01f..0.25f),
            T8rinPatternParameter("radius", 0.13f, 0.03f..0.3f)
        ),
        colorCount = 2,
        defaultFrequency = 8f
    ),
    RosacePattern(
        listOf(
            T8rinPatternParameter("count", 12.0f, 3.0f..64.0f, integer = true),
            T8rinPatternParameter("radius", 0.24f, 0.05f..0.8f),
            T8rinPatternParameter("thickness", 0.005f, 0.005f..0.15f)
        ),
        colorCount = 2,
        defaultFrequency = 1f
    ),
    RosettePattern(
        listOf(
            T8rinPatternParameter("count", 12.0f, 3.0f..64.0f, integer = true),
            T8rinPatternParameter("radius", 0.4f, 0.05f..0.8f),
            T8rinPatternParameter("thickness", 0.006f, 0.005f..0.15f)
        ),
        colorCount = 2,
        defaultFrequency = 1f
    ),
    LightArray(
        listOf(
            T8rinPatternParameter("intensity", 0.7f, 0.0f..2.0f),
            T8rinPatternParameter("layers", 3.0f, 1.0f..6.0f, integer = true),
            patternSeed
        ),
        colorCount = 4,
        defaultFrequency = 4f
    ),
    VoronoiGems(
        listOf(
            patternSeed,
            T8rinPatternParameter("shadows", 0.5f, 0.0f..1.0f),
            T8rinPatternParameter("variability", 1.0f, 0.0f..1.0f)
        ),
        colorCount = 4,
        defaultFrequency = 8f
    ),
    CitySkyline(
        listOf(
            T8rinPatternParameter("layers", 4.0f, 1.0f..8.0f, integer = true),
            patternSeed
        ),
        colorCount = 4,
        defaultFrequency = 1f
    ),
    WinterLandscape(
        listOf(
            T8rinPatternParameter("time", 0.0f, 0.0f..10.0f),
            patternSeed
        ),
        colorCount = 4,
        defaultFrequency = 1f
    ),
    CircleRipplePattern(
        listOf(
            T8rinPatternParameter("radius", 0.4f, 0.1f..0.49f),
            T8rinPatternParameter("shapeAspect", 0.7f, 0.25f..2.0f)
        ),
        colorCount = 4,
        defaultFrequency = 8f
    ),
    SquareRipplePattern(
        listOf(
            T8rinPatternParameter("thickness", 0.08f, 0.01f..0.3f),
            T8rinPatternParameter("offset", 0.08f, 0.0f..0.3f)
        ),
        colorCount = 4,
        defaultFrequency = 8f
    ),
    LunariaPods(
        1f, 0xFF213D38, 0xFF64916C, 0xFFB8B684, 0xFFE8DDBA,
        T8rinPatternParameter("sizeVariation", 0.55f, 0f..1f, title = "Size Variation"),
        T8rinPatternParameter("overlap", 0.55f, 0.1f..1f, title = "Overlap"),
        T8rinPatternParameter("membraneTransparency", 0.56f, 0.12f..0.94f, title = "Membrane Transparency"),
        patternSeed,
        hasRotation = true
    ),
    HorsetailStems(
        1f, 0xFF172F2B, 0xFF456A41, 0xFF86A45D, 0xFFC3BC82,
        T8rinPatternParameter("internodeLength", 0.19f, 0.08f..0.32f, title = "Internode Length"),
        T8rinPatternParameter("branchAngle", 35f, 12f..64f, title = "Branch Angle"),
        T8rinPatternParameter("stemDensity", 8f, 4f..14f, title = "Stem Density"),
        patternSeed,
        hasRotation = true
    ),
    DandelionClocks(
        1f, 0xFF123F43, 0xFF477368, 0xFFB8AD85, 0xFFEEE8C9,
        T8rinPatternParameter("crownRadius", 0.34f, 0.17f..0.52f, title = "Crown Radius"),
        T8rinPatternParameter("rayCount", 36f, 12f..52f, integer = true, title = "Ray Count"),
        T8rinPatternParameter("downDensity", 7f, 3f..10f, title = "Down Density"),
        patternSeed
    ),
    CalicoKoi(
        1f, 0xFFEEDCBA, 0xFFB44730, 0xFF29353A, 0xFFC6A077,
        T8rinPatternParameter("patchSize", 0.22f, 0.08f..0.42f, title = "Patch Size"),
        T8rinPatternParameter("scarletCoverage", 0.5f, 0.13f..0.85f, title = "Scarlet Coverage"),
        T8rinPatternParameter("inkFlecks", 0.38f, 0f..1f, title = "Ink Flecks"),
        patternSeed
    ),
    ValleyBells(
        1f, 0xFF213E3B, 0xFF4F7757, 0xFF9BAF79, 0xFFF1E4BB,
        T8rinPatternParameter("shootLean", 0.23f, -0.35f..0.5f, title = "Shoot Lean"),
        T8rinPatternParameter("bellCount", 5f, 3f..8f, integer = true, title = "Bell Count"),
        T8rinPatternParameter("leafWidth", 0.19f, 0.08f..0.34f, title = "Leaf Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    SilkPoppies(
        1f, 0xFF243D35, 0xFF758362, 0xFFC75943, 0xFFEB9871,
        T8rinPatternParameter("repeatPitch", 0.25f, 0.15f..0.44f, title = "Repeat Pitch"),
        T8rinPatternParameter("petalOpening", 0.76f, 0.32f..1f, title = "Petal Opening"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    FlyAgaricGrove(
        1f, 0xFF8B2A20, 0xFFCF492D, 0xFFDBBD8F, 0xFFF6E8CB,
        T8rinPatternParameter("flakeSize", 0.23f, 0.11f..0.42f, title = "Flake Size"),
        T8rinPatternParameter("fleckDensity", 0.58f, 0.15f..0.93f, title = "Fleck Density"),
        T8rinPatternParameter("flakeRelief", 0.58f, 0f..1f, title = "Flake Relief"),
        patternSeed
    ),
    BeachPebbles(
        1f, 0xFF2C4245, 0xFF917A66, 0xFFA9AAA0, 0xFFD2BEA3,
        T8rinPatternParameter("sizeVariation", 0.6f, 0f..1f, title = "Size Variation"),
        T8rinPatternParameter("finePebbles", 0.65f, 0.1f..1f, title = "Fine Pebbles"),
        T8rinPatternParameter("veinFrequency", 0.25f, 0f..0.72f, title = "Vein Frequency"),
        patternSeed
    ),
    TravertinePools(
        1f, 0xFF286A75, 0xFF5DA299, 0xFFC6C59A, 0xFFF0D9A4,
        T8rinPatternParameter("terraceSpacing", 0.15f, 0.065f..0.28f, title = "Terrace Spacing"),
        T8rinPatternParameter("rimWidth", 0.11f, 0.03f..0.26f, title = "Rim Width"),
        T8rinPatternParameter("meander", 0.7f, 0f..1f, title = "Meander"),
        patternSeed,
        hasRotation = true
    ),
    TidepoolStars(
        1f, 0xFF994931, 0xFFCA794C, 0xFFE4B282, 0xFFF5D6A2,
        T8rinPatternParameter("rowSpacing", 0.095f, 0.045f..0.18f, title = "Row Spacing"),
        T8rinPatternParameter("spineSize", 0.3f, 0.12f..0.44f, title = "Spine Size"),
        T8rinPatternParameter("skinRoughness", 0.58f, 0f..1f, title = "Skin Roughness"),
        patternSeed
    ),
    WaveCutCliffs(
        1f, 0xFF536668, 0xFF95846E, 0xFFC7A88B, 0xFFE0C2A8,
        T8rinPatternParameter("grooveSpacing", 0.13f, 0.065f..0.29f, title = "Groove Spacing"),
        T8rinPatternParameter("channelDepth", 0.72f, 0.05f..1f, title = "Channel Depth"),
        T8rinPatternParameter("wetPatches", 0.35f, 0f..1f, title = "Wet Patches"),
        patternSeed,
        hasRotation = true
    ),
    SailingRegatta(
        1f, 0xFF8E4A35, 0xFFC4A477, 0xFF347C79, 0xFFD6C69D,
        T8rinPatternParameter("paintWear", 0.45f, 0.08f..0.9f, title = "Paint Wear"),
        T8rinPatternParameter("scratchDensity", 0.4f, 0.02f..0.95f, title = "Scratch Density"),
        patternSeed,
        hasRotation = true
    ),
    BarnacleColony(
        1f, 0xFF6D6556, 0xFF9D947B, 0xFFC2B7A2, 0xFFE2D4B9,
        T8rinPatternParameter("crowding", 0.68f, 0.25f..1f, title = "Crowding"),
        T8rinPatternParameter("diameterVariation", 0.57f, 0.05f..0.95f, title = "Diameter Variation"),
        T8rinPatternParameter("shellRibs", 0.65f, 0.05f..1f, title = "Shell Ribs"),
        patternSeed
    ),
    FlyingPetrels(
        1f, 0xFF455A64, 0xFF829497, 0xFFB1B9A2, 0xFFD8CBB0,
        T8rinPatternParameter("barbSpacing", 0.02f, 0.008f..0.04f, title = "Barb Spacing"),
        T8rinPatternParameter("barbAngle", 39f, 18f..64f, title = "Barb Angle"),
        T8rinPatternParameter("splitFrequency", 0.35f, 0.02f..0.92f, title = "Split Frequency"),
        patternSeed,
        hasRotation = true
    ),
    MoonPhases(
        1f, 0xFF34343B, 0xFF6C6260, 0xFFA09687, 0xFFD2C2AB,
        T8rinPatternParameter("clastSize", 0.14f, 0.055f..0.26f, title = "Clast Size"),
        T8rinPatternParameter("dustFraction", 0.39f, 0f..0.85f, title = "Dust Fraction"),
        T8rinPatternParameter("matrixWidth", 0.08f, 0.02f..0.22f, title = "Matrix Width"),
        patternSeed
    ),
    SiderealTrails(
        1f, 0xFF152638, 0xFF416079, 0xFFAA8E6D, 0xFFE7D9AD,
        T8rinPatternParameter("exposureLength", 0.58f, 0.08f..1f, title = "Exposure Length"),
        T8rinPatternParameter("starDensity", 68f, 24f..104f, integer = true, title = "Star Density"),
        T8rinPatternParameter("brightnessSpread", 0.57f, 0.05f..1f, title = "Brightness Spread"),
        patternSeed,
        hasRotation = true
    ),
    OrionChart(
        1f, 0xFF152F40, 0xFF436373, 0xFFBCA879, 0xFFEDE3B4,
        T8rinPatternParameter("starDensity", 17f, 8f..27f, integer = true, title = "Star Density"),
        T8rinPatternParameter("groupRadius", 0.17f, 0.06f..0.32f, title = "Group Radius"),
        T8rinPatternParameter("linkLength", 0.77f, 0.36f..1.24f, title = "Link Length"),
        patternSeed
    ),
    MeteorShower(
        1f, 0xFF162735, 0xFF314B65, 0xFF98ACAD, 0xFFF3DBAC,
        T8rinPatternParameter("trailLength", 0.45f, 0.12f..0.86f, title = "Trail Length"),
        T8rinPatternParameter("trailDensity", 12f, 5f..19f, integer = true, title = "Trail Density"),
        T8rinPatternParameter("angularSpread", 17f, 0f..45f, title = "Angular Spread"),
        patternSeed,
        hasRotation = true
    ),
    ClockworkOrrery(
        1f, 0xFF574B39, 0xFF9B794C, 0xFFC2A370, 0xFFE6C792,
        T8rinPatternParameter("toothPitch", 0.074f, 0.035f..0.14f, title = "Tooth Pitch"),
        T8rinPatternParameter("toothHeight", 0.68f, 0.1f..1f, title = "Tooth Height"),
        T8rinPatternParameter("crestWidth", 0.25f, 0.05f..0.44f, title = "Crest Width"),
        hasRotation = true
    ),
    CometPlume(
        1f, 0xFF132C3D, 0xFF385B74, 0xFF80A9AF, 0xFFE5DDB0,
        T8rinPatternParameter("streamFrequency", 7f, 3f..13f, integer = true, title = "Stream Frequency"),
        T8rinPatternParameter("fadeLength", 0.72f, 0.18f..1f, title = "Fade Length"),
        T8rinPatternParameter("feathering", 0.68f, 0.05f..1f, title = "Feathering"),
        patternSeed,
        hasRotation = true
    ),
    BinarySunset(
        1f, 0xFF263649, 0xFF86526A, 0xFFD89071, 0xFFF5D49D,
        T8rinPatternParameter("sunDiameter", 21.6f, 12f..30f, title = "Sun Diameter"),
        T8rinPatternParameter("sunDistance", 20.2071769f, 12f..36f, title = "Distance Between Suns"),
        T8rinPatternParameter("ridges", 4f, 1f..6f, integer = true, title = "Ridge Count"),
        T8rinPatternParameter("relief", 100f, 25f..180f, integer = true, title = "Ridge Height"),
        patternSeed,
        hasScale = false
    ),
    PivotFields(
        1f, 0xFF647855, 0xFFA5A176, 0xFFBFB891, 0xFFE0D8AB,
        T8rinPatternParameter("fieldSize", 0.26f, 0.15f..0.43f, title = "Field Size"),
        T8rinPatternParameter("furrowPitch", 0.013f, 0.006f..0.032f, title = "Furrow Pitch"),
        T8rinPatternParameter("sectorAngle", 82f, 17f..155f, title = "Sector Angle"),
        patternSeed
    ),
    AlluvialBends(
        1f, 0xFF315B69, 0xFF698E99, 0xFFB3A377, 0xFFD8C69D,
        T8rinPatternParameter("riverWidth", 0.1f, 0.035f..0.23f, title = "River Width"),
        T8rinPatternParameter("bendRadius", 0.44f, 0.1f..0.82f, title = "Bend Radius"),
        T8rinPatternParameter("depositSpacing", 0.055f, 0.023f..0.1f, title = "Deposit Spacing"),
        patternSeed,
        hasRotation = true
    ),
    RakedSandGarden(
        1f, 0xFF53605C, 0xFFA29978, 0xFFC4BC95, 0xFFE5DCB4,
        T8rinPatternParameter("stoneFrequency", 5f, 2.5f..8f, title = "Stone Frequency"),
        T8rinPatternParameter("rakePitch", 0.017f, 0.009f..0.036f, title = "Rake Pitch"),
        T8rinPatternParameter("deflection", 0.67f, 0.1f..1f, title = "Deflection"),
        patternSeed
    ),
    BalloonFestival(
        1f, 0xFF926347, 0xFFC07861, 0xFFD7B58D, 0xFF598A91,
        T8rinPatternParameter("goreWidth", 0.13f, 0.07f..0.26f, title = "Gore Width"),
        T8rinPatternParameter("goreFullness", 0.65f, 0f..1f, title = "Gore Fullness"),
        T8rinPatternParameter("stitchPitch", 0.016f, 0.008f..0.034f, title = "Stitch Pitch"),
        hasRotation = true
    ),
    HarborLight(
        1f, 0xFF17484E, 0xFF407D83, 0xFF9DB3AB, 0xFFE5BC78,
        T8rinPatternParameter("flutePitch", 0.066f, 0.032f..0.14f, title = "Flute Pitch"),
        T8rinPatternParameter("refraction", 0.64f, 0.08f..1f, title = "Refraction"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    PaperLanterns(
        1f, 0xFF7C5840, 0xFFC08D62, 0xFFD9B68A, 0xFFF0DCB0,
        T8rinPatternParameter("ribPitch", 0.12f, 0.055f..0.23f, title = "Rib Pitch"),
        T8rinPatternParameter("paperDensity", 0.55f, 0.1f..0.95f, title = "Paper Density"),
        T8rinPatternParameter("translucency", 0.64f, 0.1f..1f, title = "Translucency"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    ParasolMarket(
        1f, 0xFF354F53, 0xFFAD6455, 0xFFD3A378, 0xFFE1C69A,
        T8rinPatternParameter("panelCount", 10f, 5f..16f, integer = true, title = "Panel Count"),
        T8rinPatternParameter("overlap", 0.6f, 0.2f..0.92f, title = "Overlap"),
        T8rinPatternParameter("pleatDepth", 0.58f, 0.08f..1f, title = "Pleat Depth"),
        patternSeed
    ),
    BackgammonPoints(
        1f, 0xFF685141, 0xFFB08764, 0xFFCCC0A0, 0xFFE0C7A3,
        T8rinPatternParameter("wedgeLength", 0.81f, 0.35f..0.99f, title = "Wedge Length"),
        T8rinPatternParameter("insetWidth", 0.73f, 0.28f..0.98f, title = "Inset Width"),
        T8rinPatternParameter("grainContrast", 0.62f, 0.05f..1f, title = "Grain Contrast"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    DominoTable(
        1f, 0xFF3E3029, 0xFF856647, 0xFFD2B385, 0xFFF1E6C6,
        T8rinPatternParameter("inlayAspect", 1.7f, 0.85f..2.9f, title = "Inlay Aspect"),
        T8rinPatternParameter("jointWidth", 0.022f, 0.006f..0.08f, title = "Joint Width"),
        T8rinPatternParameter("pegSize", 0.065f, 0.025f..0.14f, title = "Peg Size"),
        patternSeed,
        hasRotation = true
    ),
    PlayingCardSuits(
        1f, 0xFF325B5D, 0xFFB85F4F, 0xFFC9AD80, 0xFFE5CFAA,
        T8rinPatternParameter("punchShape", 2f, 1f..3f, integer = true, title = "Punch Shape"),
        T8rinPatternParameter("bridgeWidth", 0.22f, 0.06f..0.49f, title = "Bridge Width"),
        T8rinPatternParameter("shadowDepth", 0.49f, 0.03f..1f, title = "Shadow Depth"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    VinylCrate(
        1f, 0xFF10202B, 0xFF344553, 0xFF64818A, 0xFFCFCAB3,
        T8rinPatternParameter("groovePitch", 0.012f, 0.006f..0.025f, title = "Groove Pitch"),
        T8rinPatternParameter("grooveModulation", 0.5f, 0.02f..1f, title = "Groove Modulation"),
        T8rinPatternParameter("dustSpecks", 0.25f, 0f..0.95f, title = "Dust Specks"),
        hasRotation = true
    ),
    MusicBoxRoll(
        1f, 0xFF3C403A, 0xFF8B856B, 0xFFC7B98B, 0xFFE3D5AC,
        T8rinPatternParameter("trackCount", 16f, 6f..28f, integer = true, title = "Track Count"),
        T8rinPatternParameter("punchDensity", 0.49f, 0.12f..0.91f, title = "Punch Density"),
        T8rinPatternParameter("slotLength", 0.49f, 0.14f..0.88f, title = "Slot Length"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    ZipperTape(
        1f, 0xFF304845, 0xFF667568, 0xFFA98C60, 0xFFDDC18A,
        T8rinPatternParameter("toothPitch", 0.04f, 0.022f..0.077f, title = "Tooth Pitch"),
        T8rinPatternParameter("tapeWidth", 0.73f, 0.4f..0.93f, title = "Tape Width"),
        T8rinPatternParameter("toothHeight", 0.58f, 0.2f..0.87f, title = "Tooth Height"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    BobbinLace(
        1f, 0xFF264546, 0xFF698075, 0xFFBAAD89, 0xFFEFDFC0,
        T8rinPatternParameter("meshPitch", 0.2f, 0.12f..0.36f, title = "Mesh Pitch"),
        T8rinPatternParameter("threadThickness", 0.005f, 0.002f..0.012f, title = "Thread Thickness"),
        T8rinPatternParameter("scallopDepth", 0.2f, 0.04f..0.41f, title = "Scallop Depth"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    MarquetryCompass(
        1f, 0xFF42342F, 0xFF815C42, 0xFFB89166, 0xFFE2CFA6,
        T8rinPatternParameter("pointCount", 8f, 4f..14f, integer = true, title = "Point Count"),
        T8rinPatternParameter("inlayWidth", 0.014f, 0.004f..0.045f, title = "Inlay Width"),
        T8rinPatternParameter("grainContrast", 0.62f, 0.05f..1f, title = "Grain Contrast"),
        placement = T8rinPatternPlacement.PhaseXY
    ),
    WaffleIron(
        1f, 0xFF825238, 0xFFA87046, 0xFFC69560, 0xFFE4BC82,
        T8rinPatternParameter("cellDepth", 0.73f, 0.08f..1f, title = "Cell Depth"),
        T8rinPatternParameter("rimWidth", 0.18f, 0.06f..0.35f, title = "Rim Width"),
        T8rinPatternParameter("browning", 0.59f, 0.04f..1f, title = "Browning"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    CitrusWheels(
        1f, 0xFFB9653A, 0xFFE99853, 0xFFF4B875, 0xFFF9D499,
        T8rinPatternParameter("vesicleSize", 0.056f, 0.027f..0.095f, title = "Vesicle Size"),
        T8rinPatternParameter("membraneWidth", 0.018f, 0.004f..0.045f, title = "Membrane Width"),
        T8rinPatternParameter("translucency", 0.64f, 0.08f..0.98f, title = "Translucency"),
        patternSeed
    ),
    SaltedPretzels(
        1f, 0xFF6E4631, 0xFFB87948, 0xFFD19D65, 0xFFF2DFBA,
        T8rinPatternParameter("saltSize", 0.012f, 0.005f..0.028f, title = "Salt Size"),
        T8rinPatternParameter("blisterDensity", 0.48f, 0.08f..0.93f, title = "Blister Density"),
        T8rinPatternParameter("toasting", 0.61f, 0.05f..1f, title = "Toasting"),
        patternSeed
    ),
    LiquoriceAllsorts(
        1f, 0xFF283D44, 0xFFCA8F98, 0xFFE8BD7E, 0xFF74ACAA,
        T8rinPatternParameter("sliceSize", 0.22f, 0.13f..0.37f, title = "Slice Size"),
        T8rinPatternParameter("layerCount", 5f, 2f..9f, integer = true, title = "Layer Count"),
        T8rinPatternParameter("ringFraction", 0.28f, 0.02f..0.85f, title = "Ring Fraction"),
        patternSeed
    ),
    RavioliStamp(
        1f, 0xFF85572F, 0xFFBF8B52, 0xFFE5BE7B, 0xFFF8E4B6,
        T8rinPatternParameter("crimpPitch", 0.019f, 0.01f..0.033f, title = "Crimp Pitch"),
        T8rinPatternParameter("pressDepth", 0.68f, 0.04f..1f, title = "Press Depth"),
        T8rinPatternParameter("flourDust", 0.39f, 0f..1f, title = "Flour Dust"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    CameoBrocade(
        1f, 0xFF2F5659, 0xFF807969, 0xFFC68678, 0xFFE4CF9F,
        T8rinPatternParameter("medallionSize", 0.81f, 0.5f..0.96f, title = "Medallion Size"),
        T8rinPatternParameter("ribPitch", 0.011f, 0.005f..0.025f, title = "Rib Pitch"),
        T8rinPatternParameter("reliefHeight", 0.66f, 0.1f..1f, title = "Relief Height"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    BowTiePatchwork(
        1f, 0xFF476068, 0xFFA3765B, 0xFFBAA681, 0xFFD9C8A7,
        T8rinPatternParameter("knotWidth", 0.2f, 0.09f..0.34f, title = "Knot Width"),
        T8rinPatternParameter("stitchLength", 0.028f, 0.012f..0.055f, title = "Stitch Length"),
        T8rinPatternParameter("fabricVariation", 0.65f, 0f..1f, title = "Fabric Variation"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TasselTrim(
        1f, 0xFF305052, 0xFF997044, 0xFFCD8A5F, 0xFFE2BA8C,
        T8rinPatternParameter("tasselLength", 0.68f, 0.34f..0.86f, title = "Tassel Length"),
        T8rinPatternParameter("flare", 0.64f, 0.1f..1f, title = "Flare"),
        T8rinPatternParameter("rowDensity", 5f, 3f..8f, integer = true, title = "Row Density"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    MillefioriCanes(
        1f, 0xFF36565B, 0xFFA96B62, 0xFFEAC789, 0xFF86A69F,
        T8rinPatternParameter("petalCount", 7f, 4f..12f, integer = true, title = "Petal Count"),
        T8rinPatternParameter("diameterVariation", 0.52f, 0.05f..0.89f, title = "Diameter Variation"),
        T8rinPatternParameter("glassCompression", 0.3f, 0.01f..0.78f, title = "Glass Compression"),
        patternSeed
    ),
    GreekMeander(
        1f, 0xFF354E53, 0xFF688182, 0xFFB88C58, 0xFFE6CFA2,
        T8rinPatternParameter("meanderPitch", 0.16f, 0.09f..0.3f, title = "Meander Pitch"),
        T8rinPatternParameter("borderHeight", 0.22f, 0.12f..0.39f, title = "Border Height"),
        T8rinPatternParameter("lineWidth", 0.051f, 0.023f..0.09f, title = "Line Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PaperChainGarland(
        1f, 0xFF2F4D50, 0xFFA8926F, 0xFFD6BC91, 0xFFF2DEB4,
        T8rinPatternParameter("cutLength", 0.8f, 0.48f..0.94f, title = "Cut Length"),
        T8rinPatternParameter("slitOpening", 0.34f, 0.09f..0.59f, title = "Slit Opening"),
        T8rinPatternParameter("bridgeWidth", 0.14f, 0.04f..0.28f, title = "Bridge Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    RibbonCockade(
        1f, 0xFF854A50, 0xFFAC6971, 0xFFD49A94, 0xFFF0C4AA,
        T8rinPatternParameter("pleatCount", 29f, 12f..53f, integer = true, title = "Pleat Count"),
        T8rinPatternParameter("foldDepth", 0.7f, 0.08f..1f, title = "Fold Depth"),
        T8rinPatternParameter("highlightWidth", 0.18f, 0.04f..0.39f, title = "Highlight Width"),
        patternSeed,
        hasRotation = true
    ),
    VenetianShutters(
        1f, 0xFF233D41, 0xFF38645D, 0xFF689187, 0xFFA5A996,
        T8rinPatternParameter("slatTilt", 29f, 6f..68f, title = "Slat Tilt"),
        T8rinPatternParameter("slatWidth", 0.077f, 0.04f..0.16f, title = "Slat Width"),
        T8rinPatternParameter("lightGap", 0.105f, 0.025f..0.31f, title = "Light Gap"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    SandstoneArcade(
        1f, 0xFF8E7661, 0xFFB69877, 0xFFD8BE9A, 0xFFE8CEAB,
        T8rinPatternParameter("archRadius", 0.44f, 0.25f..0.49f, title = "Arch Radius"),
        T8rinPatternParameter("voussoirCount", 11f, 5f..18f, integer = true, title = "Voussoir Count"),
        T8rinPatternParameter("jointWidth", 0.018f, 0.005f..0.041f, title = "Joint Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    GearBlueprint(
        1f, 0xFF53666A, 0xFF889797, 0xFFBABCAB, 0xFFE6D7B2,
        T8rinPatternParameter("threadPitch", 0.082f, 0.04f..0.16f, title = "Thread Pitch"),
        T8rinPatternParameter("helixAngle", 24f, 7f..52f, title = "Helix Angle"),
        T8rinPatternParameter("chamferWidth", 0.2f, 0.05f..0.36f, title = "Chamfer Width"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    AdmissionTickets(
        1f, 0xFF665D4F, 0xFFA98965, 0xFFD0B28D, 0xFFE0C7A2,
        T8rinPatternParameter("holePitch", 0.046f, 0.021f..0.08f, title = "Hole Pitch"),
        T8rinPatternParameter("bridgeWidth", 0.37f, 0.09f..0.72f, title = "Bridge Width"),
        T8rinPatternParameter("tornFraction", 0.3f, 0.01f..0.92f, title = "Torn Fraction"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    SawtoothRoofscape(
        1f, 0xFF304E58, 0xFF698A8E, 0xFFA4B5A8, 0xFFC8C5A1,
        T8rinPatternParameter("roofAngle", 28f, 8f..62f, title = "Roof Angle"),
        T8rinPatternParameter("mullionWidth", 0.023f, 0.007f..0.053f, title = "Mullion Width"),
        T8rinPatternParameter("glassFrost", 0.45f, 0.02f..0.93f, title = "Glass Frost"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    FanVault(
        1f, 0xFF727361, 0xFFA5A387, 0xFFD0C3A1, 0xFFE8D7B0,
        T8rinPatternParameter("ribCount", 9f, 4f..15f, integer = true, title = "Rib Count"),
        T8rinPatternParameter("fanSpread", 0.8f, 0.42f..1.04f, title = "Fan Spread"),
        T8rinPatternParameter("ribHeight", 0.63f, 0.04f..1f, title = "Rib Height"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    WoodcutSwells(
        1f, 0xFF203C3C, 0xFF4B6660, 0xFFC6B987, 0xFFE8D6AC,
        T8rinPatternParameter("hatchPitch", 0.024f, 0.012f..0.05f, title = "Hatch Pitch"),
        T8rinPatternParameter("cutWidth", 0.5f, 0.17f..0.83f, title = "Cut Width"),
        patternSeed,
        hasRotation = true
    ),
    ApartmentPlan(
        1f, 0xFF535954, 0xFF8B8B77, 0xFFB7AF95, 0xFFD2C2A1,
        T8rinPatternParameter("slabAspect", 1.85f, 0.94f..2.8f, title = "Slab Aspect"),
        T8rinPatternParameter("crampFrequency", 0.63f, 0.08f..0.97f, title = "Cramp Frequency"),
        T8rinPatternParameter("edgeChips", 0.54f, 0.02f..1f, title = "Edge Chips"),
        patternSeed,
        hasRotation = true
    ),
    RooftopTanks(
        1f, 0xFF734D3F, 0xFFAE6C49, 0xFF578779, 0xFF9EB19A,
        T8rinPatternParameter("sheetWidth", 0.27f, 0.13f..0.43f, title = "Sheet Width"),
        T8rinPatternParameter("patinaCoverage", 0.55f, 0.06f..0.94f, title = "Patina Coverage"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    BookclothSpines(
        1f,
        0xFF29423F,
        0xFF839D89,
        0xFFB29C70,
        0xFFE4D1A8,
        T8rinPatternParameter("weavePitch", 0.011f, 0.006f..0.024f, title = "Weave Pitch"),
        T8rinPatternParameter("coatingThickness", 0.52f, 0.04f..0.94f, title = "Coating Thickness"),
        T8rinPatternParameter("foldWear", 0.45f, 0.01f..1f, title = "Fold Wear"),
        hasRotation = true
    ),
    HarbourBunting(
        1f,
        0xFF475550,
        0xFFAC8868,
        0xFFD2BD96,
        0xFFF5E9CC,
        T8rinPatternParameter("panelWidth", 0.2f, 0.11f..0.35f, title = "Panel Width"),
        T8rinPatternParameter("stitchPitch", 0.016f, 0.007f..0.031f, title = "Stitch Pitch"),
        T8rinPatternParameter("clothTranslucency", 0.4f, 0.03f..0.88f, title = "Cloth Translucency"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    PantographLinkage(
        1f, 0xFF385353, 0xFF786C52, 0xFFB49562, 0xFFD7BD8E,
        T8rinPatternParameter("openingAngle", 37f, 18f..62f, title = "Opening Angle"),
        T8rinPatternParameter("barWidth", 0.011f, 0.005f..0.023f, title = "Bar Width"),
        T8rinPatternParameter("rivetRadius", 0.015f, 0.006f..0.027f, title = "Rivet Radius"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    DualTrace(
        1f, 0xFF17373B, 0xFF31706E, 0xFF77A89B, 0xFFD3C99A,
        T8rinPatternParameter("tracePhase", 0.24f, 0f..0.88f, title = "Trace Phase"),
        T8rinPatternParameter("signalPeriod", 0.3f, 0.14f..0.57f, title = "Signal Period"),
        T8rinPatternParameter("afterglow", 0.49f, 0.03f..1f, title = "Afterglow"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    StressFringes(
        1.75f, 0xFF18132E, 0xFF235CA3, 0xFFE98B55, 0xFFF5E6A7,
        T8rinPatternParameter("intensity", 4.9f, 1f..9f, title = "Load"),
        hasRotation = true
    ),
    WindBarbs(
        1f, 0xFF40534F, 0xFF778970, 0xFFC8C8A7, 0xFFE8E0C5,
        T8rinPatternParameter("hatchLength", 0.61f, 0.18f..0.95f, title = "Hatch Length"),
        T8rinPatternParameter("strokeDensity", 37f, 18f..55f, integer = true, title = "Stroke Density"),
        T8rinPatternParameter("vortexRadius", 0.28f, 0.09f..0.52f, title = "Vortex Radius"),
        patternSeed
    ),
    AlignmentNomogram(
        1f, 0xFF636963, 0xFF9A9B83, 0xFFD7CFB2, 0xFFE9DEBC,
        T8rinPatternParameter("scaleCurvature", 0.66f, 0.04f..1f, title = "Scale Curvature"),
        T8rinPatternParameter("tickPitch", 0.027f, 0.012f..0.056f, title = "Tick Pitch"),
        T8rinPatternParameter("tickLength", 0.03f, 0.009f..0.066f, title = "Tick Length"),
        hasRotation = true
    ),
    VacuumTriodes(
        1f, 0xFF29363B, 0xFF566368, 0xFFB57956, 0xFFE9B379,
        T8rinPatternParameter("helixPitch", 0.083f, 0.039f..0.16f, title = "Helix Pitch"),
        T8rinPatternParameter("layerGap", 0.24f, 0.04f..0.49f, title = "Layer Gap"),
        T8rinPatternParameter("filamentHeat", 0.68f, 0.02f..1f, title = "Filament Heat"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    BasePairs(
        1f, 0xFF2A4247, 0xFF907561, 0xFFCBA171, 0xFF75A79A,
        T8rinPatternParameter("helixPitch", 0.32f, 0.16f..0.52f, title = "Helix Pitch"),
        T8rinPatternParameter("neighbourPhase", 0.36f, 0f..0.88f, title = "Neighbour Phase"),
        T8rinPatternParameter("rungFrequency", 10f, 4f..19f, integer = true, title = "Rung Frequency"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    HarmonicSpectrogram(
        1.45f, 0xFF14162F, 0xFF314A78, 0xFFC5666D, 0xFFF9CB76,
        T8rinPatternParameter("intensity", 1.2f, 0.5f..2f, title = "Harmonic Gain"),
        T8rinPatternParameter("seed", 3f, 0f..10000f, integer = true),
        hasRotation = true
    ),
    GelBands(
        1f, 0xFF152C37, 0xFF2B5260, 0xFF68A2A4, 0xFFC0D0AD,
        T8rinPatternParameter("laneCount", 14f, 5f..23f, integer = true, title = "Lane Count"),
        T8rinPatternParameter("bandWidth", 0.55f, 0.18f..0.91f, title = "Band Width"),
        T8rinPatternParameter("bandBlur", 0.36f, 0.03f..0.96f, title = "Band Blur"),
        patternSeed,
        hasRotation = true
    ),
    Stereonet(
        1f, 0xFF32565A, 0xFF76918A, 0xFFC4B28D, 0xFFE2CD9D,
        T8rinPatternParameter("arcCount", 10f, 5f..19f, integer = true, title = "Arc Count"),
        T8rinPatternParameter("curvature", 0.62f, 0.04f..1f, title = "Curvature"),
        T8rinPatternParameter("threadWidth", 0.0045f, 0.002f..0.011f, title = "Thread Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PressureDials(
        1f, 0xFF565C5A, 0xFF848983, 0xFFB2B1A3, 0xFFE5DDC5,
        T8rinPatternParameter("spotOverlap", 0.44f, 0.15f..0.72f, title = "Spot Overlap"),
        T8rinPatternParameter("grindingLines", 23f, 9f..36f, integer = true, title = "Grinding Lines"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    AirfoilStreamlines(
        1f, 0xFF26505B, 0xFF44727B, 0xFF88ABA3, 0xFFC3CAAC,
        T8rinPatternParameter("linePitch", 0.031f, 0.014f..0.061f, title = "Line Pitch"),
        T8rinPatternParameter("deflection", 0.58f, 0.05f..1f, title = "Deflection"),
        T8rinPatternParameter("wakeLength", 0.38f, 0.12f..0.69f, title = "Wake Length"),
        patternSeed,
        hasRotation = true
    ),
    MolecularModel(
        1f, 0xFF53675B, 0xFF8F917B, 0xFFCABF9C, 0xFFE8DCC1,
        T8rinPatternParameter("latticePitch", 0.104f, 0.056f..0.18f, title = "Lattice Pitch"),
        T8rinPatternParameter("defectFrequency", 0.43f, 0.01f..0.94f, title = "Defect Frequency"),
        T8rinPatternParameter("nodeSize", 0.013f, 0.004f..0.027f, title = "Node Size"),
        patternSeed
    ),
    MarshHeron(
        1f, 0xFF1C3737, 0xFF4D6554, 0xFFB69D60, 0xFFDFC98B,
        T8rinPatternParameter("reedCount", 12f, 5f..22f, title = "Stem Density"),
        T8rinPatternParameter("reedTilt", 0.38f, 0.05f..0.85f, title = "Stem Tilt"),
        T8rinPatternParameter("internode", 0.26f, 0.11f..0.45f, title = "Internode Length"),
        patternSeed,
        hasRotation = true
    ),
    SwitchbackPass(
        1f, 0xFF443D3C, 0xFF726153, 0xFF9E8D76, 0xFFD0B89B,
        T8rinPatternParameter("rubbleSize", 1f, 0.52f..1.7f, title = "Fragment Size"),
        T8rinPatternParameter("slopeGrade", 0.45f, 0f..1f, title = "Scree Slope"),
        T8rinPatternParameter("gravelShare", 0.58f, 0.09f..0.96f, title = "Fine Gravel"),
        patternSeed
    ),
    CicadaAmber(
        1f, 0xFF213C37, 0xFF506C55, 0xFF92B59D, 0xFFD4B399,
        T8rinPatternParameter("crossVeins", 12f, 6f..24f, title = "Cross Vein Density"),
        T8rinPatternParameter("membraneSheen", 0.58f, 0f..1f, title = "Membrane Iridescence"),
        T8rinPatternParameter("veinWidth", 0.068f, 0.031f..0.13f, title = "Vein Width"),
        patternSeed,
        hasRotation = true
    ),
    Passionflower(
        1f, 0xFF314D4C, 0xFF819B86, 0xFFAB94AD, 0xFFE7DFCB,
        T8rinPatternParameter("flowerPitch", 0.32f, 0.2f..0.49f, title = "Flower Spacing"),
        T8rinPatternParameter("filaments", 51f, 22f..80f, integer = true, title = "Corona Filaments"),
        T8rinPatternParameter("petalLength", 0.48f, 0.32f..0.6f, title = "Petal Length"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    IcebergKeel(
        1f, 0xFF164759, 0xFF367488, 0xFF86B2B7, 0xFFDCE8DC,
        T8rinPatternParameter("bubbleBands", 0.18f, 0.08f..0.36f, title = "Band Spacing"),
        T8rinPatternParameter("bubbleSize", 0.11f, 0.05f..0.22f, title = "Bubble Diameter"),
        T8rinPatternParameter("iceCloud", 0.46f, 0f..1f, title = "Ice Clouding"),
        patternSeed
    ),
    SoundingFlukes(
        1f, 0xFF163E47, 0xFF397774, 0xFF89B0A2, 0xFFE1DFBC,
        T8rinPatternParameter("wakeAngle", 0.78f, 0.35f..1.4f, title = "Wake Angle"),
        T8rinPatternParameter("wakePitch", 0.078f, 0.043f..0.145f, title = "Crest Spacing"),
        T8rinPatternParameter("foamCover", 0.44f, 0.05f..0.94f, title = "Foam Cover"),
        patternSeed,
        hasRotation = true
    ),
    SamaraFlight(
        1f, 0xFF627260, 0xFF9E9E77, 0xFFAC8E54, 0xFFE1C58C,
        T8rinPatternParameter("seedDensity", 4.5f, 2.4f..7f, title = "Samara Density"),
        T8rinPatternParameter("wingSpan", 0.47f, 0.3f..0.62f, title = "Wingspan"),
        T8rinPatternParameter("angleSpread", 0.79f, 0.1f..1f, title = "Angular Spread"),
        patternSeed,
        hasRotation = true
    ),
    OctopusArm(
        1f, 0xFF603442, 0xFF9C5C59, 0xFFCE8D73, 0xFFF0BE98,
        T8rinPatternParameter("cupPitch", 1f, 0.65f..1.55f, title = "Sucker Spacing"),
        T8rinPatternParameter("rimHeight", 0.7f, 0.16f..1f, title = "Rim Height"),
        T8rinPatternParameter("skinFolds", 0.5f, 0f..1f, title = "Skin Folds"),
        patternSeed
    ),
    WardianCase(
        1f, 0xFF4C6B65, 0xFF85998C, 0xFFB4C2B2, 0xFFE0E6D6,
        T8rinPatternParameter("fogAmount", 0.57f, 0.04f..0.95f, title = "Condensation"),
        T8rinPatternParameter("dropSize", 0.13f, 0.055f..0.26f, title = "Droplet Size"),
        T8rinPatternParameter("runWidth", 0.035f, 0.006f..0.085f, title = "Run Width"),
        patternSeed,
        hasRotation = true
    ),
    AntGalleries(
        1f, 0xFF2C211E, 0xFF6B422C, 0xFFA67851, 0xFFD2A16E,
        T8rinPatternParameter("roomSize", 0.115f, 0.05f..0.24f, title = "Chamber Size"),
        T8rinPatternParameter("junctions", 0.68f, 0.03f..0.98f, title = "Branch Probability"),
        T8rinPatternParameter("tunnelWidth", 0.064f, 0.03f..0.13f, title = "Tunnel Width"),
        patternSeed
    ),
    RainShafts(
        1f, 0xFF263F4E, 0xFF607782, 0xFF9BAAAD, 0xFFD4D6C9,
        T8rinPatternParameter("rainTilt", 0.35f, -0.65f..0.85f, title = "Rain Angle"),
        T8rinPatternParameter("rainLength", 0.52f, 0.12f..0.93f, title = "Streak Length"),
        T8rinPatternParameter("veilCover", 0.61f, 0.05f..1f, title = "Rain Density"),
        patternSeed,
        hasRotation = true
    ),
    PitcherPlants(
        1f, 0xFF27413F, 0xFF536B56, 0xFF975E59, 0xFFE0AD7C,
        T8rinPatternParameter("pitcherDensity", 3.6f, 2.2f..5.4f, title = "Pitcher Density"),
        T8rinPatternParameter("cupDepth", 0.7f, 0.46f..0.88f, title = "Cup Depth"),
        T8rinPatternParameter("tendrilReach", 0.53f, 0.15f..0.9f, title = "Tendril Length"),
        patternSeed,
        hasRotation = true
    ),
    PoleFoldShibori(
        1f, 0xFF162D57, 0xFF315C89, 0xFF85A6BA, 0xFFEFE6CF,
        T8rinPatternParameter("tiePitch", 0.072f, 0.036f..0.13f, title = "Binding Pitch"),
        T8rinPatternParameter("foldBunch", 0.6f, 0.1f..1f, title = "Fold Compression"),
        T8rinPatternParameter("dyeBleed", 0.53f, 0.05f..1f, title = "Dye Bleed"),
        patternSeed,
        hasRotation = true
    ),
    PeacockMarbling(
        1f, 0xFF234955, 0xFF349A90, 0xFFE3B775, 0xFFC27369,
        T8rinPatternParameter("combPitch", 0.17f, 0.09f..0.29f, title = "Comb Tooth Pitch"),
        T8rinPatternParameter("combTravel", 0.72f, 0.15f..1f, title = "Comb Travel"),
        T8rinPatternParameter("groundShare", 0.29f, 0.09f..0.56f, title = "Ground Fraction"),
        patternSeed,
        hasRotation = true
    ),
    LogCabinQuilt(
        1f, 0xFF36545B, 0xFF9A6458, 0xFFDAB799, 0xFF8B9C91,
        T8rinPatternParameter("stripCount", 5f, 3f..9f, integer = true, title = "Strip Count"),
        T8rinPatternParameter("seamWidth", 0.045f, 0.012f..0.13f, title = "Seam Width"),
        T8rinPatternParameter("blockTurn", 1f, 0f..1f, integer = true, title = "Block Rotation"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    CoiledRagRug(
        1f, 0xFF4C6069, 0xFFA56057, 0xFFD6A360, 0xFFE1CDB0,
        T8rinPatternParameter("cordWidth", 0.056f, 0.036f..0.11f, title = "Cord Thickness"),
        T8rinPatternParameter("braidRate", 32f, 13f..62f, title = "Braid Frequency"),
        T8rinPatternParameter("channelDepth", 0.58f, 0.06f..1f, title = "Groove Depth"),
        patternSeed,
        hasRotation = true
    ),
    ButtonTufting(
        1f, 0xFF372E48, 0xFF67576E, 0xFF998292, 0xFFC39C73,
        T8rinPatternParameter("diamondAspect", 1.4f, 0.75f..2.2f, title = "Diamond Aspect"),
        T8rinPatternParameter("tuftDepth", 0.74f, 0.08f..1f, title = "Tuft Depth"),
        T8rinPatternParameter("buttonSize", 0.068f, 0.032f..0.12f, title = "Button Diameter"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TornPosterWall(
        1f, 0xFF354E55, 0xFFC07461, 0xFFB9A969, 0xFFE3BE98,
        T8rinPatternParameter("posterLayers", 5f, 2f..7f, integer = true, title = "Paper Layers"),
        T8rinPatternParameter("tearSize", 1f, 0.52f..1.7f, title = "Tear Size"),
        T8rinPatternParameter("edgeFiber", 0.68f, 0.05f..1f, title = "Edge Fibers"),
        patternSeed
    ),
    LatteRosetta(
        1f, 0xFF543228, 0xFF84513C, 0xFFC68E65, 0xFFF1D9AC,
        T8rinPatternParameter("frothSize", 0.15f, 0.065f..0.28f, title = "Bubble Size"),
        T8rinPatternParameter("milkShare", 0.43f, 0.1f..0.85f, title = "Milk Fraction"),
        T8rinPatternParameter("milkCurl", 0.65f, 0.1f..1f, title = "Swirl"),
        patternSeed,
        hasRotation = true
    ),
    SalmonMarbling(
        1f, 0xFFAE4135, 0xFFF99873, 0xFFFFBD9F, 0xFFFFE4C7,
        T8rinPatternParameter("fatWidth", 0.055f, 0.02f..0.15f, title = "Fat Vein Thickness"),
        T8rinPatternParameter("fatForks", 0.34f, 0.03f..1f, title = "Branching"),
        T8rinPatternParameter("layerPitch", 1f, 0.55f..1.6f, title = "Vein Spacing"),
        patternSeed,
        hasRotation = true
    ),
    PomegranateCut(
        1f, 0xFF681D37, 0xFFB43F50, 0xFFD2776E, 0xFFF2C094,
        T8rinPatternParameter("arilSize", 1f, 0.55f..1.7f, title = "Aril Size"),
        T8rinPatternParameter("septaWidth", 0.052f, 0.015f..0.14f, title = "Pith Width"),
        T8rinPatternParameter("arilGloss", 0.74f, 0.05f..1f, title = "Aril Gloss"),
        patternSeed
    ),
    LetterpressOverprint(
        1.7f, 0xFFEBDAB3, 0xFFEF7660, 0xFF107D83, 0xFF283F51,
        T8rinPatternParameter("offset", 0.018f, -0.12f..0.12f, title = "Ink Misregistration"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PaperQuilling(
        1f, 0xFF4D4D46, 0xFF83988B, 0xFFC28272, 0xFFE1BA8E,
        T8rinPatternParameter("coilSize", 1f, 0.55f..1.7f, title = "Roll Size"),
        T8rinPatternParameter("windPitch", 0.085f, 0.045f..0.15f, title = "Winding Pitch"),
        T8rinPatternParameter("paperGauge", 0.19f, 0.07f..0.38f, title = "Paper Thickness"),
        patternSeed
    ),
    GoldLeafTransfer(
        1f, 0xFF71271E, 0xFFB06B37, 0xFFC99940, 0xFFFFE4A2,
        T8rinPatternParameter("gildingWear", 0.37f, 0.24f..0.6f, title = "Leaf Wear"),
        T8rinPatternParameter("foilCreases", 0.85f, 0.05f..1f, title = "Crease Relief"),
        T8rinPatternParameter("leafSize", 1f, 0.52f..1.8f, title = "Leaf Size"),
        patternSeed
    ),
    CaneWebbing(
        1f, 0xFF282320, 0xFF634A34, 0xFFAC7C48, 0xFFE5C58A,
        T8rinPatternParameter("reedWidth", 0.105f, 0.06f..0.18f, title = "Cane Width"),
        T8rinPatternParameter("weaveDepth", 0.9f, 0.05f..1f, title = "Weave Depth"),
        T8rinPatternParameter("fiberGrain", 0.48f, 0f..1f, title = "Fiber Definition"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PleatedHandFan(
        1f, 0xFF736653, 0xFFA79272, 0xFFD0BB94, 0xFFF1E2BC,
        T8rinPatternParameter("pleatPitch", 0.077f, 0.035f..0.14f, title = "Pleat Spacing"),
        T8rinPatternParameter("pleatDepth", 0.65f, 0.05f..1f, title = "Fold Depth"),
        T8rinPatternParameter("facetBias", 0.64f, 0.25f..0.76f, title = "Fold Asymmetry"),
        patternSeed,
        hasRotation = true
    ),
    TailorTape(
        1f, 0xFF394E51, 0xFF747767, 0xFFC8A06B, 0xFFE9CF9C,
        T8rinPatternParameter("tapeWidth", 0.22f, 0.13f..0.34f, title = "Tape Width"),
        T8rinPatternParameter("tapeBend", 0.22f, 0.04f..0.45f, title = "Ribbon Curvature"),
        T8rinPatternParameter("tickPitch", 0.016f, 0.009f..0.032f, title = "Graduation Pitch"),
        patternSeed,
        hasRotation = true
    ),
    PalmetteFrieze(
        2.1f, 0xFF283D50, 0xFF6B97A1, 0xFFF1BD68, 0xFFDF7D68,
        T8rinPatternParameter("thickness", 0.046f, 0.018f..0.08f, title = "Leaf Thickness"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    Switchyard(
        1f, 0xFF333C39, 0xFF6C6961, 0xFF967252, 0xFFB3B8AE,
        T8rinPatternParameter("tiePitch", 0.16f, 0.095f..0.25f, title = "Sleeper Spacing"),
        T8rinPatternParameter("railGauge", 0.41f, 0.24f..0.59f, title = "Rail Gauge"),
        T8rinPatternParameter("ballastSize", 1f, 0.55f..1.9f, title = "Ballast Size"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    SuspensionSpan(
        1f, 0xFF303B3E, 0xFF66777B, 0xFFA0ACA6, 0xFFE4DFC9,
        T8rinPatternParameter("strandCount", 5f, 3f..9f, integer = true, title = "Strand Count"),
        T8rinPatternParameter("layPitch", 1f, 0.5f..1.8f, title = "Rope Lay"),
        T8rinPatternParameter("wireShine", 0.77f, 0.08f..1f, title = "Wire Shine"),
        patternSeed,
        hasRotation = true
    ),
    RainCrosswalk(
        1f, 0xFF17232B, 0xFF656B68, 0xFFB38C4A, 0xFFF2D98B,
        T8rinPatternParameter("markWidth", 0.52f, 0.16f..0.85f, title = "Stripe Width"),
        T8rinPatternParameter("paintWear", 0.46f, 0.27f..0.68f, title = "Paint Wear"),
        T8rinPatternParameter("roadWetness", 0.29f, 0f..1f, title = "Asphalt Wetness"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    CofferedRotunda(
        1f, 0xFF584C46, 0xFF887866, 0xFFB7A28B, 0xFFE0D2B8,
        T8rinPatternParameter("cofferAspect", 1.3f, 0.72f..1.85f, title = "Coffer Aspect"),
        T8rinPatternParameter("cofferDepth", 0.66f, 0.08f..1f, title = "Recess Depth"),
        T8rinPatternParameter("rimGauge", 0.04f, 0.02f..0.075f, title = "Moulding Width"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    StationCanopy(
        1f, 0xFF2E4748, 0xFF617D78, 0xFF9AAFA4, 0xFFD1D9C6,
        T8rinPatternParameter("meshPitch", 0.093f, 0.047f..0.18f, title = "Mesh Pitch"),
        T8rinPatternParameter("wireWidth", 0.035f, 0.015f..0.08f, title = "Wire Thickness"),
        T8rinPatternParameter("glassHaze", 0.57f, 0.04f..1f, title = "Glass Haze"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PendulumCase(
        1f, 0xFF2C3739, 0xFF716044, 0xFFB09359, 0xFFE1CC91,
        T8rinPatternParameter("linkLength", 0.115f, 0.075f..0.19f, title = "Link Length"),
        T8rinPatternParameter("linkGauge", 0.27f, 0.13f..0.41f, title = "Wire Gauge"),
        T8rinPatternParameter("brassShine", 0.77f, 0.04f..1f, title = "Brass Shine"),
        patternSeed,
        hasRotation = true
    ),
    ScrewBookpress(
        1f, 0xFF472E2D, 0xFF7A4845, 0xFFB16F61, 0xFFE7AD8A,
        T8rinPatternParameter("toolPitch", 0.16f, 0.09f..0.26f, title = "Stamp Spacing"),
        T8rinPatternParameter("stampDepth", 0.72f, 0.08f..1f, title = "Impression Depth"),
        T8rinPatternParameter("hideGrain", 0.52f, 0.03f..1f, title = "Hide Grain"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TheatreWings(
        1f, 0xFF4B3541, 0xFF864D52, 0xFFBC7563, 0xFFE8AC89,
        T8rinPatternParameter("swagPitch", 0.34f, 0.19f..0.55f, title = "Gather Spacing"),
        T8rinPatternParameter("swagDrop", 0.27f, 0.09f..0.47f, title = "Swag Depth"),
        T8rinPatternParameter("drapeFolds", 7f, 4f..13f, integer = true, title = "Fold Density"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    HornGramophone(
        1f, 0xFF67533B, 0xFF9B804E, 0xFFC5A56E, 0xFFE8CD91,
        T8rinPatternParameter("rivetPitch", 0.12f, 0.07f..0.21f, title = "Rivet Pitch"),
        T8rinPatternParameter("hammerMarks", 0.58f, 0.08f..1f, title = "Hammer Marks"),
        T8rinPatternParameter("brassPatina", 0.38f, 0f..1f, title = "Patina"),
        patternSeed,
        hasRotation = true
    ),
    CanalLock(
        1f, 0xFF344748, 0xFF5C7472, 0xFF85948A, 0xFFA07655,
        T8rinPatternParameter("pilePitch", 0.17f, 0.085f..0.3f, title = "Profile Pitch"),
        T8rinPatternParameter("fluteDepth", 0.71f, 0.1f..1f, title = "Rib Depth"),
        T8rinPatternParameter("runLength", 0.68f, 0.15f..1f, title = "Rust Streak Length"),
        patternSeed,
        hasRotation = true
    ),
    FunicularIncline(
        1f, 0xFF253438, 0xFF586567, 0xFF929791, 0xFFC6C5B9,
        T8rinPatternParameter("gearPitch", 0.095f, 0.051f..0.16f, title = "Tooth Pitch"),
        T8rinPatternParameter("toothForm", 0.53f, 0.15f..0.85f, title = "Tooth Profile"),
        T8rinPatternParameter("greaseDepth", 0.44f, 0f..1f, title = "Grease Depth"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    CinemaMarquee(
        1f, 0xFF303F45, 0xFF875A48, 0xFFD59459, 0xFFFFE1A3,
        T8rinPatternParameter("lampPitch", 0.145f, 0.09f..0.22f, title = "Lamp Pitch"),
        T8rinPatternParameter("haloRadius", 0.31f, 0.15f..0.55f, title = "Halo Radius"),
        T8rinPatternParameter("lampVariance", 0.58f, 0f..1f, title = "Brightness Variation"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    SolarProminences(
        1f, 0xFF281E33, 0xFF733335, 0xFFBC503B, 0xFFFBD18A,
        T8rinPatternParameter("loopPitch", 3.6f, 2f..5.8f, title = "Loop Density"),
        T8rinPatternParameter("plumeHeight", 0.79f, 0.35f..1.3f, title = "Arc Height"),
        T8rinPatternParameter("strandWidth", 0.081f, 0.035f..0.16f, title = "Strand Thickness"),
        patternSeed,
        hasRotation = true
    ),
    StellarBowShock(
        1f, 0xFF172B42, 0xFF675572, 0xFFB86F77, 0xFFEAC195,
        T8rinPatternParameter("frontPitch", 0.18f, 0.1f..0.31f, title = "Front Spacing"),
        T8rinPatternParameter("shockBend", 1.1f, 0.2f..1.8f, title = "Front Curvature"),
        T8rinPatternParameter("dustDensity", 0.67f, 0.12f..1f, title = "Dust Density"),
        patternSeed,
        hasRotation = true
    ),
    HourglassNebula(
        1f, 0xFF172837, 0xFF48777B, 0xFFB88273, 0xFFE8B997,
        T8rinPatternParameter("cavitySize", 1f, 0.55f..1.85f, title = "Cavity Size"),
        T8rinPatternParameter("shellWall", 0.09f, 0.035f..0.2f, title = "Shell Thickness"),
        T8rinPatternParameter("gasFilaments", 0.7f, 0.1f..1f, title = "Filaments"),
        patternSeed,
        hasRotation = true
    ),
    RocheLobes(
        1f, 0xFF203347, 0xFF536477, 0xFFBE91A9, 0xFFEDC687,
        T8rinPatternParameter("fociGap", 0.34f, 0.17f..0.52f, title = "Pair Separation"),
        T8rinPatternParameter("massRatio", 0.85f, 0.42f..1.38f, title = "Mass Ratio"),
        T8rinPatternParameter("contourPitch", 0.092f, 0.05f..0.16f, title = "Contour Spacing"),
        patternSeed,
        hasRotation = true
    ),
    BasaltColonnade(
        1f, 0xFF303E46, 0xFF5E6B6F, 0xFF92978C, 0xFFC4BBAA,
        T8rinPatternParameter("columnSize", 1f, 0.55f..1.65f, title = "Column Size"),
        T8rinPatternParameter("heightSpread", 0.66f, 0.06f..1f, title = "Height Variation"),
        T8rinPatternParameter("columnGap", 0.035f, 0.012f..0.1f, title = "Crack Width"),
        patternSeed
    ),
    FaultedStrata(
        1f, 0xFF6E514A, 0xFFAD8070, 0xFFC2A58D, 0xFFD8BE99,
        T8rinPatternParameter("faultSlip", 0.14f, 0f..0.28f, title = "Block Displacement"),
        T8rinPatternParameter("bedCount", 11f, 5f..25f, integer = true, title = "Bed Count"),
        T8rinPatternParameter("faultPitch", 1f, 0.5f..2f, title = "Fault Spacing"),
        patternSeed,
        hasRotation = true
    ),
    GarnetSchist(
        1f, 0xFF283842, 0xFF82918B, 0xFF993D48, 0xFFE4CCAE,
        T8rinPatternParameter("radius", 1f, 0.5f..1.35f, title = "Garnet Size"),
        T8rinPatternParameter("seed", 56f, 0f..10000f, integer = true)
    ),
    OoliticLimestone(
        1f, 0xFF584E45, 0xFFBA9F79, 0xFFE8D5A8, 0xFFA26950,
        T8rinPatternParameter("count", 4f, 2f..7f, integer = true, title = "Shell Count"),
        T8rinPatternParameter("seed", 43f, 0f..10000f, integer = true)
    ),
    TrilobiteImpression(
        1f, 0xFF445258, 0xFF707E7B, 0xFF959E92, 0xFFC3BFA8,
        T8rinPatternParameter("fossilCount", 3.4f, 2f..5.5f, title = "Fossil Density"),
        T8rinPatternParameter("preservation", 0.68f, 0.08f..1f, title = "Preservation"),
        T8rinPatternParameter("fossilRelief", 0.66f, 0.1f..1f, title = "Imprint Relief"),
        patternSeed,
        hasRotation = true
    ),
    DoubleSlit(
        1f, 0xFF273951, 0xFF516D82, 0xFF8DB7B7, 0xFFD9E0BB,
        T8rinPatternParameter("waveLength", 0.114f, 0.067f..0.22f, title = "Wavelength"),
        T8rinPatternParameter("sourceGap", 0.35f, 0.12f..0.63f, title = "Source Separation"),
        T8rinPatternParameter("attenuation", 0.58f, 0.09f..1f, title = "Gmic Param Attenuation"),
        hasRotation = true
    ),
    LensCrossSection(
        1f, 0xFF273257, 0xFF4AA2AC, 0xFFC26E91, 0xFFE8C77D,
        T8rinPatternParameter("fringeRate", 9f, 4f..16f, title = "Fringe Density"),
        T8rinPatternParameter("gapSlope", 0.55f, 0.03f..1f, title = "Gap Variation"),
        T8rinPatternParameter("spectrumWidth", 0.62f, 0.15f..1f, title = "Spectrum Width"),
        patternSeed,
        hasRotation = true
    ),
    IrisDiaphragm(
        1f, 0xFF293C44, 0xFF506973, 0xFF879E99, 0xFFC0C6B9,
        T8rinPatternParameter("bladeCount", 8f, 5f..12f, integer = true, title = "Blade Count"),
        T8rinPatternParameter("aperture", 0.1f, 0.04f..0.23f, title = "Aperture"),
        T8rinPatternParameter("bladeDepth", 0.64f, 0.05f..1f, title = "Blade Overlap"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    EmissionSpectrum(
        1f, 0xFF16242F, 0xFF638FA8, 0xFFABC7A3, 0xFFDFA683,
        T8rinPatternParameter("lineCount", 30f, 12f..60f, integer = true, title = "Line Density"),
        T8rinPatternParameter("lineWidth", 0.065f, 0.022f..0.16f, title = "Line Width"),
        T8rinPatternParameter("doublets", 0.36f, 0f..1f, title = "Doublet Fraction"),
        patternSeed,
        hasRotation = true
    ),
    SchlierenPlume(
        1f, 0xFF45596E, 0xFF7D8997, 0xFFBAC0C3, 0xFFEFDBCB,
        T8rinPatternParameter("flowWidth", 1f, 0.54f..1.75f, title = "Plume Width"),
        T8rinPatternParameter("flowCurl", 0.61f, 0.09f..1f, title = "Curl Strength"),
        T8rinPatternParameter("edgeContrast", 0.85f, 0.19f..1f, title = "Boundary Contrast"),
        patternSeed,
        hasRotation = true
    ),
    HandRadiograph(
        1f, 0xFF261F23, 0xFF855E46, 0xFFBD946F, 0xFFF5D7B1,
        T8rinPatternParameter("strutWidth", 0.12f, 0.05f..0.25f, title = "Strut Thickness"),
        T8rinPatternParameter("poreAspect", 1f, 0.7f..2f, title = "Pore Elongation"),
        T8rinPatternParameter("poreSize", 1f, 0.55f..1.8f, title = "Pore Size"),
        patternSeed
    ),
    LogisticBifurcation(
        1f, 0xFF16293E, 0xFF426377, 0xFF9DAF89, 0xFFE7C27E,
        T8rinPatternParameter("mapIterations", 16f, 8f..28f, integer = true, title = "Iteration Depth"),
        T8rinPatternParameter("sampleDensity", 9f, 4f..14f, integer = true, title = "Sample Density"),
        T8rinPatternParameter("branchContrast", 0.72f, 0.16f..1f, title = "Branch Contrast"),
        patternSeed,
        hasRotation = true
    ),
    SunstoneFeldspar(
        1f, 0xFF744837, 0xFFB87753, 0xFFD69A71, 0xFFF2CA9B,
        T8rinPatternParameter("plateletDensity", 0.48f, 0.08f..0.93f, title = "Platelet Density"),
        T8rinPatternParameter("plateletAlignment", 0.75f, 0.08f..1f, title = "Platelet Alignment"),
        patternSeed
    ),
    RingPunchedSuede(
        1f, 0xFF49312A, 0xFF92664B, 0xFFBE9777, 0xFFD7B593,
        T8rinPatternParameter("broguePitch", 0.21f, 0.13f..0.36f, title = "Brogue Pitch"),
        T8rinPatternParameter("holeDiameter", 0.02f, 0.009f..0.033f, title = "Hole Diameter"),
        T8rinPatternParameter("nap", 0.55f, 0.07f..1f, title = "Nap"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    SpindleMoulding(
        1f, 0xFF674A3F, 0xFF9F7252, 0xFFBF966A, 0xFFE3C49A,
        T8rinPatternParameter("beadPitch", 0.18f, 0.1f..0.31f, title = "Bead Pitch"),
        T8rinPatternParameter("beadSwell", 0.69f, 0.15f..1f, title = "Bead Swell"),
        T8rinPatternParameter("collarWidth", 0.13f, 0.06f..0.22f, title = "Collar Width"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    LenoGauze(
        1f, 0xFF2A4447, 0xFF6A807B, 0xFFB9BDA1, 0xFFE3DABD,
        T8rinPatternParameter("weftPitch", 0.083f, 0.05f..0.14f, title = "Weft Pitch"),
        T8rinPatternParameter("warpTwist", 0.64f, 0.15f..0.94f, title = "Warp Twist"),
        T8rinPatternParameter("yarnWidth", 0.0045f, 0.002f..0.01f, title = "Yarn Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    SoumakBraid(
        1f, 0xFF592F31, 0xFFA14F46, 0xFFC98B60, 0xFFDEBC88,
        T8rinPatternParameter("wrapPitch", 0.078f, 0.045f..0.14f, title = "Wrap Pitch"),
        T8rinPatternParameter("wrapLean", 0.63f, 0.25f..0.92f, title = "Wrap Lean"),
        T8rinPatternParameter("woolHair", 0.51f, 0.03f..0.93f, title = "Wool Hair"),
        hasRotation = true
    ),
    CouchingLoops(
        1f, 0xFF294B4D, 0xFF637168, 0xFFB28C50, 0xFFE6C88B,
        T8rinPatternParameter("loopPitch", 0.24f, 0.14f..0.34f, title = "Loop Pitch"),
        T8rinPatternParameter("cordGauge", 0.009f, 0.004f..0.018f, title = "Cord Gauge"),
        T8rinPatternParameter("tieSpacing", 0.031f, 0.014f..0.062f, title = "Tie Spacing"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    CrazyQuiltSeams(
        1f, 0xFF3C5960, 0xFFA25759, 0xFFD0996E, 0xFFE2C399,
        T8rinPatternParameter("patchSize", 0.22f, 0.13f..0.34f, title = "Patch Size"),
        T8rinPatternParameter("seamFeather", 0.25f, 0.08f..0.43f, title = "Seam Feather"),
        T8rinPatternParameter("stitchDensity", 26f, 13f..42f, integer = true, title = "Stitch Density"),
        patternSeed,
        hasRotation = true
    ),
    PassementerieFrogs(
        1f, 0xFF4B363F, 0xFF795D64, 0xFFAC926B, 0xFFE3C492,
        T8rinPatternParameter("knotPitch", 0.32f, 0.19f..0.48f, title = "Knot Pitch"),
        T8rinPatternParameter("loopSpan", 0.33f, 0.18f..0.42f, title = "Loop Span"),
        T8rinPatternParameter("braidGauge", 0.01f, 0.004f..0.021f, title = "Braid Gauge"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    RyaPile(
        1f, 0xFF3E504D, 0xFF758779, 0xFFB48870, 0xFFD7C2A0,
        T8rinPatternParameter("pileLength", 0.13f, 0.06f..0.23f, title = "Pile Length"),
        T8rinPatternParameter("tuftScatter", 0.6f, 0.05f..0.96f, title = "Tuft Scatter"),
        T8rinPatternParameter("fibreCurl", 0.44f, 0.02f..0.9f, title = "Fibre Curl"),
        patternSeed,
        hasRotation = true
    ),
    OttomanCord(
        1f, 0xFF433D51, 0xFF71566E, 0xFFAD8592, 0xFFD2B4AB,
        T8rinPatternParameter("cordGauge", 0.054f, 0.027f..0.095f, title = "Cord Gauge"),
        T8rinPatternParameter("ribLoft", 0.71f, 0.12f..1f, title = "Rib Loft"),
        T8rinPatternParameter("bindingCount", 10f, 4f..19f, integer = true, title = "Binding Count"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    BattenbergLace(
        1f, 0xFF454B4C, 0xFF7C857B, 0xFFC2C3AC, 0xFFEEE6CC,
        T8rinPatternParameter("medallionPitch", 0.32f, 0.22f..0.48f, title = "Medallion Pitch"),
        T8rinPatternParameter("tapeWidth", 0.023f, 0.01f..0.038f, title = "Tape Width"),
        T8rinPatternParameter("brideCount", 7f, 4f..13f, integer = true, title = "Bride Count"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TatamiInlay(
        1f, 0xFF454D48, 0xFF838767, 0xFFB0AB83, 0xFFD0C59F,
        T8rinPatternParameter("matWidth", 0.27f, 0.18f..0.44f, title = "Mat Width"),
        T8rinPatternParameter("rushPitch", 0.01f, 0.005f..0.023f, title = "Rush Pitch"),
        T8rinPatternParameter("borderWidth", 0.06f, 0.023f..0.11f, title = "Border Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    DarningSampler(
        1f, 0xFF495961, 0xFF8F7E69, 0xFFBD8E76, 0xFFE7BC8D,
        T8rinPatternParameter("patchWidth", 0.59f, 0.3f..0.87f, title = "Patch Width"),
        T8rinPatternParameter("yarnDensity", 15f, 8f..24f, integer = true, title = "Yarn Density"),
        T8rinPatternParameter("frayedEnds", 0.5f, 0.05f..0.92f, title = "Frayed Ends"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    ChenilleRows(
        1f, 0xFF445151, 0xFF6A8279, 0xFFBA9983, 0xFFE2C5A7,
        T8rinPatternParameter("walePitch", 0.102f, 0.06f..0.16f, title = "Wale Pitch"),
        T8rinPatternParameter("pileWidth", 0.62f, 0.28f..0.89f, title = "Pile Width"),
        T8rinPatternParameter("pileFray", 0.67f, 0.05f..0.97f, title = "Pile Fray"),
        patternSeed,
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    SpanishBlackwork(
        1f, 0xFF303638, 0xFF75756C, 0xFFC7B898, 0xFFE3D6B9,
        T8rinPatternParameter("patternPitch", 0.26f, 0.16f..0.4f, title = "Pattern Pitch"),
        T8rinPatternParameter("stitchGauge", 0.003f, 0.0013f..0.007f, title = "Stitch Gauge"),
        T8rinPatternParameter("fillDensity", 0.48f, 0.05f..0.94f, title = "Fill Density"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    ShingleFishscale(
        1f, 0xFF514F4B, 0xFF817469, 0xFFA99B83, 0xFFC8B49B,
        T8rinPatternParameter("shingleWidth", 0.16f, 0.1f..0.25f, title = "Shingle Width"),
        T8rinPatternParameter("scallopDepth", 0.42f, 0.18f..0.62f, title = "Scallop Depth"),
        T8rinPatternParameter("grainWeathering", 0.53f, 0.04f..0.96f, title = "Grain Weathering"),
        patternSeed,
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TwistedPaperCord(
        1f, 0xFF65544A, 0xFF9F8469, 0xFFC8B397, 0xFFE4D4B5,
        T8rinPatternParameter("cordWidth", 0.095f, 0.053f..0.16f, title = "Cord Width"),
        T8rinPatternParameter("twistPitch", 0.083f, 0.037f..0.15f, title = "Twist Pitch"),
        T8rinPatternParameter("creaseDepth", 0.63f, 0.05f..0.96f, title = "Crease Depth"),
        placement = T8rinPatternPlacement.Phase,
        hasRotation = true
    ),
    DrypointBurr(
        1f, 0xFF2C4147, 0xFF707C74, 0xFFBBAE8D, 0xFFE8D8B7,
        T8rinPatternParameter("strokePitch", 0.043f, 0.024f..0.085f, title = "Stroke Pitch"),
        T8rinPatternParameter("burrWidth", 0.18f, 0.04f..0.33f, title = "Burr Width"),
        T8rinPatternParameter("plateTone", 0.38f, 0.02f..0.91f, title = "Plate Tone"),
        patternSeed,
        hasRotation = true
    ),
    MezzotintRocker(
        1f, 0xFF253338, 0xFF52605C, 0xFFA3A38F, 0xFFDED4B4,
        T8rinPatternParameter("rockerTeeth", 65f, 32f..96f, integer = true, title = "Rocker Teeth"),
        T8rinPatternParameter("scrapedLight", 0.52f, 0.12f..0.86f, title = "Scraped Light"),
        T8rinPatternParameter("passAngle", 49f, 21f..78f, title = "Pass Angle"),
        patternSeed,
        hasRotation = true
    ),
    BenDayDots(
        1f, 0xFFE8DCC2, 0xFFC7665E, 0xFF548D91, 0xFF47434E,
        T8rinPatternParameter("screenPitch", 0.042f, 0.022f..0.079f, title = "Screen Pitch"),
        T8rinPatternParameter("inkCoverage", 0.64f, 0.2f..0.9f, title = "Ink Coverage"),
        T8rinPatternParameter("screenAngle", 36f, 14f..62f, title = "Screen Angle"),
        hasRotation = true
    ),
    SplitFountainInk(
        1f, 0xFF303F59, 0xFF5B8E96, 0xFFB96A68, 0xFFE1C9A4,
        T8rinPatternParameter("blendWidth", 0.32f, 0.06f..0.63f, title = "Blend Width"),
        T8rinPatternParameter("rollerPitch", 0.34f, 0.19f..0.55f, title = "Roller Pitch"),
        T8rinPatternParameter("inkSkip", 0.32f, 0.02f..0.9f, title = "Ink Skip"),
        patternSeed,
        hasRotation = true
    ),
    StippleAquatint(
        1f, 0xFF36484A, 0xFF737C68, 0xFFB3AB84, 0xFFDED0AC,
        T8rinPatternParameter("rosinGrain", 0.03f, 0.015f..0.054f, title = "Rosin Grain"),
        T8rinPatternParameter("biteDepth", 0.56f, 0.12f..0.88f, title = "Bite Depth"),
        T8rinPatternParameter("stopoutArea", 0.34f, 0.04f..0.74f, title = "Stopout Area"),
        patternSeed,
        hasRotation = true
    ),
    ChineColle(
        1f, 0xFF655C59, 0xFF9E736D, 0xFFB6B6A2, 0xFFE6D9BB,
        T8rinPatternParameter("paperFragmentSize", 0.28f, 0.15f..0.44f, title = "Paper Fragment Size"),
        T8rinPatternParameter("deckleDepth", 0.52f, 0.06f..0.95f, title = "Deckle Depth"),
        T8rinPatternParameter("inkVeil", 0.46f, 0.05f..0.92f, title = "Ink Veil"),
        patternSeed,
        hasRotation = true
    ),
    DeckledPulp(
        1f, 0xFF817D63, 0xFFB6AA83, 0xFFCFC9A7, 0xFFE9DEC0,
        T8rinPatternParameter("fibreLength", 0.061f, 0.02f..0.11f, title = "Fibre Length"),
        T8rinPatternParameter("pulpClumps", 0.59f, 0.06f..0.95f, title = "Pulp Clumps"),
        T8rinPatternParameter("colouredFibres", 0.36f, 0.03f..0.88f, title = "Coloured Fibres"),
        patternSeed,
        hasRotation = true
    ),
    LeatherBasketStamp(
        1f, 0xFF51382D, 0xFF91603F, 0xFFBF8455, 0xFFD9A875,
        T8rinPatternParameter("stampPitch", 0.118f, 0.075f..0.19f, title = "Stamp Pitch"),
        T8rinPatternParameter("toolDepth", 0.69f, 0.08f..0.97f, title = "Tool Depth"),
        T8rinPatternParameter("ribCount", 4f, 2f..8f, integer = true, title = "Rib Count"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    AdzeHewnOak(
        1f, 0xFF584A3A, 0xFF93734E, 0xFFBC9464, 0xFFD4B484,
        T8rinPatternParameter("adzeWidth", 0.16f, 0.085f..0.25f, title = "Adze Width"),
        T8rinPatternParameter("cutDepth", 0.64f, 0.1f..0.97f, title = "Cut Depth"),
        T8rinPatternParameter("tornGrain", 0.54f, 0.05f..0.91f, title = "Torn Grain"),
        patternSeed,
        hasRotation = true
    ),
    CloisonneCells(
        1f, 0xFF254F57, 0xFF428D92, 0xFFB75F57, 0xFFD8B373,
        T8rinPatternParameter("compartmentSize", 0.18f, 0.1f..0.3f, title = "Compartment Size"),
        T8rinPatternParameter("wireGauge", 0.0047f, 0.002f..0.012f, title = "Wire Gauge"),
        T8rinPatternParameter("enamelCurvature", 0.66f, 0.06f..1f, title = "Enamel Curvature"),
        patternSeed,
        hasRotation = true
    ),
    LaidPaperWatermark(
        1f, 0xFF7B826F, 0xFFA7A894, 0xFFC9C6A6, 0xFFEBE3C3,
        T8rinPatternParameter("laidPitch", 0.012f, 0.006f..0.025f, title = "Laid Pitch"),
        T8rinPatternParameter("chainInterval", 0.18f, 0.1f..0.31f, title = "Chain Interval"),
        T8rinPatternParameter("markOpacity", 0.63f, 0.06f..0.95f, title = "Mark Opacity"),
        hasRotation = true
    ),
    ShellacCheckering(
        1f, 0xFF472E29, 0xFF83503B, 0xFFAE7951, 0xFFD5A976,
        T8rinPatternParameter("checkSpacing", 0.097f, 0.05f..0.18f, title = "Check Spacing"),
        T8rinPatternParameter("glazeTint", 0.64f, 0.1f..0.96f, title = "Glaze Tint"),
        T8rinPatternParameter("openCracks", 0.55f, 0.05f..0.96f, title = "Open Cracks"),
        patternSeed,
        hasRotation = true
    ),
    CombedSlip(
        1f, 0xFF694631, 0xFFAA6C4C, 0xFFD3AC7F, 0xFFE8D4A7,
        T8rinPatternParameter("combPitch", 0.062f, 0.036f..0.11f, title = "Comb Pitch"),
        T8rinPatternParameter("drawDepth", 0.7f, 0.12f..0.96f, title = "Draw Depth"),
        T8rinPatternParameter("slipRatio", 0.46f, 0.19f..0.77f, title = "Slip Ratio"),
        hasRotation = true
    ),
    ParquetDeVersailles(
        1f, 0xFF614C3B, 0xFF997A56, 0xFFBFA079, 0xFFD8BD91,
        T8rinPatternParameter("panelPitch", 0.4f, 0.24f..0.67f, title = "Panel Pitch"),
        T8rinPatternParameter("frameWidth", 0.092f, 0.045f..0.15f, title = "Frame Width"),
        T8rinPatternParameter("slatWidth", 0.107f, 0.064f..0.16f, title = "Slat Width"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    ScallopValves(
        1f, 0xFF3D5960, 0xFF9F6C60, 0xFFDBA68A, 0xFFF1D4A8,
        T8rinPatternParameter("ribs", 17f, 8f..29f, integer = true, title = "Fan Ribs"),
        T8rinPatternParameter("valveFan", 0.95f, 0.65f..1.23f, title = "Fan Opening"),
        T8rinPatternParameter("lipHeight", 0.65f, 0.12f..1f, title = "Lip Relief"),
        patternSeed,
        hasRotation = true
    ),
    UrchinTest(
        1f, 0xFF335553, 0xFF83A797, 0xFFC9C8A1, 0xFFEBDCC0,
        T8rinPatternParameter("platePitch", 0.144f, 0.088f..0.23f, title = "Plate Spacing"),
        T8rinPatternParameter("tubercles", 0.16f, 0.085f..0.24f, title = "Tubercle Size"),
        T8rinPatternParameter("porePairs", 0.2f, 0.12f..0.3f, title = "Pore Spacing"),
        patternSeed
    ),
    NummuliteBank(
        1f, 0xFF645444, 0xFF9E8564, 0xFFC2A982, 0xFFE3D0A5,
        T8rinPatternParameter("whorls", 4.4f, 2.2f..7f, title = "Whorls"),
        T8rinPatternParameter("septalCount", 18f, 8f..31f, integer = true, title = "Chamber Divisions"),
        T8rinPatternParameter("fossilSize", 0.45f, 0.26f..0.53f, title = "Test Size"),
        patternSeed
    ),
    CrinoidColumnals(
        1f, 0xFF433F3A, 0xFF8B8070, 0xFFBEAF94, 0xFFDFCFB5,
        T8rinPatternParameter("facetCount", 22f, 12f..38f, integer = true, title = "Articular Ridges"),
        T8rinPatternParameter("lumenSize", 0.095f, 0.045f..0.16f, title = "Central Opening"),
        T8rinPatternParameter("jointSize", 0.37f, 0.24f..0.48f, title = "Ossicle Size"),
        patternSeed
    ),
    GraptoliteShale(
        1f, 0xFF30373A, 0xFF575E60, 0xFF938F85, 0xFFD3BB87,
        T8rinPatternParameter("stipeLength", 0.75f, 0.4f..0.94f, title = "Stipe Length"),
        T8rinPatternParameter("thecae", 11f, 5f..19f, integer = true, title = "Cup Count"),
        T8rinPatternParameter("fossilMetal", 0.65f, 0.04f..1f, title = "Pyrite Sheen"),
        patternSeed,
        hasRotation = true
    ),
    StromatoliteDomes(
        1f, 0xFF444E49, 0xFF726D59, 0xFFB29B71, 0xFFE1C99D,
        T8rinPatternParameter("domeHeight", 0.42f, 0.13f..0.76f, title = "Dome Height"),
        T8rinPatternParameter("laminae", 0.06f, 0.03f..0.11f, title = "Lamina Spacing"),
        T8rinPatternParameter("matWobble", 0.48f, 0.05f..0.93f, title = "Mat Irregularity"),
        patternSeed,
        hasRotation = true
    ),
    SeptarianNodules(
        1f, 0xFF454941, 0xFF807961, 0xFFB9A46B, 0xFFE8CD88,
        T8rinPatternParameter("noduleSize", 0.47f, 0.3f..0.61f, title = "Nodule Size"),
        T8rinPatternParameter("veinGauge", 0.07f, 0.023f..0.15f, title = "Calcite Vein Width"),
        T8rinPatternParameter("oxideRim", 0.45f, 0.05f..1f, title = "Oxidized Margin"),
        patternSeed
    ),
    TourmalinePrisms(
        1f, 0xFF394B49, 0xFF527B69, 0xFFA97074, 0xFFD0AA92,
        T8rinPatternParameter("prismRadius", 0.36f, 0.23f..0.5f, title = "Prism Radius"),
        T8rinPatternParameter("coreFraction", 0.48f, 0.2f..0.7f, title = "Core Fraction"),
        T8rinPatternParameter("zoning", 0.72f, 0.12f..1f, title = "Color Zoning"),
        patternSeed,
        hasRotation = true
    ),
    SeleniteBlades(
        1f, 0xFF46525C, 0xFF8C9DA0, 0xFFC1C4B0, 0xFFF1E2BF,
        T8rinPatternParameter("bladeLength", 0.64f, 0.31f..0.91f, title = "Crystal Length"),
        T8rinPatternParameter("bladeWidth", 0.12f, 0.06f..0.22f, title = "Crystal Width"),
        T8rinPatternParameter("silkFlash", 0.67f, 0.1f..1f, title = "Silky Reflection"),
        patternSeed,
        hasRotation = true
    ),
    GraphicGranite(
        1f, 0xFF434C4D, 0xFF807069, 0xFFC49982, 0xFFE0BEA4,
        T8rinPatternParameter("glyphScale", 1f, 0.57f..1.75f, title = "Quartz Scale"),
        T8rinPatternParameter("intergrowth", 0.56f, 0.18f..0.9f, title = "Intergrowth"),
        T8rinPatternParameter("feldsparGrain", 0.55f, 0.05f..1f, title = "Feldspar Grain"),
        patternSeed
    ),
    PillowBasalt(
        1f, 0xFF273E41, 0xFF58655B, 0xFF897D65, 0xFFD0B899,
        T8rinPatternParameter("lobeAspect", 1.45f, 0.85f..2.2f, title = "Pillow Length"),
        T8rinPatternParameter("rindWidth", 0.095f, 0.035f..0.17f, title = "Chilled Rind"),
        T8rinPatternParameter("radialCracks", 7f, 3f..12f, integer = true, title = "Radial Cracks"),
        patternSeed
    ),
    ChevronFolds(
        1f, 0xFF4E5151, 0xFF8B776E, 0xFFB89E83, 0xFFDCCCAC,
        T8rinPatternParameter("foldAngle", 0.64f, 0.21f..1.1f, title = "Limb Slope"),
        T8rinPatternParameter("hingeRound", 0.052f, 0.008f..0.13f, title = "Hinge Rounding"),
        T8rinPatternParameter("bedWidth", 0.043f, 0.02f..0.079f, title = "Bed Spacing"),
        patternSeed,
        hasRotation = true
    ),
    OrbicularDiorite(
        1f, 0xFF34403F, 0xFF697168, 0xFFA5A58C, 0xFFD3CBB3,
        T8rinPatternParameter("mantleCount", 4f, 2f..8f, integer = true, title = "Mantle Count"),
        T8rinPatternParameter("orbRadius", 0.39f, 0.25f..0.52f, title = "Orbicule Radius"),
        T8rinPatternParameter("crystalFleck", 0.71f, 0.11f..1f, title = "Crystal Flecks"),
        patternSeed
    ),
    DesertRoses(
        1f, 0xFF67564E, 0xFFA0785F, 0xFFC8A185, 0xFFEDCFAA,
        T8rinPatternParameter("bladeFans", 9f, 5f..14f, integer = true, title = "Blade Count"),
        T8rinPatternParameter("crystalSpan", 0.44f, 0.28f..0.56f, title = "Petal Length"),
        T8rinPatternParameter("sandCoat", 0.43f, 0.02f..0.9f, title = "Sand Coating"),
        patternSeed
    ),
    RippleCrossbeds(
        1f, 0xFF604E42, 0xFF9B7F5F, 0xFFBDA17B, 0xFFE1CAA4,
        T8rinPatternParameter("setDepth", 0.2f, 0.1f..0.36f, title = "Set Thickness"),
        T8rinPatternParameter("dipAngle", 0.61f, 0.18f..0.98f, title = "Lamina Dip"),
        T8rinPatternParameter("laminaPitch", 0.022f, 0.011f..0.046f, title = "Lamina Spacing"),
        patternSeed,
        hasRotation = true
    ),
    MangroveKnees(
        1f, 0xFF293F3E, 0xFF53635A, 0xFF9C8063, 0xFFC3AF83,
        T8rinPatternParameter("rootHeight", 0.61f, 0.25f..0.85f, title = "Root Height"),
        T8rinPatternParameter("rippleReach", 0.37f, 0.16f..0.55f, title = "Ripple Reach"),
        T8rinPatternParameter("mudCover", 0.41f, 0.06f..0.92f, title = "Exposed Mud"),
        patternSeed,
        hasRotation = true
    ),
    CottonBolls(
        1f, 0xFF445348, 0xFF92765A, 0xFFD2C7AA, 0xFFF1E8CF,
        T8rinPatternParameter("lockCount", 4f, 3f..6f, integer = true, title = "Fiber Locks"),
        T8rinPatternParameter("fluffSize", 0.22f, 0.12f..0.29f, title = "Tuft Diameter"),
        T8rinPatternParameter("bractLength", 0.42f, 0.29f..0.54f, title = "Bract Length"),
        patternSeed
    ),
    BirchLenticels(
        1f, 0xFF4D4740, 0xFF9B8F7A, 0xFFD8CFB4, 0xFFECE3C9,
        T8rinPatternParameter("lenticelSpan", 0.32f, 0.12f..0.48f, title = "Lenticel Length"),
        T8rinPatternParameter("peelWidth", 0.048f, 0.015f..0.11f, title = "Peeling Strip Width"),
        T8rinPatternParameter("barkTone", 0.46f, 0.05f..0.93f, title = "Bark Mottling"),
        patternSeed,
        hasRotation = true
    ),
    PlaneBark(
        1f, 0xFF596557, 0xFF879377, 0xFFB3AC89, 0xFFD6C7A4,
        T8rinPatternParameter("patchSize", 1f, 0.55f..1.85f, title = "Bark Scale"),
        T8rinPatternParameter("peeling", 0.54f, 0.13f..0.88f, title = "Peeling Extent"),
        T8rinPatternParameter("lipWidth", 0.029f, 0.007f..0.078f, title = "Peeling Lip"),
        patternSeed
    ),
    CattailFloss(
        1f, 0xFF594C40, 0xFF90745B, 0xFFC9AC88, 0xFFEBD9B7,
        T8rinPatternParameter("tuftDensity", 3.8f, 2.4f..6.5f, title = "Tuft Density"),
        T8rinPatternParameter("fiberLength", 0.66f, 0.37f..0.9f, title = "Fiber Length"),
        T8rinPatternParameter("fanSpread", 0.83f, 0.37f..1.23f, title = "Tuft Spread"),
        patternSeed,
        hasRotation = true
    ),
    FernSori(
        1f, 0xFF28443B, 0xFF637C57, 0xFFA0884F, 0xFFD7AD66,
        T8rinPatternParameter("frondPitch", 0.17f, 0.1f..0.26f, title = "Pinna Spacing"),
        T8rinPatternParameter("sorusCount", 6f, 3f..10f, integer = true, title = "Sorus Pairs"),
        T8rinPatternParameter("sorusSize", 0.063f, 0.034f..0.098f, title = "Sorus Diameter"),
        patternSeed,
        hasRotation = true
    ),
    EquisetumCrosscuts(
        1f, 0xFF2A4B46, 0xFF73937A, 0xFFBCB895, 0xFFE8D9AD,
        T8rinPatternParameter("canalCount", 10f, 6f..16f, integer = true, title = "Canal Count"),
        T8rinPatternParameter("pithRadius", 0.13f, 0.075f..0.2f, title = "Pith Opening"),
        T8rinPatternParameter("stalkRadius", 0.39f, 0.29f..0.48f, title = "Stem Radius"),
        patternSeed,
        hasRotation = true
    ),
    LotusSeedheads(
        1f, 0xFF435247, 0xFF85764E, 0xFFB59A66, 0xFFE1BD82,
        T8rinPatternParameter("headSize", 0.43f, 0.31f..0.54f, title = "Seedhead Diameter"),
        T8rinPatternParameter("socketSize", 0.16f, 0.09f..0.23f, title = "Socket Diameter"),
        T8rinPatternParameter("seedFill", 0.62f, 0.12f..0.96f, title = "Filled Sockets"),
        patternSeed
    ),
    DuckweedRafts(
        1f, 0xFF204E4E, 0xFF528166, 0xFF8DB276, 0xFFCCCA83,
        T8rinPatternParameter("frondSize", 0.21f, 0.12f..0.29f, title = "Frond Size"),
        T8rinPatternParameter("budding", 0.73f, 0.05f..1f, title = "Daughter Fronds"),
        T8rinPatternParameter("raftGap", 0.32f, 0.01f..0.8f, title = "Raft Openings"),
        patternSeed
    ),
    MapleBurl(
        1f, 0xFF785031, 0xFFAB7752, 0xFFD7AE79, 0xFFEBD0A0,
        T8rinPatternParameter("eyeSize", 0.17f, 0.09f..0.28f, title = "Eye Size"),
        T8rinPatternParameter("grainPitch", 0.045f, 0.024f..0.074f, title = "Grain Spacing"),
        T8rinPatternParameter("grainCurl", 0.72f, 0.08f..1f, title = "Grain Deflection"),
        patternSeed,
        hasRotation = true
    ),
    MusselByssus(
        1f, 0xFF254952, 0xFF526B5D, 0xFFB28E61, 0xFFDFBC86,
        T8rinPatternParameter("anchorSpread", 0.79f, 0.31f..1f, title = "Attachment Spread"),
        T8rinPatternParameter("threadCount", 8f, 4f..13f, integer = true, title = "Thread Count"),
        T8rinPatternParameter("plaqueSize", 0.034f, 0.015f..0.066f, title = "Plaque Size"),
        patternSeed,
        hasRotation = true
    ),
    SandDollarBed(
        1f, 0xFF55666A, 0xFF9F9C86, 0xFFD2C9A8, 0xFFEEE1BD,
        T8rinPatternParameter("testRadius", 0.45f, 0.29f..0.54f, title = "Test Radius"),
        T8rinPatternParameter("petalReach", 0.3f, 0.18f..0.39f, title = "Petal Reach"),
        T8rinPatternParameter("poreRows", 9f, 5f..15f, integer = true, title = "Pore Density"),
        patternSeed
    ),
    ScuteGrowthRings(
        1f, 0xFF3E4735, 0xFF6F6D49, 0xFFA7945E, 0xFFD3B97E,
        T8rinPatternParameter("growthBands", 5f, 3f..9f, integer = true, title = "Growth Bands"),
        T8rinPatternParameter("scuteDome", 0.69f, 0.08f..1f, title = "Scute Convexity"),
        T8rinPatternParameter("sutureWidth", 0.042f, 0.014f..0.105f, title = "Suture Width"),
        patternSeed
    ),
    CuttlefishMantle(
        1f, 0xFF334B50, 0xFF796259, 0xFFB19478, 0xFFDCC39D,
        T8rinPatternParameter("barPitch", 0.12f, 0.075f..0.2f, title = "Mantle Bars"),
        T8rinPatternParameter("ruffle", 0.65f, 0.07f..1f, title = "Band Ruffling"),
        T8rinPatternParameter("speckles", 0.6f, 0.05f..1f, title = "Pigment Speckles"),
        patternSeed
    ),
    LimpetRadula(
        1f, 0xFF3B4E55, 0xFF748B87, 0xFFAB8066, 0xFFDCC49A,
        T8rinPatternParameter("toothSpacing", 0.14f, 0.08f..0.23f, title = "Tooth Spacing"),
        T8rinPatternParameter("hookReach", 0.51f, 0.1f..0.88f, title = "Hook Curvature"),
        T8rinPatternParameter("tipMineral", 0.68f, 0.1f..1f, title = "Mineral Tips"),
        patternSeed,
        hasRotation = true
    ),
    CornerCubeReflector(
        8f, 0xFF40232E, 0xFFA84B42, 0xFFF8A36B, 0xFFFFE6AE,
        T8rinPatternParameter("facetRelief", 0.78f, 0.15f..1f, title = "Facet Relief"),
        T8rinPatternParameter("reflectorSeam", 0.036f, 0.009f..0.105f, title = "Cell Border"),
        T8rinPatternParameter("lightAzimuth", 32f, 0f..360f, title = "Light Angle"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    MicroficheFrames(
        3.4f, 0xFF172D37, 0xFF2C5663, 0xFF81A7A4, 0xFFE4D4A8,
        T8rinPatternParameter("filmMargin", 0.052f, 0.02f..0.13f, title = "Frame Margin"),
        T8rinPatternParameter("lineFill", 0.74f, 0.25f..1f, title = "Line Density"),
        T8rinPatternParameter("microFog", 0.21f, 0f..0.75f, title = "Film Fog"),
        patternSeed,
        hasRotation = true
    ),
    AcousticSlotPanel(
        6.6f, 0xFF333331, 0xFF79624F, 0xFFB59A79, 0xFFDBC7A3,
        T8rinPatternParameter("slotWidth", 0.083f, 0.028f..0.145f, title = "Slot Width"),
        T8rinPatternParameter("slotLength", 0.65f, 0.31f..0.88f, title = "Slot Length"),
        T8rinPatternParameter("panelGrain", 0.52f, 0f..1f, title = "Panel Grain"),
        hasRotation = true
    ),
    BearingRaceway(
        4.2f, 0xFF202B34, 0xFF557181, 0xFFB48369, 0xFFF1E8CE,
        T8rinPatternParameter("ballRadius", 0.245f, 0.13f..0.29f, title = "Ball Radius"),
        T8rinPatternParameter("cageWidth", 0.082f, 0.025f..0.14f, title = "Cage Width"),
        T8rinPatternParameter("steelPolish", 0.75f, 0.1f..1f, title = "Steel Polish"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PinFinHeatsink(
        7f, 0xFF252F37, 0xFF435F6B, 0xFF94A7A7, 0xFFE0C7A1,
        T8rinPatternParameter("pinRadius", 0.33f, 0.2f..0.42f, title = "Fin Width"),
        T8rinPatternParameter("pinHeight", 0.25f, 0.05f..0.35f, title = "Fin Height"),
        T8rinPatternParameter("topBevel", 0.036f, 0.009f..0.09f, title = "Top Bevel"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TreadPlate(
        5.7f, 0xFF243743, 0xFF60767E, 0xFFABB3A8, 0xFFE0D0B2,
        T8rinPatternParameter("lugLength", 0.75f, 0.45f..0.9f, title = "Lug Length"),
        T8rinPatternParameter("lugBreadth", 0.065f, 0.035f..0.091f, title = "Lug Width"),
        T8rinPatternParameter("edgePolish", 0.64f, 0.02f..1f, title = "Edge Polish"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    SplitFlapMatrix(
        4.6f, 0xFF242B32, 0xFF53646C, 0xFFA9AB91, 0xFFF6D9A3,
        T8rinPatternParameter("flapGap", 0.027f, 0.009f..0.07f, title = "Blade Gap"),
        T8rinPatternParameter("segmentStroke", 0.039f, 0.018f..0.073f, title = "Segment Stroke"),
        T8rinPatternParameter("blankFraction", 0.16f, 0f..0.62f, title = "Blank Cells"),
        patternSeed,
        hasRotation = true
    ),
    WireRopeSection(
        2.45f, 0xFF26313B, 0xFF61717A, 0xFFA7A79A, 0xFFEAC9A2,
        T8rinPatternParameter("strandPacking", 0.88f, 0.65f..0.97f, title = "Strand Packing"),
        T8rinPatternParameter("wireCore", 0.114f, 0.055f..0.14f, title = "Core Diameter"),
        T8rinPatternParameter("strandTwist", 0.62f, 0f..1f, title = "Strand Rotation"),
        patternSeed,
        hasRotation = true
    ),
    KnurledInsert(
        9.5f, 0xFF303C40, 0xFF77553E, 0xFFC49862, 0xFFF1D9A3,
        T8rinPatternParameter("knurlSlant", 0.68f, 0.38f..0.95f, title = "Tooth Angle"),
        T8rinPatternParameter("knurlFlat", 0.32f, 0.09f..0.62f, title = "Flat Crest"),
        T8rinPatternParameter("knurlOxide", 0.56f, 0.1f..0.96f, title = "Darkening"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    BallGridArray(
        6.1f, 0xFF183B3D, 0xFF36605A, 0xFFB69664, 0xFFE0E2CF,
        T8rinPatternParameter("solderDiameter", 0.45f, 0.25f..0.61f, title = "Solder Diameter"),
        T8rinPatternParameter("occupiedPads", 0.77f, 0.25f..1f, title = "Pad Population"),
        T8rinPatternParameter("padCollar", 0.075f, 0.02f..0.125f, title = "Copper Collar"),
        patternSeed,
        hasRotation = true
    ),
    PiezoComb(
        2.7f, 0xFF283747, 0xFF567384, 0xFFBE9B63, 0xFFFAE1A6,
        T8rinPatternParameter("fingerPairs", 7f, 3f..12f, integer = true, title = "Electrode Pairs"),
        T8rinPatternParameter("fingerWidth", 0.34f, 0.16f..0.64f, title = "Finger Width"),
        T8rinPatternParameter("fingerReach", 0.77f, 0.55f..0.9f, title = "Finger Overlap"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PolarizerMosaic(
        3.4f, 0xFF242E46, 0xFF42687A, 0xFFB29998, 0xFFECD4AE,
        T8rinPatternParameter("analyzerAngle", 27f, 0f..180f, title = "Analyzer Angle"),
        T8rinPatternParameter("lamellaCount", 6f, 3f..12f, integer = true, title = "Stripes Per Cell"),
        T8rinPatternParameter("polarizerLeak", 0.24f, 0.04f..0.65f, title = "Dark Transmission"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    PhosphorTriads(
        8.1f, 0xFF1B1B26, 0xFFD95059, 0xFF77BF9A, 0xFF75A1DE,
        T8rinPatternParameter("phosphorHeight", 0.67f, 0.36f..0.85f, title = "Phosphor Height"),
        T8rinPatternParameter("maskRatio", 0.22f, 0.07f..0.55f, title = "Shadow Mask"),
        T8rinPatternParameter("crtBloom", 0.57f, 0.03f..1f, title = "Phosphor Bloom"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    AnamorphicStreaks(
        4.6f, 0xFF161F36, 0xFF526786, 0xFFBC80AE, 0xFFF6CF9C,
        T8rinPatternParameter("streakReach", 0.71f, 0.28f..1.25f, title = "Streak Length"),
        T8rinPatternParameter("ghostOffset", 0.34f, 0.09f..0.58f, title = "Ghost Separation"),
        T8rinPatternParameter("glintCount", 0.75f, 0.2f..0.96f, title = "Light Density"),
        patternSeed,
        hasRotation = true
    ),
    DichroicSplitter(
        3.3f, 0xFF172E43, 0xFF429C96, 0xFFCA758D, 0xFFE9CA87,
        T8rinPatternParameter("paneTilt", 48f, 24f..79f, title = "Crossing Angle"),
        T8rinPatternParameter("glassFraction", 0.64f, 0.34f..0.88f, title = "Glass Coverage"),
        T8rinPatternParameter("coatingMix", 0.75f, 0.18f..1f, title = "Coating Strength"),
        patternSeed
    ),
    TalbotCarpet(
        1.65f, 0xFF1B3045, 0xFF3F7283, 0xFFC18980, 0xFFF4DA9A,
        T8rinPatternParameter("slitFraction", 0.28f, 0.1f..0.55f, title = "Slit Fraction"),
        T8rinPatternParameter("modeCount", 7f, 3f..11f, integer = true, title = "Diffraction Orders"),
        T8rinPatternParameter("carpetContrast", 0.6f, 0.24f..0.96f, title = "Fringe Contrast"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    ConoscopicCrosses(
        3.8f, 0xFF222638, 0xFF487382, 0xFFBB7281, 0xFFE1BF84,
        T8rinPatternParameter("isochromes", 5f, 2f..11f, integer = true, title = "Interference Rings"),
        T8rinPatternParameter("opticEccentricity", 0.49f, 0.08f..0.78f, title = "Optic Axis Spread"),
        T8rinPatternParameter("extinctionWidth", 0.2f, 0.06f..0.43f, title = "Dark Cross Width"),
        patternSeed,
        hasRotation = true
    ),
    SpeckleShear(
        3.8f, 0xFF193543, 0xFF5E8583, 0xFFCAB39A, 0xFFE6D7B1,
        T8rinPatternParameter("grainRate", 0.58f, 0.23f..1f, title = "Speckle Size"),
        T8rinPatternParameter("shearRate", 0.54f, 0.06f..1f, title = "Wavefront Shear"),
        T8rinPatternParameter("fringeGain", 0.72f, 0.22f..0.98f, title = "Fringe Modulation"),
        patternSeed
    ),
    PythagoreanTiling(
        4.7f, 0xFF333E40, 0xFF568782, 0xFFC8AA82, 0xFFE9D4A5,
        T8rinPatternParameter("insertRatio", 0.48f, 0.19f..0.78f, title = "Inset Size"),
        T8rinPatternParameter("stoneJoint", 0.023f, 0.006f..0.063f, title = "Joint Width"),
        T8rinPatternParameter("mineralGrain", 0.43f, 0.04f..0.88f, title = "Stone Grain"),
        patternSeed,
        hasRotation = true
    ),
    MiuraFolds(
        4.9f, 0xFF293B54, 0xFF537F91, 0xFFB8796D, 0xFFE2C69C,
        T8rinPatternParameter("foldSkew", 0.39f, 0.12f..0.72f, title = "Fold Lean"),
        T8rinPatternParameter("creaseWidth", 0.022f, 0.005f..0.067f, title = "Crease Width"),
        T8rinPatternParameter("foldLight", 0.7f, 0.17f..0.96f, title = "Face Contrast"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    DovetailMesh(
        4.1f, 0xFF283A3E, 0xFF986D4A, 0xFFD2B787, 0xFFF3D9AC,
        T8rinPatternParameter("tailFlare", 0.12f, 0.035f..0.18f, title = "Flare Angle"),
        T8rinPatternParameter("tailDepth", 0.26f, 0.12f..0.37f, title = "Tail Depth"),
        T8rinPatternParameter("joinClearance", 0.019f, 0.005f..0.047f, title = "Joint Clearance"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    ReuleauxTripods(
        5.8f, 0xFF282E46, 0xFF615272, 0xFFBC7F87, 0xFFF2D5A1,
        T8rinPatternParameter("reuleauxSpan", 0.7f, 0.44f..0.83f, title = "Triangle Width"),
        T8rinPatternParameter("reuleauxInset", 0.056f, 0.019f..0.11f, title = "Inset Distance"),
        T8rinPatternParameter("reuleauxSpin", 0.23f, -0.52f..0.52f, title = "Turning Angle"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    HingedSquares(
        5.1f, 0xFF233B47, 0xFF42777A, 0xFFB87960, 0xFFF1C98F,
        T8rinPatternParameter("hingeOpening", 0.31f, 0.09f..0.65f, title = "Hinge Opening"),
        T8rinPatternParameter("hingeRadius", 0.045f, 0.012f..0.078f, title = "Rivet Radius"),
        T8rinPatternParameter("plateLip", 0.035f, 0.009f..0.07f, title = "Plate Bevel"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    OctagonCabochons(
        4f, 0xFF343D4A, 0xFF8D6357, 0xFFE1CDB0, 0xFFB29869,
        T8rinPatternParameter("cabochonSpan", 0.29f, 0.14f..0.42f, title = "Cabochon Size"),
        T8rinPatternParameter("borderGauge", 0.032f, 0.012f..0.073f, title = "Inlay Width"),
        T8rinPatternParameter("marbleVeins", 0.54f, 0.03f..1f, title = "Vein Strength"),
        patternSeed,
        hasRotation = true
    ),
    PentominoMosaic(
        5.2f, 0xFF293F49, 0xFF498F88, 0xFFC78465, 0xFFE8C995,
        T8rinPatternParameter("jointWidth", 0.044f, 0.015f..0.095f, title = "Grout Width"),
        T8rinPatternParameter("bevelDepth", 0.65f, 0.12f..1f, title = "Tile Bevel"),
        T8rinPatternParameter("glazeMottle", 0.36f, 0.04f..0.9f, title = "Glaze Mottling"),
        patternSeed,
        hasRotation = true
    ),
    VacuumChuck(
        2.4f, 0xFF29343C, 0xFF667B80, 0xFFAAB2A7, 0xFFD9C3A0,
        T8rinPatternParameter("grooveCount", 5f, 2f..8f, integer = true, title = "Vacuum Channels"),
        T8rinPatternParameter("cornerFillet", 0.16f, 0.05f..0.31f, title = "Corner Radius"),
        T8rinPatternParameter("portRadius", 0.029f, 0.012f..0.058f, title = "Port Radius"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    TorsionSprings(
        5.4f, 0xFF293D46, 0xFF617984, 0xFFB5A68A, 0xFFE7CF9A,
        T8rinPatternParameter("coilSpan", 0.67f, 0.36f..0.79f, title = "Coil Diameter"),
        T8rinPatternParameter("wireGauge", 0.053f, 0.024f..0.087f, title = "Wire Gauge"),
        T8rinPatternParameter("helixProjection", 0.44f, 0.16f..0.67f, title = "Turn Overlap"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    ),
    CuneiformImpressions(
        5.1f, 0xFF51433D, 0xFFA66E4C, 0xFFCB9D73, 0xFFE7C29B,
        T8rinPatternParameter("markSize", 0.65f, 0.4f..0.83f, title = "Impression Length"),
        T8rinPatternParameter("stylusDepth", 0.84f, 0.19f..1f, title = "Stylus Depth"),
        T8rinPatternParameter("markDensity", 0.73f, 0.29f..0.95f, title = "Mark Density"),
        patternSeed,
        hasRotation = true
    ),
    AnechoicWedges(
        3.8f, 0xFF25333B, 0xFF485D65, 0xFF88A39B, 0xFFCABDA2,
        T8rinPatternParameter("wedgePitch", 4f, 2f..7f, integer = true, title = "Wedges Per Panel"),
        T8rinPatternParameter("wedgeDepth", 0.74f, 0.18f..0.98f, title = "Wedge Depth"),
        T8rinPatternParameter("foamPores", 0.52f, 0.05f..1f, title = "Foam Pores"),
        placement = T8rinPatternPlacement.PhaseXY,
        hasRotation = true
    );

    constructor(
        frequency: Float,
        background: Long,
        primary: Long,
        secondary: Long,
        accent: Long,
        vararg parameters: T8rinPatternParameter,
        placement: T8rinPatternPlacement = T8rinPatternPlacement.None,
        hasRotation: Boolean = false,
        hasScale: Boolean = true
    ) : this(
        parameters.toList(), 4, frequency,
        listOf(background.toInt(), primary.toInt(), secondary.toInt(), accent.toInt()),
        placement, hasRotation, hasScale
    )

    val defaultColors: List<Int>
        get() = palette ?: when (this) {
            ChromaticPlaidPattern -> listOf(-256, -65536, -65281, -16711681)
            PlaidPattern -> listOf(
                0xFF102B33.toInt(), 0xFF8C3444.toInt(), 0xFF356B65.toInt(), 0xFFE2C58B.toInt()
            )

            GeneratedWaves -> listOf(
                0xFF173A56.toInt(), 0xFF3E8B95.toInt(), 0xFFF0C88C.toInt(), 0xFFE58D7A.toInt()
            )
            CrossStitchPattern -> listOf(-16777216, -2767701, -13338717, -1)
            ScintillatingGrid -> listOf(-16777216, -8355712, -1, -1)
            RandomTriangles -> listOf(
                0xFF16334B.toInt(), 0xFF408C9A.toInt(), 0xFFE8B66C.toInt(), 0xFFDA7770.toInt()
            )

            VoronoiGems -> listOf(
                0xFF174B69.toInt(), 0xFF43A7A0.toInt(), 0xFF9D71BD.toInt(), 0xFFF0C67A.toInt()
            )

            HexCubePattern -> listOf(
                0xFFBCDCD7.toInt(), 0xFF5F9B9E.toInt(), 0xFF284E66.toInt(), 0xFF132E40.toInt()
            )
            LightArray -> listOf(-16777216, -256, -16711681, -65281)
            CitySkyline -> listOf(-16117736, -9424331, -32768, -256)
            WinterLandscape -> listOf(-16117736, -10053172, -14587077, -1)
            CircleRipplePattern -> listOf(
                0xFF101E38.toInt(), 0xFF315988.toInt(), 0xFFA7C9DC.toInt(), 0xFFF6DCA1.toInt()
            )

            SquareRipplePattern -> listOf(
                0xFF142C3C.toInt(), 0xFF439A9B.toInt(), 0xFFD99472.toInt(), 0xFFF4E3B5.toInt()
            )
            else -> listOf(-16777216, -1, -8355712, -16711681)
        }

    fun resolveFrequency(value: Float): Float {
        if (!hasScale || !value.isFinite()) return defaultFrequency
        val range = if (placement == T8rinPatternPlacement.Canvas) 0.1f..64f
        else (defaultFrequency / 4f)..(defaultFrequency * 4f)
        return value.coerceIn(range)
    }

    val displayName: String
        get() = name.replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1 $2")

    fun resolve(values: Map<String, Float>): Map<String, Float> =
        parameters.associate { parameter ->
            val value = values[parameter.name]?.takeIf { it.isFinite() } ?: parameter.defaultValue
            parameter.name to value.coerceIn(parameter.range)
                .let { if (parameter.integer) it.roundToInt().toFloat() else it }
        }
}

enum class T8rinPatternPlacement { Canvas, None, Phase, PhaseXY }

data class T8rinPatternParameter(
    val name: String,
    val defaultValue: Float,
    val range: ClosedFloatingPointRange<Float>,
    val integer: Boolean = false,
    val title: String = patternParameterTitle(name)
)

private fun patternParameterTitle(name: String): String = when (name) {
    "hardness" -> "Hardness"
    "shapeAspect" -> "Shape Aspect"
    "seed" -> "Seed"
    "variability" -> "Variability"
    "thickness" -> "Thickness"
    "balance" -> "Balance"
    "intensity" -> "Intensity"
    "count" -> "Count"
    "shadows" -> "Shadows"
    "radius" -> "Radius"
    "offset" -> "Offset"
    "layers" -> "Layers"
    "time" -> "Time"
    else -> error("Unknown pattern parameter: $name")
}

data class T8rinPatternParams(
    val values: Map<String, Float> = emptyMap(),
    val colors: List<Int> = listOf(-16777216, -1, -8355712, -16711681),
    val frequency: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotation: Float = 0f,
    val phaseX: Float = 0f,
    val phaseY: Float = 0f
)

enum class T8rinRaymarchType {
    Sphere3D,
    Cube3D,
    CubeStair3D,
    CubeSpheres3D,
    EmptiedCube3D,
    Torus3D,
    MobiusTorus3D,
    GyroRings3D,
    TorusGem3D,
    CubeOctahedron3D,
    InfiniteSpheroids3D,
    InfiniteStructure3D,
    InfiniteCylinders3D,
    TruchetRings3D,
    TruchetPipes3D;

    val displayName: String
        get() = name.replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace(Regex("([a-zA-Z])(3D)$"), "$1 $2")

    fun defaultConfig(): T8rinTextureConfig {
        val baseColor = when (this) {
            Sphere3D, EmptiedCube3D -> 0xFFE3CFB0.toInt()
            CubeStair3D, Torus3D -> 0xFFE0A575.toInt()
            MobiusTorus3D, CubeSpheres3D, TruchetPipes3D -> 0xFF77B7B0.toInt()
            CubeOctahedron3D -> 0xFFC5A5C5.toInt()
            InfiniteStructure3D -> 0xFFD4B778.toInt()
            else -> 0xFFB4C9DD.toInt()
        }
        return when (this) {
            InfiniteSpheroids3D, InfiniteStructure3D, InfiniteCylinders3D,
            TruchetRings3D, TruchetPipes3D -> T8rinTextureConfig(
                objectSize = 0.75f,
                thickness = 0.14f,
                cameraDistance = 7.2f,
                metallic = 0.7f,
                roughness = 0.22f,
                objectColor = baseColor,
                backgroundColor = 0xFF10141C.toInt()
            )
            TorusGem3D -> T8rinTextureConfig(
                metallic = 0.2f,
                roughness = 0.08f,
                transmission = 0.65f,
                objectColor = baseColor,
                backgroundColor = 0xFF10141C.toInt()
            )
            Sphere3D, EmptiedCube3D -> T8rinTextureConfig(
                metallic = 0.4f,
                roughness = 0.24f,
                objectColor = baseColor,
                backgroundColor = 0xFF10141C.toInt()
            )
            else -> T8rinTextureConfig(
                objectColor = baseColor,
                backgroundColor = 0xFF10141C.toInt()
            )
        }
    }

    val hasThickness: Boolean
        get() = this !in setOf(Sphere3D, Cube3D, CubeStair3D, CubeOctahedron3D, EmptiedCube3D)

    val hasRoundness: Boolean
        get() = this in setOf(
            Cube3D, CubeStair3D, EmptiedCube3D, MobiusTorus3D,
            TorusGem3D, CubeOctahedron3D, InfiniteStructure3D
        )

    val hasRotation: Boolean
        get() = this != Sphere3D

    val hasInnerRadius: Boolean
        get() = this == EmptiedCube3D

    val hasCount: Boolean
        get() = this == MobiusTorus3D
}

data class T8rinTextureConfig(
    val values: Map<String, Float> = emptyMap(),
    val colors: List<Int> = emptyList(),
    val frequency: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val shaderRotation: Float = 0f,
    val phaseX: Float = 0f,
    val phaseY: Float = 0f,
    // Raymarch 3D params
    val innerRadius: Float = 0.9f,
    val objectSize: Float = 1f,
    val thickness: Float = 0.18f,
    val roundness: Float = 0.06f,
    val count: Int = 3,
    val rotationX: Float = 20f,
    val rotationY: Float = 30f,
    val rotationZ: Float = 0f,
    val cameraDistance: Float = 3.5f,
    val cameraYaw: Float = 0f,
    val cameraPitch: Float = 0f,
    val fieldOfView: Float = 45f,
    val metallic: Float = 0.8f,
    val roughness: Float = 0.25f,
    val transmission: Float = 0f,
    val lightAngle: Float = -35f,
    val lightElevation: Float = 50f,
    val objectColor: Int = 0xFFB4C9DD.toInt(),
    val backgroundColor: Int = 0xFF10141C.toInt()
) {
    companion object {
        private val gson = com.google.gson.Gson()

        fun defaultForPattern(type: T8rinPatternType): T8rinTextureConfig = T8rinTextureConfig(
            values = type.parameters.associate { it.name to it.defaultValue },
            colors = type.defaultColors,
            frequency = type.defaultFrequency
        )

        fun defaultForId(id: String): T8rinTextureConfig {
            val key = id.removePrefix("t8rin:")
            T8rinPatternType.values().find { it.name == key }?.let { return defaultForPattern(it) }
            T8rinRaymarchType.values().find { it.name == key }?.let { return it.defaultConfig() }
            return T8rinTextureConfig()
        }

        fun fromJson(json: String?, patternId: String): T8rinTextureConfig {
            if (json.isNullOrBlank()) return defaultForId(patternId)
            return try {
                gson.fromJson(json, T8rinTextureConfig::class.java) ?: defaultForId(patternId)
            } catch (_: Exception) {
                defaultForId(patternId)
            }
        }

        fun toJson(config: T8rinTextureConfig): String = gson.toJson(config)
    }
}
