package com.example.data.adb

import android.content.Context
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/**
 * Manages the local RSA-2048 ADB keypair, AOSP binary RSAPublicKey serialization,
 * raw SHA-1 DigestInfo PKCS#1 v1.5 token signing, and self-signed X.509 certificate
 * generation for TLS 1.3 Wireless Debugging (STLS & Pairing).
 *
 * Security:
 * - Private key is stored strictly inside Context.filesDir (private app sandbox, owner-only).
 * - Private key bytes are never written to external storage or logs.
 */
@Singleton
class AdbAuthentication @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val keyLock = Any()
    private val privateKeyFile: File get() = File(context.filesDir, "adb_rsa_private.pk8")
    private val publicKeyFile: File get() = File(context.filesDir, "adb_rsa_public.x509")

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    @Volatile
    private var cachedCertificate: X509Certificate? = null

    fun getOrCreateKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        synchronized(keyLock) {
            cachedKeyPair?.let { return it }
            val loaded = loadKeyPairIfPresent()
            if (loaded != null) {
                cachedKeyPair = loaded
                return loaded
            }
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(2048, SecureRandom())
            val pair = generator.generateKeyPair()
            persistKeyPair(pair)
            cachedKeyPair = pair
            return pair
        }
    }

    private fun loadKeyPairIfPresent(): KeyPair? {
        if (!privateKeyFile.exists() || !publicKeyFile.exists()) return null
        return runCatching {
            val kf = KeyFactory.getInstance("RSA")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privateKeyFile.readBytes()))
            val pub = kf.generatePublic(X509EncodedKeySpec(publicKeyFile.readBytes()))
            KeyPair(pub, priv)
        }.getOrNull()
    }

    private fun persistKeyPair(pair: KeyPair) {
        privateKeyFile.writeBytes(pair.private.encoded)
        privateKeyFile.setReadable(false, false)
        privateKeyFile.setReadable(true, true)
        privateKeyFile.setWritable(false, false)
        privateKeyFile.setWritable(true, true)

        publicKeyFile.writeBytes(pair.public.encoded)
        publicKeyFile.setReadable(false, false)
        publicKeyFile.setReadable(true, true)
    }

    /**
     * Signs the 20-byte ADB AUTH_TOKEN using raw RSA PKCS#1 v1.5 with ASN.1 SHA-1 DigestInfo.
     * AOSP adbd verifies this directly via RSA_verify(NID_sha1, token, 20, sig, ...), meaning
     * the token itself is treated as an already-computed SHA-1 digest (must NOT be hashed again).
     */
    fun signAuthToken(token: ByteArray): ByteArray {
        val keyPair = getOrCreateKeyPair()
        val digestInfo = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.size)
        System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.size, token.size)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.private)
        return cipher.doFinal(digestInfo)
    }

    /**
     * Produces the exact AOSP Android ADB RSA public key string ("<base64> adbmanager@android\0").
     */
    fun getAdbPublicKeyPayload(): ByteArray {
        val rsaPub = getOrCreateKeyPair().public as RSAPublicKey
        val androidStruct = encodeAospRsaPublicKey(rsaPub)
        val b64 = Base64.encodeToString(androidStruct, Base64.NO_WRAP)
        return "$b64 adbmanager@android\u0000".toByteArray(Charsets.UTF_8)
    }

    /**
     * Returns a safe, non-sensitive SHA-256 display fingerprint of the public key.
     */
    fun getPublicKeyFingerprint(): String {
        val pubBytes = getOrCreateKeyPair().public.encoded
        val hash = MessageDigest.getInstance("SHA-256").digest(pubBytes)
        return hash.take(12).joinToString(":") { "%02X".format(it) }
    }

    /**
     * Encodes an RSA-2048 public key into AOSP's 524-byte RSAPublicKey C structure:
     *   uint32_t len;           // 64 (2048 / 32)
     *   uint32_t n0inv;         // -1 / n[0] mod 2^32
     *   uint32_t n[64];         // modulus as little-endian 32-bit words
     *   uint32_t rr[64];        // R^2 mod n where R = 2^2048 (i.e., 2^4096 mod n)
     *   uint32_t exponent;      // public exponent (e.g., 65537)
     */
    private fun encodeAospRsaPublicKey(pubKey: RSAPublicKey): ByteArray {
        val r32 = BigInteger.ZERO.setBit(32)
        val n = pubKey.modulus
        val r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32)
        val rr = r.modPow(BigInteger.valueOf(2), n)

        val rem = n.remainder(r32)
        val n0inv = rem.modInverse(r32).negate().remainder(r32).toInt()

        val nWords = IntArray(KEY_LENGTH_WORDS)
        val rrWords = IntArray(KEY_LENGTH_WORDS)
        var nTmp = n
        var rrTmp = rr
        for (i in 0 until KEY_LENGTH_WORDS) {
            val nDiv = nTmp.divideAndRemainder(r32)
            nTmp = nDiv[0]
            nWords[i] = nDiv[1].toInt()

            val rrDiv = rrTmp.divideAndRemainder(r32)
            rrTmp = rrDiv[0]
            rrWords[i] = rrDiv[1].toInt()
        }

        val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(KEY_LENGTH_WORDS)
        buf.putInt(n0inv)
        for (w in nWords) buf.putInt(w)
        for (w in rrWords) buf.putInt(w)
        buf.putInt(pubKey.publicExponent.toInt())
        return buf.array()
    }

    /**
     * Returns or builds a self-signed X.509 v3 certificate bound to the ADB RSA keypair,
     * used for mutual TLS 1.3 during Wireless Debugging pairing and STLS connections.
     */
    fun getOrCreateCertificate(): X509Certificate {
        cachedCertificate?.let { return it }
        synchronized(keyLock) {
            cachedCertificate?.let { return it }
            val cert = generateSelfSignedX509Certificate(getOrCreateKeyPair())
            cachedCertificate = cert
            return cert
        }
    }

    /**
     * Builds a Conscrypt TLS 1.3 SSLContext with our client X.509 certificate.
     * Note: Target Android devices present ephemeral self-signed certs during ADB Wireless Debugging;
     * mutual identity is authenticated via SPAKE2 pairing code + ADB RSA public key verification.
     */
    fun createAdbTlsContext(): SSLContext {
        val keyPair = getOrCreateKeyPair()
        val cert = getOrCreateCertificate()

        val keyManager = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
                arrayOf("adbkey")

            override fun chooseClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String = "adbkey"

            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

            override fun chooseServerAlias(
                keyType: String?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String? = null

            override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(cert)

            override fun getPrivateKey(alias: String?): PrivateKey = keyPair.private
        }

        // ADB devices on LAN use self-signed ephemeral TLS certificates authenticated at the ADB/SPAKE2 layer.
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = runCatching {
            SSLContext.getInstance("TLSv1.3", "Conscrypt")
        }.getOrElse {
            SSLContext.getInstance("TLSv1.3")
        }
        sslContext.init(arrayOf(keyManager), arrayOf(trustManager), SecureRandom())
        return sslContext
    }

    /**
     * Pure-Kotlin ASN.1 DER encoder for a valid self-signed X.509 v3 certificate (SHA256withRSA).
     */
    private fun generateSelfSignedX509Certificate(keyPair: KeyPair): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)

        // AlgorithmIdentifier: sha256WithRSAEncryption (1.2.840.113549.1.1.11) + NULL
        val sigAlgId = derSequence(
            derOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
            derNull()
        )

        // Distinguished Name: CN=ADB Manager
        val cnOid = derOid(byteArrayOf(0x55, 0x04, 0x03))
        val cnValue = derUtf8String("ADB Manager")
        val rdn = derSet(derSequence(cnOid, cnValue))
        val name = derSequence(rdn)

        val serialBytes = ByteArray(8).also { SecureRandom().nextBytes(it); it[0] = (it[0].toInt() and 0x7F).toByte() }
        val version = derExplicitTag(0, derInteger(BigInteger.valueOf(2))) // v3
        val serial = derInteger(BigInteger(1, serialBytes))
        val validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter))
        val subjectPublicKeyInfo = keyPair.public.encoded // Already DER-encoded SubjectPublicKeyInfo

        val tbsCertificate = derSequence(
            version,
            serial,
            sigAlgId,
            name,
            validity,
            name,
            subjectPublicKeyInfo
        )

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(tbsCertificate)
        val signatureBytes = signer.sign()

        val fullCertDer = derSequence(
            tbsCertificate,
            sigAlgId,
            derBitString(signatureBytes)
        )

        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
    }

    private fun derLength(len: Int): ByteArray {
        return when {
            len < 128 -> byteArrayOf(len.toByte())
            len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
            len < 65536 -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte())
            else -> byteArrayOf(
                0x83.toByte(),
                (len shr 16).toByte(),
                ((len shr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte()
            )
        }
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val len = derLength(content.size)
        return ByteArrayOutputStream(1 + len.size + content.size).apply {
            write(tag)
            write(len)
            write(content)
        }.toByteArray()
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        items.forEach { out.write(it) }
        return derTag(0x30, out.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        items.forEach { out.write(it) }
        return derTag(0x31, out.toByteArray())
    }

    private fun derExplicitTag(tagNumber: Int, content: ByteArray): ByteArray =
        derTag(0xA0 or tagNumber, content)

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0x00 // 0 unused bits
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derTag(0x03, content)
    }

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derOid(encodedOidBody: ByteArray): ByteArray = derTag(0x06, encodedOidBody)

    private fun derUtf8String(value: String): ByteArray = derTag(0x0C, value.toByteArray(Charsets.UTF_8))

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    companion object {
        private const val KEY_LENGTH_WORDS = 64

        // ASN.1 DER prefix for SHA-1 DigestInfo (RFC 3447 / AOSP adb_auth)
        private val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2B, 0x0E,
            0x03, 0x02, 0x1A, 0x05, 0x00, 0x04, 0x14
        )
    }
}
