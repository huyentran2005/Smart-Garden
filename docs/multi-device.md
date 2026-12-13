# Tích hợp nhiều ESP32 với backend Smart Garden

Tài liệu bàn giao cho người triển khai backend và app/web, đối chiếu với
firmware hiện tại ngày **12/12/2026**. Các mục “firmware hiện có” là hành vi
đã có trong code. API, database và WebSocket bên dưới là **đề xuất backend
cần triển khai**, không phải các chức năng đã hoàn thành.

## 1. Kiến trúc và phạm vi

```text
Dữ liệu và phản hồi:
ESP32 ── MQTT broker ── Backend ── WebSocket ── App/Web
                          └───── PostgreSQL

Điều khiển:
App/Web ── HTTP API Backend ── MQTT broker ── ESP32 đích
                                                │
App/Web ←── WebSocket ←── Backend ←── MQTT ACK/status
```

Mỗi ESP32 tự đọc cảm biến, kiểm tra phao nước, điều khiển bơm và tính thời
lượng tưới. Backend quản lý thiết bị, quyền người dùng, dữ liệu, lịch tưới
và vòng đời lệnh. ESP32 không kết nối database hoặc WebSocket.

**Firmware hiện có:**

- Trang cấu hình Wi-Fi và Device ID, lưu vào NVS để dùng sau khi tắt nguồn.
- Bốn topic MQTT: telemetry, commands, acks, status.
- Nhận lệnh bật/tắt/tự động; kiểm tra hạn lệnh; tự dừng theo thời lượng.
- Chống thực hiện lại 16 lệnh hợp lệ gần nhất, lưu lịch sử trong NVS.
- Status retained và Last Will báo offline; telemetry có hàng đợi ngoại tuyến.

Web server cổng 80 chỉ phục vụ cấu hình Wi-Fi/Device ID qua `/`, `/wifi`, `/wifi/save`.

## 2. Device ID: nguồn gốc, cấu hình và đăng ký

### 2.1. Firmware hiện có

**Device ID do user nhập trên trang cấu hình ESP32**, không tự sinh từ MAC
và không do backend cấp về. Ví dụ `vuon-01`, `vuon-ban-cong-02`.

| Thuộc tính           | Quy tắc thực tế                                                                            |
| -------------------- | ------------------------------------------------------------------------------------------ |
| Độ dài               | 1–32 ký tự ASCII                                                                           |
| Ký tự                | `A-Z`, `a-z`, `0-9`, `_`, `-`                                                              |
| Phân biệt hoa/thường | Có: `Vuon-01` khác `vuon-01`                                                               |
| Chuẩn hóa            | Firmware không tự trim, đổi chữ thường hoặc thêm tiền tố                                   |
| Lưu trữ              | Device ID, SSID và mật khẩu được ghi cùng một giá trị NVS sau khi Wi-Fi kết nối thành công |
| MQTT client ID       | `sg-<deviceId>`, ví dụ `sg-vuon-01`                                                        |
| Kiểm tra với backend | Chưa có; firmware không gọi API đăng ký/claim thiết bị                                     |

Tên AP `SmartGarden-XX:XX` chỉ dùng hậu tố MAC để nhận ra mạng cấu hình của
board. **Hậu tố AP, địa chỉ MAC, địa chỉ IP và Device ID là các thông tin khác
nhau**; backend không suy ra Device ID từ chúng.

Khi chưa có cấu hình, ESP32 phát AP để nhập Wi-Fi 2.4 GHz và Device ID.
Địa chỉ AP được đặt là `192.168.4.1`, đường dẫn thực tế lấy từ
`WiFi.softAPIP()`. Nếu Wi-Fi đã lưu không kết nối được sau 20 giây, AP
cấu hình xuất hiện lại. Firmware cũ có Wi-Fi nhưng thiếu ID vẫn giữ AP
để bổ sung ID. MQTT chỉ kết nối khi đã có Device ID.

Thông tin broker và tài khoản MQTT vẫn nằm trong `include/secrets.h`,
không được nhập bằng trang cấu hình và không nhận từ backend.

### 2.2. Luồng FE/backend cần triển khai

1. User thiết lập ESP32 với ID, ví dụ `vuon-01`, và Wi-Fi nhà. (Phần cứng đã code)
2. Trên FE, user chọn “Thêm thiết bị”, nhập **đúng cùng ID** và tên hiển thị.
3. Backend kiểm tra định dạng, tính duy nhất và quyền liên kết rồi lưu thiết bị.
4. Backend nhận topic `smartgarden/vuon-01/...` và gắn dữ liệu với bản ghi đó.
5. Khi user điều khiển, FE gửi ID đến API backend; backend kiểm tra quyền rồi
   publish vào đúng `smartgarden/vuon-01/commands`.

