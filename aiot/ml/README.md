# Mô hình dự báo độ ẩm đất (pre-train bằng dữ liệu public)

Mô hình dự báo độ ẩm đất thay đổi bao nhiêu sau 1 h, 3 h và 6 h:
`dsoil_{h}h = soil(t + h) - soil(t)`, trên thang 0–100 % của dự án.
Đầu vào gồm cảm biến hiện tại, lịch sử gần và lượng nước định tưới.
Thiết lập mục tiêu: một cây cà chua trong chậu 10 L **trong nhà**. Không có mưa, không dùng thời tiết
ngoài trời: mọi feature lấy từ chính ESP32 (DHT11, BH1750, cảm biến đất, bơm).
Mô hình được train trước bằng 2 bộ dữ liệu cà chua public, sau đó train tiếp bằng dữ liệu thật của chậu:

- **Stuard** (ruộng ở Ý): có lượng nước tưới thật, ánh sáng phải mock.
- **Zenodo** (nhà kính ở Cáp Nhĩ Tân): có ánh sáng thật, không có nhật ký tưới, nên chỉ dạy cách đất khô dần.

## Chạy

Từ thư mục `aiot/ml/` (Python 3.11):

```bash
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements.txt   # Linux/macOS: .venv/bin/python
.venv/Scripts/python download_data.py    # Stuard + Open-Meteo (kiểm SHA-256) + file cảm biến Zenodo (~6 MB)
.venv/Scripts/python clean_stuard.py     # -> data/processed/stuard_clean.csv
.venv/Scripts/python clean_zenodo.py     # -> data/processed/zenodo_clean.csv
.venv/Scripts/python build_features.py   # -> data/processed/{stuard,zenodo}_features.csv
.venv/Scripts/python train_baseline.py   # -> models/dsoil_{1,3,6}h.txt, models/metadata.json, in kết quả test
.venv/Scripts/python recommend.py --demo "2023-08-20 06:00" --line 1   # gợi ý tưới, thử trên dữ liệu public
.venv/Scripts/python -m unittest test_recommend test_clean_zenodo   # test, không cần dữ liệu hay mô hình
```

`data/` và `models/` không commit; chạy lại các script để tạo.

## Nguồn dữ liệu

