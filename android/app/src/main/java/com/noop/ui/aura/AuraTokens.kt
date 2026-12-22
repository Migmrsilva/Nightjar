package com.noop.ui.aura

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noop.R
import com.noop.ui.Palette
import com.noop.ui.PaletteTokens

/*
 * FORK: the "Aura" look (docs/FORK_CHANGES.md, FC-013; docs/DECISIONS.md, D-061).
 *
 * An independent Compose recreation of the visual style shown in screenshots of an iOS app built on NOOP:
 * a near-black page with one soft glow at the top, borderless rounded cards, thin large numerals and bright
 * gradient accents. Nothing was copied from that app: no code, no artwork, no logo.
 *
 * NoopTheme installs [AuraDarkTokens] / [AuraLightTokens] in place of the upstream token sets, so every
 * screen that reads Palette picks the look up without being edited.
 */

/** The dark Aura palette: near-black page, green-grey cards, one colour family per kind of reading. */
val AuraDarkTokens = PaletteTokens(
    surfaceBase = Color(0xFF070909), surfaceRaised = Color(0xFF131716), surfaceOverlay = Color(0xFF1A1F1E),
    surfaceInset = Color(0xFF1C2221), hairline = Color(0xFF1E2423), hairlineStrong = Color(0xFF303837),
    textPrimary = Color(0xFFF5F7F6), textSecondary = Color(0xFFB7BFBE), textTertiary = Color(0xFF828C8B),
    glowAmbient = Color(0xFF0C2A33),
    accent = Color(0xFF3BB2F0), accentHover = Color(0xFF7CD0FA), accentMuted = Color(0xFF0A2B3B), focusRing = Color(0xFF3BB2F0),
    recovery000 = Color(0xFFFF5F5F), recovery030 = Color(0xFFFF9A5A), recovery055 = Color(0xFFF8DA4C),
    recovery078 = Color(0xFFA8E05F), recovery100 = Color(0xFF2FD699),
    strain000 = Color(0xFF9A5A2A), strain033 = Color(0xFFD9772F), strain066 = Color(0xFFF68539), strain100 = Color(0xFFFDBF68),
    sleepAwake = Color(0xFFF0C08E), sleepLight = Color(0xFFA0A9E6), sleepDeep = Color(0xFF5C68BE), sleepREM = Color(0xFF4FB8E8),
    zone1 = Color(0xFF6FB7E8), zone2 = Color(0xFF45CFA8), zone3 = Color(0xFFF4D35E), zone4 = Color(0xFFF9A24E), zone5 = Color(0xFFFF6B5E),
    statusPositive = Color(0xFF3DDC97), statusWarning = Color(0xFFF5B14C), statusCritical = Color(0xFFFF6B5E),
    metricCyan = Color(0xFF5CC8F2), metricPurple = Color(0xFFA48BFA), metricAmber = Color(0xFFF5B85B), metricRose = Color(0xFFFF7D8A),
    chargeColor = Color(0xFF2FD699), chargeDeep = Color(0xFF26C88D), chargeBright = Color(0xFF8AFECF), chargeGlow = Color(0xFF26C88D),
    effortColor = Color(0xFFF9A24E), effortDeep = Color(0xFFF68539), effortBright = Color(0xFFFDBF68), effortGlow = Color(0xFFF68539),
    restColor = Color(0xFF93A0FB), restDeep = Color(0xFF6F7CFE), restBright = Color(0xFFC2CEFF), restGlow = Color(0xFF6F7CFE),
    stressColor = Color(0xFFF5B85B), stressDeep = Color(0xFF4FB8E8), stressBright = Color(0xFFFF6B5E), stressGlow = Color(0xFFF5B85B),
    scenicCenter = Color(0xFF12191B), scenicEdge = Color(0xFF070909), scenicStar = Color(0xFFC8D0D8),
    cardFillTop = Color(0xFF161B1A), cardFillBottom = Color(0xFF101413),
    gold = Color(0xFF2BA8EA), goldLight = Color(0xFF55C2F7), goldDeep = Color(0xFF1685C9),
    goldDeepText = Color(0xFFFFFFFF), signalYellow = Color(0xFFFDDF0B),
    titaniumTop = Color(0xFFF1F3F5), titaniumMid = Color(0xFFC9CFD4), titaniumLow = Color(0xFF969DA4), titaniumDeep = Color(0xFF6B737B),
    tipCore = Color(0xFFFFFFFF),
    heroFill = Color(0xE6101414), heroBorder = Color(0x12FFFFFF),
)

