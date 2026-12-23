package net.tinsoftware.tdeskit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * tDesKit trên PC cài app qua ADB xong thì lấy khóa ghép ở đây, khỏi nhập PIN. Manifest đòi quyền DUMP ở bên gửi: chỉ lệnh adb shell
 * (người dùng đã bấm cho phép gỡ lỗi trên TV) và hệ thống có quyền này, app khác trên TV không gọi được.
 */
class PairReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (isOrderedBroadcast) setResult(1, "tdk:" + WebServer.pair(ctx.applicationContext), null)
    }
}