- **Stuard tomato**: Belli L., Davoli L., Oddi G., Preite L., Galaverni M., Ganino T.,
  Ferrari G. (2024). *IoT-based Data Collection in a Tomato Cultivation Under Different
  Irrigation Regimes*. Mendeley Data, V1, doi:10.17632/35wh56287y.1. Giấy phép
  [CC BY 4.0](http://creativecommons.org/licenses/by/4.0). Cà chua HEINZ 1301 ngoài đồng ở
  Parma (Ý), 29/06–13/09/2023, 3 line tưới 100 %, 60 % và 30 % nhu cầu nước, mẫu mỗi 10 phút.
  Dự án này đã biến đổi dữ liệu như mô tả bên dưới.
- **Open-Meteo Historical Weather API** (CC BY 4.0) tại vị trí thí nghiệm: bức xạ sóng ngắn
  (để mock ánh sáng) và mưa (để loại các đoạn ruộng bị mưa). Không phải feature của mô hình.
- **2023-2025 Tomato dataset**: Zenodo, doi:10.5281/zenodo.17217565, giấy phép CC BY 4.0. Cà chua
  (Guanghui 201, Jinzhu) trong nhà kính của Viện Khoa học Nông nghiệp Hắc Long Giang, Cáp Nhĩ Tân
  (Trung Quốc), 3 vụ: 05–07/2023, 09–11/2024, 04–06/2025. Cảm biến mỗi 30 phút ở 5–7 ô bón phân khác
  nhau. File zip 28 GB chủ yếu là ảnh: `download_data.py` chỉ đọc các file `sensor_data.xlsx` từ zip qua
  HTTP Range. Dự án này đã biến đổi dữ liệu như mô tả bên dưới.

## Làm sạch

| Vấn đề trong dữ liệu gốc | Xử lý |
| --- | --- |
| Dòng header lặp giữa file, giá trị `NULL` | bỏ dòng header, `NULL` thành rỗng |
| Thời điểm lệch nhau giữa các thiết bị | gom về lưới 10 phút (UTC) |
| Độ ẩm đất = 0 hoặc EC = 0 (mất tín hiệu) | bỏ |
| Điểm nhọn lệch > 5 % VWC so với trung vị trượt | bỏ |
| Khoảng trống ≤ 30 phút | nội suy, đánh dấu `soil_filled = 1` |
| VWC nhảy bậc > 2,5 % trong 10 phút khi không có nước (cảm biến bị xáo trộn, ví dụ sáng 11/7, 12/7, 24/7) | đánh dấu `soil_fault = 1` từ lúc sụt tới lần có nước tiếp theo, bỏ giá trị đất; target đi qua đoạn lỗi bị loại |
| Đồng hồ nước cộng dồn, có bước âm −1 | `cummax` rồi lấy hiệu từng bin |

Sụt mạnh ngay sau khi tưới được giữ lại: đó là nước thấm qua lớp cảm biến ở độ sâu 20 cm.

### Zenodo (`clean_zenodo.py`)

| Vấn đề | Xử lý |
| --- | --- |
| Giờ Trung Quốc (UTC+8) | đổi sang UTC |
| Mẫu 30 phút | nội suy về lưới 10 phút, chỉ giữa 2 lần đo liền nhau |
| Nhiệt độ và độ ẩm không khí cùng bằng 0 | logger mất tín hiệu, bỏ dòng; số 0 lẻ ở nhiệt độ, độ ẩm, độ ẩm đất cũng bỏ |
| Điểm nhọn lệch > 5 VWC so với trung vị trượt | bỏ |
| Ánh sáng không ghi đơn vị (0–70, ban trưa trung vị ~9) | coi là klux, nhân 1000 (`ZENODO_LIGHT_TO_LUX`) |
| Không có nhật ký tưới | độ ẩm đất tăng > 2 VWC trong 30 phút (`ZENODO_WATER_STEP_VWC`) là có nước không rõ lượng: ghi vào `rain_mm`, nên target trong 24 h trước và trong horizon bị loại như khi mưa ở Stuard. `irrigation_ml` = 0 |
| Chuỗi có độ ẩm đất gần như không đổi | biên độ p1–p99 < 15 VWC thì bỏ cả chuỗi (3/19 chuỗi), vì kéo về 0–100 % sẽ phóng đại nhiễu |

Độ ẩm đất đổi sang thang 0–100 % theo từng chuỗi (p1 → 0 %, p99 → 100 %), giống Stuard.
Vụ 2025 (`ZENODO_EXCLUDED_SEASON`) không dùng để train, để mô hình đã công bố tái tạo được.

## Ánh xạ sang dự án và dữ liệu mock

| Cột | Dự án | Nguồn | Ghi chú |
| --- | --- | --- | --- |
| `temp`, `air_humidity` | DHT11 | thật (EM500 CO2) | |
| `soil` | cảm biến đất 0–100 % | thật, đổi thang | Mỗi line một cảm biến, nên VWC p1 → 0 %, p99 → 100 % theo từng line, giống hiệu chuẩn `SOIL_DRY_VALUE`/`SOIL_WET_VALUE` |
| `irrigation_ml` | bơm | thật, đổi thang | Một hệ số cho cả 3 line: trung bình/ngày của line 1 (100 % nhu cầu) = `POT_DAILY_NEED_ML` (500 ml, chậu 10 L trong nhà) |
| `light` | BH1750 | **mock** | bức xạ Open-Meteo × 120 lux/(W/m²) × `INDOOR_LIGHT_FACTOR` (0,005): nắng gắt ≈ 540 lux, phòng xa cửa sổ; cộng `ROOM_LIGHT_LUX` (40 lux) từ 18h đến 1h giờ mặt trời, như đèn phòng đo được ở chậu thật (7–83 lux lúc 22h–0h30). Chưa có số đo ban ngày |
| `rain_mm` | không có (trong nhà) | Open-Meteo lịch sử | Chỉ dùng để loại target: mưa ≥ `RAIN_MIN_MM` (1 mm) trong 24 h trước hoặc trong horizon thì bỏ |
| `water_status` | phao | **mock** = 1 | ruộng không bao giờ hết nước |
| `pump_status` | relay | suy ra | 1 khi bin có tưới |

Mọi giả định nằm trong `config.py`.

## Feature

`build_features.py` (danh sách trong `FEATURES`, `FUTURE_FEATURES`):

- Hiện tại: `soil`, `temp`, `air_humidity`, `light`.
- Nhu cầu bốc hơi trong nhà: VPD (kPa, từ `temp` và `air_humidity`), VPD trung bình 24 h,
  ánh sáng trung bình 24 h. Thay cho ET0 ngoài trời.
- Lịch sử: `soil_delta_1h`, `soil_delta_3h`, nước tưới 1/6/24 h qua, giờ từ lần tưới gần nhất
  (tối đa 72).
- Giờ mặt trời (sin/cos) thay cho giờ đồng hồ, để mang cùng ý nghĩa ở Parma và ở Việt Nam.
  Khi tạo feature từ dữ liệu thật, truyền kinh độ của chậu vào `build()`.
- Cho mỗi horizon: nước định tưới (quyết định bơm).

## Kết quả baseline

Train: Stuard trước 15/08/2023 và Zenodo vụ 2023, 2024 (trọng số mỗi mẫu `ZENODO_WEIGHT` = 1).
Mẫu train ở thời điểm t dùng độ ẩm ở t + h làm nhãn, nên mẫu nào có nhãn rơi vào giai đoạn test thì
bị bỏ khỏi tập train. Dự báo được cắt để độ ẩm `soil(t + h)` luôn nằm trong 0–100 % (`clip_soil_delta`).
LightGBM có ràng buộc đơn điệu: tưới nhiều hơn thì dự báo không giảm.

MAE theo điểm độ ẩm (thang 0–100), **Stuard sau 15/08/2023** (3 ngày tưới và giai đoạn khô cuối mùa,
khoảng 10.400 mẫu mỗi mốc):

| Target | Persistence | Ridge | LightGBM | LightGBM khi có tưới | LightGBM khi không tưới |
| --- | --- | --- | --- | --- | --- |
| `dsoil_1h` | 0,77 | 0,72 | **0,46** | 7,49 (ridge 9,26) | 0,22 (persistence 0,37) |
| `dsoil_3h` | 2,08 | 1,49 | **1,23** | 14,38 (ridge 14,65) | 0,63 (persistence 0,91) |
| `dsoil_6h` | 3,72 | 2,52 | **2,09** | 17,62 (ridge 17,37) | 1,07 (persistence 1,65) |

## Gợi ý tưới

`recommend.py` dự báo độ ẩm đất cho từng lượng nước (0–500 ml, bước 25 ml) rồi in ra một gợi ý:

| Gợi ý | Khi nào |
| --- | --- |
| `water_now` | đất đang dưới `SOIL_DRY_PERCENT` |
| `water_soon` | đất chưa khô, nhưng dự báo xuống dưới `SOIL_DRY_PERCENT` trong 6 h tới nếu không tưới |
| `wait` | đất đủ ẩm, hoặc đã hết giới hạn nước trong ngày |

Lượng nước được chọn là lượng nhỏ nhất đưa độ ẩm sau 3 h về gần `SOIL_TARGET_PERCENT` nhất
(chênh trong 1 điểm coi như bằng nhau) mà không có mốc dự báo nào chạm `SOIL_WET_PERCENT`.
Các ngưỡng đọc trực tiếp từ `include/config.h`, nên luôn khớp với luật của firmware.

Với dữ liệu thật:

```bash
.venv/Scripts/python recommend.py readings.csv --longitude <kinh độ của chậu> --watered-today-ml 300
```

`readings.csv` cần các cột `recorded_at` (UTC), `temp`, `air_humidity`, `light`, `soil`,
`irrigation_ml` (ml đã bơm từ dòng trước), tối thiểu 3 h, nên có từ 24 h. Firmware hiện chỉ gửi
bơm bật/tắt, chưa gửi số ml. Không suy ra ml từ trạng thái bơm được: một xung bơm khoảng 7,5 s,
ngắn hơn chu kỳ lấy mẫu 20 s.

Script chỉ in gợi ý, không điều khiển bơm. Nó không biết phao báo nước và luật ban đêm. Khi có
tưới, sai số dự báo ở 3 h là khoảng 15 điểm, nên chỉ dùng lượng nước gợi ý để tham khảo.

## Hạn chế khi áp dụng cho chậu thật

- Ruộng ngoài đồng, cảm biến sâu 20 cm; chậu 10 L khô nhanh hơn và phản ứng với nước nhanh hơn.
  Chỉ dùng mô hình này làm điểm khởi đầu, rồi train tiếp bằng dữ liệu thật.
- Hệ số quy đổi nước (`POT_DAILY_NEED_ML`) là ước lượng, cần đo lại khi có dữ liệu chậu.
- Ánh sáng là dữ liệu mock, mới hiệu chỉnh theo đèn phòng ban đêm. Khi có số đo ban ngày, đặt lại
  `INDOOR_LIGHT_FACTOR` (cửa sổ, đèn trồng cây).
- Ruộng ngoài trời có gió và nắng trực tiếp; chậu trong nhà khô chậm hơn ở cùng VPD và ánh sáng.
- Tập test nhỏ: chỉ 3 ngày có tưới.
- Zenodo: đơn vị ánh sáng (klux) và độ ẩm đất (VWC) không được ghi, mình suy ra từ khoảng giá trị.
  Lần tưới nhỏ giọt chậm (độ ẩm tăng ≤ 2 VWC mỗi 30 phút) không bắt được, nên một ít mẫu "không tưới"
  thật ra có nước.
- Zenodo là nhà kính đất trồng, ánh sáng tới hàng chục nghìn lux; chậu thật đo được 7–83 lux.
