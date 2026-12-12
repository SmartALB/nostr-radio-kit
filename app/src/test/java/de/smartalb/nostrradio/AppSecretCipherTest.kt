package de.smartalb.nostrradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class AppSecretCipherTest {

    private class InMemoryKeyProvider : SecretKeyProvider {
        private var key: SecretKey = generateAes256()

        override fun getOrCreateKey(): SecretKey = key

        override fun resetKey(): SecretKey {
            key = generateAes256()
            return key
        }

        private fun generateAes256(): SecretKey {
            val gen = KeyGenerator.getInstance("AES")
            gen.init(256)
            return gen.generateKey()
        }
    }

    @Test
    fun encryptDecryptRoundTrip() {
        val cipher = AppSecretCipher(InMemoryKeyProvider())
        val nsec = "nsec1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq5h0w5w"

        val encrypted = cipher.encrypt(nsec)
        assertTrue(encrypted.startsWith("v1:"))
        assertNotEquals(nsec, encrypted)
        assertEquals(nsec, cipher.decrypt(encrypted))
    }

    @Test
    fun encryptUsesFreshIvEveryTime() {
        val cipher = AppSecretCipher(InMemoryKeyProvider())
        val nsec = "nsec1exampletestsecretkey1234567890"

        val first = cipher.encrypt(nsec)
        val second = cipher.encrypt(nsec)

        assertNotEquals(first, second)
        assertEquals(nsec, cipher.decrypt(first))
        assertEquals(nsec, cipher.decrypt(second))
    }

    @Test
    fun decryptRejectsTamperedOrMalformedPayloads() {
        val provider = InMemoryKeyProvider()
        val cipher = AppSecretCipher(provider)
        val encrypted = cipher.encrypt("nsec1secret")

        val parts = encrypted.split(":")
        val tampered = "${parts[0]}:${parts[1]}:${parts[2].reversed()}"

        assertNull(cipher.decrypt(tampered))
        assertNull(cipher.decrypt("not-valid"))
        assertNull(cipher.decrypt("v2:${parts[1]}:${parts[2]}"))

        provider.resetKey()
        assertNull(cipher.decrypt(encrypted))
    }
}
