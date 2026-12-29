package org.orbo.link.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.orbo.link.link.IdentityKeys
import org.orbo.link.link.IncomingHandle
import org.orbo.link.link.LinkCrypto
import org.orbo.link.link.LinkFileException
import org.orbo.link.link.LinkLimits
import org.orbo.link.link.LinkProtocol
import org.orbo.link.link.LinkSession
import org.orbo.link.link.PairingRecord
import org.orbo.link.link.StoredFile
import org.orbo.link.link.isLinkText
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

data class StoredText(
    val id: String,
    val text: String,
    val isLink: Boolean,
    val from: String,
    val time: Long,
)

data class StoredInboxFile(
    val id: String,
    val name: String,
    val size: Long,
    val sha256: String,
    val from: String,
    val time: Long,
)

/**
 * App-private storage for Orbo Link: identity key, the PC Link switch,
 * pairings, inbox texts and inbox files. Nothing here is shared with other
 * apps and nothing is backed up (`allowBackup=false`).
 */
class LinkStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val inboxDir = File(appContext.filesDir, INBOX_DIR)
    private val lock = Any()

    init {
        synchronized(lock) {
            if (!inboxDir.exists()) inboxDir.mkdirs()
            // Remove half-received temp files left by a previous process.
            inboxDir.listFiles { f -> f.isFile && f.name.startsWith(TEMP_PREFIX) }?.forEach { it.delete() }
        }
    }

    // ----- identity -------------------------------------------------------------------------------

    /** The phone's long-term X25519 identity, created on first use. */
    fun identity(): IdentityKeys = synchronized(lock) {
        val saved = prefs.getString(KEY_IDENTITY, null)
        if (saved != null) {
            try {
                return IdentityKeys.fromSecret(LinkCrypto.unb64Exact(saved, 32, "identity"))
            } catch (_: Exception) {
                // Corrupt value: fall through and create a fresh identity.
            }
        }
        val fresh = IdentityKeys.generate()
        prefs.edit().putString(KEY_IDENTITY, LinkCrypto.b64(fresh.secret)).commit()
        fresh
    }

    // ----- switch ---------------------------------------------------------------------------------

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    // ----- pairings -------------------------------------------------------------------------------

    fun loadPairings(): List<PairingRecord> = synchronized(lock) {
        val raw = prefs.getString(KEY_PAIRINGS, null) ?: return emptyList()
        val out = ArrayList<PairingRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                val name = LinkProtocol.sanitizeName(o.optString("name", "")).ifEmpty { "PC" }
                val added = o.optLong("added", 0L)
                try {
                    val key = LinkCrypto.unb64Exact(id, 32, "pairing key")
                    out.add(PairingRecord(key, name, added))
                } catch (_: Exception) {
                    // Skip malformed record.
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        out
    }

    /** Adds or replaces a pairing (re-pairing the same PC replaces its name). */
    fun savePairing(record: PairingRecord): List<PairingRecord> = synchronized(lock) {
        val list = loadPairings().filterNot { LinkCrypto.constantTimeEquals(it.publicKey, record.publicKey) }.toMutableList()
        list.add(0, record)
        writePairings(list)
        list
    }

    fun removePairing(publicKey: ByteArray): List<PairingRecord> = synchronized(lock) {
        val list = loadPairings().filterNot { LinkCrypto.constantTimeEquals(it.publicKey, publicKey) }
        writePairings(list)
        list
    }

    private fun writePairings(list: List<PairingRecord>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", LinkCrypto.b64(p.publicKey))
                    .put("name", p.name)
                    .put("added", p.dateAdded),
            )
        }
        prefs.edit().putString(KEY_PAIRINGS, arr.toString()).commit()
    }

    // ----- inbox texts ----------------------------------------------------------------------------

    fun loadTexts(): List<StoredText> = synchronized(lock) { readTexts() }

    private fun readTexts(): List<StoredText> {
        val raw = prefs.getString(KEY_TEXTS, null) ?: return emptyList()
        val out = ArrayList<StoredText>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text", "")
                if (text.isEmpty()) continue
                out.add(
                    StoredText(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        text = text,
                        isLink = isLinkText(text),
                        from = o.optString("from", "PC"),
                        time = o.optLong("time", 0L),
                    ),
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return out
    }

    private fun writeTexts(list: List<StoredText>) {
        val arr = JSONArray()
        for (t in list) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("text", t.text)
                    .put("from", t.from)
                    .put("time", t.time),
            )
        }
        prefs.edit().putString(KEY_TEXTS, arr.toString()).commit()
    }

    /** Stores a received text or link at the top of the inbox. Returns null on failure. */
    fun addText(text: String, from: String): StoredText? = synchronized(lock) {
        try {
            val entry = StoredText(UUID.randomUUID().toString(), text, isLinkText(text), from, System.currentTimeMillis())
            val list = readTexts().toMutableList()
            list.add(0, entry)
            while (list.size > MAX_TEXTS) list.removeAt(list.size - 1)
            var totalBytes = list.sumOf { it.text.toByteArray(Charsets.UTF_8).size }
            while (totalBytes > MAX_TEXT_BYTES_KEPT && list.size > 1) {
                val removed = list.removeAt(list.size - 1)
                totalBytes -= removed.text.toByteArray(Charsets.UTF_8).size
            }
            writeTexts(list)
            entry
        } catch (_: Exception) {
            null
        }
    }

    fun deleteText(id: String): List<StoredText> = synchronized(lock) {
        val list = readTexts().filterNot { it.id == id }
        writeTexts(list)
        list
    }

    // ----- inbox files ----------------------------------------------------------------------------

    fun loadFiles(): List<StoredInboxFile> = synchronized(lock) { readFiles() }

    private fun readFiles(): List<StoredInboxFile> {
        val raw = prefs.getString(KEY_FILES, null) ?: return emptyList()
        val out = ArrayList<StoredInboxFile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "")
                val fileName = o.optString("fileName", "")
                if (name.isEmpty() || fileName.isEmpty()) continue
                out.add(
                    StoredInboxFile(
                        id = o.optString("id", fileName),
                        name = name,
                        size = o.optLong("size", 0L),
                        sha256 = o.optString("sha256", ""),
                        from = o.optString("from", "PC"),
                        time = o.optLong("time", 0L),
                    ),
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return out
    }

    private fun writeFiles(list: List<StoredInboxFile>) {
        val arr = JSONArray()
        for (f in list) {
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("fileName", f.name)
                    .put("size", f.size)
                    .put("sha256", f.sha256)
                    .put("from", f.from)
                    .put("time", f.time),
            )
        }
        prefs.edit().putString(KEY_FILES, arr.toString()).commit()
    }

    /** Absolute file for an inbox record. The name is always a plain file name inside the inbox. */
    fun inboxFile(record: StoredInboxFile): File = File(inboxDir, record.name)

    /** Deletes the file and its inbox record. */
    fun deleteFile(id: String): List<StoredInboxFile> = synchronized(lock) {
        val existing = readFiles()
        val target = existing.firstOrNull { it.id == id }
        val remaining = existing.filterNot { it.id == id }
        if (target != null) File(inboxDir, target.name).delete()
        writeFiles(remaining)
        remaining
    }

    /**
     * Creates the temporary file for an incoming transfer. The handle writes
     * bytes and, on commit, verifies size/hash before moving the file into
     * the inbox under a unique sanitized name.
     */
    fun beginIncoming(from: String, name: String, size: Long): IncomingHandle = synchronized(lock) {
        if (!inboxDir.exists()) inboxDir.mkdirs()
        val temp = File(inboxDir, "$TEMP_PREFIX${LinkSession.randomFileId()}-${System.nanoTime()}.part")
        val stream = try {
            FileOutputStream(temp)
        } catch (e: IOException) {
            throw LinkFileException("write_failed", "Could not create a temporary file")
        }
        StoreIncomingHandle(from, name, size, temp, stream)
    }

    private inner class StoreIncomingHandle(
        private val from: String,
        private val offeredName: String,
        private val size: Long,
        private val temp: File,
        private var stream: FileOutputStream?,
    ) : IncomingHandle {
        override fun write(data: ByteArray, off: Int, len: Int) {
            val out = stream ?: throw LinkFileException("write_failed", "Transfer is closed")
            try {
                out.write(data, off, len)
            } catch (e: IOException) {
                throw LinkFileException("write_failed", "Storage write failed")
            }
        }

        override fun commit(expectedSha256: String?): StoredFile {
            val out = stream ?: throw LinkFileException("io_error", "Transfer is closed")
            stream = null
            try {
                out.flush()
                runCatching { out.fd.sync() }
                out.close()
            } catch (e: IOException) {
                temp.delete()
                throw LinkFileException("write_failed", "Could not finish writing the file")
            }
            if (temp.length() != size) {
                temp.delete()
                throw LinkFileException("size_mismatch", "File size mismatch")
            }
            val sha = try {
                sha256OfFile(temp)
            } catch (e: IOException) {
                temp.delete()
                throw LinkFileException("io_error", "Could not read the received file")
            }
            if (expectedSha256 != null && !LinkCrypto.constantTimeEquals(sha.toByteArray(Charsets.US_ASCII), expectedSha256.toByteArray(Charsets.US_ASCII))) {
                temp.delete()
                throw LinkFileException("hash_mismatch", "File hash mismatch")
            }
            synchronized(lock) {
                val finalName = uniqueNameLocked(offeredName)
                val dest = File(inboxDir, finalName)
                if (!temp.renameTo(dest)) {
                    temp.delete()
                    throw LinkFileException("io_error", "Could not move the file into the inbox")
                }
                val record = StoredInboxFile(
                    id = UUID.randomUUID().toString(),
                    name = finalName,
                    size = size,
                    sha256 = sha,
                    from = from,
                    time = System.currentTimeMillis(),
                )
                val list = readFiles().toMutableList()
                list.add(0, record)
                while (list.size > MAX_FILES) {
                    val removed = list.removeAt(list.size - 1)
                    File(inboxDir, removed.name).delete()
                }
                writeFiles(list)
                return StoredFile(finalName, size, sha, dest.absolutePath)
            }
        }

        override fun abort() {
            val out = stream
            stream = null
            runCatching { out?.close() }
            temp.delete()
        }
    }

    private fun uniqueNameLocked(rawName: String): String {
        var base = rawName
        // ext4 allows 255 bytes per name; keep room for a " (n)" suffix.
        if (base.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) {
            base = trimToUtf8Bytes(base, MAX_NAME_BYTES)
        }
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        var n = 0
        while (true) {
            val candidate = if (n == 0) base else "$stem ($n)$ext"
            if (candidate.isNotEmpty() && candidate != "." && candidate != ".." && !File(inboxDir, candidate).exists()) {
                // Reserved inbox bookkeeping names are never used for user files.
                if (!candidate.startsWith(TEMP_PREFIX)) return candidate
            }
            n++
        }
    }

    private fun trimToUtf8Bytes(text: String, maxBytes: Int): String {
        var end = text.length
        while (end > 0 && text.substring(0, end).toByteArray(Charsets.UTF_8).size > maxBytes) {
            val cp = text.codePointBefore(end)
            end -= Character.charCount(cp)
        }
        return text.substring(0, end)
    }

    companion object {
        const val INBOX_DIR = "inbox"
        private const val TEMP_PREFIX = ".incoming-"
        private const val PREFS = "orbo_link"
        private const val KEY_IDENTITY = "identity_secret"
        private const val KEY_ENABLED = "pc_link_enabled"
        private const val KEY_PAIRINGS = "pairings"
        private const val KEY_TEXTS = "inbox_texts"
        private const val KEY_FILES = "inbox_files"
        private const val MAX_TEXTS = 100
        private const val MAX_TEXT_BYTES_KEPT = 256 * 1024
        private const val MAX_FILES = 500
        private const val MAX_NAME_BYTES = 200

        fun sha256OfFile(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(LinkLimits.CHUNK_SIZE)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return LinkCrypto.hex(digest.digest())
        }
    }
}
