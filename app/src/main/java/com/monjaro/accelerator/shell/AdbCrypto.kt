package com.monjaro.accelerator.shell

import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

class AdbCrypto(
    private val keyPair: KeyPair,
) {
    val publicKey: RSAPublicKey
        get() = keyPair.public as RSAPublicKey

    fun signToken(token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB auth token must be 20 bytes, got ${token.size}" }
        val payload = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, payload, 0, SHA1_DIGEST_INFO_PREFIX.size)
        System.arraycopy(token, 0, payload, SHA1_DIGEST_INFO_PREFIX.size, token.size)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.private)
        return cipher.doFinal(payload)
    }

    fun getAdbPublicKeyBytes(identifier: String = DEFAULT_IDENTIFIER): ByteArray =
        encodeAdbPublicKey(publicKey, identifier)

    companion object {
        const val DEFAULT_IDENTIFIER = "monjaro-boost@android"
        const val KEY_LENGTH_BITS = 2048
        const val STRUCT_SIZE_BYTES = 524
        private const val PRIVATE_KEY_FILE = "adb_key_private.pkcs8"
        private const val PUBLIC_KEY_FILE = "adb_key_public.x509"

        // ASN.1 DigestInfo prefix for SHA-1
        val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        fun loadOrCreate(storageDir: File): AdbCrypto {
            val privFile = File(storageDir, PRIVATE_KEY_FILE)
            val pubFile = File(storageDir, PUBLIC_KEY_FILE)

            if (privFile.exists() && pubFile.exists()) {
                try {
                    val keyFactory = KeyFactory.getInstance("RSA")
                    val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                    val publicKey = keyFactory.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                    return AdbCrypto(KeyPair(publicKey, privateKey))
                } catch (_: Exception) {
                    // Regenerate corrupted key files
                }
            }

            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(KEY_LENGTH_BITS)
            val keyPair = generator.generateKeyPair()

            storageDir.mkdirs()
            privFile.writeBytes(keyPair.private.encoded)
            pubFile.writeBytes(keyPair.public.encoded)
            return AdbCrypto(keyPair)
        }

        fun generateInMemory(): AdbCrypto {
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(KEY_LENGTH_BITS)
            return AdbCrypto(generator.generateKeyPair())
        }

        /**
         * Encodes a 2048-bit RSA public key in Android's 524-byte RSAPublicKey struct:
         * uint32 len (= 64), uint32 n0inv (= -N^-1 mod 2^32), uint32 n[64], uint32 rr[64], uint32 exponent
         * Base64-encoded (NO_WRAP) followed by " <identifier>\0".
         */
        fun encodeAdbPublicKey(
            publicKey: RSAPublicKey,
            identifier: String = DEFAULT_IDENTIFIER,
        ): ByteArray {
            val rawStruct = encodeAdbPublicKeyStruct(publicKey)
            val encoded = Base64.getEncoder().encodeToString(rawStruct)
            return "$encoded $identifier\u0000".toByteArray(Charsets.US_ASCII)
        }

        fun encodeAdbPublicKeyStruct(publicKey: RSAPublicKey): ByteArray {
            val numWords = KEY_LENGTH_BITS / 32 // 64
            val modulus = publicKey.modulus
            val r32 = BigInteger.ONE.shiftLeft(32)
            val r = BigInteger.ONE.shiftLeft(KEY_LENGTH_BITS)
            val rr = r.multiply(r).mod(modulus)
            val n0Inv = modulus.mod(r32).modInverse(r32).negate().mod(r32)

            val buffer = ByteBuffer.allocate(STRUCT_SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(numWords)
            buffer.putInt(n0Inv.toInt())

            writeLittleEndianWords(buffer, modulus, numWords)
            writeLittleEndianWords(buffer, rr, numWords)
            buffer.putInt(publicKey.publicExponent.toInt())
            return buffer.array()
        }

        private fun writeLittleEndianWords(
            buffer: ByteBuffer,
            value: BigInteger,
            numWords: Int,
        ) {
            val byteLength = numWords * 4
            val bigEndian = value.toByteArray()
            val padded = ByteArray(byteLength)
            val copyLen = minOf(bigEndian.size, byteLength)
            System.arraycopy(
                bigEndian,
                bigEndian.size - copyLen,
                padded,
                byteLength - copyLen,
                copyLen,
            )
            // Reverse byte order to little-endian 32-bit word array
            for (i in byteLength - 1 downTo 0) {
                buffer.put(padded[i])
            }
        }
    }
}
