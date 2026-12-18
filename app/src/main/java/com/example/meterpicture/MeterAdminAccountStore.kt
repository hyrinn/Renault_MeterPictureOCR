package com.example.meterpicture

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.json.JSONObject

internal data class MeterAdminProfile(val key: String, val id: String, val name: String)

internal class MeterAdminAccountStore(private val context: Context) {
    private val store = AtomicFile(File(context.noBackupFilesDir, "meter_admin_accounts.json"))

    fun current(): MeterAdminProfile? {
        val data = read()
        val key = data.optString("active")
        val account = data.optJSONObject(key) ?: return null
        return MeterAdminProfile(key, account.getString("id"), account.getString("name"))
    }

    fun signIn(id: String, password: String) {
        val error = "아이디 또는 비밀번호를 확인하세요."
        require(password.length in 8..128) { error }
        val data = read()
        val key = data.findAccount(id) ?: throw IllegalArgumentException(error)
        val account = data.getJSONObject(key)
        val salt = Base64.decode(account.getString("salt"), Base64.NO_WRAP)
        val expected = Base64.decode(account.getString("hash"), Base64.NO_WRAP)
        require(MessageDigest.isEqual(expected, hash(password, salt))) { error }
        save(data.put("active", key))
    }

    fun signOut() {
        val data = read()
        data.remove("active")
        save(data)
    }

    fun saveProfile(key: String?, id: String, name: String, password: String) {
        require(id.matches(Regex("[A-Za-z0-9._-]{3,32}"))) { "아이디는 영문, 숫자, . _ - 를 사용해 3~32자로 입력하세요." }
        require(name.isNotBlank() && name.length <= 60) { "이름을 1~60자로 입력하세요." }
        require((key != null && password.isEmpty()) || password.length in 8..128) { "비밀번호는 8~128자로 입력하세요." }
        val data = read()
        val existing = data.findAccount(id)
        require(existing == null || existing == key) { "이미 사용 중인 아이디입니다." }
        val accountKey = key ?: UUID.randomUUID().toString()
        val account = if (key == null) JSONObject() else data.getJSONObject(key)
        account.put("id", id).put("name", name)
        if (password.isNotEmpty()) {
            val salt = ByteArray(16).also(SecureRandom()::nextBytes)
            account.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            account.put("hash", Base64.encodeToString(hash(password, salt), Base64.NO_WRAP))
        }
        save(data.put(accountKey, account).put("active", accountKey))
    }

    fun photo(key: String): File = File(context.noBackupFilesDir, "meter_admin_$key.jpg")

    fun changePhoto(key: String, uri: Uri) {
        val input = File.createTempFile("meter_profile_", ".image", context.cacheDir)
        try {
            val source = requireNotNull(context.contentResolver.openInputStream(uri)) { "선택한 사진을 열 수 없습니다." }
            source.use {
                input.outputStream().use { target ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val size = source.read(buffer)
                        if (size == -1) break
                        total += size
                        require(total <= 25L * 1024 * 1024) { "25MB 이하의 사진을 선택하세요." }
                        target.write(buffer, 0, size)
                    }
                }
            }
            val bitmap = requireNotNull(decodeOrientedMeterPhoto(input, 512)) { "지원되는 사진을 선택하세요." }
            try {
                writeAtomically(AtomicFile(photo(key))) { output ->
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, output))
                }
            } finally {
                bitmap.recycle()
            }
        } finally {
            input.delete()
        }
    }

    private fun read(): JSONObject = try {
        JSONObject(store.readFully().toString(Charsets.UTF_8))
    } catch (_: FileNotFoundException) {
        JSONObject()
    }

    private fun save(data: JSONObject) = writeAtomically(store) { output ->
        output.write(data.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeAtomically(file: AtomicFile, write: (java.io.FileOutputStream) -> Unit) {
        val output = file.startWrite()
        try {
            write(output)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    private fun JSONObject.findAccount(id: String): String? {
        val normalized = id.lowercase(Locale.ROOT)
        return keys().asSequence().firstOrNull { key ->
            optJSONObject(key)?.optString("id")?.lowercase(Locale.ROOT) == normalized
        }
    }

    private fun hash(password: String, salt: ByteArray): ByteArray {
        // PBKDF2WithHmacSHA1 is available on all supported Android versions.
        val spec = PBEKeySpec(password.toCharArray(), salt, 1_300_000, 160)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