Có thể tạo bản ghi trên FE trước rồi nhập cùng ID vào ESP32 sau; hiển thị
“chưa nhận kết nối” cho đến khi có dữ liệu thiết bị. Không cần hai thao tác
xảy ra đồng thời. Firmware không cần biết ID nội bộ của bản ghi database.

Ví dụ đăng ký **đề xuất**, không phải endpoint đã có:

```http
POST /api/devices
Content-Type: application/json

{"deviceId":"vuon-01","displayName":"Vườn ban công"}
```

Backend có thể dùng khóa chính UUID riêng, nhưng cột `device_id` phải lưu
chuỗi MQTT chính xác. Tên hiển thị được đổi độc lập, không làm đổi topic.

### 2.3. Quy tắc cần chốt cho nhiều thiết bị

- `device_id` phải duy nhất **toàn hệ thống dùng chung broker**, không chỉ
  duy nhất trong tài khoản user: topic hiện tại không chứa tenant/user ID.
- Hai ESP32 cùng ID sẽ dùng cùng MQTT client ID, có thể ngắt kết nối lẫn
  nhau và cùng trỏ tới một topic lệnh. Unique constraint trong database
  không ngăn được hai board bị nhập trùng; quy trình cấu hình phải tránh điều này.
- Backend phải validate giống firmware và không âm thầm sửa ID. Nếu muốn
  chỉ dùng chữ thường, thông báo quy ước này cho user trước khi cấu hình cả hai phía.
- Không tự tạo thiết bị có chủ sở hữu từ bất kỳ message MQTT nào. Message
  có ID chưa đăng ký nên đưa vào vùng chờ/ghi log có giới hạn, không cho phép điều khiển.
- ID chỉ là định danh, **không phải bằng chứng sở hữu hoặc khóa bí mật**.
  Firmware chưa có mã ghép nối, device token hay API claim. Nếu cần xác minh
  sở hữu, phải thiết kế bổ sung cơ chế đó; nhập đúng ID trên FE chưa đủ.
- Việc xóa bản ghi trên FE không xóa NVS và không dừng bơm trên ESP32.
  Cần quy trình ngừng sử dụng thiết bị và xử lý quyền broker tương ứng.

Nên giữ Device ID ổn định sau khi liên kết. Đổi ID trên ESP32 là đổi MQTT
client ID và toàn bộ topic; backend không nhận được sự kiện đổi tên để tự
migrate dữ liệu. Hàng đợi telemetry hiện không lưu ID theo từng mẫu, nên
đổi ID khi còn backlog có thể khiến mẫu của ID cũ được gửi dưới topic ID
mới. Cần xử lý hết hàng đợi trước khi đổi ID và liên kết lại trên backend.

## 3. Kết nối MQTT và định tuyến

Backend và ESP32 phải kết nối tới **cùng broker**. ESP32 cần địa chỉ broker
truy cập được từ mạng của nó; `localhost` trong firmware không trỏ tới máy
chạy backend. Backend không cần truy cập trực tiếp IP LAN của ESP32.

| Topic                        | Bên publish | Bên subscribe | QoS publish hiện tại            | Retain    |
| ---------------------------- | ----------- | ------------- | ------------------------------- | --------- |
| `smartgarden/{id}/telemetry` | ESP32       | Backend       | 0                               | Không     |
| `smartgarden/{id}/commands`  | Backend     | ESP32         | Backend nên dùng 1              | **Không** |
| `smartgarden/{id}/acks`      | ESP32       | Backend       | 0                               | Không     |
| `smartgarden/{id}/status`    | ESP32       | Backend       | 0 với status thường; 1 với Will | Có        |

ESP32 đăng ký `commands` với QoS 1 sau mỗi lần kết nối lại. PubSubClient
hiện publish với QoS 0, nên backend subscribe QoS 1 không nâng ACK/telemetry
thành QoS 1. PUBACK của broker cho lệnh QoS 1 chỉ xác nhận broker đã nhận
bản tin, **không xác nhận ESP32 đã thực hiện lệnh**.

Backend cần subscribe cả ba topic trước khi cho phép gửi lệnh:

```text
smartgarden/+/telemetry
smartgarden/+/acks
smartgarden/+/status
```

Phân tích topic thành đúng ba phần `smartgarden`, `{id}`, loại message;
validate `{id}` rồi tìm thiết bị. **Topic là nguồn định tuyến chính**:

