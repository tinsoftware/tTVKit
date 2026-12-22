# tTVKit

Màn hình chờ và màn hình chính mang thương hiệu riêng cho Android TV / Google TV (Android 6 trở lên).
Một APK, không cần tài khoản, không cần máy chủ, không quảng cáo.

- **Màn hình chờ:** logo, tên, khẩu hiệu, màu; nền chuyển màu hoặc ảnh / video; đồng hồ, ngày dương – âm lịch, thời tiết;
  thông báo theo khung giờ và ngày; mã QR Wi-Fi khách hoặc liên kết; 3 bố cục (có kiểu đổi chỗ liên tục cho TV OLED).
- **Tùy chỉnh bằng điện thoại / máy tính:** mở tTVKit trên TV, quét mã QR. Đang xem thử thì sửa gì TV đổi theo ngay.
- **Màn hình chính:** logo + lưới app chọn sẵn (thử nghiệm).
- **Nhiều TV:** xuất / nhập hồ sơ .zip, hoặc cho TV tự tải hồ sơ từ một địa chỉ https.

## Cài lên TV

Để `cai-dat.bat` và `tTVKit-*.apk` cùng thư mục, chạy `cai-dat.bat`, làm theo hướng dẫn. Trên máy khác:

```bash
adb connect <IP-TV>:5555
adb install -r tTVKit-0.1.0.apk
adb shell pm grant net.tinsoftware.ttvkit android.permission.WRITE_SECURE_SETTINGS
```

Quyền ở dòng cuối để app đặt được màn hình chờ, vì Google TV đã ẩn màn hình chờ của bên thứ ba trong Cài đặt. App ghi lại
màn hình chờ cũ và có nút khôi phục. **Bấm khôi phục trước khi gỡ app.** Lúc nào màn hình chờ hiện (sau bao nhiêu phút) vẫn chỉnh trong Cài đặt TV.

## Bảo mật

- Trang tùy chỉnh chỉ chạy khi tTVKit đang mở trên TV (không chạy ngầm), chỉ nhận máy cùng mạng, cần mã PIN hiện trên TV;
  sai 5 lần thì đổi mã. Kết nối là http trong mạng nội bộ – không chỉnh qua Wi-Fi công cộng.
- Hồ sơ .zip chứa cả mật khẩu Wi-Fi khách: đừng đặt ở địa chỉ công khai nếu không muốn lộ.
- Dữ liệu gửi ra ngoài: tọa độ (làm tròn 2 số lẻ) tới api.met.no nếu bật thời tiết; địa chỉ đồng bộ nếu bạn đặt. Ngoài ra không có gì.

## Phát triển

- Kotlin, View thường, không AndroidX; thư viện duy nhất là ZXing core (Apache 2.0). Biểu tượng Lucide (ISC), phông Chakra Petch + Exo 2 (OFL).
- `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` (JDK 17+, Android SDK 35).
- Ký bản chính thức: đặt `TTVKIT_KEYSTORE`, `TTVKIT_KEYSTORE_PASS`, `TTVKIT_KEY_ALIAS`, `TTVKIT_KEY_PASS`. Không đặt thì ký bằng khóa thử –
  bản ký khác khóa không cài đè lên nhau được. Không commit khóa.
- `Config.kt` cấu hình (mọi giá trị vào đều được chỉnh về hợp lệ) · `Store.kt` tệp + hồ sơ · `SaverView.kt`, `BackgroundView.kt` hình ảnh ·
  `Screens.kt` dịch vụ màn hình chờ, các màn hình · `WebServer.kt` + `assets/web.html` trang tùy chỉnh · `Net.kt` thời tiết, đồng bộ · `Lunar.kt` âm lịch.
- Thử màn hình chờ ngay: `adb shell am start -n com.android.systemui/.Somnambulator`.

## Chưa có

Khóa kiosk (cần Device Owner, phải thử trên máy thật) · trang quản trị từ xa · logo chính thức (đang dùng hình tạm) · đổi logo khởi động (tùy hãng, không làm chung được).
