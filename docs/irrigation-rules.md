# Rulebase tưới tự động cho chậu cà chua

Code: `include/irrigation_rules.h`, `src/irrigation/irrigation_rules.cpp`, điều khiển bơm trong `src/main.cpp`.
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

Khi R4 khóa tưới tự động, `GET /api/pump` trả về `"mode":"automatic_locked"`.
Kiểm tra ống nước và vị trí cảm biến đất, rồi gọi `POST /api/pump/auto` để mở khóa.

## Chạy test

Từ thư mục gốc repo:

```bash
g++ -std=c++17 -Iinclude test/host/test_irrigation_rules.cpp src/irrigation/irrigation_rules.cpp -o test_irrigation_rules
./test_irrigation_rules
```

Giá trị kỳ vọng trong test dựa trên hằng số mặc định trong `config.h`. Đổi hằng số thì sửa test theo.