- Telemetry không có `deviceId` trong payload.
- ACK và status đầy đủ có `deviceId`: kiểm tra khớp với topic.
- Will offline chỉ có `online`, không có `deviceId`: vẫn lấy ID từ topic.

Backend dùng MQTT client ID riêng, không trùng `sg-<id>`. Nếu chạy nhiều
instance backend, cần ID riêng từng instance và cơ chế chỉ một worker xử lý
mỗi message/job, hoặc xử lý trùng an toàn qua database. Không để tất cả
instance dùng chung một client ID rồi ngắt kết nối nhau.

## 4. Telemetry: lưu theo thiết bị, không dùng làm trạng thái bơm tức thời

Topic: `smartgarden/vuon-01/telemetry`.

```json
{
  "temperature": 28.5,
  "airHumidity": 70.0,
  "soil": 35.0,
  "light": 1200.0,
  "pump": false,
  "water": true
}
```

| Trường        | Kiểu    | Ý nghĩa                                        |
| ------------- | ------- | ---------------------------------------------- |
| `temperature` | number  | Nhiệt độ, °C                                   |
| `airHumidity` | number  | Độ ẩm không khí, %; không phải `humidity`      |
| `soil`        | number  | Độ ẩm đất, %                                   |
| `light`       | number  | Cường độ ánh sáng, lux                         |
| `pump`        | boolean | Bơm bật/tắt tại lúc lấy mẫu                    |
| `water`       | boolean | Còn nước/hết nước; không phải `waterAvailable` |

Firmware lấy mẫu mỗi 20 giây, giới hạn khoảng cách giữa các lần publish
telemetry là 15 giây. Khi mất MQTT hoặc còn hàng đợi cũ, mẫu hợp lệ được lưu
vào LittleFS rồi gửi bù theo FIFO; hàng đợi giới hạn khoảng 64 KiB.
Nếu DHT11 hoặc BH1750 không cho mẫu hợp lệ, **toàn bộ mẫu đó bị bỏ qua**.
OLED lỗi không ngăn MQTT; ACK và status hoạt động độc lập với telemetry.

Payload **không có timestamp lấy mẫu, sample ID hoặc cờ replay**. Backend
chỉ biết thời điểm nhận; nếu lưu vào `recorded_at` thì cần ghi rõ đó là
received time, không giả định là thời điểm đo thật. Không thể khôi phục
chính xác thời điểm đo hoặc loại trùng mẫu từ payload hiện tại.

Không dùng một mẫu telemetry vừa nhận để ghi đè trạng thái bơm hiện tại:
đó có thể là mẫu cũ gửi bù. Dùng `status`/ACK cho điều khiển và UI trạng thái,
telemetry cho dữ liệu cảm biến và lịch sử với giới hạn thời gian nêu trên.

## 5. Commands: hợp đồng backend phải gửi

Topic: `smartgarden/{deviceId}/commands`. Payload tối đa **512 byte UTF-8**.

```json
{
  "commandId": "a47f1f92-31c3-4f96-8e2a-f2c784fd70bb",
  "action": "pump_on",
  "durationSeconds": 60,
  "expiresAt": "2026-12-12T10:01:00Z"
}
```

Mốc giờ trên chỉ minh họa định dạng. Khi gửi thật, backend phải tạo thời
hạn mới, ví dụ `Instant.now().plusSeconds(60).getEpochSecond()` trong Java.

| Trường            | Quy tắc firmware                                                                                                                                                              |
| ----------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `commandId`       | Bắt buộc; 1–64 ký tự `A-Z`, `a-z`, `0-9`, `.`, `_`, `-`. UUID dạng chuỗi phù hợp.                                                                                             |
| `action`          | Chính xác `pump_on`, `pump_off` hoặc `pump_auto`.                                                                                                                             |
| `durationSeconds` | Chỉ được sử dụng cho `pump_on`; số nguyên 1–900, không nhận boolean, chuỗi hoặc số thập phân. Thiếu/null mặc định 900 giây.                                                   |
| `expiresAt`       | Bắt buộc với `pump_on`, `pump_auto`. Số nguyên Unix **seconds**, hoặc chuỗi UTC đúng `YYYY-MM-DDTHH:mm:ssZ`. Không gửi epoch milliseconds, phần lẻ giây hoặc offset `+07:00`. |

**Ý nghĩa action:**

