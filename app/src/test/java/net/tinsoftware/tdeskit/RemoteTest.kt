package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTest {
    private fun f(n: Int, v: Int) = ByteArray(n) { v.toByte() }

    /** Khớp từng byte với web/public/tv/crypt.js kho tDesKit. */
    @Test fun sameAsThePhone() {
        val p = Link.proof(f(32, 1), f(8, 2), f(16, 3), f(16, 4))
        assertEquals("02" + "04".repeat(16) + "be2ee07571b543dd0a34cba1a95b21c9e3517abd6a49fee406cfec646e35f9aa", Crypt.hex(p))
        val c = Link.client(f(32, 1), f(8, 2), f(16, 3), f(16, 4))
        val s = Link.server(f(32, 1), f(8, 2), f(16, 3), f(16, 4))
        val one = c.seal("một".toByteArray())
        val two = c.seal("hai".toByteArray())
        assertEquals("10a85fba194d6093b7558f35809d840988676931", Crypt.hex(two))
        assertEquals("một", String(s.open(one)))
        assertEquals("hai", String(s.open(two)))
        assertThrows(Exception::class.java) { s.open(two) }   // phát lại
        val (j, b) = Link.unpack(c.open(s.seal(Link.pack(JSONObject().put("i", 7), f(3, 9)))))
        assertEquals(7, j.getInt("i"))
        assertArrayEquals(f(3, 9), b)
    }

    /** Ví dụ trong RFC 8291, mục 5 và phụ lục A. */
    @Test fun webPushExample() {
        val eph = Crypt.hex(Remote.unb64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"))
        val b = WebPush.encrypt("When I grow up, I want to be a watermelon".toByteArray(),
            Remote.unb64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"),
            Remote.unb64("BTBZMqHH6r4Tts7J_aSIgg"), eph, Remote.unb64("DGv6ra1nlYgDCS1FRnbzlw"))
        assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN", Remote.b64(b))
    }

    @Test fun webPushTokenAndHosts() {
        val d = WebPush.newKey()
        val t = WebPush.token("https://fcm.googleapis.com", 1_800_000_000_000, d).split('.')
        assertEquals(1_800_043_200L, JSONObject(String(Remote.unb64(t[1]))).getLong("exp"))
        assertEquals(64, Remote.unb64(t[2]).size)
        val pub = java.security.KeyFactory.getInstance("EC").generatePublic(java.security.spec.X509EncodedKeySpec(
            Crypt.unhex("3059301306072a8648ce3d020106082a8648ce3d030107034200") + Remote.unb64(WebPush.publicOf(d))))
        assertTrue(java.security.Signature.getInstance("SHA256withECDSAinP1363Format").run { initVerify(pub); update((t[0] + "." + t[1]).toByteArray()); verify(Remote.unb64(t[2])) })
        assertTrue(WebPush.allowed("https://fcm.googleapis.com/fcm/send/x") && WebPush.allowed("https://web.push.apple.com/x"))
        for (x in listOf("http://fcm.googleapis.com/x", "https://192.168.1.1/x", "https://evilfcm.googleapis.com.x.vn/", "https://a@fcm.googleapis.com/x", "https://fcm.googleapis.com:81/x")) assertFalse(x, WebPush.allowed(x))
    }

    @Test fun webSocketFrames() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", Ws.accept("dGhlIHNhbXBsZSBub25jZQ=="))   // RFC 6455
        assertEquals("818537fa213d7f9f4d5158", Crypt.hex(Ws.encode(1, "Hello".toByteArray(), Crypt.unhex("37fa213d"))))
        assertEquals(8 + 300, Ws.encode(2, f(300, 1), f(4, 0)).size)
        assertEquals(14 + 70000, Ws.encode(2, f(70000, 1), f(4, 0)).size)
    }
}
