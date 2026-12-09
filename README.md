# LocalTTS (TTS Tiếng Việt Offline)

Ứng dụng và dịch vụ hệ thống chuyển văn bản thành giọng nói (Text-to-Speech) tiếng Việt chạy hoàn toàn ngoại tuyến trên Android, xây dựng bằng **Kotlin**, **Jetpack Compose (Material 3)** và **sherpa-onnx** (hỗ trợ mô hình VITS / Piper).

## Tính năng nổi bật
- **Chuyển đổi & tải model linh hoạt**: Hỗ trợ danh sách model gợi ý, dán link trực tiếp từ `huggingface.co` hoặc `github.com`, hoặc nhập thư mục/file nén (`.tar.bz2`, `.tar.gz`, `.tar.xz`, `.zip`) từ bộ nhớ máy qua SAF. Tự động chuyển đổi model Piper thô (`*.onnx` + `*.onnx.json`) sang chuẩn `sherpa-onnx` ngay trên thiết bị.
- **Đa gói model & Speaker ID**: Quản lý nhiều gói giọng nói với Room, chuyển đổi nhanh giữa các model và chọn `Speaker ID` trong các model đa giọng.
- **Phát nền & Media Notification**: Phát giọng nói ổn định ở chế độ nền qua `ForegroundService` (`mediaPlayback`) với điều khiển Câu trước / Tạm dừng / Tiếp tục / Câu sau / Dừng trên thông báo và màn hình khóa.
- **Xuất & chia sẻ file WAV**: Kết xuất văn bản ra file `.wav` 16-bit PCM để chia sẻ qua `FileProvider` hoặc lưu trực tiếp vào máy.
- **Nhận văn bản từ ứng dụng khác**: Hỗ trợ menu Chia sẻ (`ACTION_SEND`) và menu bôi đen văn bản (`ACTION_PROCESS_TEXT`).
- **Tích hợp Android TextToSpeechService**: Cung cấp `LocalTtsService` để các ứng dụng khác hoặc Trợ năng hệ thống sử dụng làm bộ đọc mặc định.

## Build APK trên GitHub Actions
Workflow `.github/workflows/build-apk.yml` được cấu hình sẵn cho `github.com`:
1. Đẩy mã nguồn lên nhánh `main` hoặc `master` (hoặc chạy thủ công qua tab **Actions → Build APK → Run workflow**).
2. CI tự động thiết lập Java 21, Gradle Wrapper (`9.3.1`), giải mã `debug.keystore`, tải & cache `sherpa-onnx-1.12.14.aar`, rồi build cả bản **Debug APK** và **Release APK** (đã bật R8 thu gọn mã & tài nguyên).
3. Tải tệp APK thành phẩm tại mục **Artifacts** (`LocalTTS-debug-apk` hoặc `LocalTTS-release-apk`).
