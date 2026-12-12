package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.LiveQuoteState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.IstDateTimeUtil
import com.aimit.smc.AgentResultItem
import com.aimit.smc.ResearchSignal
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.ZoneStatus
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SUPPORTED_TIMEFRAMES = listOf("1m", "5m", "15m", "1h", "1d")

@Composable
fun ChartCanvasCard(
  settings: AppSettingsState,
  candles: List<CandlePoint>,
  liveQuote: LiveQuoteState?,
  smcZones: List<AgentResultItem>,
  isSyncing: Boolean,
  syncProgressMessage: String?,
  onInstrumentPickerClick: () -> Unit,
  onTimeframeSelect: (String) -> Unit,
  onConfigureCredentialsClick: () -> Unit,
  onSyncNowClick: () -> Unit,
  onSyncFiveYearClick: (() -> Unit)? = null,
  latestSignal: ResearchSignal? = null,
  chartHeight: Dp = 248.dp,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  var inspectedIndex by remember(candles) { mutableStateOf<Int?>(null) }

  val activeCandle =
    inspectedIndex?.let { idx -> candles.getOrNull(idx) } ?: candles.lastOrNull()
  val previousCandle =
    if (inspectedIndex != null && inspectedIndex!! > 0) candles.getOrNull(inspectedIndex!! - 1)
    else if (candles.size >= 2) candles[candles.size - 2]
    else null

  Surface(
    modifier = modifier.fillMaxWidth().testTag("chart_canvas_card"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Top bar: Instrument Selector + Timeframe Pills
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(AimitColors.TerminalSurfaceElevated.copy(alpha = 0.65f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier =
            Modifier.weight(1f)
              .clip(RoundedCornerShape(8.dp))
              .clickable(onClick = onInstrumentPickerClick)
              .padding(horizontal = 4.dp, vertical = 4.dp)
              .testTag("instrument_selector_button"),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Outlined.CandlestickChart,
            contentDescription = "Select Instrument",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "${settings.selectedSymbol} • ${settings.selectedExchange}",
            style = MaterialTheme.typography.titleMedium,
            color = AimitColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Icon(
            imageVector = Icons.Outlined.KeyboardArrowDown,
            contentDescription = "Open Instrument List",
            tint = AimitColors.TextSecondary,
            modifier = Modifier.size(16.dp),
          )
        }

        Spacer(modifier = Modifier.width(6.dp))

        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SUPPORTED_TIMEFRAMES.forEach { tf ->
            val selected = tf.equals(settings.timeframe, ignoreCase = true)
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(5.dp))
                  .background(
                    if (selected) AimitColors.CyanAccent.copy(alpha = 0.18f)
                    else Color.Transparent
                  )
                  .border(
                    width = 1.dp,
                    color =
                      if (selected) AimitColors.CyanAccent.copy(alpha = 0.55f)
                      else AimitColors.TerminalBorder,
                    shape = RoundedCornerShape(5.dp),
                  )
                  .clickable { onTimeframeSelect(tf) }
                  .padding(horizontal = 7.dp, vertical = 3.dp)
                  .testTag("timeframe_$tf")
            ) {
              Text(
                text = tf.uppercase(),
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) AimitColors.CyanAccent else AimitColors.TextMuted,
              )
            }
          }
          if (onSyncFiveYearClick != null) {
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(5.dp))
                  .background(AimitColors.EmeraldBull.copy(alpha = 0.14f))
                  .border(1.dp, AimitColors.EmeraldBull.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                  .clickable(enabled = !isSyncing, onClick = onSyncFiveYearClick)
                  .padding(horizontal = 7.dp, vertical = 3.dp)
                  .testTag("sync_5y_mtf_button")
            ) {
              Text(
                text = "5Y MTF",
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.EmeraldBull,
              )
            }
          }
        }
      }

      // Live WebSocket Quote Strip OR Latest Candle OHLC Bar
      if (liveQuote != null) {
        val deltaColor =
          if (liveQuote.change >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.85f))
              .padding(horizontal = 12.dp, vertical = 7.dp)
              .testTag("live_price_ticker"),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier =
                Modifier.size(7.dp).background(AimitColors.EmeraldBull, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = formatPrice(liveQuote.ltp),
              fontFamily = monoFont,
              fontSize = 15.sp,
              fontWeight = FontWeight.ExtraBold,
              color = deltaColor,
            )
          }

          Text(
            text =
              "${if (liveQuote.change >= 0.0) "+" else ""}${formatPrice(liveQuote.change)} (${formatPrice(liveQuote.changePct)}%)",
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = deltaColor,
          )
        }
      } else if (activeCandle != null) {
        val prevClose = previousCandle?.close ?: activeCandle.open
        val change = activeCandle.close - prevClose
        val changePct = if (prevClose != 0.0) (change / prevClose) * 100.0 else 0.0
        val deltaColor = if (change >= 0) AimitColors.EmeraldBull else AimitColors.CrimsonBear

        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.7f))
              .padding(horizontal = 12.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              "O ${formatPrice(activeCandle.open)}  H ${formatPrice(activeCandle.high)}  L ${formatPrice(activeCandle.low)}  C ${formatPrice(activeCandle.close)}",
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = AimitColors.TextSecondary,
          )
          Text(
            text =
              "${if (change >= 0) "+" else ""}${formatPrice(change)} (${formatPrice(changePct)}%)",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = deltaColor,
          )
        }
      }

      // Main Chart Canvas + SMC Zone Overlays + Right Price Axis
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(chartHeight)
            .background(
              Brush.verticalGradient(
                colors = listOf(AimitColors.ObsidianVoid, AimitColors.TerminalSurface)
              )
            )
      ) {
        val visibleCandles = remember(candles) { candles.takeLast(80) }
        val minPrice = remember(visibleCandles) { visibleCandles.minOfOrNull { it.low } ?: 0.0 }
        val maxPrice = remember(visibleCandles) { visibleCandles.maxOfOrNull { it.high } ?: 0.0 }
        val maxVolume =
          remember(visibleCandles) {
            (visibleCandles.maxOfOrNull { it.volume } ?: 1L).coerceAtLeast(1L)
          }

        Row(
          modifier =
            Modifier.fillMaxSize().padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
        ) {
          Box(
            modifier =
              Modifier.weight(1f)
                .fillMaxHeight()
                .pointerInput(visibleCandles) {
                  detectTapGestures { offset ->
                    if (visibleCandles.isNotEmpty() && size.width > 0) {
                      val idx =
                        ((offset.x / size.width) * visibleCandles.size)
                          .toInt()
                          .coerceIn(0, visibleCandles.lastIndex)
                      val globalIdx = (candles.size - visibleCandles.size) + idx
                      inspectedIndex = if (inspectedIndex == globalIdx) null else globalIdx
                    }
                  }
                }
                .pointerInput(visibleCandles) {
                  detectDragGestures(
                    onDragEnd = { inspectedIndex = null },
                    onDragCancel = { inspectedIndex = null },
                  ) { change, _ ->
                    if (visibleCandles.isNotEmpty() && size.width > 0) {
                      val idx =
                        ((change.position.x / size.width) * visibleCandles.size)
                          .toInt()
                          .coerceIn(0, visibleCandles.lastIndex)
                      inspectedIndex = (candles.size - visibleCandles.size) + idx
                    }
                  }
                }
          ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
              val w = size.width
              val h = size.height
              val candleAreaHeight = h * 0.82f
              val volumeAreaTop = h * 0.85f
              val volumeAreaHeight = h - volumeAreaTop
              val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f)

              // Horizontal price gridlines
              for (i in 0..4) {
                val y = candleAreaHeight * (i.toFloat() / 4f)
                drawLine(
                  color = AimitColors.GridLine,
                  start = Offset(0f, y),
                  end = Offset(w, y),
                  strokeWidth = 1.dp.toPx(),
                  pathEffect = if (i in 1..3) dashEffect else null,
                )
              }

              // Vertical time gridlines
              for (i in 0..6) {
                val x = w * (i.toFloat() / 6f)
                drawLine(
                  color = AimitColors.GridLine,
                  start = Offset(x, 0f),
                  end = Offset(x, h),
                  strokeWidth = 1.dp.toPx(),
                  pathEffect = if (i in 1..5) dashEffect else null,
                )
              }

              if (visibleCandles.isNotEmpty()) {
                val priceRange = max(maxPrice - minPrice, 0.05)

                // Overlay active FVG/OB zones, BOS/CHoCH & BSL/SSL liquidity lines
                smcZones
                  .filter { it.status == ZoneStatus.ACTIVE }
                  .take(10)
                  .forEach { zone ->
                    val zoneColor =
                      when (zone.direction) {
                        SmcDirection.BULLISH -> AimitColors.EmeraldBull
                        SmcDirection.BEARISH -> AimitColors.CrimsonBear
                        SmcDirection.NEUTRAL -> AimitColors.AmberWait
                      }

                    when (zone.zoneType) {
                      SmcZoneType.BULLISH_FVG,
                      SmcZoneType.BEARISH_FVG,
                      SmcZoneType.BULLISH_OB,
                      SmcZoneType.BEARISH_OB -> {
                        if (zone.zoneHigh >= minPrice && zone.zoneLow <= maxPrice) {
                          val yTop =
                            (candleAreaHeight -
                                (((zone.zoneHigh - minPrice) / priceRange) * candleAreaHeight)
                                  .toFloat())
                              .coerceIn(0f, candleAreaHeight)
                          val yBot =
                            (candleAreaHeight -
                                (((zone.zoneLow - minPrice) / priceRange) * candleAreaHeight)
                                  .toFloat())
                              .coerceIn(0f, candleAreaHeight)
                          val alpha =
                            if (zone.zoneType == SmcZoneType.BULLISH_OB || zone.zoneType == SmcZoneType.BEARISH_OB) {
                              0.20f
                            } else {
                              0.13f
                            }
                          drawRect(
                            color = zoneColor.copy(alpha = alpha),
                            topLeft = Offset(0f, min(yTop, yBot)),
                            size = Size(w, max(abs(yBot - yTop), 2.dp.toPx())),
                          )
                        }
                      }
                      SmcZoneType.BOS,
                      SmcZoneType.CHOCH,
                      SmcZoneType.BSL,
                      SmcZoneType.SSL,
                      SmcZoneType.TRAP_HUNT -> {
                        if (zone.priceLevel in minPrice..maxPrice) {
                          val yLevel =
                            candleAreaHeight -
                              (((zone.priceLevel - minPrice) / priceRange) * candleAreaHeight)
                                .toFloat()
                          val lineColor =
                            if (zone.zoneType == SmcZoneType.BSL ||
                              zone.zoneType == SmcZoneType.SSL ||
                              zone.zoneType == SmcZoneType.TRAP_HUNT
                            ) {
                              AimitColors.AmberWait.copy(alpha = 0.65f)
                            } else {
                              zoneColor.copy(alpha = 0.55f)
                            }
                          drawLine(
                            color = lineColor,
                            start = Offset(0f, yLevel),
                            end = Offset(w, yLevel),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect,
                          )
                        }
                      }
                      SmcZoneType.REGIME,
                      SmcZoneType.ORDER_FLOW,
                      SmcZoneType.VWAP_BIAS,
                      SmcZoneType.PIVOT_MA -> Unit
                    }
                  }

                // Draw Big-Move OB Retest Entry Zone + SL / TP1 / TP2 levels for ARMED & ENTRY states
                val detState = latestSignal?.detectorState
                val showPlanOverlay =
                  (latestSignal != null && latestSignal.action != ResearchSignalAction.WAIT) ||
                    (detState != null &&
                      detState.stage in setOf(
                        com.aimit.smc.DetectorStage.ARMED,
                        com.aimit.smc.DetectorStage.ENTRY,
                        com.aimit.smc.DetectorStage.TAKE_PROFIT_WARNING,
                      ))
                if (showPlanOverlay) {
                  val zLo = detState?.entryZoneLow
                  val zHi = detState?.entryZoneHigh
                  if (zLo != null && zHi != null && zHi >= minPrice && zLo <= maxPrice) {
                    val yTop =
                      (candleAreaHeight - (((zHi - minPrice) / priceRange) * candleAreaHeight).toFloat())
                        .coerceIn(0f, candleAreaHeight)
                    val yBot =
                      (candleAreaHeight - (((zLo - minPrice) / priceRange) * candleAreaHeight).toFloat())
                        .coerceIn(0f, candleAreaHeight)
                    val obColor =
                      when (detState.direction) {
                        ResearchSignalAction.BUY -> AimitColors.EmeraldBull
                        ResearchSignalAction.SELL -> AimitColors.CrimsonBear
                        else -> AimitColors.CyanAccent
                      }
                    drawRect(
                      color = obColor.copy(alpha = 0.16f),
                      topLeft = Offset(0f, min(yTop, yBot)),
                      size = Size(w, max(abs(yBot - yTop), 3.dp.toPx())),
                    )
                  }

                  val slPrice = latestSignal?.stopLoss ?: detState?.stopLoss
                  slPrice?.let { sl ->
                    if (sl in minPrice..maxPrice) {
                      val ySl =
                        candleAreaHeight -
                          (((sl - minPrice) / priceRange) * candleAreaHeight).toFloat()
                      drawLine(
                        color = AimitColors.CrimsonBear.copy(alpha = 0.85f),
                        start = Offset(0f, ySl),
                        end = Offset(w, ySl),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dashEffect,
                      )
                    }
                  }

                  val tp1Price = latestSignal?.slTargetPlan?.target1 ?: detState?.tp1
                  tp1Price?.let { tp1 ->
                    if (tp1 in minPrice..maxPrice) {
                      val yTp1 =
                        candleAreaHeight -
                          (((tp1 - minPrice) / priceRange) * candleAreaHeight).toFloat()
                      drawLine(
                        color = AimitColors.CyanAccent.copy(alpha = 0.78f),
                        start = Offset(0f, yTp1),
                        end = Offset(w, yTp1),
                        strokeWidth = 1.0.dp.toPx(),
                        pathEffect = dashEffect,
                      )
                    }
                  }

                  val tp2Price = latestSignal?.targetPrice ?: detState?.tp2
                  tp2Price?.let { tp ->
                    if (tp in minPrice..maxPrice) {
                      val yTp =
                        candleAreaHeight -
                          (((tp - minPrice) / priceRange) * candleAreaHeight).toFloat()
                      drawLine(
                        color = AimitColors.EmeraldBull.copy(alpha = 0.88f),
                        start = Offset(0f, yTp),
                        end = Offset(w, yTp),
                        strokeWidth = 1.3.dp.toPx(),
                        pathEffect = dashEffect,
                      )
                    }
                  }
                }

                val slotWidth = w / visibleCandles.size.coerceAtLeast(1)
                val bodyWidth = (slotWidth * 0.64f).coerceIn(2.dp.toPx(), 12.dp.toPx())
                val offsetBase = candles.size - visibleCandles.size

                visibleCandles.forEachIndexed { idx, candle ->
                  val centerX = (idx + 0.5f) * slotWidth
                  val yHigh =
                    candleAreaHeight -
                      (((candle.high - minPrice) / priceRange) * candleAreaHeight).toFloat()
                  val yLow =
                    candleAreaHeight -
                      (((candle.low - minPrice) / priceRange) * candleAreaHeight).toFloat()
                  val yOpen =
                    candleAreaHeight -
                      (((candle.open - minPrice) / priceRange) * candleAreaHeight).toFloat()
                  val yClose =
                    candleAreaHeight -
                      (((candle.close - minPrice) / priceRange) * candleAreaHeight).toFloat()

                  val isBullish = candle.close >= candle.open
                  val candleColor =
                    if (isBullish) AimitColors.EmeraldBull else AimitColors.CrimsonBear

                  drawLine(
                    color = candleColor,
                    start = Offset(centerX, yHigh),
                    end = Offset(centerX, yLow),
                    strokeWidth = 1.3.dp.toPx(),
                  )

                  val rectTop = min(yOpen, yClose)
                  val rectHeight = max(abs(yClose - yOpen), 1.8.dp.toPx())
                  drawRect(
                    color = candleColor,
                    topLeft = Offset(centerX - bodyWidth / 2f, rectTop),
                    size = Size(bodyWidth, rectHeight),
                  )

                  if (candle.volume > 0L) {
                    val volHeight =
                      ((candle.volume.toFloat() / maxVolume.toFloat()) * volumeAreaHeight)
                        .coerceAtLeast(1.dp.toPx())
                    drawRect(
                      color = candleColor.copy(alpha = 0.35f),
                      topLeft = Offset(centerX - bodyWidth / 2f, h - volHeight),
                      size = Size(bodyWidth, volHeight),
                    )
                  }

                  if (inspectedIndex == offsetBase + idx) {
                    drawLine(
                      color = AimitColors.CyanAccent.copy(alpha = 0.7f),
                      start = Offset(centerX, 0f),
                      end = Offset(centerX, h),
                      strokeWidth = 1.dp.toPx(),
                      pathEffect = dashEffect,
                    )
                    drawLine(
                      color = AimitColors.CyanAccent.copy(alpha = 0.7f),
                      start = Offset(0f, yClose),
                      end = Offset(w, yClose),
                      strokeWidth = 1.dp.toPx(),
                      pathEffect = dashEffect,
                    )
                  }
                }

                // Live LTP horizontal price line
                liveQuote?.let { quote ->
                  if (quote.ltp in minPrice..maxPrice) {
                    val yLtp =
                      candleAreaHeight -
                        (((quote.ltp - minPrice) / priceRange) * candleAreaHeight).toFloat()
                    drawLine(
                      color = AimitColors.CyanAccent,
                      start = Offset(0f, yLtp),
                      end = Offset(w, yLtp),
                      strokeWidth = 1.2.dp.toPx(),
                    )
                  }
                }
              }
            }

            inspectedIndex?.let { idx ->
              candles.getOrNull(idx)?.let { c ->
                Box(
                  modifier =
                    Modifier.align(Alignment.TopStart)
                      .padding(4.dp)
                      .background(
                        AimitColors.TerminalSurfaceElevated.copy(alpha = 0.92f),
                        RoundedCornerShape(6.dp),
                      )
                      .border(
                        1.dp,
                        AimitColors.CyanAccent.copy(alpha = 0.5f),
                        RoundedCornerShape(6.dp),
                      )
                      .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                  Text(
                    text =
                      "${IstDateTimeUtil.formatIstChartLabel(c.timestampMs)} IST • Vol ${c.volume}",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    color = AimitColors.CyanAccent,
                  )
                }
              }
            }
          }

          if (visibleCandles.isNotEmpty()) {
            val midPrice = (minPrice + maxPrice) / 2.0
            Column(
              modifier =
                Modifier.width(62.dp).fillMaxHeight().padding(start = 6.dp, bottom = 30.dp),
              verticalArrangement = Arrangement.SpaceBetween,
              horizontalAlignment = Alignment.End,
            ) {
              Text(
                text = formatPrice(maxPrice),
                fontFamily = monoFont,
                fontSize = 9.sp,
                color = AimitColors.TextSecondary,
              )
              Text(
                text = formatPrice(midPrice),
                fontFamily = monoFont,
                fontSize = 9.sp,
                color = AimitColors.TextMuted,
              )
              Text(
                text = formatPrice(minPrice),
                fontFamily = monoFont,
                fontSize = 9.sp,
                color = AimitColors.TextSecondary,
              )
            }
          }
        }

        if (isSyncing) {
          Row(
            modifier =
              Modifier.align(Alignment.Center)
                .background(
                  AimitColors.TerminalSurfaceElevated.copy(alpha = 0.94f),
                  RoundedCornerShape(12.dp),
                )
                .border(
                  1.dp,
                  AimitColors.CyanAccent.copy(alpha = 0.55f),
                  RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              color = AimitColors.CyanAccent,
              strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
              text = syncProgressMessage ?: "Syncing with Angel One...",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextPrimary,
            )
          }
        } else if (candles.isEmpty()) {
          Column(
            modifier =
              Modifier.align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .background(
                  color = AimitColors.TerminalSurface.copy(alpha = 0.92f),
                  shape = RoundedCornerShape(12.dp),
                )
                .border(
                  width = 1.dp,
                  color = AimitColors.TerminalBorderBright,
                  shape = RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(
                modifier =
                  Modifier.size(8.dp)
                    .background(
                      color =
                        if (settings.hasApiCredentials) AimitColors.CyanAccent
                        else AimitColors.AmberWait,
                      shape = CircleShape,
                    )
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text =
                  if (settings.hasApiCredentials) "READY TO FETCH REAL CANDLES"
                  else "ANGEL ONE SMARTAPI REQUIRED",
                fontFamily = monoFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.TextPrimary,
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text =
                if (settings.hasApiCredentials) {
                  "Tap below to authenticate and load ${settings.selectedSymbol} (${settings.timeframe}) candles."
                } else {
                  "Enter your Angel One API Key, Client ID, PIN & TOTP to stream real historical data."
                },
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextSecondary,
              textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
              onClick =
                if (settings.hasApiCredentials) onSyncNowClick else onConfigureCredentialsClick,
              modifier = Modifier.testTag("chart_primary_action_button"),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = AimitColors.CyanAccent,
                  contentColor = AimitColors.ObsidianVoid,
                ),
            ) {
              Icon(
                imageVector =
                  if (settings.hasApiCredentials) Icons.Outlined.Sync else Icons.Outlined.Key,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (settings.hasApiCredentials) "Sync Market Data"
                  else "Connect Angel One",
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }

      // Multi-Timeframe Live Strip (1m / 5m / 15m / 1h / 1d bias + stored candle depth)
      if (latestSignal != null && latestSignal.mtfMatrix.isNotEmpty()) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.85f))
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 10.dp, vertical = 5.dp)
              .testTag("chart_mtf_strip"),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "MTF:",
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CyanAccent,
          )
          latestSignal.mtfMatrix.forEach { tfSum ->
            val tfColor =
              when (tfSum.bias) {
                ResearchSignalAction.BUY -> AimitColors.EmeraldBull
                ResearchSignalAction.SELL -> AimitColors.CrimsonBear
                ResearchSignalAction.WAIT -> AimitColors.TextMuted
              }
            Row(
              modifier =
                Modifier.background(tfColor.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                  .border(1.dp, tfColor.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                  .clickable { onTimeframeSelect(tfSum.timeframe) }
                  .padding(horizontal = 6.dp, vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = tfSum.timeframe.uppercase(),
                fontFamily = monoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.TextPrimary,
              )
              Text(
                text = "${tfSum.bias.label}(${tfSum.candlesCount})",
                fontFamily = monoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = tfColor,
              )
            }
          }
        }
      }

      // Bottom sync footer bar (weight(1f) + ellipsis prevents Screenshot 2 text clipping)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(AimitColors.TerminalSurfaceElevated.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text =
            if (settings.feedStatus == FeedStatus.LIVE) "WS Stream Live • ${settings.lastSyncStatus}"
            else settings.lastSyncStatus,
          fontFamily = monoFont,
          fontSize = 10.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          color =
            if (settings.feedStatus == FeedStatus.LIVE) AimitColors.EmeraldBull
            else AimitColors.TextMuted,
          modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Text(
          text = "${settings.selectedSymbol} • ${candles.size} BARS",
          fontFamily = monoFont,
          fontSize = 10.sp,
          maxLines = 1,
          softWrap = false,
          fontWeight = FontWeight.SemiBold,
          color = if (candles.isEmpty()) AimitColors.TextMuted else AimitColors.EmeraldBull,
        )
      }
    }
  }
}

private fun formatPrice(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
