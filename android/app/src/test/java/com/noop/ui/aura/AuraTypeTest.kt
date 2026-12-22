package com.noop.ui.aura

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import org.junit.Assert.assertEquals
import org.junit.Test

/** The two bundled fonts are loaded through one Paint, which skips settings equal to the last ones it was given. */
@OptIn(ExperimentalTextApi::class)
class AuraTypeTest {
    @Test
    fun noTwoFontsShareTheirSettings() {
        val fonts = listOf(AuraType.display, AuraType.text).flatMap { (it as FontListFontFamily).fonts }.map { it as ResourceFont }
        val settings = fonts.map { font -> font.variationSettings.settings.map { it.axisName to it.toVariationValue(null) } }
        assertEquals(settings.size, settings.toSet().size)
    }
}
