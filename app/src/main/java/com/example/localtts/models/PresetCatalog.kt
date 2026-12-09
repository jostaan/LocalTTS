package com.example.localtts.models

data class PresetModelSource(
    val id: String,
    val name: String,
    val languageLabel: String,
    val description: String,
    val downloadUrl: String,
    val sourceBadge: String,
    val sizeHint: String,
    val speakerHint: String
)

object PresetCatalog {
    val curatedModels: List<PresetModelSource> = listOf(
        PresetModelSource(
            id = "cake_piper_vi_v4",
            name = "CakeByVPBank Piper Tiếng Việt",
            languageLabel = "vi-VN",
            description = "Giọng đọc tiếng Việt tự nhiên từ dự án Piper PGL v4 (tải trực tiếp từ Hugging Face).",
            downloadUrl = "https://huggingface.co/CakeByVPBank/piper-pgl-v4-vi_VN-version39_epoch39",
            sourceBadge = "Hugging Face",
            sizeHint = "~65 MB",
            speakerHint = "1 giọng"
        ),
        PresetModelSource(
            id = "sherpa_vi_vais1000_medium",
            name = "Sherpa-ONNX VAIS-1000 Medium",
            languageLabel = "vi-VN",
            description = "Gói phát hành chính thức của k2-fsa/sherpa-onnx, cân bằng độ rõ nét và tốc độ trên di động.",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-vais1000-medium.tar.bz2",
            sourceBadge = "GitHub Release",
            sizeHint = "~65 MB",
            speakerHint = "1 giọng"
        ),
        PresetModelSource(
            id = "sherpa_vi_25hours_low",
            name = "Sherpa-ONNX 25hours Single Low",
            languageLabel = "vi-VN",
            description = "Phiên bản gọn nhẹ, tối ưu tốc độ phản hồi nhanh cho thiết bị cấu hình thấp.",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-25hours_single-low.tar.bz2",
            sourceBadge = "GitHub Release",
            sizeHint = "~30 MB",
            speakerHint = "1 giọng"
        ),
        PresetModelSource(
            id = "sherpa_vctk_multispeaker",
            name = "VITS VCTK Đa Giọng (109 Speakers)",
            languageLabel = "en-US/UK",
            description = "Gói 109 giọng nói tiếng Anh khác nhau, phù hợp để trải nghiệm tính năng chọn Speaker ID.",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-vctk.tar.bz2",
            sourceBadge = "GitHub Release",
            sizeHint = "~150 MB",
            speakerHint = "109 giọng"
        )
    )
}
