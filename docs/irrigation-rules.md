# Rulebase tưới tự động cho chậu cà chua

Code: `aiot/rulebase/include/irrigation_rules.h`, `aiot/rulebase/src/irrigation_rules.cpp`, điều khiển bơm trong `src/pump_control.cpp`.
`src/main.cpp` chuyển mẫu thời tiết và thời gian UTC vào bộ điều khiển. Điều khiển từ backend dùng MQTT theo [giao thức hiện tại](mqtt-control.md), không dùng HTTP trực tiếp tới ESP32.
Mọi ngưỡng nằm trong `include/config.h`.

## Trước khi dùng

1. Đo lưu lượng bơm: bơm vào cốc đong 30 giây, lấy số ml chia 30, ghi vào `PUMP_FLOW_ML_PER_SEC`.
2. Ghi thể tích chậu vào `POT_VOLUME_L`.
3. Hiệu chuẩn cảm biến đất: đọc raw khi vừa tưới đẫm (ghi vào `SOIL_WET_VALUE`) và khi cây bắt đầu rũ lá (ghi vào `SOIL_DRY_VALUE`).

## Bảng 1. Luật quyết định

Xét từ trên xuống, luật đầu tiên khớp được dùng.

| # | Điều kiện | Hành động |
|---|---|---|
| R1 | Bồn hết nước | Không tưới |
| R2 | Raw độ ẩm đất ngoài `[SOIL_WET_VALUE - 300, SOIL_DRY_VALUE + 300]` | Không tưới |
| R3 | Nước đã tưới hôm nay ≥ `IRRIGATION_DAILY_MAX_ML` | Không tưới |
| R4 | Đã tưới ≥ 300 ml trong một lần mà độ ẩm đất tăng < 3 % | Dừng và khóa tưới tự động |
| R5 | Đang trong thời gian ngấm sau một xung bơm | Chờ |
| R6 | S ≥ 75 % | Không tưới (quá ướt) |
| R7 | 65 % ≤ S < 75 % | Không tưới (đủ ẩm) |
| R8 | 45 % ≤ S < 65 % và (T > 30 °C hoặc L > 40.000 lux) | Tưới mức A |
| R9 | 45 % ≤ S < 65 % | Không tưới |
| R10 | Ban đêm (18h–6h) và S ≥ 30 % | Chờ đến sáng |
| R11 | 30 % ≤ S < 45 % | Tưới mức B |
| R12 | S < 30 % | Tưới mức C, kể cả ban đêm |

R4 và R5 được kiểm tra trong lúc một lần tưới đang chạy. Các luật còn lại được kiểm tra trước khi bắt đầu tưới.
Sau mỗi lần tưới, hệ thống chờ ít nhất 20 phút (`IRRIGATION_SESSION_INTERVAL`) rồi mới xét luật lại.

## Bảng 2. Lượng nước cơ bản (chậu 10 L)

| Mức | Lượng |
|---|---|
| A | 150 ml |
| B | 300 ml |
| C | 500 ml |

## Bảng 3. Hệ số thời tiết

| Biến | Khoảng | Hệ số |
|---|---|---|
| Nhiệt độ | < 15 °C / 15–25 / 25–30 / 30–35 / > 35 | 0.6 / 1.0 / 1.2 / 1.4 / 1.5 |
| Độ ẩm không khí | < 50 % / 50–80 / > 80 | 1.2 / 1.0 / 0.8 |
| Ánh sáng | < 10k lux / 10k–40k / > 40k | 0.8 / 1.0 / 1.2 |

Cảm biến thời tiết nào lỗi thì hệ số của nó bằng 1.0. Tích ba hệ số được giới hạn trong khoảng [0.5, 1.8].

## Công thức

```
V = V_base × (POT_VOLUME_L / 10) × hệ_số_thời_tiết
V = min(V, IRRIGATION_DAILY_MAX_ML - đã_tưới_hôm_nay)
```

Nước được bơm thành từng xung tối đa 150 ml. Thời gian mỗi xung bằng `ml / PUMP_FLOW_ML_PER_SEC`.
Giữa hai xung, hệ thống chờ ngấm 60 giây rồi đọc lại độ ẩm đất. Khi độ ẩm đạt 65 %, lần tưới dừng sớm.

Ví dụ: S = 35 %, T = 31 °C, H = 55 %, L = 45.000 lux. Luật R11 khớp, hệ số là 1.4 × 1.0 × 1.2 = 1.68,
nên V = 300 × 1.68 ≈ 504 ml. Lượng này được bơm thành 4 xung: 150 + 150 + 150 + 54 ml.

## Mở khóa sau lỗi R4

Khi R4 khóa tưới tự động, `GET /api/devices/{deviceId}/pump/status` của backend trả về `"mode":"automatic_locked"` và `stopReason` là `SOIL_NO_RESPONSE`.
Kiểm tra ống nước và vị trí cảm biến đất, rồi gọi `POST /api/devices/{deviceId}/pump/auto` với JWT để mở khóa. Lệnh trả `202`; theo dõi ACK qua `/api/devices/{deviceId}/commands/{commandId}`. Khoảng nghỉ 20 phút giữa các phiên vẫn được giữ sau khi mở khóa.

## Tích hợp điều khiển MQTT

- Chỉ `pump_control.cpp` điều khiển relay cho cả lệnh MQTT và phiên tưới tự động.
- `pump_on` chạy theo `durationSeconds` (1–900 giây). Bơm đang chạy thì từ chối lệnh bật mới. Lệnh thủ công được tính vào lượng nước đã dùng, nhưng hạn mức ngày chỉ chặn tưới tự động.
- `pump_off` hủy toàn bộ phiên đang chạy hoặc đang chờ ngấm và giữ `manual_off`.
- `pump_auto` không kéo dài thời hạn của lượt bơm đang chạy. Giới hạn tối đa 15 phút của main được giữ; mỗi xung tự động thường ngắn hơn nhiều (150 ml ở 20 ml/s là 7,5 giây).
- Cảm biến đất lỗi hoặc đất đạt 65% dừng phiên trong lần kiểm tra tiếp theo (tối đa khoảng 1 giây). Hết nước và hết thời lượng được kiểm tra mỗi vòng lặp.
- Giờ đêm tính từ UTC cộng GMT+7, độc lập với cấu hình SNTP của MQTT. Khi chưa có giờ mạng, không áp dụng luật giữ ban đêm; hạn mức ngày dùng cửa sổ 24 giờ từ lúc bật.
- Bộ đếm nước và khóa R4 lưu trong RAM, được đặt lại khi khởi động lại board. Lượng nước là ước tính theo lưu lượng cấu hình, chưa phải số đo từ cảm biến lưu lượng.
- Backend ghi mỗi xung bật/tắt thành một lượt tưới. `remainingSeconds` là thời gian còn lại của xung, không phải tổng thời gian phiên gồm cả chờ ngấm.
- Dashboard cũ trong `frontend` vẫn mô tả ngưỡng 30%/45% và HTTP điều khiển trực tiếp; chưa phản ánh rulebase/MQTT. Dùng API backend để kiểm tra nhánh này.

## Chạy test

Từ thư mục gốc repo:

```bash
g++ -std=c++17 -Iinclude -Iaiot/rulebase/include aiot/rulebase/test/test_irrigation_rules.cpp aiot/rulebase/src/irrigation_rules.cpp -o test_irrigation_rules
./test_irrigation_rules
```

Giá trị kỳ vọng trong test dựa trên hằng số mặc định trong `config.h`. Đổi hằng số thì sửa test theo.
