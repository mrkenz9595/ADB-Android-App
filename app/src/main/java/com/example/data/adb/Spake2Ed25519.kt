package com.example.data.adb

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin BoringSSL-compatible SPAKE2 over Ed25519 (spake25519) + HKDF-SHA256 + AES-128-GCM
 * matching AOSP's `adb/pairing_auth/pairing_auth.cpp` for Android 11+ Wireless Debugging pairing.
 *
 * Uses twisted Edwards curve: -x^2 + y^2 = 1 + d * x^2 * y^2 (mod p), where p = 2^255 - 19.
 */
internal class Spake2AliceContext(
    private val myName: ByteArray = CLIENT_NAME,
    private val theirName: ByteArray = SERVER_NAME
) {
    private var passwordScalar: BigInteger = BigInteger.ZERO
    private var passwordScalarBytes: ByteArray = ByteArray(32)
    private var privateScalar: BigInteger = BigInteger.ZERO
    private var myMsg: ByteArray = ByteArray(0)

    /**
     * Generates Alice's 32-byte SPAKE2 message: X = x*B + w*M.
     */
    fun generateMessage(password: ByteArray): ByteArray {
        val pwHash = MessageDigest.getInstance("SHA-512").digest(password)
        passwordScalar = decodeLittleEndian(pwHash).mod(Ed25519.L)
        passwordScalarBytes = encodeLittleEndian32(passwordScalar)

        // Generate random scalar x in [1, L - 1]
        val randomBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        privateScalar = decodeLittleEndian(randomBytes).mod(Ed25519.L - BigInteger.ONE) + BigInteger.ONE

        val xB = Ed25519.scalarMult(Ed25519.BASE, privateScalar)
        val wM = Ed25519.scalarMult(Ed25519.POINT_M, passwordScalar)
        val xPoint = Ed25519.add(xB, wM)
        myMsg = Ed25519.encodePoint(xPoint)
        return myMsg.copyOf()
    }

    /**
     * Processes Bob's 32-byte SPAKE2 message Y and returns the 64-byte shared key transcript hash.
     */
    fun processPeerMessage(theirMsg: ByteArray): ByteArray? {
        if (theirMsg.size != 32) return null
        val yPoint = Ed25519.decodePoint(theirMsg) ?: return null

        // K = h * x * (Y - w * N) where h = 8 ensures cofactor clearing
        val wN = Ed25519.scalarMult(Ed25519.POINT_N, passwordScalar)
        val unmasked = Ed25519.add(yPoint, Ed25519.negate(wN))
        val hx = (privateScalar.multiply(BigInteger.valueOf(8))).mod(Ed25519.L)
        val sharedPoint = Ed25519.scalarMult(unmasked, hx)
        if (sharedPoint.isIdentity()) return null

        val kBytes = Ed25519.encodePoint(sharedPoint)

        // BoringSSL SPAKE2 transcript: SHA-512 over 8-byte little-endian length-prefixed components
        val digest = MessageDigest.getInstance("SHA-512")
        fun updateWithLengthPrefix(data: ByteArray) {
            val lenBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(data.size.toLong()).array()
            digest.update(lenBuf)
            digest.update(data)
        }

        updateWithLengthPrefix(myName)
        updateWithLengthPrefix(theirName)
        updateWithLengthPrefix(myMsg)
        updateWithLengthPrefix(theirMsg)
        updateWithLengthPrefix(kBytes)
        updateWithLengthPrefix(passwordScalarBytes)
        return digest.digest()
    }

    companion object {
        val CLIENT_NAME: ByteArray = "adb pair client\u0000".toByteArray(Charsets.UTF_8)
        val SERVER_NAME: ByteArray = "adb pair server\u0000".toByteArray(Charsets.UTF_8)
        private val HKDF_INFO: ByteArray = "adb pairing_auth aes-128-gcm key".toByteArray(Charsets.UTF_8)

        /**
         * Derives the 16-byte AES-128-GCM key from the SPAKE2 output using HKDF-SHA256 (RFC 5869).
         */
        fun deriveAes128GcmKey(spake2Key: ByteArray): ByteArray {
            val zeroSalt = ByteArray(32)
            val prk = hmacSha256(zeroSalt, spake2Key)
            val infoWithCounter = ByteArrayOutputStream().apply {
                write(HKDF_INFO)
                write(0x01)
            }.toByteArray()
            return hmacSha256(prk, infoWithCounter).copyOf(16)
        }

        private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }

        fun encryptAesGcm(key: ByteArray, sequence: Long, plaintext: ByteArray): ByteArray {
            val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(sequence).array()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            return cipher.doFinal(plaintext)
        }

        fun decryptAesGcm(key: ByteArray, sequence: Long, ciphertext: ByteArray): ByteArray {
            val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(sequence).array()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            return cipher.doFinal(ciphertext)
        }

        internal fun decodeLittleEndian(bytes: ByteArray): BigInteger {
            val reversed = bytes.reversedArray()
            return BigInteger(1, reversed)
        }

        internal fun encodeLittleEndian32(value: BigInteger): ByteArray {
            val out = ByteArray(32)
            val bigEndian = value.toByteArray()
            var idx = 0
            for (i in bigEndian.size - 1 downTo 0) {
                if (idx < 32) {
                    out[idx++] = bigEndian[i]
                }
            }
            return out
        }
    }
}

