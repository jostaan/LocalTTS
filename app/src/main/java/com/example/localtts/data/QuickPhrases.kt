package com.example.localtts.data

object QuickPhrases {
    val builtIn: List<QuickPhrase> = listOf(
        QuickPhrase(
            id = "qp_intro",
            category = "Giới thiệu",
            title = "Chào buổi sáng & Giới thiệu",
            text = "Xin chào buổi sáng! Đây là giọng đọc tiếng Việt chạy hoàn toàn ngoại tuyến ngay trên điện thoại của bạn."
        ),
        QuickPhrase(
            id = "qp_news",
            category = "Tin tức",
            title = "Bản tin công nghệ ngắn",
            text = "Hôm nay, các mô hình trí tuệ nhân tạo gọn nhẹ đã có thể vận hành mượt mà trên thiết bị di động mà không cần kết nối mạng."
        ),
        QuickPhrase(
            id = "qp_numbers",
            category = "Số & Thời gian",
            title = "Kiểm tra đọc số, ngày tháng",
            text = "Hôm nay là ngày 09 tháng 12 năm 2026. Nhiệt độ tại Hà Nội khoảng 22.5 độ C, độ ẩm đạt 75 phần trăm."
        ),
        QuickPhrase(
            id = "qp_story",
            category = "Đọc sách",
            title = "Đoạn văn truyền cảm",
            text = "Buổi chiều bên hồ lặng gió, mặt nước phẳng lặng phản chiếu ánh nắng cuối ngày. Mọi âm thanh dường như chậm lại để lắng nghe từng nhịp thở của thiên nhiên."
        )
    )
}