| Action      | Hành vi                                                                                                                                           |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| `pump_on`   | Kiểm tra nước, bơm đang chạy và cooldown trước khi bật; tự dừng theo duration. Không nhận lệnh bật mới khi bơm đang chạy, không kéo dài timer cũ. |
| `pump_off`  | Tắt bơm, giữ `manual_off`; không tự trả về automatic. Có thể bỏ expiresAt để vẫn tắt được khi ESP32 chưa có giờ mạng.                             |
| `pump_auto` | Chuyển sang automatic. Không nhất thiết bật bơm ngay; độ ẩm, nước và cooldown quyết định trong vòng điều khiển tiếp theo.                         |

Nếu có expiresAt, mọi action đều bị kiểm tra hạn. Firmware đồng bộ SNTP
qua `pool.ntp.org`/`time.nist.gov`. Chưa có giờ hợp lệ trả `CLOCK_NOT_READY`;
hạn nhỏ hơn hoặc bằng giờ hiện tại trả `EXPIRED`. Hạn lệnh là hạn được phép
**bắt đầu xử lý**, không phải thời điểm phải dừng tưới: lệnh còn hạn khi
nhận có thể chạy đủ duration sau thời điểm expiresAt.

Backend nên dùng TTL ngắn, ví dụ 30–60 giây, và chỉ gửi lúc thiết bị có
trạng thái kết nối đủ mới. Không xếp lệnh bật bơm chờ vô hạn khi thiết bị
offline. `commands` luôn retain=false; nếu broker từng lưu retained command
từ thử nghiệm, cần xóa retained message đó trong quy trình vận hành.

## 6. ACK: kết quả xử lý lệnh và quy tắc retry

Topic: `smartgarden/{id}/acks`.

```json
{
  "deviceId": "vuon-01",
  "commandId": "a47f1f92-31c3-4f96-8e2a-f2c784fd70bb",
  "accepted": true,
  "code": "OK",
  "message": "pump started",
  "duplicate": false,
  "pump": true,
  "water": true,
  "mode": "manual_on"
}
```

Backend liên kết ACK bằng **`(device_id, command_id)`**, không chỉ commandId.
`message` là mô tả; xử lý nghiệp vụ dựa vào `code`. `pump`, `water`, `mode`
là snapshot **lúc trả ACK**, không nhất thiết là trạng thái lúc lệnh ban
đầu chạy, đặc biệt với ACK duplicate. `accepted=true` cho `pump_on` chỉ
xác nhận đã bật tại lần xử lý đầu tiên, không chứng minh bơm hiện vẫn chạy
hoặc lượt tưới đã hoàn tất.

| Code                   | Ý nghĩa / cách xử lý backend                                                                                                                  |
| ---------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `OK`                   | Đã thực hiện action. Theo dõi status cho diễn biến tiếp theo.                                                                                 |
| `INVALID_COMMAND`      | JSON, ID, action hoặc expiresAt sai/thiếu. Sửa lỗi tạo payload.                                                                               |
| `INVALID_DURATION`     | Thời lượng không hợp lệ. Validate 1–900 trước khi publish.                                                                                    |
| `CLOCK_NOT_READY`      | ESP32 chưa có giờ hợp lệ. Có thể retry cùng ID, payload còn hạn.                                                                              |
| `EXPIRED`              | Lệnh đến muộn. Không tự tạo lệnh bật mới nếu chưa có quyết định nghiệp vụ mới.                                                                |
| `WATER_EMPTY`          | Bể hết nước. Báo user; lần thử mới sau khi xử lý cần commandId mới.                                                                           |
| `COOLING_DOWN`         | Chưa đủ thời gian nghỉ 60 giây. Không retry cùng ID để mong kết quả thay đổi.                                                                 |
| `PUMP_ALREADY_RUNNING` | Bơm đang chạy; timer không được đặt lại.                                                                                                      |
| `DEVICE_ERROR`         | Không bật được bơm theo kiểm tra firmware.                                                                                                    |
| `STORAGE_ERROR`        | Không ghi được lịch sử nên từ chối bật/tự động. Lệnh tắt vẫn có thể thực hiện nếu ghi flash lỗi.                                              |
| `INTERRUPTED`          | Có dấu lệnh trên flash nhưng không có kết quả hoàn chỉnh sau reset/lỗi ghi. Kết quả thực tế **không xác định**, không tự bật lại bằng ID mới. |

JSON/commandId không hợp lệ có thể nhận ACK `commandId: null`; ghi log,
không gán ACK đó vào một lệnh bất kỳ đang chờ.

### 6.1. Lịch sử lệnh trên ESP32

