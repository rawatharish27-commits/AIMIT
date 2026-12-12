package com.aimit.network

import com.aimit.db.currentTimeMillis
import kotlin.experimental.and

expect fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray

object TotpGenerator {
  private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

  fun resolveTotpCode(
    secretOrCode: String,
    manualTotpOverride: String = "",
    nowMillis: Long = currentTimeMillis(),
  ): String {
    val overrideTrimmed = manualTotpOverride.trim()
    if (overrideTrimmed.length == 6 && overrideTrimmed.all { it.isDigit() }) {
      return overrideTrimmed
    }
    val trimmed = secretOrCode.trim().replace(" ", "").uppercase()
    if (trimmed.length == 6 && trimmed.all { it.isDigit() }) {
      return trimmed
    }
    return generateTotp(base32Secret = trimmed, timeMillis = nowMillis)
  }

  fun generateTotp(base32Secret: String, timeMillis: Long = currentTimeMillis()): String {
    val key = decodeBase32(base32Secret)
    require(key.isNotEmpty()) { "Invalid Base32 TOTP secret." }

    val counter = (timeMillis / 1000L) / 30L
    val data = ByteArray(8)
    var value = counter
    for (i in 7 downTo 0) {
      data[i] = (value and 0xFFL).toByte()
      value = value ushr 8
    }

    val hash = hmacSha1(key, data)
    val offset = (hash[hash.size - 1] and 0x0F).toInt()
    val binary =
      ((hash[offset].toInt() and 0x7F) shl 24) or
        ((hash[offset + 1].toInt() and 0xFF) shl 16) or
        ((hash[offset + 2].toInt() and 0xFF) shl 8) or
        (hash[offset + 3].toInt() and 0xFF)
    val otp = binary % 1_000_000
    return otp.toString().padStart(6, '0')
  }

  private fun decodeBase32(input: String): ByteArray {
    val clean = input.trim().replace("=", "").replace(" ", "").uppercase()
    if (clean.isEmpty()) return ByteArray(0)

    val out = ArrayList<Byte>((clean.length * 5) / 8)
    var buffer = 0
    var bitsLeft = 0
    for (ch in clean) {
      val index = BASE32_ALPHABET.indexOf(ch)
      require(index >= 0) { "Unsupported Base32 character '$ch' in TOTP secret." }
      buffer = (buffer shl 5) or index
      bitsLeft += 5
      if (bitsLeft >= 8) {
        bitsLeft -= 8
        out.add(((buffer ushr bitsLeft) and 0xFF).toByte())
      }
    }
    return out.toByteArray()
  }
}
