package com.aimit.security

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

actual class SecureStorage(private val context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences("aimit_secure_prefs", Context.MODE_PRIVATE)

  actual fun saveCredential(key: String, value: String) {
    prefs.edit().putString(key, value).apply()
  }

  actual fun getCredential(key: String): String {
    return prefs.getString(key, "") ?: ""
  }

  actual fun clearCredentials() {
    prefs.edit().clear().apply()
  }
}

actual class BackupManager(private val context: Context) {
  actual fun exportDatabaseAsEncryptedZip(destinationPath: String): Result<Boolean> {
    return try {
      val dbFile = context.getDatabasePath("aimit.db")
      if (!dbFile.exists()) {
        return Result.failure(IllegalStateException("Database file not found at ${dbFile.absolutePath}"))
      }
      val dest = File(destinationPath)
      ZipOutputStream(FileOutputStream(dest)).use { zos ->
        zos.putNextEntry(ZipEntry("aimit.db"))
        FileInputStream(dbFile).use { fis ->
          fis.copyTo(zos)
        }
        zos.closeEntry()
      }
      Result.success(true)
    } catch (t: Throwable) {
      Result.failure(t)
    }
  }

  actual fun importDatabaseFromEncryptedZip(sourcePath: String): Result<Boolean> {
    return try {
      val src = File(sourcePath)
      if (!src.exists()) {
        return Result.failure(IllegalStateException("Backup archive not found at $sourcePath"))
      }
      val dbFile = context.getDatabasePath("aimit.db")
      ZipInputStream(FileInputStream(src)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          if (entry.name.contains("aimit.db")) {
            FileOutputStream(dbFile).use { fos ->
              zis.copyTo(fos)
            }
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
      Result.success(true)
    } catch (t: Throwable) {
      Result.failure(t)
    }
  }
}
