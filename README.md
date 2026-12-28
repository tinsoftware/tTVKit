# tDesKit cho Android TV

App tDesKit trên Android TV / Google TV (Android 6 trở lên), đi cùng [tDesKit](https://github.com/tinsoftware/tDesKit) trên máy tính.
Một APK, không cần tài khoản, không cần máy chủ, không quảng cáo.

- **tTVKit** – màn hình mang thương hiệu riêng. Đã soạn thì mở app là hiện ngay; bấm OK / Back để ra bảng chọn.
- **tShare** – xem trình chiếu từ máy tính: PC bấm *Chiếu lên TV*, hoặc trên TV chọn máy rồi nhập mã tham gia 6 số. Chỉ hình, chưa có tiếng.
- **Hát karaoke** – mở Phòng hát của [tKaraokeList](https://tkaraokelist.tinsoftware.net): TV hiện mã QR, mọi người quét bằng điện thoại để chọn bài, bài hát trên TV. Cần Internet và Android System WebView.
- **PC điều khiển:** soạn và gửi màn hình tTVKit, chiếu / thôi chiếu. Nhập PIN một lần cho mỗi TV; cần app đang mở trên TV.

## tTVKit

- **Màn hình chờ:** logo (đổi cỡ, bo góc, làm mờ, nền trắng phía sau), tên, khẩu hiệu (cỡ, phông, màu chung hoặc riêng), màu; nền chuyển màu hoặc ảnh / video; đồng hồ, ngày dương – âm lịch, thời tiết;
  thông báo theo khung giờ và ngày; mã QR Wi-Fi khách hoặc liên kết; 4 bố cục (có bảng tin ba cột, và kiểu đổi chỗ liên tục cho TV OLED).
- **Widget** (tự xếp, hoặc kéo thả đặt chỗ và đổi cỡ trên tDesKit PC): video lặp lại (tệp hoặc YouTube), lời chào khách, lịch tháng, lịch tuần, lịch vạn niên, đếm ngược, ngày lễ và ngày riêng sắp tới, trích dẫn, giờ thế giới, QR kết nối Wi-Fi, sinh nhật nhân viên, lịch phòng họp, QR chuyển khoản (VietQR), tỷ giá và giá vàng, đếm giờ, bảng tỉ số, QR gửi lời chúc, số đang gọi; thông báo dạng chữ chạy.
- **Thực đơn, bảng giá:** gõ hoặc dán từ Excel, tự chia cột và lật trang; báo *Hết* món nào thì TV đổi ngay.
- **Lịch phát:** đúng giờ, đúng ngày thì tự đổi sang thực đơn, video, bố cục hay mẫu dịp lễ khác rồi tự về; có thể cho tự đổi mẫu theo Tết, Giáng sinh… Cấu hình gốc không bị sửa.
- **Bố cục mẫu:** tối giản, lễ tân, phòng họp, văn phòng, cửa hàng, gia đình, khách sạn, quán cà phê, lớp học, giờ thế giới, lịch vạn niên, di chuyển. Đang xem màn hình thì bấm **trái / phải** trên remote để chuyển; vòng chuyển có *Bản của bạn* để quay về màn hình đã soạn.
- **Kiểu dáng:** 6 bộ phông, 10 bộ màu, 9 họa tiết nền; đồng hồ số, kim, đèn LED, thẻ lật.
- **Mẫu dịp lễ:** sinh nhật, năm mới, Tết, Trung thu, Giáng sinh, phụ nữ 8/3 – 20/10, nhà giáo 20/11, khai trương, đám cưới, đón khách, khuyến mãi. Mỗi mẫu có lời chúc cỡ lớn, màu, họa tiết, hiệu ứng
  (pháo hoa, cánh hoa, bong bóng, pháo giấy, trái tim, tuyết); năm mới, Tết và Giáng sinh có đếm ngược. Chọn trên TV hoặc trang tùy chỉnh; bỏ mẫu là về đúng màn hình trước đó.
- **Nhạc nền:** các bài MP3, M4A, OGG, FLAC, WAV gửi lên TV, phát lần lượt rồi lặp lại, chỉnh được âm lượng.
- **Video khổ lớn:** video chiếm cả màn hình và lặp lại, tên và giờ thu nhỏ ở đáy, mở hoặc tắt tiếng. Dùng tệp video trên TV, hoặc dán liên kết YouTube
  (trình phát nhúng của YouTube: cần Internet, có thể có quảng cáo, không phát được video bị chặn nhúng; tùy dòng TV).
- **Hiện tTVKit khi mở TV** (tắt sẵn, bật trong bảng chọn trên TV): TV khởi động hoặc ngủ rồi bật lại thì tTVKit tự hiện, kể cả TV không cho đổi màn hình chính.
  Cần quyền *Hiện trên ứng dụng khác* (`cai-dat.bat` cấp sẵn); một số hãng còn có mục tự khởi chạy riêng phải bật. Bấm vào mục này trong bảng chọn để xem đang vướng ở đâu (thiếu quyền, TV chưa báo bật, bị chặn) và *Thử ngay*. Phần chạy nền chỉ chờ TV bật, không mở cổng mạng.
- **Sự kiện** (chiếu kín màn hình, điều khiển từ PC, điện thoại hoặc remote):
  *vòng quay may mắn* (tên người, phần thưởng hoặc quay số; đông hơn 40 tên thì cuộn tên; bấm OK để quay, bỏ người đã trúng, giữ danh sách trúng) ·
  *khách gửi* lời chúc và ảnh bằng mã QR, duyệt rồi mới hiện, cũng dùng để khách tự ghi tên vào vòng quay ·
  *gọi số thứ tự* có chuông và giọng đọc của TV (TV không có giọng tiếng Việt thì chỉ có chuông) · *đếm ngược, bấm giờ* · *bảng tỉ số*.
  Mở được ngay trên TV: bảng chọn › **Sự kiện**; phím remote cho gọi số, đếm giờ, tỉ số, duyệt lời chúc có dòng nhắc ở mép dưới. Giữ OK để đặt lại từ đầu (có hỏi lại).
- **Bật, tắt TV** (`Power.kt`): từ điện thoại (trong nhà, từ xa), tắt sau một lúc, hoặc lịch theo thứ. Giờ hẹn giao cho `AlarmManager` nên app không cần đang mở. Tắt cần quyền *quản trị thiết bị*;
  bật dùng khóa sáng màn hình, TV không nghe thì mở `WakeActivity`. Lần bật gần nhất ghi lại có sáng thật không.
- **Gia đình** (tắt sẵn; bật trong bảng chọn, trang trên điện thoại hoặc tDesKit trên PC, cùng mạng):
  *nhắn lên TV* – câu có sẵn, chữ hoặc ảnh chiếu kín màn hình, đè lên app đang xem; báo lại *đã hiện / đã đọc*; xong thì xem tiếp, dừng phim hoặc tắt màn hình ·
  *giờ xem TV* – hạn mức ngày thường / cuối tuần, giờ ngủ, nhắc nghỉ mắt, báo trước 10 và 2 phút, màn khóa mở bằng mã 4 số của bố mẹ, con xin thêm giờ hoặc nhận việc nhà để bố mẹ duyệt, app không tính giờ, hỏi mã khi vào Cài đặt TV. Chưa đặt mã thì chỉ nhắc, không khóa.
  Cần quyền *Hiện trên ứng dụng khác*; nên có *Truy cập dữ liệu sử dụng* (biết app đang mở) và *quản trị thiết bị* (chỉ để tắt màn hình; có quyền này thì TV không cho gỡ app, tắt Gia đình để trả lại). Không chặn được khôi phục cài đặt gốc, và chuyển HDMI thì tùy TV.
  *Dùng từ xa qua 4G* (tắt sẵn): ghép điện thoại bằng mã QR dùng một lần, rồi nhắn, khóa, cho xem thêm và *tùy chỉnh TV* từ bất cứ đâu ở `tdeskit.tinsoftware.net/tv` (đã đặt mã của bố mẹ thì phải nhập mã); bật được thông báo khi con xin thêm giờ.
- **Mở nhanh app:** đang xem màn hình thì bấm **mũi tên xuống** để hiện các app cài trên TV (YouTube, Apple TV…).
- **Tùy chỉnh bằng điện thoại / máy tính:** mở tDesKit trên TV, quét mã QR. Đang xem thử thì sửa gì TV đổi theo ngay.
- **Màn hình chính:** logo + lưới app chọn sẵn (thử nghiệm).
- **Nhiều TV:** xuất / nhập hồ sơ .zip, hoặc cho TV tự tải hồ sơ từ một địa chỉ https.

## Cài lên TV

Để `cai-dat.bat` và `tDesKit-TV-*.apk` cùng thư mục, chạy `cai-dat.bat`, làm theo hướng dẫn. Trên máy khác:

```bash
adb connect <IP-TV>:5555
adb install -r tDesKit-TV-0.8.0.apk
adb shell pm grant net.tinsoftware.tdeskit android.permission.WRITE_SECURE_SETTINGS
```

Quyền ở dòng cuối để app đặt được màn hình chờ, vì Google TV đã ẩn màn hình chờ của bên thứ ba trong Cài đặt. App ghi lại
màn hình chờ cũ và có nút khôi phục. **Bấm khôi phục trước khi gỡ app.** Lúc nào màn hình chờ hiện (sau bao nhiêu phút) vẫn chỉnh trong Cài đặt TV.

## Cập nhật

1. **Tự động:** khi app đang mở (hoặc chạy nền vì *Gia đình*, *Tự mở cùng TV* đang bật), 4 giờ TV hỏi bản mới một lần và tải về; chưa có mạng thì 5 phút
   sau thử lại. TV Android 12+ đủ hai quyền *cài ứng dụng* và *hiện trên app khác* thì tự cài rồi tự mở lại, không cần bấm gì – thiếu quyền thì nút trong
   bảng chọn báo và mở đúng trang. TV Android 11 trở xuống luôn phải hỏi: mở app thì hiện bảng *Đã tải về bản …*, bấm *Cài ngay*. Tắt được trong bảng chọn.
2. **Từ PC:** tDesKit › tTVKit › *Cập nhật app TV*. PC tải bản mới nhất (hoặc bạn chọn tệp APK) rồi gửi sang TV đã ghép – TV không cần Internet.
3. **Bấm trên TV:** *Kiểm tra cập nhật*.

Tệp tải về phải khớp SHA-256 và ký cùng khóa với bản đang chạy. `cai-dat.bat` cấp sẵn hai quyền cho việc này: cài ứng dụng (chỉ dùng
cho chính app) và hiện trên app khác (Android đòi quyền này mới cho app tự mở lại). Bản thử không cập nhật được lên bản chính thức vì khác khóa: phải gỡ rồi cài lại.

## Bảo mật

- Trang tùy chỉnh và lệnh từ PC chỉ chạy khi app đang mở trên TV (bật **Gia đình** thì chạy nền để nhận tin và lệnh), chỉ nhận máy cùng mạng, cần mã PIN hiện trên TV;
  sai 5 lần thì đổi mã. Nhập đúng thì máy đó được cấp khóa ghép, lần sau không cần PIN; hủy bằng *Quên máy tính, điện thoại đã ghép*. Kết nối là http trong mạng nội bộ – không chỉnh qua Wi-Fi công cộng.
- Giờ xem TV có mã 4 số riêng của bố mẹ: lưu dạng băm có muối, sai 5 lần thì khóa 5 phút, đổi mã thì thiết bị khác phải nhập lại. Quên mã: tDesKit trên PC xóa qua ADB (TV phải đang bật Gỡ lỗi). Tin nhắn, ảnh, số phút đã xem chỉ nằm trên TV.
- Dùng từ xa: TV tự nối ra máy chủ chuyển tiếp của tinsoftware, không mở cổng nào. Nội dung mã hóa đầu cuối bằng AES-256-GCM, mỗi điện thoại một khóa riêng; khóa trong mã QR nằm sau dấu `#` nên không gửi lên máy chủ, dùng một lần trong 10 phút.
  Từ xa chỉ tới được phần Gia đình, không tới phần tùy chỉnh; giờ xem vẫn đòi mã của bố mẹ. Bỏ từng máy được trên TV.
- Trang cho khách (`/g`) không cần PIN nhưng chỉ mở khi bạn bật *Nhận lời chúc* và đúng mã trong QR (đổi mã được). Khách chỉ gửi được chữ (tối đa 200) và ảnh, có giới hạn số lần; ảnh được vẽ lại trên TV nên không giữ vị trí chụp. Lời chúc chờ duyệt trước khi hiện, trừ khi bạn cho hiện ngay. Danh sách trúng, lời chúc, ảnh nằm trên TV, không theo hồ sơ xuất ra.
- Trình chiếu: hình đi trong kênh mã hóa đầu cuối của tDesKit (X25519, ChaCha20-Poly1305), TV chỉ xem. Mã tham gia PC gửi sang được mã hóa
  bằng khóa của TV, và TV kiểm mã xác minh của PC trước khi xem.
- Hồ sơ .zip chứa cả mật khẩu Wi-Fi khách: đừng đặt ở địa chỉ công khai nếu không muốn lộ.
- Dữ liệu gửi ra ngoài: tọa độ (làm tròn 2 số lẻ) tới api.met.no nếu bật thời tiết; cdn.jsdelivr.net (dự phòng: currency-api.pages.dev) nếu bật widget tỷ giá; địa chỉ đồng bộ nếu bạn đặt; github.com để hỏi bản mới (tắt được); youtube.com nếu bạn chọn phát video YouTube; tdeskit.tinsoftware.net nếu bật dùng từ xa (gói đã mã hóa, không lưu); dịch vụ thông báo của trình duyệt (Google, Apple, Mozilla, Microsoft) nếu điện thoại bật thông báo (nội dung đã mã hóa). Ngoài ra không có gì.

## Phát triển

- Kotlin, View thường, không AndroidX; thư viện: ZXing core (Apache 2.0), BouncyCastle (MIT). Biểu tượng Lucide (ISC), phông Chakra Petch, Exo 2 và bộ `TDK-*` (cắt gọn, đổi tên từ Be Vietnam Pro, Playfair Display, Quicksand, Dancing Script, Anton) – đều OFL, giấy phép trong `assets/fonts`.
- `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` (JDK 17+, Android SDK 35).
- Khóa ký chính thức: chạy `scripts/tao-khoa.bat` trên Windows (chỉ dùng công cụ có sẵn), giữ kỹ thư mục khóa, đưa 2 secret lên GitHub theo hướng dẫn trong đó.
  Build tại chỗ thì đặt `TTVKIT_KEYSTORE`, `TTVKIT_KEYSTORE_PASS`, `TTVKIT_KEY_ALIAS`, `TTVKIT_KEY_PASS`; không đặt thì ký bằng khóa thử – bản ký khác khóa không cài đè lên nhau được. Không commit khóa.
- Phát hành: tăng số phiên bản trong `app/build.gradle.kts`, rồi trên GitHub vào Actions › build › Run workflow › tích Phát hành (hoặc đẩy thẻ `v1.2.3`) – `.github/workflows/build.yml` ký, tạo Release và `tDesKit-TV-update.json` (cần secret `TTVKIT_KEYSTORE_B64`, `TTVKIT_KEYSTORE_PASS`). Sau đó chạy workflow **tv-app** ở kho `tinsoftware/tDesKit` để chép bản này sang `tDesKit-releases` (Release thẻ `tv`): từ 0.6.1, TV và PC tải bản mới ở đó. Release ở kho này vẫn cần cho TV còn dùng 0.6.0 trở về trước. Mất khóa là không cập nhật được cho TV đã cài nữa.
- `Karaoke.kt` mở `https://tkaraokelist.tinsoftware.net/?k=phong-tv&tv=1` trong WebView; trang tự lo phòng hát, phím mũi tên và nút Back (`window.tvBack()`, mã ở kho `tVietCalendar`, `src/app/tvnav.ts`). Thử với máy chủ khác: build với `TTVKIT_KARAOKE_URL` (được phép là http).
- Thử cập nhật: build với `TTVKIT_VERSION` và `TTVKIT_UPDATE_URL` (được phép là http) trỏ về máy chủ thử.
- `Config.kt` cấu hình (mọi giá trị vào đều được chỉnh về hợp lệ) · `Store.kt` tệp + hồ sơ · `SaverView.kt`, `BackgroundView.kt` hình ảnh ·
  `Occasion.kt` mẫu dịp lễ, `EffectView.kt` hiệu ứng, `Music.kt` nhạc nền, `YoutubeView.kt` trình phát YouTube ·
  `Screens.kt` dịch vụ màn hình chờ, các màn hình · `WebServer.kt` + `assets/web.html` trang tùy chỉnh · `Net.kt` thời tiết, tỷ giá, đồng bộ · `Schedule.kt` lịch phát · `Bank.kt` mã ngân hàng ·
  `Live.kt` trạng thái sự kiện (lưu `files/live`, API `/api/live`), `LiveView.kt` màn hình sự kiện, `Sounds.kt` âm thanh tổng hợp + giọng đọc, `assets/guest.html` trang cho khách · `FamilyRules.kt` luật giờ xem (không phụ thuộc Android, có kiểm thử), `Family.kt` trạng thái + tin nhắn (`files/family`, API `/api/family`), `FamilyService.kt` chạy nền, đếm giờ, hiện đè, `FamilyViews.kt` màn khóa, tin nhắn, cài đặt · `Remote.kt` Gia đình từ xa: WebSocket, kênh mã hóa (khớp `web/public/tv/crypt.js` kho tDesKit), thông báo Web Push; thử với `wrangler dev`: build với `TTVKIT_RELAY_URL` (được phép là http) · `Lunar.kt` âm lịch · `Widgets.kt` widget + bố cục mẫu
  (khớp `tdk_tvwidget.pas`; đổi thì chạy `TV_GOLDEN=write gradle testDebugUnitTest` rồi chép `tv-widgets.txt` sang `tests/` của tDesKit) ·
  `Wire.kt` kênh mã hóa tDK1 (khớp `tdk_proto.pas` của tDesKit – đổi một bên thì đổi cả hai), ghép khung H.264 · `Updater.kt` cập nhật app · `Share.kt` nhận hình, giải mã, tìm PC, nhập mã.
- Thử với PC thật: `tDesKit-cli --host --present 246810` rồi `TDK_TEST=246810 gradle testDebugUnitTest`.
- Thử màn hình chờ ngay: `adb shell am start -n com.android.systemui/.Somnambulator`.

## Chưa có

Âm thanh khi trình chiếu · PC bấm phím / mở app trên TV · Khóa kiosk (cần Device Owner, phải thử trên máy thật) · đổi logo khởi động (tùy hãng, không làm chung được).