ESP32 giữ **16 lệnh hợp lệ gần nhất**, dùng chung bộ nhớ vòng cho board,
gắn với cả Device ID và commandId, lưu trong NVS. Trước tác động bơm, firmware
ghi dấu lệnh; sau xử lý ghi kết quả. Lệnh trùng trong lịch sử trả lại kết
quả cũ với `duplicate=true`, không chạy lại và không đặt lại timer.

- Lệnh hợp lệ bị từ chối do nước/cooldown/bơm đang chạy cũng được lưu.
  Khi điều kiện thay đổi, đó là **thao tác mới**, phải dùng commandId mới.
- Lỗi parse/thời hạn/chưa có giờ xảy ra trước ghi lịch sử nên không được cache.
- Nếu đã có trong lịch sử, kết quả cache có thể được trả dù lần retry nay
  đã quá hạn. Không coi duplicate ACK như một lần bật bơm mới.
- Mỗi ID chỉ đại diện một thao tác; retry phải giữ nguyên toàn bộ payload.
  Không tái sử dụng ID cho action hay duration khác.
- Lịch sử không phải exactly-once vô thời hạn. ID đã bị đẩy khỏi 16 mục
  có thể được xử lý lại nếu còn hạn; backend phải giới hạn retry và TTL.

### 6.2. Vòng đời lệnh backend đề xuất

```text
PENDING → PUBLISHED → ACCEPTED hoặc REJECTED
                   → TIMEOUT_UNKNOWN nếu không có ACK
                   → INTERRUPTED_UNKNOWN nếu nhận INTERRUPTED
```

1. Tạo và commit bản ghi lệnh trước khi publish, để ACK nhanh không đến
   trước khi backend có nơi liên kết. Nên có cơ chế gửi lại sau lỗi DB/broker.
2. API trả `202 Accepted` kèm commandId, nghĩa là backend đã tiếp nhận.
3. Chờ ACK theo timeout cấu hình, ví dụ 5 giây, sau đó retry có giới hạn
   cùng ID/payload khi còn hạn; không đổi expiresAt để kéo dài lệnh cũ.
4. Không có ACK nghĩa là **không biết kết quả**, không khẳng định bơm chưa chạy.
   Giữ tiếp nhận ACK đến muộn và cập nhật lệnh cũ, không tạo lượt tưới mới.
5. ACK hợp lệ cập nhật database rồi mới phát sự kiện cho app/web. Message
   trùng không tạo thêm watering log hoặc thông báo trùng.

## 7. Status: trạng thái hiện tại, online và offline

Topic: `smartgarden/{id}/status`, retained.

```json
{
  "online": true,
  "deviceId": "vuon-01",
  "pump": false,
  "water": true,
  "mode": "manual_off",
  "stopReason": "DURATION_REACHED",
  "remainingSeconds": 0
}
```

| Trường             | Ý nghĩa                                                                                                                                                             |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `online`           | Kết nối MQTT theo trạng thái thiết bị/broker, không phải sức khỏe toàn bộ cảm biến.                                                                                 |
| `pump`, `water`    | Boolean; mapping sang DTO backend `pumpRunning`, `waterAvailable` nếu muốn.                                                                                         |
| `mode`             | `automatic`, `manual_on`, `manual_off`.                                                                                                                             |
| `stopReason`       | `BOOT`, `NONE`, `MANUAL_OFF`, `WATER_EMPTY`, `DURATION_REACHED`, `MAX_RUN_TIME`, `SOIL_TARGET_REACHED`.                                                             |
| `remainingSeconds` | Thời gian còn lại theo giới hạn chạy hiện tại, làm tròn lên; 0 khi đã tắt. Trong automatic là thời gian tới mức trần 15 phút, không phải hẹn tưới đủ thời lượng đó. |

Status gửi khi kết nối, sau lệnh mới và khi trạng thái đổi, kiểm tra mỗi
250 ms. Countdown thay đổi cũng tạo status; khi không đổi có heartbeat
khoảng 30 giây. Đây không phải cam kết thời gian thực khi mạng/broker lỗi.

Khi mất kết nối bất thường, broker phát Last Will QoS 1 retained:

```json
{ "online": false }
```

Đây là **bản cập nhật một phần**. Backend lấy ID từ topic, đánh dấu offline,
giữ snapshot trước đó kèm nhãn “trạng thái biết lần cuối”. Không gán các
trường thiếu thành false/null trong dữ liệu lịch sử, và không kết luận bơm
đã tắt chỉ vì offline. Tương tự, online không chứng minh DHT/BH1750 hoạt động.

