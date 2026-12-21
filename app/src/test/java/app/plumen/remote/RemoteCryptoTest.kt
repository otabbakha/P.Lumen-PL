/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.RSAKeyGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

class RemoteCryptoTest {

    /*
     * Expected values computed independently with python3:
     *   H = sha256("00112233445566778899aabbccddeeff:12345678:ffeeddccbbaa99887766554433221100")
     *   H[0..7] = d7ec698eb570e0c2
     *   A = 0xd7ec698e & 0x0FFFFFFF = 132934030, B = 0xb570e0c2 & 1023 = 194
     *   N = A * 1024 + B = 136124446914 → base 36, least significant digit first = "sql9it0b"
     */
    @Test
    fun otpCodeFromFixedInput() {
        assertEquals(
            "sql9it0b",
            Crypto.otpCode("00112233445566778899aabbccddeeff", "12345678", "ffeeddccbbaa99887766554433221100"),
        )
    }

    @Test
    fun base36LeastSignificantFirst() {
        assertEquals("a", Crypto.base36LsbFirst(0))
        assertEquals("9", Crypto.base36LsbFirst(35))
        assertEquals("ab", Crypto.base36LsbFirst(36)) // 36 = 0 + 1·36
        assertEquals("sql9it0b", Crypto.base36LsbFirst(136124446914L))
    }

    // Expected hashes: python3 hashlib.sha256(<string>.encode()).hexdigest()
    @Test
    fun k1DerivationAndLocalKey() {
        // sha256("0123456789abcdef0123456789abcdef;dk1value")[:32]
        assertEquals("c3bb7bc73997a53c93954683db7af2a4", Crypto.nextK1("0123456789abcdef0123456789abcdef", "dk1value"))
        // sha256("1234;0011223344556677/_/00112233445566778899aabbccddeeff")[:32]
        assertEquals(
            "bd30b9ab6f3ec78b99d9f925d57c0033",
            Crypto.localKeyHex("1234", "0011223344556677/_/00112233445566778899aabbccddeeff"),
        )
    }

    @Test
    fun responseHashes() {
        assertEquals("533d3c76c82d83807cb68f9433079befd31e942e38287b0f50cc964d1eef60ed", Crypto.r0("chal", "k0hex", "serial1"))
        assertEquals("43aca03e8df42cd50caf51ae9006aa5cf07fdc33042bcbb79d96e7b289edce15", Crypto.r1("chal", "k0hex", "k1hex"))
        assertEquals("bb585da301265f3ca56ddb096114612fa35b94a82bb6a59ebfe8652101fd636b", Crypto.r2("chal", "k0hex", "1234", synchro = true))
        assertEquals("b92184fef53411b1811b7f0b3bc67a8f25a6e32b28c86290827f56d8b9484b23", Crypto.r2("chal", "k0hex", "1234", synchro = false))
        // empty challenge and K0: sha256(";;serial1")
        assertEquals("b3af77172df95d1e4c2255dbb5c2b6d70dd060ed8eb89af0db4c703e671ce356", Crypto.r0("", "", "serial1"))
    }

    private fun keyPair17(): Pair<RSAPublicKey, RSAPrivateKey> {
        val g = KeyPairGenerator.getInstance("RSA")
        g.initialize(RSAKeyGenParameterSpec(1024, BigInteger.valueOf(17)))
        val kp = g.generateKeyPair()
        return kp.public as RSAPublicKey to kp.private as RSAPrivateKey
    }

    /** Simulates the server: OAEP-encode and apply the private exponent. */
    private fun serverSeal(msg: ByteArray, pub: RSAPublicKey, priv: RSAPrivateKey): String {
        val em = Crypto.oaepEncode(msg, 128)
        val c = BigInteger(1, em).modPow(priv.privateExponent, pub.modulus)
        return Crypto.hex(Crypto.toFixed(c, 128))
    }

    @Test
    fun openWithPublicKeyRoundTrip() {
        val (pub, priv) = keyPair17()
        assertEquals(BigInteger.valueOf(17), pub.publicExponent)
        val m1 = ByteArray(40) { (it * 7 + 3).toByte() }
        val m2 = "second block".toByteArray()
        assertEquals(Crypto.hex(m1), Crypto.openWithPublicKey(serverSeal(m1, pub, priv), pub.modulus))
        // two blocks are opened one after another and concatenated
        val both = serverSeal(m1, pub, priv) + serverSeal(m2, pub, priv)
        assertEquals(Crypto.hex(m1) + Crypto.hex(m2), Crypto.openWithPublicKey(both, pub.modulus))
    }

    @Test
    fun encryptForServerMatchesJceOaep() {
        val (pub, priv) = keyPair17()
        val msg = Crypto.randomBytes(16)
        val sealed = Crypto.encryptForServer(msg, pub.modulus)
        assertEquals(128, sealed.size)
        val c = Cipher.getInstance("RSA/ECB/OAEPPadding")
        c.init(
            Cipher.DECRYPT_MODE, priv,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
        )
        assertArrayEquals(msg, c.doFinal(sealed))
    }

    @Test
    fun aesRoundTripAndHex() {
        val key = Crypto.unhex("000102030405060708090a0b0c0d0e0f")
        val data = Crypto.randomBytes(32)
        assertArrayEquals(data, Crypto.aesDecrypt(key, Crypto.aesEncrypt(key, data)))
        // FIPS-197 appendix C.1 test vector
        assertEquals(
            "69c4e0d86a7b0430d8cdb78070b4c55a",
            Crypto.hex(Crypto.aesEncrypt(key, Crypto.unhex("00112233445566778899aabbccddeeff"))),
        )
    }

    @Test
    fun synchroniseAppliesAnswer() {
        val st = AuthenticatorState.create("1234")
        assertTrue(st.serial.matches(Regex("[0-9a-f]{16}/_/[0-9a-f]{32}")))
        val k0 = "0f0e0d0c0b0a09080706050403020100"
        val encK0 = Crypto.hex(Crypto.aesEncrypt(st.localKey, Crypto.unhex(k0)))
        val answer = Authenticator.parseAnswer(
            """<?xml version="1.0" encoding="UTF-8"?>
            <ActionFinalize><err>OK</err><id> 42 </id><id>99</id><K0>$encK0</K0><dK1>abc</dK1><s_n>1</s_n><Tsync>777</Tsync></ActionFinalize>""",
        )
        assertEquals("ActionFinalize", answer.root)
        val next = Authenticator.synchronise(st, answer)
        assertEquals("42", next.id)
        assertEquals(k0, next.k0)
        assertEquals(Crypto.nextK1("", "abc"), next.k1)
        assertEquals("777", next.lastsync)
    }
}
