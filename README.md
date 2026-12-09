# AutoFlow – bấm màn hình theo kịch bản (Kotlin + Material 3)

Không phải auto click toạ độ cố định: AutoFlow ghi **cây giao diện** (id, chữ, mô tả, vị trí trong cây, node cha) của từng thao tác,
rồi phát lại bằng cách **tìm đúng node và thực hiện hành động trực tiếp** (ACTION_CLICK / SET_TEXT / SCROLL), nên nhanh hơn người và
vẫn chạy đúng khi giao diện lệch vị trí.

## Cách dùng
1. Mở app → "Mở cài đặt trợ năng" → bật **AutoFlow**.
2. **Ghi**: bấm "Ghi kịch bản" → đặt tên → app thu nhỏ, hiện thanh nổi. Mở đúng ứng dụng/trang web → **Bắt đầu** → popup **3-2-1** → thao tác bình thường
   (bấm, gõ chữ, cuộn; nút **Back** trên thanh nổi ghi bước quay lại) → **Kết thúc** để lưu.
3. **Chạy**: bấm "Chạy" → chọn tốc độ (1×/2×/5×/Tối đa) và số lần lặp → mở **đúng ứng dụng** đã ghi → **Bắt đầu** → 3-2-1 → tự chạy.
   Sai ứng dụng thì app không cho bắt đầu. Bấm **Dừng** để ngắt.
4. Bấm vào một kịch bản để xem/xoá từng bước.

## Ghi thêm thao tác (v1.1)
- Thanh nổi khi ghi có thêm **Home** và **Đa nhiệm**; thoát app bằng cử chỉ hệ thống cũng được tự ghi (về Home, mở Recents).
- Mở một app từ màn hình chính/đa nhiệm được ghi thành bước **Mở ứng dụng**; phát lại sẽ tự mở app đó.
- Node không có id/chữ/mô tả (hay gặp ở launcher, Compose, game) → chờ ngắn rồi bấm theo toạ độ đã ghi.

## Chữ ký APK
`app/autoflow.jks` nằm trong repo, dùng cho cả debug và release → mọi bản build cùng một chữ ký, cài đè được.
(Lần đầu sau khi đổi khoá phải gỡ bản cũ một lần.)

## Cách khớp node
Mỗi node được chấm điểm: id (+5), chữ/mô tả (+4), chữ của node con (+3), đường đi trong cây (+3), class, chuỗi node cha, khoảng cách vị trí.
Node điểm cao nhất (≥ ngưỡng) được dùng; chưa thấy thì chờ tối đa 6 giây. Nếu node không có `ACTION_CLICK`, app dùng cử chỉ chạm vào giữa node.

## Cuộn thông minh
- Bước cuộn được bỏ qua nếu phần tử của bước kế tiếp đã hiện trên màn hình.
- Thử lần lượt: action cuộn của node → action theo hướng (lên/xuống/trái/phải) → vuốt cử chỉ trong vùng cuộn. Cuộn tới cuối không bị tính là lỗi.
- Không thấy phần tử cần bấm: app tự cuộn vùng cuộn lớn nhất (hướng cuộn gần nhất trước, rồi hướng ngược lại, tối đa 12 lần mỗi hướng) để tìm.

## Giới hạn
- Không ghi mật khẩu. Trang web chạy được khi trình duyệt xuất node (Chrome, WebView…); canvas/game thì không có cây giao diện.
- Một cú vuốt dài được ghi thành một bước cuộn. Back chỉ ghi khi bấm nút Back trên thanh nổi.
- Android 13+ cài ngoài Play Store: Cài đặt → Ứng dụng → AutoFlow → ⋮ → "Cho phép cài đặt bị hạn chế".

## Build
- GitHub: đẩy lên `main` hoặc chạy tay workflow **Build APK** (`.github/workflows/build.yml`) → tải artifact `AutoFlow-apk`. Đẩy tag `v*` để tự tạo Release.
- Máy cá nhân: JDK 17 + Android Studio, mở thư mục này. (Repo chưa có `gradlew`; chạy `gradle wrapper --gradle-version 8.9` một lần nếu cần.)
