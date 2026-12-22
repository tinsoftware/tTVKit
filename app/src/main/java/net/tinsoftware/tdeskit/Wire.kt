package net.tinsoftware.tdeskit

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/** Mã hóa dùng chung với tDesKit trên PC (tdk_crypto.pas, tdk_x25519.pas) – thuật toán lấy từ BouncyCastle. */
object Crypt {
    private val rnd = SecureRandom()
    fun random(n: Int) = ByteArray(n).also(rnd::nextBytes)
    fun sha256(vararg p: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { p.forEach(::update); digest() }

    fun hmac(key: ByteArray, vararg p: ByteArray): ByteArray = HMac(SHA256Digest()).run {
        init(KeyParameter(key))
        p.forEach { update(it, 0, it.size) }
        ByteArray(32).also { doFinal(it, 0) }
    }

    fun publicKey(sk: ByteArray) = ByteArray(32).also { X25519.scalarMultBase(sk, 0, it, 0) }

    /** Khóa chung toàn số 0 (khóa công khai xấu) thì từ chối. */
    fun shared(sk: ByteArray, pk: ByteArray): ByteArray {
        val out = ByteArray(32)
        X25519.scalarMult(sk, 0, pk, 0, out, 0)
        if (out.all { it == 0.toByte() }) throw IOException("bad key")
        return out
    }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray) = aead(true, key, nonce, plain, aad)

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray = try {
        aead(false, key, nonce, sealed, aad)
    } catch (e: InvalidCipherTextException) {
        throw IOException("tampered", e)
    }