/**
 * Ed25519 twisted Edwards curve arithmetic in affine/extended coordinates using BigInteger.
 */
internal object Ed25519 {
    val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)
    private val SQRT_M1: BigInteger = BigInteger.valueOf(2)
        .modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)

    data class Point(val x: BigInteger, val y: BigInteger) {
        fun isIdentity(): Boolean = x == BigInteger.ZERO && y == BigInteger.ONE
    }

    val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE)

    val BASE: Point = run {
        val by = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        val bx = recoverX(by, false)!!
        Point(bx, by)
    }

    // BoringSSL spake25519.c compressed point M & N constants (in prime-order subgroup)
    val POINT_M: Point = decodePoint(
        hexToBytes("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
    ) ?: BASE

    val POINT_N: Point = decodePoint(
        hexToBytes("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")
    ) ?: BASE

    fun negate(p: Point): Point = Point(P.subtract(p.x).mod(P), p.y)

    fun add(p1: Point, p2: Point): Point {
        val x1y2 = p1.x.multiply(p2.y).mod(P)
        val y1x2 = p1.y.multiply(p2.x).mod(P)
        val y1y2 = p1.y.multiply(p2.y).mod(P)
        val x1x2 = p1.x.multiply(p2.x).mod(P)
        val dx1x2y1y2 = D.multiply(x1x2).mod(P).multiply(y1y2).mod(P)

        val x3 = x1y2.add(y1x2).mod(P)
            .multiply(BigInteger.ONE.add(dx1x2y1y2).mod(P).modInverse(P)).mod(P)
        val y3 = y1y2.add(x1x2).mod(P)
            .multiply(BigInteger.ONE.subtract(dx1x2y1y2).mod(P).modInverse(P)).mod(P)
        return Point(x3, y3)
    }

    fun scalarMult(point: Point, scalar: BigInteger): Point {
        var result = IDENTITY
        var addend = point
        var k = scalar.mod(L)
        while (k > BigInteger.ZERO) {
            if (k.testBit(0)) {
                result = add(result, addend)
            }
            addend = add(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    fun encodePoint(p: Point): ByteArray {
        val encoded = Spake2AliceContext.encodeLittleEndian32(p.y)
        if (p.x.testBit(0)) {
            encoded[31] = (encoded[31].toInt() or 0x80).toByte()
        }
        return encoded
    }

    fun decodePoint(bytes: ByteArray): Point? {
        if (bytes.size != 32) return null
        val copy = bytes.copyOf()
        val xSign = (copy[31].toInt() and 0x80) != 0
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        val y = Spake2AliceContext.decodeLittleEndian(copy)
        if (y >= P) return null
        val x = recoverX(y, xSign) ?: return null
        return Point(x, y)
    }

    private fun recoverX(y: BigInteger, sign: Boolean): BigInteger? {
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val uv3 = u.multiply(v.pow(3)).mod(P)
        val uv7 = u.multiply(v.pow(7)).mod(P)
        var x = uv3.multiply(uv7.modPow(P.subtract(BigInteger.valueOf(5)).shiftRight(3), P)).mod(P)

        val vx2 = v.multiply(x).mod(P).multiply(x).mod(P)
        if (vx2 != u) {
            if (vx2 == P.subtract(u).mod(P)) {
                x = x.multiply(SQRT_M1).mod(P)
            } else {
                return null
            }
        }
        if (x == BigInteger.ZERO && sign) return null
        if (x.testBit(0) != sign) {
            x = P.subtract(x).mod(P)
        }
        return x
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
