# ADB Wi-Fi Installer & Remote Controller

Ứng dụng Android hỗ trợ kết nối và cài đặt ứng dụng cho thiết bị Android khác thông qua **Gỡ lỗi Wi-Fi (Wireless Debugging)** mà không cần máy tính.

## Build và phát hành

Workflow GitHub Actions build APK release đã ký và tạo bản phát hành khi đẩy lên `main` hoặc chạy thủ công. Cần cấu hình các GitHub Secrets: `KEYSTORE_BASE64` (keystore mã hóa Base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` và `KEY_PASSWORD`. Bản phát hành dùng số lượt chạy workflow làm `versionCode` và phần cuối của `versionName`.

