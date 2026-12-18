package app.hermesconduit.phone

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Vectors generated with conduit_push's sealing.py (the host's sealed phone routes). */
class PhoneSyncCryptoTest {
    private val devPriv = PhoneSyncCrypto.unb64u("AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA")
    private val devPub = "B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9_AsrhtHHw"
    private val hostPub = "WGmv9FBUlzLLqu1eXfmzCm2jHLDldCutWtShp2jxpns"
    private val kid = "97be6d55e64ea6547e749329c5b46941"
    private val ingest = "nKVx2ivND7hg7_ITeZsrbYUwxW-G4f9hG1WucIDEzZI"
    private val request = "LEGX3ZrXLH-WQmR2QTNksIgdLueVOfGOBZzLz9TdBW0"
    private val answer = "9BI9boVr7l3QeuSA9-kqc7VgSfvZuBY9Mns0iroffoU"
    private val nonce = "AAECAwQFBgcICQoL"
    private val ct = "EyIeY_w5B8GwerREB3NThrvNjVZDLJ9b6uDZYEHu-_00"

    @Test
    fun x25519MatchesRfc7748() {
        val scalar = PhoneSyncCrypto.unb64u("pUbja_BSfJ07FhVLgkZe3WIUTArB_FoYUGoiRLpEmsQ")
        val u = PhoneSyncCrypto.unb64u("5ttoZ1gwMNs1lMGkJLFffHJmJOwmszU7EKkDptCrHEw")
        val expected = "w9pVN53pxpCOlOpN8o0ITzLszwNJHHH3VLQHVXeihVI"
        assertEquals(expected, PhoneSyncCrypto.b64u(PhoneSyncCrypto.x25519(scalar, u)))
    }

    @Test
    fun agreementMatchesHost() {
        assertEquals(devPub, PhoneSyncCrypto.b64u(PhoneSyncCrypto.publicKey(devPriv)))
        val hostPubBytes = PhoneSyncCrypto.unb64u(hostPub)
        assertEquals(kid, PhoneSyncCrypto.keyId(PhoneSyncCrypto.unb64u(devPub), hostPubBytes))
        val key = PhoneSyncCrypto.agree(devPriv, "1698da5bf17b5155", hostPub, kid)
        assertEquals(kid, key.kid)
        assertEquals(ingest, PhoneSyncCrypto.b64u(key.ingest))
        assertEquals(request, PhoneSyncCrypto.b64u(key.request))
        assertEquals(answer, PhoneSyncCrypto.b64u(key.answer))
    }

    @Test
    fun sealsLikeHost() {
        val key = PhoneSyncCrypto.agree(devPriv, "1698da5bf17b5155", hostPub, kid)
        val aad = PhoneSyncCrypto.ingestAad(kid, "1698da5bf17b5155", "batch12345678")
        val plaintext = "{\"hello\":\"world\"}".toByteArray()
        val (nonceOut, ctOut) = PhoneSyncCrypto.seal(key.ingest, plaintext, aad, PhoneSyncCrypto.unb64u(nonce))
        assertEquals(nonce, nonceOut)
        assertEquals(ct, ctOut)
        assertArrayEquals(plaintext, PhoneSyncCrypto.open(key.ingest, nonceOut, ctOut, aad))
    }

    @Test
    fun exchangeEnvelopeRoundTripsWithHostAad() {
        val key = PhoneSyncCrypto.agree(devPriv, "1698da5bf17b5155", hostPub, kid)
        val env = PhoneSyncCrypto.exchangeEnvelope(
            buildJsonObject { put("call_id", "call12345678") },
            "changes", key, "1698da5bf17b5155", "call12345678",
        )
        val requestAad = PhoneSyncCrypto.exchangeAad("request", "changes", kid, "1698da5bf17b5155", "call12345678")
        val opened = PhoneSyncCrypto.open(
            key.request,
            (env["nonce"] as JsonPrimitive).content,
            (env["ct"] as JsonPrimitive).content,
            requestAad,
        )
        assertEquals("{\"call_id\":\"call12345678\"}", String(opened))
    }
}
