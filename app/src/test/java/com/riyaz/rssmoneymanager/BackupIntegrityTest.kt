package com.riyaz.rssmoneymanager

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class BackupIntegrityTest {

    @Test
    fun testValidBackupStructurePassesValidation() {
        val root = JSONObject()
        val data = JSONObject().apply {
            put("transactions", JSONArray())
            put("wallets", JSONArray())
            put("categories", JSONArray())
        }
        val dataStr = data.toString()
        val digest = MessageDigest.getInstance("SHA-256").digest(dataStr.toByteArray(Charsets.UTF_8))
        val checksum = digest.joinToString("") { "%02x".format(it) }

        root.put("version", 1)
        root.put("app", "com.riyaz.rssmoneymanager")
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", checksum)
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertTrue(result.isValid)
    }

    @Test
    fun testTamperedBackupFailsValidation() {
        val root = JSONObject()
        val data = JSONObject().apply {
            put("transactions", JSONArray())
        }
        root.put("version", 1)
        root.put("app", "com.riyaz.rssmoneymanager")
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", "invalid_checksum_hash_12345")
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertFalse(result.isValid)
    }

    @Test
    fun testForeignAppBackupFailsValidation() {
        val root = JSONObject()
        val data = JSONObject()
        root.put("version", 1)
        root.put("app", "com.other.app")
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertFalse(result.isValid)
    }
}
