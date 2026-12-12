package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.network.IstDateTimeUtil
import com.aimit.smc.AgentResultItem
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.ZoneStatus
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SmcFilterTab(val label: String) {
  ALL("All"),
  STRUCTURE("Structure"),
  ZONES("OB / FVG"),
  FLOW_LIQ("Liq / Flow"),
}

@Composable
fun SmcZonesCard(
  zones: List<AgentResultItem>,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  var activeFilter by remember { mutableStateOf(SmcFilterTab.ALL) }

  val filteredZones =
    remember(zones, activeFilter) {
      when (activeFilter) {
        SmcFilterTab.ALL -> zones
        SmcFilterTab.STRUCTURE ->
          zones.filter {
            it.zoneType == SmcZoneType.BOS ||
              it.zoneType == SmcZoneType.CHOCH ||
              it.zoneType == SmcZoneType.REGIME
          }
        SmcFilterTab.ZONES ->
          zones.filter {
            it.zoneType == SmcZoneType.BULLISH_FVG ||
              it.zoneType == SmcZoneType.BEARISH_FVG ||
              it.zoneType == SmcZoneType.BULLISH_OB ||
              it.zoneType == SmcZoneType.BEARISH_OB
          }
        SmcFilterTab.FLOW_LIQ ->
          zones.filter {
            it.zoneType == SmcZoneType.BSL ||
              it.zoneType == SmcZoneType.SSL ||
              it.zoneType == SmcZoneType.ORDER_FLOW ||
              it.zoneType == SmcZoneType.VWAP_BIAS
          }
      }
    }

  Surface(
    modifier = modifier.fillMaxWidth().testTag("smc_zones_card"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.Layers,
            contentDescription = "Detected SMC Zones",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Agent Signals",
            style = MaterialTheme.typography.titleMedium,
            color = AimitColors.TextPrimary,
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
          SmcFilterTab.entries.forEach { tab ->
            val selected = tab == activeFilter
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(6.dp))
                  .background(
                    if (selected) AimitColors.CyanAccent.copy(alpha = 0.16f)
                    else AimitColors.TerminalSurfaceElevated
                  )
                  .border(
                    width = 1.dp,
                    color =
                      if (selected) AimitColors.CyanAccent.copy(alpha = 0.55f)
                      else AimitColors.TerminalBorder,
                    shape = RoundedCornerShape(6.dp),
                  )
                  .clickable { activeFilter = tab }
                  .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
              Text(
                text = tab.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) AimitColors.CyanAccent else AimitColors.TextMuted,
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      if (filteredZones.isEmpty()) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
              .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(10.dp))
              .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
          Text(
            text =
              "No outputs in agent_results for this filter yet. Sync candles or stream live candle closes to run all 7 SMC & Order Flow agents.",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextMuted,
          )
        }
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          filteredZones.take(8).forEachIndexed { index, zone ->
            SmcZoneRow(zone = zone)
            if (index < filteredZones.take(8).lastIndex) {
              HorizontalDivider(color = AimitColors.TerminalBorder.copy(alpha = 0.45f))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SmcZoneRow(zone: AgentResultItem) {
  val monoFont = LocalMonoFontFamily.current
  val directionColor =
    when (zone.direction) {
      SmcDirection.BULLISH -> AimitColors.EmeraldBull
      SmcDirection.BEARISH -> AimitColors.CrimsonBear
      SmcDirection.NEUTRAL -> AimitColors.AmberWait
    }
  val isMitigated = zone.status == ZoneStatus.MITIGATED

  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.background(
              color = directionColor.copy(alpha = 0.14f),
              shape = RoundedCornerShape(6.dp),
            )
            .border(
              width = 1.dp,
              color = directionColor.copy(alpha = 0.5f),
              shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
      ) {
        Text(
          text = zone.zoneType.label.uppercase(),
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          color = directionColor,
        )
      }

      Spacer(modifier = Modifier.width(10.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = zone.summary,
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text =
            "${IstDateTimeUtil.formatIstChartLabel(zone.candleTimestampMs)} IST • Conf ${(zone.confidence * 100).roundToInt()}%",
          fontFamily = monoFont,
          fontSize = 10.sp,
          color = AimitColors.TextMuted,
        )
      }
    }

    Spacer(modifier = Modifier.width(8.dp))

    Column(horizontalAlignment = Alignment.End) {
      Text(
        text = formatSmcPrice(zone.priceLevel),
        fontFamily = monoFont,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = directionColor,
      )
      Text(
        text = zone.status.label,
        fontFamily = monoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (isMitigated) AimitColors.TextMuted else AimitColors.CyanAccent,
      )
    }
  }
}

private fun formatSmcPrice(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
