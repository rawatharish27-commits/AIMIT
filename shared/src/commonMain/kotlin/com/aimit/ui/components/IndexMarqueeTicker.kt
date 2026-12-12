package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.MarqueeIndexQuote
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.isActive

/**
 * Continuous Right-to-Left auto-scrolling ticker for Indian Indices & MCX Commodities.
 * Increasing scroll offset shifts items seamlessly from Right to Left across the screen.
 */
@Composable
fun IndexMarqueeTicker(
  quotes: List<MarqueeIndexQuote>,
  onQuoteClick: (MarqueeIndexQuote) -> Unit,
  onRefreshClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val scrollState = rememberScrollState()

  LaunchedEffect(quotes.size) {
    if (quotes.isEmpty()) return@LaunchedEffect
    var lastNanos = 0L
    while (isActive) {
      withFrameNanos { frameNanos ->
        if (lastNanos != 0L) {
          val dtSec = ((frameNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
          if (!scrollState.isScrollInProgress && scrollState.maxValue > 0) {
            val deltaPx = 72f * dtSec
            val halfMax = scrollState.maxValue / 2f
            if (scrollState.value >= halfMax && halfMax > 0f) {
              // Seamless wrap back to start of duplicated stream
              scrollState.dispatchRawDelta(-halfMax)
            }
            scrollState.dispatchRawDelta(deltaPx)
          }
        }
        lastNanos = frameNanos
      }
    }
  }

  Surface(
    modifier = modifier.fillMaxWidth().testTag("index_marquee_ticker"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.background(AimitColors.CyanAccent.copy(alpha = 0.14f), RoundedCornerShape(5.dp))
            .border(1.dp, AimitColors.CyanAccent.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)
      ) {
        Text(
          text = "INDICES • MCX",
          fontFamily = monoFont,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold,
          color = AimitColors.CyanAccent,
        )
      }

      Spacer(modifier = Modifier.width(8.dp))

      Row(
        modifier = Modifier.weight(1f).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Duplicate once for continuous infinite right-to-left loop
        val loopList = if (quotes.isEmpty()) emptyList() else quotes + quotes
        loopList.forEachIndexed { idx, quote ->
          MarqueeQuoteChip(
            quote = quote,
            onClick = { onQuoteClick(quote) },
            modifier = if (idx < quotes.size) Modifier.testTag("marquee_item_${quote.symbol}") else Modifier,
          )
        }
      }

      IconButton(
        onClick = onRefreshClick,
        modifier = Modifier.size(32.dp).testTag("refresh_marquee_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.Refresh,
          contentDescription = "Refresh Index & MCX Quotes",
          tint = AimitColors.CyanAccent,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun MarqueeQuoteChip(
  quote: MarqueeIndexQuote,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val hasPrice = quote.ltp > 0.0
  val isUp = quote.changePct >= 0.0
  val accentColor =
    when {
      !hasPrice -> AimitColors.TextSecondary
      isUp -> AimitColors.EmeraldBull
      else -> AimitColors.CrimsonBear
    }

  Row(
    modifier =
      modifier
        .clip(RoundedCornerShape(6.dp))
        .background(AimitColors.ObsidianVoid)
        .border(
          1.dp,
          if (quote.isCommodity) AimitColors.AmberWait.copy(alpha = 0.35f) else AimitColors.TerminalBorder,
          RoundedCornerShape(6.dp),
        )
        .clickable(onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = quote.symbol,
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = if (quote.isCommodity) AimitColors.AmberWait else AimitColors.TextPrimary,
    )
    Text(
      text = if (hasPrice) formatMarqueePrice(quote.ltp) else "--",
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      color = AimitColors.TextPrimary,
    )
    if (hasPrice) {
      val sign = if (isUp) "+" else ""
      Text(
        text = "$sign${formatMarqueePrice(quote.changePct)}%",
        fontFamily = monoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = accentColor,
      )
    }
  }
}

private fun formatMarqueePrice(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
