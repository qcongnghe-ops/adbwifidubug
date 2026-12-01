# ADB Wi-Fi Installer & Remote Controller

Ứng dụng Android hỗ trợ kết nối và cài đặt ứng dụng cho thiết bị Android khác thông qua **Gỡ lỗi Wi-Fi (Wireless Debugging)** mà không cần máy tính.

## Hướng dẫn cấu hình xuất Release APK có chữ ký số trên GitHub Actions

1. Tạo file Keystore trên máy tính bằng lệnh:
   `keytool -genkey -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias mykey`
2. Chuyển file `release.jks` sang chuỗi Base64:
   - Linux/macOS: `base64 -w 0 release.jks`
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks"))`
3. Vào Repository trên GitHub -> **Settings** -> **Secrets and variables** -> **Actions** -> **New repository secret** và thêm 4 biến sau:
   - `KEYSTORE_BASE64`: Chuỗi Base64 vừa tạo ở bước 2.
   - `KEYSTORE_PASSWORD`: Mật khẩu của file keystore.
   - `KEY_ALIAS`: Tên alias (ví dụ: `mykey`).
   - `KEY_PASSWORD`: Mật khẩu của key alias.
4. Push code lên nhánh `main` hoặc `master`, vào tab **Actions** để tải về tệp `AdbWifiInstaller-release-signed`.
