package com.monjaro.accelerator.shell

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import javax.crypto.Cipher

class AdbCryptoTest {

    @Test
    fun encodeAdbPublicKey_producesValid524ByteStruct() {
        val crypto = AdbCrypto.generateInMemory()
        val encodedBytes = crypto.getAdbPublicKeyBytes("test@monjaro")

        // Must end with NUL byte
        assertEquals(0.toByte(), encodedBytes.last())

        val text = String(encodedBytes, 0, encodedBytes.size - 1, Charsets.US_ASCII)
        val parts = text.split(" ")
        assertEquals(2, parts.size)
        assertEquals("test@monjaro", parts[1])

        val decoded = Base64.getDecoder().decode(parts[0])
        assertEquals(AdbCrypto.STRUCT_SIZE_BYTES, decoded.size)

        val buf = ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN)
        val numWords = buf.int
        assertEquals(64, numWords)

        buf.position(AdbCrypto.STRUCT_SIZE_BYTES - 4)
        val exponent = buf.int
        assertEquals(crypto.publicKey.publicExponent.toInt(), exponent)
    }

    @Test
    fun signToken_verifiesWithPublicKeyAndSha1DigestInfo() {
        val crypto = AdbCrypto.generateInMemory()
        val token = ByteArray(20) { (it * 7 + 3).toByte() }
        val signature = crypto.signToken(token)

        assertEquals(256, signature.size)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, crypto.publicKey)
        val decrypted = cipher.doFinal(signature)

        val expected = AdbCrypto.SHA1_DIGEST_INFO_PREFIX + token
        assertArrayEquals(expected, decrypted)
        assertTrue(decrypted.size == 35)
    }
}
