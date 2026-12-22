/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Small, dependency-free crypto toolbox for the authenticator (spec sections 2 and 3.2).
 * Everything here is pure JVM code so it can be unit tested without Android.
 */
internal object Crypto {

    /** Public exponent the server uses for all of its RSA moduli. */
    val SERVER_EXPONENT: BigInteger = BigInteger.valueOf(17)

    /** Size of one encrypted block sent by the server. */
    const val SERVER_BLOCK = 128

    private const val HASH_LEN = 32
    private val random = SecureRandom()

    // ---------------------------------------------------------------- hex / hashes

    private val HEX = "0123456789abcdef".toCharArray()

    fun hex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            out[2 * i] = HEX[v ushr 4]
            out[2 * i + 1] = HEX[v and 0x0f]
        }
        return String(out)
    }

    fun unhex(s: String): ByteArray {
        val t = s.trim()
        require(t.length % 2 == 0) { "odd hex length" }
        return ByteArray(t.length / 2) { i ->
            val hi = Character.digit(t[2 * i], 16)
            val lo = Character.digit(t[2 * i + 1], 16)
            require(hi >= 0 && lo >= 0) { "not hex" }
            ((hi shl 4) or lo).toByte()
        }
    }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun sha256Hex(text: String): String = hex(sha256(text.toByteArray(Charsets.UTF_8)))

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    // ---------------------------------------------------------------- authenticator helpers

    /** kma: first 32 hex chars of SHA-256-hex("PIN;serial"). */
    fun localKeyHex(pin: String, serial: String): String = sha256Hex("$pin;$serial").substring(0, 32)

    /** New K1 after a dK1 update: first 32 hex chars of SHA-256-hex("oldK1;dK1"). */
    fun nextK1(oldK1: String, dK1: String): String = sha256Hex("$oldK1;$dK1").substring(0, 32)

    fun r0(ch: String, k0: String, serial: String): String = sha256Hex("$ch;$k0;$serial")
    fun r1(ch: String, k0: String, k1: String): String = sha256Hex("$ch;$k0;$k1")
    fun r2(ch: String, k0: String, pin: String, synchro: Boolean): String =
        sha256Hex(if (synchro) "$ch;$k0;$pin" else "$ch;$k0;")

    /**
     * One-time code from K1, the challenge number and the secret (spec 3.4), or null when [format]
     * is not known. [LETTERS]: base 36, least significant digit first, always 8 characters.
     * [DIGITS]: the lowest 23 bits as 8 decimal digits.
     */
    fun otpCode(k1: String, defi: Long, secret: String, format: String): String? {
        val h = sha256("$k1:$defi:$secret".toByteArray(Charsets.UTF_8))
        val n = (readU32(h, 0) and 0x0FFFFFFFL) * 1024L + (readU32(h, 4) and 1023L)
        return when (format) {
            LETTERS -> base36LsbFirst(n).padEnd(CODE_LENGTH, ALPHABET[0])
            DIGITS -> (n and 0x7FFFFFL).toString().padStart(CODE_LENGTH, '0')
            else -> null
        }
    }

    const val LETTERS = "8LC"
    const val DIGITS = "8C"
    private const val CODE_LENGTH = 8
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun base36LsbFirst(value: Long): String {
        require(value >= 0)
        if (value == 0L) return ALPHABET[0].toString()
        val sb = StringBuilder()
        var n = value
        while (n > 0) {
            sb.append(ALPHABET[(n % 36).toInt()])
            n /= 36
        }
        return sb.toString()
    }

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xff) shl 24) or ((b[off + 1].toLong() and 0xff) shl 16) or
            ((b[off + 2].toLong() and 0xff) shl 8) or (b[off + 3].toLong() and 0xff)

    // ---------------------------------------------------------------- AES-128-ECB, no padding

    fun aesEncrypt(key: ByteArray, data: ByteArray): ByteArray = aes(Cipher.ENCRYPT_MODE, key, data)
    fun aesDecrypt(key: ByteArray, data: ByteArray): ByteArray = aes(Cipher.DECRYPT_MODE, key, data)

    private fun aes(mode: Int, key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }

    // ---------------------------------------------------------------- RSA with e = 17, OAEP SHA-256

    fun modulus(hexModulus: String): BigInteger = BigInteger(1, unhex(hexModulus))

    private fun byteLength(n: BigInteger) = (n.bitLength() + 7) / 8

    /** Unsigned big-endian bytes of [v], left-padded with zeros to [len]. */
    fun toFixed(v: BigInteger, len: Int): ByteArray {
        var raw = v.toByteArray()
        if (raw.size > len && raw[0] == 0.toByte()) raw = raw.copyOfRange(raw.size - len, raw.size)
        require(raw.size <= len) { "value too large" }
        val out = ByteArray(len)
        System.arraycopy(raw, 0, out, len - raw.size, raw.size)
        return out
    }

    fun mgf1(seed: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var pos = 0
        var counter = 0
        while (pos < length) {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(seed)
            md.update(byteArrayOf((counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte()))
            val block = md.digest()
            val n = minOf(block.size, length - pos)
            System.arraycopy(block, 0, out, pos, n)
            pos += n
            counter++
        }
        return out
    }

    private fun xorInto(target: ByteArray, mask: ByteArray) {
        for (i in target.indices) target[i] = (target[i].toInt() xor mask[i].toInt()).toByte()
    }

    private val EMPTY_LABEL_HASH: ByteArray get() = sha256(ByteArray(0))

    /** OAEP (SHA-256, MGF1-SHA-256, empty label) encoding of [message] to [k] bytes. */
    fun oaepEncode(message: ByteArray, k: Int, seed: ByteArray = randomBytes(HASH_LEN)): ByteArray {
        require(seed.size == HASH_LEN)
        val dbLen = k - HASH_LEN - 1
        require(message.size <= dbLen - HASH_LEN - 1) { "message too long" }
        val db = ByteArray(dbLen)
        System.arraycopy(EMPTY_LABEL_HASH, 0, db, 0, HASH_LEN)
        db[dbLen - message.size - 1] = 0x01
        System.arraycopy(message, 0, db, dbLen - message.size, message.size)
        xorInto(db, mgf1(seed, dbLen))
        val maskedSeed = seed.copyOf()
        xorInto(maskedSeed, mgf1(db, HASH_LEN))
        val em = ByteArray(k)
        System.arraycopy(maskedSeed, 0, em, 1, HASH_LEN)
        System.arraycopy(db, 0, em, 1 + HASH_LEN, dbLen)
        return em
    }

    /** Reverses [oaepEncode]; throws when the padding is malformed. */
    fun oaepDecode(em: ByteArray): ByteArray {
        val k = em.size
        require(k >= 2 * HASH_LEN + 2) { "block too short" }
        require(em[0] == 0.toByte()) { "bad OAEP block" }
        val seed = em.copyOfRange(1, 1 + HASH_LEN)
        val db = em.copyOfRange(1 + HASH_LEN, k)
        xorInto(seed, mgf1(db, HASH_LEN))
        xorInto(db, mgf1(seed, k - HASH_LEN - 1))
        require(MessageDigest.isEqual(db.copyOfRange(0, HASH_LEN), EMPTY_LABEL_HASH)) { "bad OAEP label" }
        var i = HASH_LEN
        while (i < db.size && db[i] == 0.toByte()) i++
        require(i < db.size && db[i] == 0x01.toByte()) { "bad OAEP separator" }
        return db.copyOfRange(i + 1, db.size)
    }

    /** "Encrypt for the server": RSA-OAEP-SHA256 with the given modulus and e = 17. */
    fun encryptForServer(message: ByteArray, n: BigInteger): ByteArray {
        val k = byteLength(n)
        val m = BigInteger(1, oaepEncode(message, k))
        return toFixed(m.modPow(SERVER_EXPONENT, n), k)
    }

    /**
     * "Open data from the server": every 128-byte block is raised to 17 mod n and OAEP-decoded;
     * the hex of all messages is concatenated.
     */
    fun openWithPublicKey(dataHex: String, n: BigInteger): String {
        val data = unhex(dataHex)
        val k = byteLength(n)
        val sb = StringBuilder()
        var off = 0
        while (off < data.size) {
            val end = minOf(off + SERVER_BLOCK, data.size)
            val c = BigInteger(1, data.copyOfRange(off, end))
            val em = toFixed(c.modPow(SERVER_EXPONENT, n), k)
            sb.append(hex(oaepDecode(em)))
            off = end
        }
        return sb.toString()
    }
}