/** The light Aura palette: the same families, darkened enough to read on white. */
val AuraLightTokens = PaletteTokens(
    surfaceBase = Color(0xFFF1F4F4), surfaceRaised = Color(0xFFFFFFFF), surfaceOverlay = Color(0xFFFFFFFF),
    surfaceInset = Color(0xFFE6EBEB), hairline = Color(0xFFDFE5E5), hairlineStrong = Color(0xFFC6CFCF),
    textPrimary = Color(0xFF131918), textSecondary = Color(0xFF46514F), textTertiary = Color(0xFF66716F),
    glowAmbient = Color(0xFFCFE9F2),
    accent = Color(0xFF0B78B8), accentHover = Color(0xFF2496D8), accentMuted = Color(0xFFD9EDF8), focusRing = Color(0xFF0B78B8),
    recovery000 = Color(0xFFC93A3A), recovery030 = Color(0xFFCB6A25), recovery055 = Color(0xFFB08A00),
    recovery078 = Color(0xFF5E9A22), recovery100 = Color(0xFF0F9A68),
    strain000 = Color(0xFF84450F), strain033 = Color(0xFFA85717), strain066 = Color(0xFFC96418), strain100 = Color(0xFFDE8A2B),
    sleepAwake = Color(0xFFC98A4B), sleepLight = Color(0xFF7F8AD6), sleepDeep = Color(0xFF3F4AA0), sleepREM = Color(0xFF1E8DC2),
    zone1 = Color(0xFF3A86C2), zone2 = Color(0xFF159673), zone3 = Color(0xFFB08A00), zone4 = Color(0xFFC96418), zone5 = Color(0xFFC93A3A),
    statusPositive = Color(0xFF0F9A68), statusWarning = Color(0xFFB26F0B), statusCritical = Color(0xFFC93A3A),
    metricCyan = Color(0xFF1E8DC2), metricPurple = Color(0xFF6A50C8), metricAmber = Color(0xFFB26F0B), metricRose = Color(0xFFC2415A),
    chargeColor = Color(0xFF0F9A68), chargeDeep = Color(0xFF0B7D54), chargeBright = Color(0xFF35C892), chargeGlow = Color(0xFF0F9A68),
    effortColor = Color(0xFFC96418), effortDeep = Color(0xFFA85717), effortBright = Color(0xFFEE9A3C), effortGlow = Color(0xFFC96418),
    restColor = Color(0xFF5461D6), restDeep = Color(0xFF3F4AA0), restBright = Color(0xFF7F8AD6), restGlow = Color(0xFF5461D6),
    stressColor = Color(0xFFB26F0B), stressDeep = Color(0xFF1E8DC2), stressBright = Color(0xFFC93A3A), stressGlow = Color(0xFFB26F0B),
    scenicCenter = Color(0xFFFFFFFF), scenicEdge = Color(0xFFF1F4F4), scenicStar = Color(0xFFC6CFCF),
    cardFillTop = Color(0xFFFFFFFF), cardFillBottom = Color(0xFFF8FAFA),
    gold = Color(0xFF0B78B8), goldLight = Color(0xFF2496D8), goldDeep = Color(0xFF075E93),
    goldDeepText = Color(0xFFFFFFFF), signalYellow = Color(0xFFB08A00),
    titaniumTop = Color(0xFFDDE1E6), titaniumMid = Color(0xFFBBC2C9), titaniumLow = Color(0xFF98A0A8), titaniumDeep = Color(0xFF6B737B),
    tipCore = Color(0xFF131918),
    heroFill = Color(0xF2FFFFFF), heroBorder = Color(0x14000000),
)

/** Colours the look needs beyond [Palette]: page glows, icon tiles and the few one-off scenes. */
object AuraColors {
    // Page glows, one per kind of screen. Drawn at low alpha over the page colour.
    val glowToday = Color(0xFF1C5A6B)
    val glowFitness = Color(0xFF5C6A25)
    val glowBody = Color(0xFF4E5C12)
    val glowAge = Color(0xFF127A4D)
    val glowTimeline = Color(0xFF0C5478)
    val glowSettings = Color(0xFF5A3C40)
    val glowFood = Color(0xFF6B4418)
    val glowNight = Color(0xFF3A3186)
    val glowHeart = Color(0xFF6B2230)

    // The orb, centre to rim.
    val orbCore = Color(0xFFBDEBFF)
    val orbLight = Color(0xFF60C4F5)
    val orbMid = Color(0xFF248DC6)
    val orbDeep = Color(0xFF1668A0)

    // The night scene behind the Sleep ring.
    val nightTop = Color(0xFF131021)
    val nightMid = Color(0xFF282248)
    val hillFar = Color(0xFF241D47)
    val hillNear = Color(0xFF171230)
    val star = Color(0xFFE9E6FF)