Retained status giúp backend mới kết nối có snapshot, nhưng firmware
không gửi timestamp, sequence hay bootId trong status. Khi vừa subscribe,
`online:true` retained chỉ là trạng thái lưu trên broker; backend có thể
đánh dấu “chờ heartbeat” đến khi nhận message mới. Phân biệt received time,
freshness và trạng thái kết nối; đừng coi retained snapshot là sự kiện tưới mới.
Will chỉ đến khi broker phát hiện mất kết nối, không nhất thiết ngay khi rút điện.

## 8. Logic tưới cần backend hiểu đúng

- ESP32 khởi động với relay tắt và mode **automatic**. Wi-Fi/ID và lịch sử
  lệnh được giữ qua reset; mode, timer và lượt tưới đang chạy không được lưu
  để tiếp tục. Automatic có thể tự bật lại nếu đất khô sau khi boot.
- Automatic kiểm tra khoảng mỗi giây: bật khi đất dưới 30%, tắt khi từ 45%;
  chặn bật khi hết nước hoặc chưa hết cooldown.
- Phao nước debounce 1 giây. Khi phát hiện hết nước ổn định, bơm bị ngắt.
- Mức trần chạy liên tục là 900 giây; sau khi dừng cần nghỉ 60 giây.
- Manual chạy hết duration chuyển sang `manual_off`. ESP32 không tự khôi
  phục automatic. Nếu nghiệp vụ cần khôi phục, backend phải gửi `pump_auto`
  bằng một commandId mới và nhận ACK riêng.
- Chuyển từ manual đang chạy sang automatic giữ mốc bắt đầu bơm để áp dụng
  trần 15 phút, nhưng bỏ thời lượng manual; độ ẩm đất quyết định dừng sớm.
- Mất backend/Wi-Fi không dừng bộ đếm hoặc logic tưới tại ESP32.

Lịch tưới vẫn do backend lập lịch: tới giờ gửi `pump_on` kèm duration cho
đúng thiết bị. ESP32 chưa nhận/lưu lịch tuần. Backend không cần dựa vào
một request `/off` sau 60 giây để bảo đảm lượt 60 giây dừng; ESP32 tự dừng.

Status chưa có commandId, startedAt, endedAt hay sự kiện hoàn tất lượt tưới.
Backend có thể liên hệ với lượt đang hoạt động của thiết bị và stopReason,
nhưng sau mất mạng/reset không luôn xác định chính xác thời điểm bắt đầu/kết
thúc. Cần lưu trạng thái không xác định/ước lượng thay vì bịa thời gian chính xác.

## 9. Mô hình dữ liệu backend đề xuất

| Bảng/nhóm                   | Trường và ràng buộc chính                                                                                                                               |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `devices`                   | Khóa nội bộ, `device_id` unique toàn hệ thống, tên hiển thị, liên kết chủ sở hữu, ngày tạo.                                                             |
| `device_state`              | Một dòng/device; online, pump, water, mode, stop_reason, remaining_seconds, last_status_received_at, freshness. Giữ last-known state khi offline.       |
| `sensor_reading`            | Thêm khóa thiết bị và received_at; index `(device_id, received_at)`. Không coi received_at là measured_at.                                              |
| `device_commands`           | Device, commandId, action, duration, expiresAt, payload gốc, trạng thái lệnh, số lần gửi, thời gian gửi/ACK, kết quả. Unique `(device_id, command_id)`. |
| Lịch tưới/lịch sử/thông báo | Thêm khóa thiết bị; mọi truy vấn, job, thống kê và gộp thông báo đều lọc theo thiết bị.                                                                 |

Một ESP32 chỉ có một bơm nên có thể giới hạn một lượt RUNNING trên mỗi
device, nhưng nhiều device được RUNNING đồng thời. Tách vòng đời command
khỏi watering run: ACK bật thành công không phải lượt tưới hoàn tất.

Dữ liệu cũ chưa có device_id cần kế hoạch gán cho thiết bị legacy hoặc giữ
nhãn chưa xác định. Không tự gán toàn bộ lịch sử cũ cho thiết bị mới nhất
hoặc thiết bị đầu tiên kết nối.

## 10. API và WebSocket backend đề xuất

Các đường dẫn dưới đây là hợp đồng đề xuất cho app/web, **không phải API
HTTP trên ESP32 và chưa được triển khai chỉ bằng thay đổi firmware**.

