

| Method | Endpoint | Chức năng |
| --- | --- | --- |
| `GET` | `/api/pump` | Đọc trạng thái bơm từ ESP32 |
| `POST` | `/api/pump/on` | Bật bơm ở chế độ thủ công |
| `POST` | `/api/pump/off` | Tắt bơm và giữ chế độ thủ công |
| `POST` | `/api/pump/auto` | Trả ESP32 về chế độ tự động, mở khóa nếu đang `automatic_locked` |

Trường `mode` trong response có các giá trị: `automatic`, `automatic_locked`,
`manual_on`, `manual_off`. Giá trị `automatic_locked` nghĩa là tưới tự động bị khóa
vì độ ẩm đất không tăng sau khi tưới (luật R4 trong [irrigation-rules.md](irrigation-rules.md)).



- Khi `PUMP_API_KEY` được cấu hình trong `include/secrets.h`, Backend phải gửi
giá trị giống hệt trong header `X-API-Key`. 
- `PUMP_API_KEY` để bảo vệ API của ESP32, tránh thiết bị khác trong cùng Wi‑Fi tự ý bật bơm.

```bash
curl -X POST http://<esp32-ip>/api/pump/on \
  -H "X-API-Key: <pump-api-key>"
```

