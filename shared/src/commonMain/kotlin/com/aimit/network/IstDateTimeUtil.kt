package com.aimit.network

import com.aimit.db.currentTimeMillis

object IstDateTimeUtil {
  private const val IST_OFFSET_MILLIS = 19_800_000L // +05:30
  private const val MILLIS_PER_DAY = 86_400_000L
  private val MONTHS =
    listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

  data class DateTimeParts(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
  )

  fun defaultHistoricalWindow(
    nowMillis: Long = currentTimeMillis(),
    daysBack: Int = 10,
  ): Pair<String, String> {
    val fromMillis = nowMillis - daysBack.toLong() * MILLIS_PER_DAY
    val fromParts = epochMillisToIstParts(fromMillis)
    val fromDate =
      "${pad4(fromParts.year)}-${pad2(fromParts.month)}-${pad2(fromParts.day)} 09:15"
    val toDate = formatIstForSmartApi(nowMillis)
    return fromDate to toDate
  }

  fun formatIstForSmartApi(epochMillis: Long): String {
    val p = epochMillisToIstParts(epochMillis)
    return "${pad4(p.year)}-${pad2(p.month)}-${pad2(p.day)} ${pad2(p.hour)}:${pad2(p.minute)}"
  }

  fun formatIstChartLabel(epochMillis: Long): String {
    val p = epochMillisToIstParts(epochMillis)
    val monthName = MONTHS.getOrElse(p.month - 1) { "Jan" }
    return "${pad2(p.day)} $monthName ${pad2(p.hour)}:${pad2(p.minute)}"
  }

  fun formatIstTimeShort(epochMillis: Long): String {
    val p = epochMillisToIstParts(epochMillis)
    return "${pad2(p.hour)}:${pad2(p.minute)}"
  }

  fun startOfIstDayMs(epochMillis: Long = currentTimeMillis()): Long {
    val istMillis = epochMillis + IST_OFFSET_MILLIS
    val totalDays = floorDiv(istMillis, MILLIS_PER_DAY)
    return (totalDays * MILLIS_PER_DAY) - IST_OFFSET_MILLIS
  }

  fun parseSmartApiTimestampToEpochMillis(raw: String): Long {
    val trimmed = raw.trim()
    // Supports "2026-12-11T09:15:00+0530", "2026-12-11T09:15:00+05:30", "2026-12-11T09:15:00Z"
    val tIndex = trimmed.indexOf('T')
    require(tIndex == 10) { "Unsupported timestamp format: $raw" }

    val datePart = trimmed.substring(0, 10)
    val year = datePart.substring(0, 4).toInt()
    val month = datePart.substring(5, 7).toInt()
    val day = datePart.substring(8, 10).toInt()

    val timeAndOffset = trimmed.substring(11)
    val offsetStart =
      timeAndOffset.indexOfFirst { it == '+' || it == '-' || it == 'Z' }
    val timePart = if (offsetStart >= 0) timeAndOffset.substring(0, offsetStart) else timeAndOffset
    val offsetPart = if (offsetStart >= 0) timeAndOffset.substring(offsetStart) else "Z"

    val timeTokens = timePart.split(':')
    val hour = timeTokens.getOrNull(0)?.toInt() ?: 0
    val minute = timeTokens.getOrNull(1)?.toInt() ?: 0
    val second = timeTokens.getOrNull(2)?.substringBefore('.')?.toInt() ?: 0

    val offsetMillis = parseOffsetMillis(offsetPart)
    val days = daysFromCivil(year, month, day)
    val localMillis =
      days * MILLIS_PER_DAY +
        hour * 3_600_000L +
        minute * 60_000L +
        second * 1_000L
    return localMillis - offsetMillis
  }

  private fun parseOffsetMillis(offset: String): Long {
    if (offset.isEmpty() || offset == "Z") return 0L
    val sign = if (offset[0] == '-') -1L else 1L
    val clean = offset.substring(1).replace(":", "")
    if (clean.length < 4) return 0L
    val hours = clean.substring(0, 2).toLongOrNull() ?: 0L
    val minutes = clean.substring(2, 4).toLongOrNull() ?: 0L
    return sign * (hours * 3_600_000L + minutes * 60_000L)
  }

  fun epochMillisToIstParts(epochMillis: Long): DateTimeParts {
    val istMillis = epochMillis + IST_OFFSET_MILLIS
    val totalDays = floorDiv(istMillis, MILLIS_PER_DAY)
    val millisOfDay = istMillis - totalDays * MILLIS_PER_DAY
    val (year, month, day) = civilFromDays(totalDays)
    val totalSeconds = (millisOfDay / 1_000L).toInt()
    val hour = totalSeconds / 3600
    val minute = (totalSeconds % 3600) / 60
    val second = totalSeconds % 60
    return DateTimeParts(year, month, day, hour, minute, second)
  }

  // Howard Hinnant civil-from-days (days since 1970-01-01)
  private fun civilFromDays(zInput: Long): Triple<Int, Int, Int> {
    val z = zInput + 719468L
    val era = (if (z >= 0) z else z - 146096L) / 146097L
    val doe = z - era * 146097L
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    val y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = doy - (153L * mp + 2L) / 5L + 1L
    val m = mp + (if (mp < 10L) 3L else -9L)
    val year = (y + (if (m <= 2L) 1L else 0L)).toInt()
    return Triple(year, m.toInt(), d.toInt())
  }

  // Howard Hinnant days-from-civil
  private fun daysFromCivil(yInput: Int, m: Int, d: Int): Long {
    val y = yInput.toLong() - (if (m <= 2) 1L else 0L)
    val era = (if (y >= 0) y else y - 399L) / 400L
    val yoe = y - era * 400L
    val doy = (153L * (m + (if (m > 2) -3 else 9)) + 2L) / 5L + d - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146097L + doe - 719468L
  }

  private fun floorDiv(a: Long, b: Long): Long {
    var q = a / b
    if ((a xor b) < 0L && q * b != a) q--
    return q
  }

  private fun pad2(v: Int): String = v.toString().padStart(2, '0')
  private fun pad4(v: Int): String = v.toString().padStart(4, '0')
}