| Method | Endpoint                                    | Hành vi                                                                         |
| ------ | ------------------------------------------- | ------------------------------------------------------------------------------- |
| POST   | `/api/devices`                              | Liên kết Device ID đã nhập trên ESP32 với user theo chính sách đăng ký.         |
| GET    | `/api/devices`                              | Chỉ liệt kê thiết bị user được phép xem.                                        |
| GET    | `/api/devices/{id}/sensor-readings/latest`  | Mẫu gần nhất của đúng thiết bị.                                                 |
| GET    | `/api/devices/{id}/sensor-readings/history` | Lịch sử có giới hạn khoảng thời gian/phân trang.                                |
| GET    | `/api/devices/{id}/pump/status`             | Snapshot từ MQTT cùng online/freshness và last-known state. Không gọi IP ESP32. |
| POST   | `/api/devices/{id}/pump/on`                 | Tạo command `pump_on`, body có durationSeconds.                                 |
| POST   | `/api/devices/{id}/pump/off`                | Tạo command `pump_off`.                                                         |
| POST   | `/api/devices/{id}/pump/auto`               | Tạo command `pump_auto`.                                                        |
| GET    | `/api/devices/{id}/commands/{commandId}`    | Tra kết quả khi mất WebSocket hoặc tải lại trang.                               |

API điều khiển kiểm tra quyền trên device, validate đầu vào, tạo commandId,
tạo expiresAt và trả `202` cùng ID theo dõi. Nếu không có trạng thái kết nối
đủ mới, trả lỗi rõ hoặc để yêu cầu ở trạng thái chưa gửi; không báo đã bật.

WebSocket do backend cung cấp, ví dụ các loại sự kiện:

```json
{
  "type": "command.ack",
  "deviceId": "vuon-01",
  "commandId": "a47f1f92-31c3-4f96-8e2a-f2c784fd70bb",
  "receivedAt": "2026-12-12T10:00:10Z",
  "data": { "accepted": true, "code": "OK", "pump": true, "mode": "manual_on" }
}
```

Đề xuất thêm `device.telemetry`, `device.status`, `command.timeout`.
`receivedAt` do backend gắn, không phải timestamp từ firmware. Kiểm tra quyền
cả HTTP lẫn subscription WebSocket; không broadcast dữ liệu mọi thiết bị
cho mọi user. MQTT callback nên đưa vào hàng xử lý ngắn, không chờ ACK đồng
bộ trên chính thread nhận MQTT. DB là nơi lưu trạng thái; WebSocket dùng
để báo thay đổi, không thay thế API đọc lại khi FE kết nối lại.

## 11. Những điểm backend hiện tại phải sửa

Đối chiếu source backend trong repo tại thời điểm viết tài liệu:

| Thành phần hiện tại                        | Việc cần thay đổi                                                                                                                                                  |
| ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `MqttSensorSubscriber`                     | Đang subscribe telemetry và tạo SensorReading nhưng chưa trích/lưu deviceId từ topic. Bổ sung routing, lookup device, ba subscription và xử lý ACK/status.         |
| `SensorReading`                            | Chưa có khóa thiết bị; bổ sung schema/entity/repository/DTO, lọc theo thiết bị.                                                                                    |
| `Esp32PumpClient` / `Esp32Properties`      | Vẫn gọi HTTP `/api/pump...` tới một base URL. Thay bằng publisher MQTT và theo dõi command bất đồng bộ; cấu hình URL/API key cũ không còn điều khiển firmware mới. |
| `PumpControlServiceImpl`                   | Đang xử lý lượt RUNNING và khóa dùng chung. Chuyển sang quản lý trạng thái, command và lượt tưới theo từng device; không chờ phản hồi HTTP từ ESP32.               |
| `db/init/02-schema.sql`                    | Index `uq_watering_log_single_running` dùng `((1))`, chỉ cho một lượt RUNNING toàn hệ thống. Migration mới phải thay bằng unique theo device cho các dòng RUNNING. |
| Lịch tưới / monitor / thống kê / thông báo | Thêm device vào đầu vào, truy vấn, khóa và job; không dùng lượt đang chạy toàn cục hoặc telemetry mới nhất toàn hệ thống.                                          |
| WebSocket / đăng ký thiết bị               | Chưa thấy lớp triển khai trong source Java hiện tại; cần bổ sung, không giả định firmware đã cung cấp.                                                             |

Không chỉ đổi URL controller thành có `{deviceId}`: cả persistence,
concurrency, scheduler và cách tương quan ACK đều phải tách theo device.
Trước triển khai cần rà lại source nếu backend đã có thay đổi sau tài liệu này.

## 12. Broker và giới hạn hiện tại

