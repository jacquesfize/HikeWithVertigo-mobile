package io.github.jacquesfize.hikewithvertigo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.CRC32

private const val MAGIC = 0x48575631
private const val HEADER = 16

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

private fun checksum(body: ByteArray) = CRC32().apply { update(body) }.value.toInt()

/** The answer after a short header, which tells a damaged file from a good one. */
internal fun pack(answer: StoredAnswer): ByteArray = ByteBuffer.allocate(HEADER + answer.body.size)
    .putInt(MAGIC).putInt(answer.status).putInt(answer.body.size).putInt(checksum(answer.body)).put(answer.body).array()

/** Null when the file is cut or altered. */
internal fun unpack(file: ByteArray): StoredAnswer? {
    if (file.size < HEADER) return null
    val header = ByteBuffer.wrap(file)
    if (header.getInt() != MAGIC) return null
    val status = header.getInt()
    if (header.getInt() != file.size - HEADER) return null
    val sum = header.getInt()
    val body = file.copyOfRange(HEADER, file.size)
    return if (checksum(body) == sum) StoredAnswer(status, body) else null
}

/**
 * Writes beside the target, then renames: whoever reads finds the old file or the new one, never a half.
 * @param sync also survives a power cut. Slow, so only for files without a checksum.
 */
internal fun writeWhole(target: File, bytes: ByteArray, temporary: File, sync: Boolean) {
    temporary.mkdirs()
    target.parentFile!!.mkdirs()
    val draft = File(temporary, UUID.randomUUID().toString())
    try {
        FileOutputStream(draft).use {
            it.write(bytes)
            if (sync) it.fd.sync()
        }
        Files.move(draft.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        draft.delete()
    }
}

/** Map and terrain answers, one file each, shared by all saved hikes. Named after a digest of their address. */
internal class AnswerFiles(private val dir: File) : AnswerStore {
    fun key(url: String) = sha256(url.toByteArray())
    fun file(key: String) = File(dir, "${key.take(2)}/$key")
    fun has(key: String) = file(key).length() >= HEADER
    fun keys(): List<String> = dir.listFiles().orEmpty().flatMap { it.list().orEmpty().asList() }

    override suspend fun read(url: String): StoredAnswer? = withContext(Dispatchers.IO) { load(key(url)) }
    override suspend fun forget(url: String): Unit = withContext(Dispatchers.IO) { file(key(url)).delete() }

    /** Removes a damaged file, so that it counts as missing and can be downloaded again. */
    fun load(key: String): StoredAnswer? {
        val file = file(key)
        if (!file.exists()) return null
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return null
        }
        return unpack(bytes) ?: null.also { file.delete() }
    }
}
