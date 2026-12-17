# Release mới.

Giao diện dễ dùng. Chức năng Set Home và Vô hiệu Home cũ

# ADB Wi-Fi Installer & Remote Controller

Ứng dụng Android hỗ trợ kết nối và cài đặt ứng dụng cho thiết bị Android khác thông qua **Gỡ lỗi Wi-Fi (Wireless Debugging)** mà không cần máy tính.

## Kết nối tivi

Điện thoại và tivi phải cùng mạng và được phép liên lạc với nhau. Trên Android 11 trở lên, bật **Gỡ lỗi không dây**, chọn ghép nối bằng mã và nhập IP, cổng ghép nối cùng mã 6 số vào ứng dụng. Sau khi ghép nối thành công, nhập IP và cổng kết nối hiển thị trên màn hình chính của Gỡ lỗi không dây rồi bấm **Kết nối ngay**. Cổng này có thể khác cổng ghép nối. Với ADB qua mạng kiểu cũ, dùng IP và cổng ADB của tivi (thường là 5555), rồi chấp nhận yêu cầu trên tivi.

## Build và phát hành

Workflow GitHub Actions build APK release đã ký và tạo bản phát hành khi đẩy lên `main` hoặc chạy thủ công. Cần cấu hình các GitHub Secrets: `KEYSTORE_BASE64` (keystore mã hóa Base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` và `KEY_PASSWORD`. Bản phát hành dùng số lượt chạy workflow làm `versionCode` và phần cuối của `versionName`.

## 📥 Tải ứng dụng (Download)
<!-- APK-START -->
### 📱 Phiên bản mới nhất: `v1.0.36`
- 👉 **[Tải trực tiếp AdbWifiInstaller-v1.0.36-release.apk](https://github.com/qcongnghe-ops/adbwifidubug/releases/download/v1.0.36/AdbWifiInstaller-v1.0.36-release.apk)**
- 📋 [Xem chi tiết bản phát hành](https://github.com/qcongnghe-ops/adbwifidubug/releases/tag/v1.0.36)
<!-- APK-END -->
