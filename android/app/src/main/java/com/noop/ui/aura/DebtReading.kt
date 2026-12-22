package com.noop.ui.aura

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.noop.analytics.SleepDebt
import com.noop.analytics.SleepDebtLedger
import com.noop.ui.DebtDeltaBars
import com.noop.ui.Metrics
import com.noop.ui.NoopCard
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.SectionHeader
import com.noop.ui.SleepChartFooter
import com.noop.ui.SleepHairline
import com.noop.ui.debtBalanceColor
import com.noop.ui.debtSigned
import com.noop.ui.debtTag
import com.noop.ui.durationText
import fitness.ui.R as FitR

/**
 * FORK: the sleep-debt card on the need and the debt the rest of the Sleep screen states (docs/FORK_CHANGES.md,
 * FC-013).
 *
 * NOOP's ledger measures every night against one fixed need and carries its own debt. With a need imported from
 * WHOOP the ring and the debt tile use those instead, so the card beside them named a second need and a second debt.
 * [ledger] holds each night against that night's own need.
 */
internal data class DebtReading(val debtMin: Double, val ledger: SleepDebtLedger) {
    companion object {
        /**
         * Null when the newest night has no imported need: NOOP's own ledger then already
         * agrees with the tile.
         */
        fun of(noop: SleepDebtLedger, debtMin: Double?, importedNeed: Map<String, Double>): DebtReading? {
            fun need(day: String) = importedNeed[day]?.takeIf { it > 0.0 }
            val last = noop.nights.lastOrNull()?.let { need(it.day) } ?: return null
            if (debtMin == null) return null
            val nights = noop.nights.map { it.copy(deltaMin = it.sleptMin - (need(it.day) ?: noop.needMin)) }
            return DebtReading(debtMin, SleepDebtLedger(balanceMin = nights.sumOf { it.deltaMin }, nights = nights, needMin = last))
        }
    }
}

@Composable
internal fun DebtReadingCard(reading: DebtReading) {
    // The headline's colour and tag follow the debt; the bars and the footer follow the nights.
    val debt = reading.ledger.copy(balanceMin = -reading.debtMin)
    val onTarget = reading.debtMin < SleepDebt.ON_TARGET_BAND_MIN
    val need = durationText(reading.ledger.needMin)
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        SectionHeader(stringResource(FitR.string.aura_debt_title), overline = stringResource(FitR.string.aura_debt_nights, reading.ledger.nightCount))
        NoopCard(padding = Metrics.cardPadding, tint = Palette.restColor) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (onTarget) stringResource(FitR.string.aura_debt_on_target) else durationText(reading.debtMin),
                        style = AuraType.hero(30f, 300), color = debtBalanceColor(debt), maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    Text(debtTag(debt), style = NoopType.captionNumber, color = debtBalanceColor(debt))
                }
                Text(
                    if (onTarget) stringResource(FitR.string.aura_debt_none, need)
                    else stringResource(FitR.string.aura_debt_in_need, need, durationText(reading.debtMin)),
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
                DebtDeltaBars(reading.ledger)
                SleepHairline()
                SleepChartFooter(
                    listOf(
                        stringResource(FitR.string.aura_debt_balance) to debtSigned(reading.ledger.balanceMin),
                        stringResource(FitR.string.aura_debt_need) to need,
                    ),
                )
            }
        }
    }
}