    // Fixed accents.
    val lime = Color(0xFFD2F14E)
    val cardio = Color(0xFF89D0F0)
    val streak = Color(0xFFF0B85B)
    val route = Color(0xFFFF9A3D)

    /** The map's ground and its grid; dark in both themes, because the routes are drawn as light. */
    val mapGround = Color(0xFF0C1012)
    val mapGrid = Color(0x0DE9F2FF)

    /** The Coach's face, top to bottom. */
    val companionTop = Color(0xFF9BF5D0)
    val companion = Color(0xFF2FC996)
    val companionDeep = Color(0xFF0F8F78)

    /** The foot of the light share card. */
    val shareLight = Color(0xFFDFE9EA)
    val now = Color(0xFFF99245)
    val ink = Color(0xFF0B0E0E)
    val dialCore = Color(0xFF2F3130)
    val hatch = Color(0xFF8A9391)

    /** Icon tile gradients, top to bottom. */
    val tileSleep = listOf(Color(0xFF9EBDEB), Color(0xFF4D83CD))
    val tileBolt = listOf(Color(0xFFFFD99A), Color(0xFFF2A33A))
    val tileWater = listOf(Color(0xFF8DD7F4), Color(0xFF3CA1CB))
    val tileCoffee = listOf(Color(0xFFEBCDAE), Color(0xFFB98355))
    val tileMeal = listOf(Color(0xFFF8CBA3), Color(0xFFE0864A))
    val tileTea = listOf(Color(0xFFCBE5B4), Color(0xFF7FB05C))
    val tileSupplement = listOf(Color(0xFFBCAFD3), Color(0xFF7F6CA6))
    val tileHeart = listOf(Color(0xFFFFA7A7), Color(0xFFE85A6A))
    val tileCardio = listOf(Color(0xFFB4E5FB), Color(0xFF56AEDB))
    val tileStrength = listOf(Color(0xFFE6F98F), Color(0xFFA9CC24))
    val tileMind = listOf(Color(0xFFD9C8FF), Color(0xFF8B6CE0))
    val tileRecovery = listOf(Color(0xFF9BF5D0), Color(0xFF26B883))
    val tileNeutral: List<Color> get() = if (auraDark) tileNeutralDark else tileNeutralLight
    private val tileNeutralDark = listOf(Color(0xFF3A4341), Color(0xFF262D2C))
    private val tileNeutralLight = listOf(Color(0xFFF1F5F6), Color(0xFFDBE3E6))
}

/** Aura type: Outfit for titles and large thin numerals, Instrument Sans for everything that is read. */
@OptIn(ExperimentalTextApi::class)
object AuraType {
    private val outfitWeights = listOf(200, 300, 400, 500, 600, 700)
    private val instrumentWeights = listOf(400, 500, 600, 700)

    /** Titles and numerals. Bundled in res/font under the SIL Open Font License. */
    val display: FontFamily = FontFamily(
        outfitWeights.map { w ->
            Font(R.font.outfit_variable, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
        },
    )

    /**
     * Body text and labels. Bundled in res/font under the SIL Open Font License.
     *
     * The width is the font's normal one and only makes the settings differ from [display]'s. Compose loads both through
     * one Paint, which ignores settings equal to the last ones: bold body text loaded after a bold title stayed regular.
     */
    val text: FontFamily = FontFamily(
        instrumentWeights.map { w ->
            Font(
                R.font.instrument_sans_variable, FontWeight(w),
                variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(100f)),
            )
        },
    )

    /** A thin hero numeral: tabular, slightly tightened. */
    fun hero(size: Float, weight: Int = 300) = TextStyle(
        fontFamily = display, fontWeight = FontWeight(weight), fontSize = size.sp,
        letterSpacing = (-size * 0.02f).sp, fontFeatureSettings = "tnum",
    )

    /** A title or value in Outfit. */
    fun title(size: Float, weight: Int = 500) = TextStyle(
        fontFamily = display, fontWeight = FontWeight(weight), fontSize = size.sp, fontFeatureSettings = "tnum",
    )
}

/** Shape sizes the look uses on top of Metrics. */
object AuraMetrics {
    val pillRadius = 28.dp
    val pillHeight = 68.dp
    val tileIcon = 44.dp
    val tileIconSmall = 34.dp
    val heroDial = 316.dp
    val sleepDial = 268.dp
    val glowHeight = 460.dp
}

/** A vertical gradient brush over an icon tile's two stops. */
@Composable
internal fun rememberTileBrush(stops: List<Color>): Brush = remember(stops) { Brush.verticalGradient(stops) }

/** True while the dark Aura palette is on; scenes that only work on black fall back to flat colour otherwise. */
internal val auraDark: Boolean get() = !Palette.isLight
