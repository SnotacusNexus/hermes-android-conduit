package app.hermesconduit.phone

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigInteger
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-end sealing for the sealed /phone/… routes of conduit_push
 * (phone_store.py / sealing.py, mirrored from the iOS PhoneSyncCrypto.swift).
 *
 * One X25519 agreement (POST /phone/key) gives three keys by HKDF-SHA256
 * purpose: ingest (device -> host) and one per exchange direction. Bodies
 * are sealed with ChaCha20-Poly1305 and base64url (no padding). AAD binds
 * kid/dev/batch (ingest) or op/kid/dev/call (exchange).
 *
 * X25519 is a small pure-Kotlin Montgomery ladder so it works on every
 * supported API level (java.security XDH is not available before Android 13/14
 * on all builds); ChaCha20-Poly1305 and HMAC-SHA256 come from JCA.
 */
object PhoneSyncCrypto {
    private const val SALT = "conduit-phone-v1"
    private const val INGEST_INFO = "conduit-phone-v1 ingest device-to-host"
    private const val EXCHANGE_REQUEST_INFO = "conduit-phone-v1 exchange device-to-host"
    private const val EXCHANGE_ANSWER_INFO = "conduit-phone-v1 exchange host-to-device"
    private const val AAD_TAG = "conduit-phone/1"

    private val random = SecureRandom()

    class CryptoException(message: String) : Exception(message)

    data class SessionKey(
        val kid: String,
        val ingest: ByteArray,
        val request: ByteArray,
        val answer: ByteArray,
    )

    // ------------------------------------------------------------------ base64url

    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun b64u(value: ByteArray): String {
        val out = StringBuilder((value.size + 2) / 3 * 4)
        var i = 0
        while (i < value.size) {
            val b0 = value[i].toInt() and 0xff
            val b1 = if (i + 1 < value.size) value[i + 1].toInt() and 0xff else -1
            val b2 = if (i + 2 < value.size) value[i + 2].toInt() and 0xff else -1
            out.append(B64[b0 shr 2])
            out.append(B64[((b0 and 3) shl 4) or (if (b1 >= 0) b1 shr 4 else 0)])
            if (b1 >= 0) out.append(B64[((b1 and 15) shl 2) or (if (b2 >= 0) b2 shr 6 else 0)])
            if (b2 >= 0) out.append(B64[b2 and 63])
            i += 3
        }
        return out.toString()
    }

