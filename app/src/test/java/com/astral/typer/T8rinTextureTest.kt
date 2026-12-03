package com.astral.typer

import com.astral.typer.utils.PatternManager
import com.astral.typer.utils.textures.T8rinPatternType
import com.astral.typer.utils.textures.T8rinRaymarchType
import com.astral.typer.utils.textures.T8rinTextureConfig
import com.astral.typer.utils.textures.patternShader
import com.astral.typer.utils.textures.raymarchShader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T8rinTextureTest {

    @Test
    fun allPatternShadersGenerateNonEmptyGlsl() {
        val types = T8rinPatternType.values()
        assertTrue("Expected 200+ pattern textures, got ${types.size}", types.size >= 240)
        for (type in types) {
            val shader = patternShader(type)
            assertTrue("Shader for ${type.name} should contain gl_FragColor", shader.contains("gl_FragColor"))
            assertTrue("Display name for ${type.name} should not be blank", type.displayName.isNotBlank())
            val resolved = type.resolve(emptyMap())
            assertEquals("Resolved params count for ${type.name}", type.parameters.size, resolved.size)
        }
    }

    @Test
    fun allRaymarchShadersGenerateNonEmptyGlsl() {
        val types = T8rinRaymarchType.values()
        assertEquals(15, types.size)
        for (type in types) {
            val shader = raymarchShader(type)
            assertTrue("Raymarch shader for ${type.name} should contain gl_FragColor", shader.contains("gl_FragColor"))
            assertTrue("Display name for ${type.name} should not be blank", type.displayName.isNotBlank())
        }
    }

    @Test
    fun configJsonRoundTripPreservesParameters() {
        val id = "${PatternManager.T8RIN_PREFIX}${T8rinPatternType.AnechoicWedges.name}"
        assertTrue(PatternManager.isT8rinPattern(id))
        assertFalse(PatternManager.isT8rinPattern("patterns/6-other/whitecarbon.svg"))
        assertNotNull(PatternManager.findT8rinPatternType(id))

        val original = T8rinTextureConfig.defaultForId(id).copy(
            frequency = 7.5f,
            shaderRotation = 45f,
            values = mapOf("wedgePitch" to 5f, "wedgeDepth" to 0.8f, "foamPores" to 0.4f)
        )
        val json = T8rinTextureConfig.toJson(original)
        val restored = T8rinTextureConfig.fromJson(json, id)
        assertEquals(7.5f, restored.frequency, 0.001f)
        assertEquals(45f, restored.shaderRotation, 0.001f)
        assertEquals(5f, restored.values["wedgePitch"] ?: -1f, 0.001f)
    }
}
