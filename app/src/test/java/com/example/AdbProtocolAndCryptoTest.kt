package com.example

import com.example.data.adb.AdbProtocol
import com.example.data.adb.Ed25519
import com.example.data.adb.Spake2AliceContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.math.BigInteger

class AdbProtocolAndCryptoTest {

    @Test
    fun adbPacket_roundTripEncodingAndDecoding_succeeds() {
        val payload = "shell:pm list packages\u0000".toByteArray(Charsets.UTF_8)
        val packet = AdbProtocol.buildPacket(
            command = AdbProtocol.A_OPEN,
            arg0 = 42,
            arg1 = 0,
            payload = payload
        )

        val decoded = AdbProtocol.readMessage(ByteArrayInputStream(packet))
        assertEquals(AdbProtocol.A_OPEN, decoded.command)
        assertEquals(42, decoded.arg0)
        assertEquals(0, decoded.arg1)
        assertEquals(payload.size, decoded.dataLength)
        assertEquals(AdbProtocol.computeChecksum(payload), decoded.checksum)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun ed25519_pointEncodeDecodeAndSubgroupOrder_valid() {
        val baseEncoded = Ed25519.encodePoint(Ed25519.BASE)
        val baseDecoded = Ed25519.decodePoint(baseEncoded)
        assertNotNull(baseDecoded)
        assertEquals(Ed25519.BASE, baseDecoded)

        val mEncoded = Ed25519.encodePoint(Ed25519.POINT_M)
        assertEquals(Ed25519.POINT_M, Ed25519.decodePoint(mEncoded))

        val nEncoded = Ed25519.encodePoint(Ed25519.POINT_N)
        assertEquals(Ed25519.POINT_N, Ed25519.decodePoint(nEncoded))

        // Verify scalar multiplication identity: (2 * B) + (-B) == B
        val twoB = Ed25519.scalarMult(Ed25519.BASE, BigInteger.valueOf(2))
        val backToB = Ed25519.add(twoB, Ed25519.negate(Ed25519.BASE))
        assertEquals(Ed25519.BASE, backToB)
    }

    @Test
    fun spake2_aesGcmRoundTrip_andHkdfDerivation_succeed() {
        val alice = Spake2AliceContext()
        val msg = alice.generateMessage("123456".toByteArray(Charsets.UTF_8))
        assertEquals(32, msg.size)
        assertNotNull(Ed25519.decodePoint(msg))

        val key = Spake2AliceContext.deriveAes128GcmKey(ByteArray(64) { it.toByte() })
        assertEquals(16, key.size)

        val plaintext = "adb-peer-info-test-payload".toByteArray(Charsets.UTF_8)
        val cipher = Spake2AliceContext.encryptAesGcm(key, 0L, plaintext)
        val decrypted = Spake2AliceContext.decryptAesGcm(key, 0L, cipher)
        assertTrue(plaintext.contentEquals(decrypted))
    }
}
