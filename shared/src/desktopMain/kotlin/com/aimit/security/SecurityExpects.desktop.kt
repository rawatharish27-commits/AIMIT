package com.aimit.security

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.prefs.Preferences
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

actual class SecureStorage {
  private val prefs: Preferences = Preferences.userNodeForPackage(SecureStorage::class.java)

  actual fun saveCredential(key: String, value: String) {
    prefs.put(key, value)
    prefs.flush()
  }

  actual fun getCredential(key: String): String {
    return prefs.get(key, "") ?: ""
  }

  actual fun clearCredentials() {
    prefs.clear()
    prefs.flush()
  }
}

actual class BackupManager {
  actual fun exportDatabaseAsEncryptedZip(destinationPath: String): Result<Boolean> {
    return try {
      val dbFile = File("aimit.db")
      if (!dbFile.exists()) {
        return Result.failure(IllegalStateException("Local desktop database file not found."))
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
        return Result.failure(IllegalStateException("Backup file not found at $sourcePath"))
      }
      val dbFile = File("aimit.db")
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
