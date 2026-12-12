package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aimit.domain.model.TerminalModule
import com.aimit.ui.theme.AimitColors

@Composable
fun ModuleGrid(
  columns: Int,
  onModuleClick: (TerminalModule) -> Unit,
  modifier: Modifier = Modifier,
) {
  val modules = TerminalModule.entries
  val rows = modules.chunked(columns.coerceAtLeast(1))

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    rows.forEach { rowModules ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        rowModules.forEach { module ->
          ModuleGridButton(
            module = module,
            onClick = { onModuleClick(module) },
            modifier = Modifier.weight(1f),
          )
        }
        repeat(columns - rowModules.size) { Spacer(modifier = Modifier.weight(1f)) }
      }
    }
  }
}

@Composable
private fun ModuleGridButton(
  module: TerminalModule,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val (icon, accentColor) = moduleVisuals(module)

  Surface(
    modifier =
      modifier
        .defaultMinSize(minHeight = 76.dp)
        .clip(MaterialTheme.shapes.medium)
        .clickable(onClick = onClick)
        .testTag("module_${module.id}"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.size(38.dp)
            .background(
              color = accentColor.copy(alpha = 0.13f),
              shape = RoundedCornerShape(10.dp),
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = module.title,
          tint = accentColor,
          modifier = Modifier.size(20.dp),
        )
      }

      Spacer(modifier = Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = module.title,
          style = MaterialTheme.typography.titleSmall,
          color = AimitColors.TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = module.subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

private fun moduleVisuals(module: TerminalModule): Pair<ImageVector, Color> =
  when (module) {
    TerminalModule.MARKET_STRUCTURE -> Icons.Outlined.AccountTree to AimitColors.CyanAccent
    TerminalModule.LIQUIDITY -> Icons.Outlined.Waves to Color(0xFF38BDF8)
    TerminalModule.FVG -> Icons.Outlined.Layers to AimitColors.EmeraldBull
    TerminalModule.ORDER_FLOW -> Icons.Outlined.BarChart to Color(0xFFA78BFA)
    TerminalModule.AI_RESEARCH -> Icons.Outlined.Psychology to AimitColors.AmberWait
    TerminalModule.TRADE_JOURNAL -> Icons.AutoMirrored.Outlined.ReceiptLong to Color(0xFF34D399)
  }