    fun unb64u(text: String): ByteArray {
        if (!Regex("^[A-Za-z0-9_-]*$").matches(text) || text.length % 4 == 1) {
            throw CryptoException("malformed base64url")
        }
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c0 = idx(text[i])
            val c1 = if (i + 1 < text.length) idx(text[i + 1]) else -1
            val c2 = if (i + 2 < text.length) idx(text[i + 2]) else -1
            val c3 = if (i + 3 < text.length) idx(text[i + 3]) else -1
            out.write((c0 shl 2) or ((c1 shr 4) and 3))
            if (c2 >= 0) out.write(((c1 and 15) shl 4) or ((c2 shr 2) and 15))
            if (c3 >= 0) out.write(((c2 and 3) shl 6) or c3)
            i += 4
        }
        return out.toByteArray()
    }

    private fun idx(c: Char): Int {
        val v = B64.indexOf(c)
        if (v < 0) throw CryptoException("malformed base64url")
        return v
    }

    // ------------------------------------------------------------------ hashes

    fun sha256(data: ByteArray): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest(data)

    fun hex(data: ByteArray): String =
        data.joinToString("") { String.format("%02x", it.toInt() and 0xff) }

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun hkdfSha256(shared: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = hmacSha256(salt, shared)
        val out = java.io.ByteArrayOutputStream()
        var previous = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            out.write(previous)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }

    // ------------------------------------------------------------------ X25519

    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)

    private fun leToBig(bytes: ByteArray): BigInteger {
        val rev = bytes.reversedArray()
        return BigInteger(1, rev)
    }

    private fun bigToLe(value: BigInteger): ByteArray {
        val raw = value.toByteArray() // big-endian, may have a leading 0
        val out = ByteArray(32)
        val start = if (raw.size > 32) raw.size - 32 else 0
        var j = 0
        for (i in raw.size - 1 downTo start) {
            if (j < 32) out[j++] = raw[i]
        }
        return out
    }

    /** RFC 7748 X25519(scalar, u). */
    fun x25519(scalar: ByteArray, u: ByteArray): ByteArray {
        require(scalar.size == 32 && u.size == 32) { "X25519 takes 32-byte inputs" }
        val k = scalar.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val uBytes = u.copyOf()
        uBytes[31] = (uBytes[31].toInt() and 127).toByte()
        val x1 = leToBig(uBytes).mod(P)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val kt = (k[t shr 3].toInt() ushr (t and 7)) and 1
            swap = swap xor kt
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt
            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            val s1 = da.add(cb).mod(P)
            val s2 = da.subtract(cb).mod(P)
            x3 = s1.multiply(s1).mod(P)
            z3 = x1.multiply(s2.multiply(s2).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e).mod(P)).mod(P)).mod(P)
        }
        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        val result = x2.multiply(z2.modInverse(P)).mod(P)
        return bigToLe(result)
    }

    fun publicKey(privateKey: ByteArray): ByteArray {
        val base = ByteArray(32)
        base[0] = 9
        return x25519(privateKey, base)
    }

    fun newPrivateKey(): ByteArray = randomBytes(32)

    // ------------------------------------------------------------------ agreement

    fun keyId(devicePublic: ByteArray, hostPublic: ByteArray): String {
        val digest = sha256("conduit-phone-kid\n".toByteArray(Charsets.UTF_8) + devicePublic + hostPublic)
        return hex(digest).take(32)
    }

    fun deriveKey(shared: ByteArray, purpose: String, deviceId: String, devicePublic: ByteArray,
                  hostPublic: ByteArray): ByteArray {
        val info = purpose.toByteArray(Charsets.UTF_8) + "\n".toByteArray() +
            deviceId.toByteArray(Charsets.UTF_8) + "\n".toByteArray() + devicePublic + hostPublic
        return hkdfSha256(shared, SALT.toByteArray(Charsets.UTF_8), info, 32)
    }

    fun agree(devicePrivate: ByteArray, deviceId: String, hostPublicKey: String, kid: String): SessionKey {
        val hostPublic = try {
            unb64u(hostPublicKey)
        } catch (e: CryptoException) {
            throw CryptoException("malformed host key")
        }
        if (hostPublic.size != 32) throw CryptoException("malformed host key")
        val devicePublic = publicKey(devicePrivate)
        if (keyId(devicePublic, hostPublic) != kid) throw CryptoException("host key id mismatch")
        val shared = x25519(devicePrivate, hostPublic)
        if (shared.all { it == 0.toByte() }) throw CryptoException("bad shared secret")
        return SessionKey(
            kid = kid,
            ingest = deriveKey(shared, INGEST_INFO, deviceId, devicePublic, hostPublic),
            request = deriveKey(shared, EXCHANGE_REQUEST_INFO, deviceId, devicePublic, hostPublic),
            answer = deriveKey(shared, EXCHANGE_ANSWER_INFO, deviceId, devicePublic, hostPublic),
        )
    }

    // ------------------------------------------------------------------ AAD + sealing

    fun ingestAad(kid: String, deviceId: String, batchId: String): ByteArray =
        listOf(AAD_TAG, "ingest", "kid=$kid", "dev=$deviceId", "batch=$batchId")
            .joinToString("\n").toByteArray(Charsets.UTF_8)

    fun exchangeAad(direction: String, op: String, kid: String, deviceId: String, callId: String): ByteArray =
        listOf(AAD_TAG, "exchange-$direction", "op=$op", "kid=$kid", "dev=$deviceId", "call=$callId")
            .joinToString("\n").toByteArray(Charsets.UTF_8)

    fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray,
             nonce: ByteArray = randomBytes(12)): Pair<String, String> {
        if (nonce.size != 12) throw CryptoException("nonce must be 12 bytes")
        val cipher = try {
            Cipher.getInstance("ChaCha20-Poly1305")
        } catch (e: Exception) {
            throw CryptoException("ChaCha20-Poly1305 isn't available on this device")
        }
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return b64u(nonce) to b64u(ct)
    }

    fun open(key: ByteArray, nonceText: String, ctText: String, aad: ByteArray): ByteArray {
        val nonce = unb64u(nonceText)
        if (nonce.size != 12) throw CryptoException("nonce must be 12 bytes")
        val ct = unb64u(ctText)
        if (ct.size < 16) throw CryptoException("ciphertext is shorter than its tag")
        val cipher = try {
            Cipher.getInstance("ChaCha20-Poly1305")
        } catch (e: Exception) {
            throw CryptoException("ChaCha20-Poly1305 isn't available on this device")
        }
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        cipher.updateAAD(aad)
        return try {
            cipher.doFinal(ct)
        } catch (e: Exception) {
            throw CryptoException("The body didn't open with this device's key; set up phone sync again")
        }
    }

    // ------------------------------------------------------------------ envelopes

    fun ingestEnvelope(plaintext: JsonObject, key: SessionKey, deviceId: String, batchId: String,
                       nonce: ByteArray = randomBytes(12)): JsonObject {
        val aad = ingestAad(key.kid, deviceId, batchId)
        val (nonceText, ct) = seal(key.ingest, plaintext.toString().toByteArray(Charsets.UTF_8), aad, nonce)
        return buildJsonObject {
            put("v", 1)
            put("device_id", deviceId)
            put("kid", key.kid)
            put("batch_id", batchId)
            put("nonce", nonceText)
            put("ct", ct)
        }
    }

    fun exchangeEnvelope(plaintext: JsonObject, op: String, key: SessionKey, deviceId: String, callId: String,
                         nonce: ByteArray = randomBytes(12)): JsonObject {
        val aad = exchangeAad("request", op, key.kid, deviceId, callId)
        val (nonceText, ct) = seal(key.request, plaintext.toString().toByteArray(Charsets.UTF_8), aad, nonce)
        return buildJsonObject {
            put("v", 1)
            put("device_id", deviceId)
            put("kid", key.kid)
            put("call_id", callId)
            put("op", op)
            put("nonce", nonceText)
            put("ct", ct)
        }
    }

    fun openAnswer(answer: JsonObject, op: String, key: SessionKey, deviceId: String, callId: String): JsonObject {
        val nonce = (answer["nonce"] as? JsonPrimitive)?.content
        val ct = (answer["ct"] as? JsonPrimitive)?.content
        if (nonce == null || ct == null) throw CryptoException("malformed answer")
        val aad = exchangeAad("answer", op, key.kid, deviceId, callId)
        val plain = open(key.answer, nonce, ct, aad)
        return try {
            kotlinx.serialization.json.Json.parseToJsonElement(String(plain, Charsets.UTF_8)) as JsonObject
        } catch (e: Exception) {
            throw CryptoException("The host's answer isn't JSON")
        }
    }
}
