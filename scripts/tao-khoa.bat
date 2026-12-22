@echo off
chcp 65001 >nul
title tDesKit TV - Tạo khóa ký
rem Tạo khóa ký chính thức cho app tDesKit trên Android TV. Chỉ dùng công cụ có sẵn của Windows 10 / 11, không gửi khóa đi đâu.
rem Phần PowerShell nằm ngay dưới dòng "#PS#" của tệp này.
set "TDK_SELF=%~f0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$t=[IO.File]::ReadAllText($env:TDK_SELF,[Text.Encoding]::UTF8); $m='#PS'+'#'; Invoke-Expression $t.Substring($t.LastIndexOf($m)+4)"
set "RC=%errorlevel%"
if not defined TDK_KEY_TEST pause
exit /b %RC%
#PS#
$ErrorActionPreference = 'Stop'
$test = [bool]$env:TDK_KEY_TEST          # máy build thử: không hỏi, không mở trình duyệt
$dir = if ($test) { $env:TDK_KEY_TEST } else { Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'tDesKit-khoa-ky' }
$pfx = Join-Path $dir 'tdeskit-tv.p12'
$txt = Join-Path $dir 'MAT-KHAU-KHOA.txt'
$page = 'https://github.com/tinsoftware/tTVKit/settings/secrets/actions/new'

function Send-Secret($n, $name, $value) {
  Write-Host ''
  Write-Host " Secret $n/2: $name" -ForegroundColor Yellow
  Read-Host '   Bấm Enter để chép TÊN, rồi dán vào ô Name' | Out-Null
  Set-Clipboard -Value $name
  Read-Host '   Dán xong, bấm Enter để chép GIÁ TRỊ, rồi dán vào ô Secret' | Out-Null
  Set-Clipboard -Value $value
  Read-Host '   Dán xong, bấm Add secret trên trang, rồi bấm Enter' | Out-Null
}

try {
  Write-Host ''
  Write-Host ' tDesKit TV - Tạo khóa ký chính thức'
  Write-Host ' -----------------------------------'
  if ((Test-Path $pfx) -or (Test-Path $txt)) {
    # không bao giờ ghi đè: mất khóa cũ là không cập nhật được cho TV đã cài
    Write-Host " Đã có khóa trong $dir - dùng lại khóa này, không tạo mới."
    if (-not ((Test-Path $pfx) -and (Test-Path $txt))) { throw "Thư mục khóa thiếu tệp. Tìm lại bản sao lưu, đừng tạo khóa mới nếu đã phát hành." }
    $pass = ((Get-Content $txt -Encoding UTF8) | Where-Object { $_ -like 'Mật khẩu: *' } | Select-Object -First 1).Substring(10)
  } else {
    New-Item -ItemType Directory -Force $dir | Out-Null
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $b = New-Object byte[] 24
    $rng.GetBytes($b)
    $pass = [Convert]::ToBase64String($b).Replace('+', 'x').Replace('/', 'y')
    Write-Host ' Đang tạo khóa RSA 4096 bit...'
    $rsa = New-Object Security.Cryptography.RSACng 4096
    $req = New-Object Security.Cryptography.X509Certificates.CertificateRequest 'CN=tDesKit for Android TV, O=tinsoftware', $rsa, ([Security.Cryptography.HashAlgorithmName]::SHA256), ([Security.Cryptography.RSASignaturePadding]::Pkcs1)
    $now = [DateTimeOffset]::UtcNow
    $cert = $req.CreateSelfSigned($now.AddDays(-1), $now.AddYears(40))
    $data = $cert.Export([Security.Cryptography.X509Certificates.X509ContentType]::Pfx, $pass)
    # ghi mật khẩu trước: không để có tệp khóa mà thiếu mật khẩu
    [IO.File]::WriteAllText($txt, "Khóa ký app tDesKit trên Android TV - GIỮ KỸ, KHÔNG GỬI CHO AI`r`nMật khẩu: $pass`r`nTệp khóa: tdeskit-tv.p12`r`nSHA-256: $($cert.GetCertHashString('SHA256'))`r`nMất khóa hoặc mật khẩu: không cập nhật được nữa cho các TV đã cài.`r`n", (New-Object Text.UTF8Encoding $true))
    [IO.File]::WriteAllBytes($pfx, $data)
  }
  $chk = New-Object Security.Cryptography.X509Certificates.X509Certificate2 $pfx, $pass
  if (-not $chk.HasPrivateKey) { throw 'Tệp khóa không mở được.' }
  Write-Host " Khóa: $pfx" -ForegroundColor Green
  Write-Host " SHA-256: $($chk.GetCertHashString('SHA256'))"
  if ($test) { exit 0 }

  Write-Host ''
  Write-Host ' QUAN TRỌNG: chép cả thư mục này ra USB hoặc nơi lưu riêng, ít nhất hai chỗ.' -ForegroundColor Yellow
  Invoke-Item $dir
  Write-Host ''
  $a = Read-Host ' Đưa khóa vào GitHub để tự ký khi phát hành? Cần đăng nhập tài khoản quản lý kho tTVKit (C/K)'
  if ($a -match '^[cCyY]') {
    Start-Process $page
    Send-Secret 1 'TTVKIT_KEYSTORE_B64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($pfx)))
    Start-Process $page
    Send-Secret 2 'TTVKIT_KEYSTORE_PASS' $pass
    Set-Clipboard -Value ' '
    Write-Host ''
    Write-Host ' Xong. Báo cho Claude biết để kiểm tra và phát hành.' -ForegroundColor Green
    Write-Host ' Nếu bật Lịch sử bảng tạm (Windows + V), hãy bấm Xóa tất cả ở đó.'
  }
  exit 0
} catch {
  Write-Host ''
  Write-Host " Lỗi: $($_.Exception.Message)" -ForegroundColor Red
  exit 1
}
