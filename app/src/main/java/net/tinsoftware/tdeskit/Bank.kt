package net.tinsoftware.tdeskit

import java.text.Normalizer
import java.util.Locale

/** Mã VietQR (chuẩn EMVCo của NAPAS) – app ngân hàng nào ở Việt Nam cũng quét được. Bản Pascal: TvBankCode trong tdk_tvwidget.pas. */
object Bank {
    val ALL = listOf(
        "970436" to "Vietcombank", "970415" to "VietinBank", "970418" to "BIDV", "970405" to "Agribank", "970407" to "Techcombank", "970422" to "MB Bank",
        "970416" to "ACB", "970432" to "VPBank", "970423" to "TPBank", "970403" to "Sacombank", "970437" to "HDBank", "970441" to "VIB", "970443" to "SHB",
        "970431" to "Eximbank", "970426" to "MSB", "970440" to "SeABank", "970448" to "OCB", "970449" to "LPBank", "970428" to "Nam A Bank", "970409" to "Bac A Bank",
        "970412" to "PVcomBank", "970429" to "SCB", "970427" to "VietABank", "970425" to "ABBANK", "970452" to "KienlongBank", "970419" to "NCB", "970454" to "BVBank",
        "970438" to "BaoViet Bank", "970400" to "Saigonbank", "970433" to "Vietbank", "970424" to "Shinhan Bank", "970430" to "PGBank", "546034" to "Cake", "963388" to "Timo",
    )

    private fun f(id: String, v: String) = id + String.format(Locale.US, "%02d", v.length) + v

    /** Nội dung chuyển khoản chỉ nhận chữ không dấu và số. */
    fun plain(s: String) = Normalizer.normalize(s.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9') it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ")

    fun code(bin: String, acc: String, sum: String, note: String): String? {
        if (bin.isEmpty() || acc.isEmpty()) return null
        val n = plain(note).take(50).trim()
        val s = "000201" + f("01", if (sum.isEmpty()) "11" else "12") +
            f("38", f("00", "A000000727") + f("01", f("00", bin) + f("01", acc)) + f("02", "QRIBFTTA")) +
            f("53", "704") + (if (sum.isEmpty()) "" else f("54", sum)) + f("58", "VN") + (if (n.isEmpty()) "" else f("62", f("08", n))) + "6304"
        var crc = 0xFFFF
        for (ch in s) {
            crc = crc xor (ch.code shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return s + String.format(Locale.US, "%04X", crc)
    }
}
