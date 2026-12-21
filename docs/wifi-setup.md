# Cấu hình Wi-Fi cho ESP32

1. Nạp firmware và bật thiết bị. Khi chưa có Wi-Fi đã lưu, thiết bị phát mạng
   `SmartGarden-XX:XX` (hậu tố theo MAC), mật khẩu `SmartGarden123`.
2. Kết nối điện thoại hoặc máy tính vào mạng đó. Nếu điện thoại báo không có
   Internet, chọn tiếp tục kết nối; tạm tắt tự chuyển sang dữ liệu di động nếu cần.
3. Mở **http://192.168.4.1** bằng trình duyệt (HTTP). Một số điện thoại cũng tự
   mở trang cấu hình khi kết nối mạng. Firmware đặt IP của mạng cấu hình cố
   định là `192.168.4.1/24`; địa chỉ này không phụ thuộc router nhà bạn. Phải
   kết nối vào `SmartGarden-XX:XX` mới truy cập trang cấu hình tại địa chỉ này.
   Để biết địa chỉ thực tế, mở Serial Monitor ở 115200 baud và xem dòng
   `WiFi setup: ... http://...`. Địa chỉ được đọc bằng `WiFi.softAPIP()` sau
   khi tạo AP; DNS, chuyển hướng và trang cấu hình cũng dùng giá trị đọc lại
   này. IP mong muốn chỉ được khai báo tại `setupIp` trong `src/wifi_setup.cpp`.
4. Trên dashboard, có thể cấp tài khoản ở **Thiết bị → Cấp tài khoản cho ESP32 mới**. Sao chép cấu hình, dán vào ô **Cấu hình sao chép từ dashboard** rồi bấm **Điền cấu hình**. Bạn cũng có thể nhập riêng **Device ID**, broker, cổng và mật khẩu MQTT. Nhập tên Wi-Fi **2.4 GHz** và mật khẩu rồi bấm **Kết nối và lưu**.
   Device ID cần 1–32 ký tự, chỉ gồm chữ không dấu `A-Z`, `a-z`, số, `-` hoặc `_`,
   ví dụ `vuon-ban-cong-01`. Mỗi ESP32 phải dùng một ID riêng, trùng với ID
   được dùng trên hệ thống backend. Firmware không kiểm tra ID có trùng với
   thiết bị khác hay đã được đăng ký trên backend hay chưa.
   Mạng không có mật khẩu thì để trống. Chờ tối đa 20 giây; nếu nhập sai,
   quay lại trang để nhập lại. Nếu điện thoại bị ngắt khi ESP32 đổi kênh,
   kết nối lại mạng `SmartGarden-XX:XX` và mở lại địa chỉ trên.
5. Khi kết nối thành công, trang hiển thị IP của thiết bị trong mạng nhà.
   Device ID, Wi-Fi và MQTT được lưu cùng một giá trị trong NVS sau khi cả Wi-Fi
   và MQTT kết nối thành công. Nếu nhập sai Wi-Fi hoặc MQTT, ESP32 giữ cấu hình
   đã lưu trước đó để có thể khởi động lại với giá trị cũ.
   Mạng cấu hình tự tắt sau 20 giây. Nếu lưu NVS thất bại, trang thông báo lỗi
   và mạng cấu hình được giữ lại để thử lại. Muốn mở lại trang để đổi Wi-Fi
   hoặc MQTT, giữ nút **BOOT** khoảng 2 giây khi board đã chạy rồi thả nút.

Những lần bật sau, ESP32 tự kết nối Wi-Fi đã lưu. Nếu không kết nối được trong
20 giây, thiết bị phát lại mạng cấu hình để đổi thông tin. Khi đang chạy mà mất
mạng, thiết bị thử kết nối lại trong 20 giây rồi cũng phát mạng cấu hình; đồng
thời tiếp tục thử mạng đã lưu mỗi 30 giây. Nhập sai mạng mới không ghi đè mạng
đã lưu trước đó.

Nếu nâng cấp từ firmware chỉ lưu Wi-Fi, ESP32 vẫn thử kết nối mạng cũ nhưng
giữ mạng cấu hình mở để bổ sung Device ID. Mở trang thiết lập, nhập ID và
nhập lại mật khẩu Wi-Fi, sau đó lưu. MQTT chỉ kết nối khi đã có Device ID.

Firmware dùng Device ID làm MQTT client ID `sg-<deviceId>` và gửi cảm biến
đến `smartgarden/<deviceId>/telemetry`. Ví dụ ID `vuon-ban-cong-01` sẽ gửi đến
`smartgarden/vuon-ban-cong-01/telemetry`. Khi có mật khẩu MQTT nhập trên trang,
firmware dùng Device ID làm username. Khi đổi Wi-Fi cho cùng Device ID và cùng
broker, có thể bỏ trống ô MQTT để giữ mật khẩu cũ. Với broker local cho phép
kết nối ẩn danh, để trống mật khẩu MQTT khi thiết lập broker local lần đầu.

Trang này chỉ cấu hình định danh trên ESP32, không gọi API đăng ký thiết bị.
Điều khiển bơm dùng MQTT, xem [giao thức MQTT](mqtt-control.md). Các HTTP API
điều khiển bơm cũ đã bị gỡ bỏ.

Có thể build firmware chung khi chưa có `secrets.h`. Nếu giữ file riêng này khi
nâng cấp board cũ, các giá trị MQTT trong đó được dùng làm cấu hình ban đầu
cho tới khi lưu MQTT trong NVS. Trang cấu hình chỉ phục vụ qua mạng Wi-Fi
setup do ESP32 phát tại cổng 80.

## Kiểm tra trên thiết bị

Build firmware bằng `pio run`, sau đó nạp lên ESP32 và kiểm tra:

- Chưa có cấu hình: mạng cấu hình xuất hiện, trang nhập Wi-Fi mở được.
- ID trống, có dấu, khoảng trắng, `/`, `+`, `#` hoặc dài hơn 32 ký tự: bị từ chối.
- Nhập sai mật khẩu: sau 20 giây có thông báo lỗi, có thể nhập lại.
- Nhập đúng: hiển thị IP, tự tắt AP, telemetry và điều khiển bơm MQTT hoạt động.
- Tắt/bật nguồn: tự kết nối mạng đã lưu, không phải nhập lại.
- Kiểm tra Serial in đúng Device ID và topic; broker nhận trên topic của ID đã nhập.
- Tắt router: AP xuất hiện lại sau thời gian thử kết nối, trang cấu hình mở được.
- Bật lại router: tự kết nối lại và tắt AP.
- Đổi sang mạng mới bị sai rồi khởi động lại: vẫn dùng mạng đã lưu thành công.