    private fun aead(enc: Boolean, key: ByteArray, nonce: ByteArray, data: ByteArray, aad: ByteArray): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(enc, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(data.size))
        val n = c.processBytes(data, 0, data.size, out, 0)
        c.doFinal(out, n)
        return out
    }

    fun passKey(code: String, salt: ByteArray): ByteArray {
        val g = PKCS5S2ParametersGenerator(SHA256Digest())
        g.init(code.toByteArray(), "tdk1 pass".toByteArray() + salt, 30000)
        return (g.generateDerivedParameters(256) as KeyParameter).key
    }

    private const val B32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** Mã xác minh XXXX-XXXX-XXXX-XXXX như PC hiện. */
    fun fingerprint(pk: ByteArray): String {
        val h = java.math.BigInteger(1, sha256("tdk1 id".toByteArray(), pk).copyOf(10))
        return (15 downTo 0).map { B32[h.shiftRight(it * 5).toInt() and 31] }.joinToString("").chunked(4).joinToString("-")
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String): ByteArray {
        require(s.length % 2 == 0 && s.all { it in "0123456789abcdefABCDEF" }) { "hex" }
        return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** Kênh mã hóa tDK1, phía người xem (tdk_proto.pas). Mỗi tin: độ dài u32 LE + ChaCha20-Poly1305(loại, nội dung). */
class Wire(input: InputStream, private val out: OutputStream) {
    private val inp = DataInputStream(input)
    private var sendKey = ByteArray(0)
    private var recvKey = ByteArray(0)
    private var sendCtr = 0L
    private var recvCtr = 0L
    private var transcript = ByteArray(0)
    var salt = ByteArray(0); private set
    var hostName = ""; private set
    var fingerprint = ""; private set

    fun handshake(name: String) {
        var nm = name.toByteArray()
        if (nm.size > 64) nm = name.take(16).toByteArray()
        val sk = Crypt.random(32)
        val hello = MAGIC + 1 + Crypt.publicKey(sk) + nm.size.toByte() + nm
        out.write(hello)
        out.flush()
        val r = ByteArray(86)
        inp.readFully(r)
        if (!r.copyOf(4).contentEquals(MAGIC) || r[4] != 1.toByte()) throw IOException("not tDesKit")
        val hn = ByteArray(r[85].toInt() and 255)
        inp.readFully(hn)
        val he = r.copyOfRange(5, 37)
        val hs = r.copyOfRange(37, 69)
        salt = r.copyOfRange(69, 85)
        hostName = String(hn)
        fingerprint = Crypt.fingerprint(hs)
        transcript = Crypt.sha256(hello, r, hn)
        val k = Crypt.hmac(Crypt.shared(sk, he) + Crypt.shared(sk, hs), "tdk1 keys".toByteArray(), transcript)
        sendKey = Crypt.hmac(k, "c2h".toByteArray())
        recvKey = Crypt.hmac(k, "h2c".toByteArray())
    }

    /** Bằng chứng biết mã tham gia + cờ 1 = chỉ xem. Mã không đi trên mạng. */
    fun auth(code: String) =
        send(M_AUTH, Crypt.hmac(Crypt.passKey(code.lowercase(), salt), "tdk1 auth".toByteArray(), transcript) + 1)

    @Synchronized
    fun send(type: Int, body: ByteArray) {
        val hdr = le32(body.size + 17)
        out.write(hdr + Crypt.seal(sendKey, nonce(sendCtr++), byteArrayOf(type.toByte()) + body, hdr))
        out.flush()
    }

    /** Tin kế tiếp, byte đầu là loại tin. */
    fun recv(): ByteArray {
        val hdr = ByteArray(4)
        inp.readFully(hdr)
        val n = (0..3).fold(0L) { a, i -> a or ((hdr[i].toLong() and 255) shl (8 * i)) }
        if (n < 17 || n > MAX_FRAME) throw IOException("frame")
        val b = ByteArray(n.toInt())
        inp.readFully(b)
        return Crypt.open(recvKey, nonce(recvCtr++), b, hdr)
    }

    companion object {
        private val MAGIC = "TDK1".toByteArray()
        private const val MAX_FRAME = 8 * 1024 * 1024
        const val PORT = 47590
        const val DISCOVERY = 47591
        const val M_AUTH = 1
        const val M_AUTH_RESULT = 2
        const val M_ACCEPT = 3
        const val M_VIDEO_START = 4
        const val M_VIDEO = 5
        const val M_PING = 9
        const val M_BYE = 11
        const val M_ERROR = 13

        private fun le32(v: Int) = ByteArray(4) { (v ushr (8 * it)).toByte() }
        private fun nonce(c: Long) = ByteArray(12) { if (it < 4) 0 else (c ushr (8 * (it - 4))).toByte() }
    }
}

/** Ghép luồng H.264 Annex B (cắt tùy ý khi truyền) thành từng khung hình trọn vẹn cho bộ giải mã. */
class FrameSplitter(private val frame: (buf: ByteArray, len: Int, key: Boolean) -> Unit) {
    private var buf = ByteArray(1 shl 20)
    private var len = 0
    private var scan = 0         // đã dò mã mở đầu tới đây
    private var hasPicture = false
    private var key = false

    fun feed(d: ByteArray, off: Int = 0) {
        val n = d.size - off
        if (len + n > buf.size) {
            if (len + n > LIMIT) throw EOFException("stream")
            buf = buf.copyOf(maxOf(buf.size * 2, len + n))
        }
        System.arraycopy(d, off, buf, len, n)
        len += n
        // cần đủ mã mở đầu + byte loại NAL + byte đầu của lát cắt
        while (scan + 5 <= len) {
            if (buf[scan + 2] > 1) { scan += 3; continue }
            if (buf[scan].toInt() != 0 || buf[scan + 1].toInt() != 0 || buf[scan + 2].toInt() != 1) { scan++; continue }
            val type = buf[scan + 3].toInt() and 31
            val slice = type == 1 || type == 5
            // khung mới: lát cắt có first_mb = 0 (bit đầu là 1), hoặc phần đầu (SPS, PPS, SEI, AUD) sau một khung đã có hình
            val starts = if (slice) buf[scan + 4] < 0 else type in 6..9
            if (starts && hasPicture) {
                val at = if (scan > 0 && buf[scan - 1].toInt() == 0) scan - 1 else scan
                frame(buf, at, key)
                System.arraycopy(buf, at, buf, 0, len - at)
                len -= at
                scan -= at
                hasPicture = false
                key = false
            }
            if (slice) hasPicture = true
            if (type == 5) key = true
            scan += 4
        }
    }

    private companion object { const val LIMIT = 16 * 1024 * 1024 }
}
