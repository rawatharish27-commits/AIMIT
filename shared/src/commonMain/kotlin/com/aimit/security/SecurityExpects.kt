package com.aimit.security

expect class SecureStorage {
  fun saveCredential(key: String, value: String)
  fun getCredential(key: String): String
  fun clearCredentials()
}

expect class BackupManager {
  fun exportDatabaseAsEncryptedZip(destinationPath: String): Result<Boolean>
  fun importDatabaseFromEncryptedZip(sourcePath: String): Result<Boolean>
}
