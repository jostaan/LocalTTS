# LocalTTS (TTS Tiếng Việt Offline)

Ứng dụng và dịch vụ hệ thống chuyển văn bản thành giọng nói (Text-to-Speech) tiếng Việt hoàn toàn ngoại tuyến trên Android, xây dựng bằng **Kotlin**, **Jetpack Compose (Material 3)** và **sherpa-onnx** (hỗ trợ mô hình VITS / Piper).

## Tính năng chính
- **Nạp mô hình ngoại tuyến qua SAF**: Chọn thư mục chứa `*.onnx`, `tokens.txt` và `espeak-ng-data/` bằng `OpenDocumentTree` để sao chép vào bộ nhớ riêng của ứng dụng (`filesDir/tts_model`).
- **Tùy chỉnh tốc độ đọc**: Điều chỉnh tốc độ từ `0.5x` đến `2.0x` (lưu trong `SharedPreferences`), áp dụng cho cả màn hình nghe thử và dịch vụ TTS hệ thống.
- **Nghe thử trực tiếp**: Nhập văn bản tiếng Việt và phát âm thanh theo thời gian thực qua `AudioTrack` (`ENCODING_PCM_FLOAT`), hỗ trợ tách câu và dừng phát ngay lập tức.
- **Tích hợp Android TextToSpeechService**: Cung cấp `LocalTtsService` (`vi-VN-local`) và `CheckVoiceDataActivity` (`ACTION_CHECK_TTS_DATA`) để các ứng dụng khác hoặc Trợ năng hệ thống sử dụng làm bộ đọc mặc định.

## Chuẩn bị thư mục model
Thư mục model trên thiết bị cần có:
- `*.onnx` (định dạng sherpa-onnx VITS/Piper có metadata)
- `tokens.txt`
- `espeak-ng-data/`

Model tham khảo: `https://huggingface.co/CakeByVPBank/piper-pgl-v4-vi_VN-version39_epoch39`

> Lưu ý Android 11+: hãy tạo một thư mục con (ví dụ `viTTS`) để chứa các tệp model trước khi chọn bằng trình chọn thư mục hệ thống.