Firmware đang dùng `WiFiClient` MQTT TCP, chưa dùng TLS; username/password
lấy từ secrets.h, chưa có cấp credential riêng qua trang thiết lập. Không
có device token hoặc API chứng minh sở hữu được gửi trong message.

Để vận hành nhiều thiết bị có phân quyền, phía broker/backend cần kế hoạch
xác thực và ACL: ESP32 chỉ đọc commands của mình và ghi telemetry/acks/status
của mình; backend có quyền tương ứng. ACL cần gắn với danh tính đã xác thực,
không chỉ tin Device ID/client ID do client tự khai báo. Nếu cần TLS hoặc
credential riêng cấp động thì phải thống nhất thay đổi firmware bổ sung.

Điều kiện kiểm thử tích hợp: broker phải truy cập được từ ESP32 và backend,
topic/ACL khớp, SNTP truy cập được cho lệnh bật/tự động. Lần đọc log board
gần nhất trước khi viết tài liệu còn báo MQTT `state: -2`; đó là tình trạng
tại lần kiểm tra, không phải bảo đảm broker hiện vẫn lỗi. Build và test
logic đã qua, nhưng luồng broker → ESP32 → ACK chưa được xác nhận trên board.

## 13. Thứ tự triển khai và nghiệm thu backend

1. Tạo schema device/state/command; migration dữ liệu legacy và index per-device.
2. Làm đăng ký thiết bị trên FE/backend với cùng ID đã nhập trên ESP32.
3. Nhận và định tuyến ba topic; kiểm tra hai board khác ID không trộn dữ liệu.
4. Gửi `pump_off` trước để thử đường command/ACK mà không cần giờ mạng.
5. Gửi `pump_on` còn hạn với duration ngắn; kiểm tra ACK, countdown và status
   dừng. Không đánh dấu hoàn tất chỉ dựa vào ACK bật.
6. Thử hết nước, cooldown, bơm đang chạy, sai JSON, sai duration, hết hạn và
   chưa đồng bộ giờ; kiểm tra mã lỗi và cách retry đúng ở mục 6.
7. Gửi trùng commandId, mất ACK, ACK đến muộn, reset giữa lệnh; không tạo
   thêm lượt tưới hoặc kéo dài timer do retry.
8. Ngắt mạng/broker, kiểm tra Will/freshness, reconnect và subscribe lại.
   Retained status không tạo sự kiện tưới mới; telemetry gửi bù không ghi
   đè trạng thái bơm hiện tại.
9. Cho hai thiết bị tưới đồng thời; dừng một thiết bị không ảnh hưởng thiết
   bị còn lại. Lịch tưới và thông báo phải đi đúng device/user.
10. Kiểm tra quyền HTTP và WebSocket; user không được điều khiển/xem thiết bị
    của người khác chỉ bằng cách sửa deviceId trong URL.

## 14. Source để đối chiếu

| Source                                                       | Nội dung chuẩn                                                       |
| ------------------------------------------------------------ | -------------------------------------------------------------------- |
| [wifi_setup.cpp](../src/wifi_setup.cpp)                      | Validate ID, NVS, AP và trang cấu hình.                              |
| [cloud.cpp](../src/cloud.cpp)                                | Topic, publish/subscribe, ACK/status/Will, SNTP, hàng đợi telemetry. |
| [mqtt_command.cpp](../src/mqtt_command.cpp)                  | Parse JSON, định dạng ID lệnh, duration và expiresAt.                |
| [command_history.cpp](../src/command_history.cpp)            | Lịch sử 16 lệnh và xử lý reset/lỗi flash.                            |
| [pump_control.cpp](../src/pump_control.cpp)                  | Mode, timer, an toàn và tưới tự động.                                |
| [main.cpp](../src/main.cpp), [config.h](../include/config.h) | Lấy mẫu, bỏ mẫu lỗi và các ngưỡng/thời gian.                         |
| [secrets.example.h](../include/secrets.example.h)            | Các cấu hình broker firmware cần.                                    |
| [mqtt-control.md](mqtt-control.md)                           | Hợp đồng MQTT và cách chạy kiểm tra logic firmware.                  |
| [wifi-setup.md](wifi-setup.md)                               | Hướng dẫn cấu hình thiết bị cho người dùng.                          |

Nếu cần thêm measuredAt/sampleId, commandId trong status, bootId, ghép nối
xác thực hay cấu hình broker từ FE, cần bàn giao yêu cầu thay đổi firmware;
backend không thể suy ra chính xác các thông tin chưa có trong payload.
