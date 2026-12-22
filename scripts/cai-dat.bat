@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"
title tDesKit - Cài lên TV
echo.
echo  tDesKit - Cài lên Android TV / Google TV
echo  ---------------------------------------
echo  Trên TV: Cài đặt - Hệ thống - Giới thiệu - bấm OK 7 lần vào "Phiên bản hệ điều hành",
echo  rồi vào Tùy chọn nhà phát triển, bật "Gỡ lỗi USB" / "Gỡ lỗi qua mạng không dây".
echo.

set "APK="
for %%f in (tDesKit-TV*.apk) do set "APK=%%f"
if not defined APK (echo  Không thấy tệp tDesKit-TV*.apk cạnh tệp này.& goto :end)

set "ADB=adb"
where adb >nul 2>nul
if not errorlevel 1 goto :haveadb
set "ADB=platform-tools\adb.exe"
if exist "%ADB%" goto :haveadb
echo  Tải công cụ ADB chính thức của Google...
curl -fL -o platform-tools.zip https://dl.google.com/android/repository/platform-tools-latest-windows.zip || goto :fail
tar -xf platform-tools.zip || goto :fail
del platform-tools.zip
:haveadb

set "TV="
set /p "TV= Địa chỉ IP của TV (thêm :cổng nếu TV ghi khác 5555): "
if not defined TV goto :end
echo %TV%| find ":" >nul || set "TV=%TV%:5555"
echo.
set "PAIR="
set /p "PAIR= TV hiện mã ghép nối? Nhập IP:cổng ghép nối, không có thì bấm Enter: "
if defined PAIR ("%ADB%" pair %PAIR% || goto :fail)

"%ADB%" connect %TV%
echo  Nếu TV hỏi, chọn "Luôn cho phép" rồi bấm phím bất kỳ ở đây.
pause >nul
"%ADB%" -s %TV% shell pm list packages net.tinsoftware.ttvkit | find "ttvkit" >nul && echo  Lưu ý: TV còn bản thử cũ tên tTVKit. Bản mới thay cho bản đó - gửi lại màn hình từ PC rồi gỡ bản cũ trên TV.
"%ADB%" -s %TV% install -r "%APK%" || goto :fail
"%ADB%" -s %TV% shell pm grant net.tinsoftware.tdeskit android.permission.WRITE_SECURE_SETTINGS || goto :fail
rem Cho app tự cập nhật không phải hỏi, và tự mở lại sau khi cập nhật (TV đời cũ có thể không có quyền này - bỏ qua)
"%ADB%" -s %TV% shell appops set net.tinsoftware.tdeskit REQUEST_INSTALL_PACKAGES allow
"%ADB%" -s %TV% shell appops set net.tinsoftware.tdeskit SYSTEM_ALERT_WINDOW allow
"%ADB%" -s %TV% shell am start -n net.tinsoftware.tdeskit/.MainActivity || goto :fail
echo.
echo  Xong. Trên TV, chọn "Đặt làm màn hình chờ", rồi mở tDesKit trên máy tính hoặc quét mã QR để tùy chỉnh.
echo  Nên tắt lại Gỡ lỗi trên TV khi đã cài xong.
goto :end

:fail
echo.
echo  Chưa cài được. Xem dòng báo lỗi ở trên, kiểm tra IP và phần Gỡ lỗi trên TV rồi chạy lại.
:end
echo.
pause
