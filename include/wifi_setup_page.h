#ifndef WIFI_SETUP_PAGE_H
#define WIFI_SETUP_PAGE_H

#include <Arduino.h>

static const char WIFI_SETUP_PAGE[] PROGMEM = R"HTML(
<!doctype html>
<html lang="vi">
    <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="theme-color" content="#173f35">
        %REFRESH%
        <title>
            Thiết lập Wi-Fi · Smart Garden
        </title>
        <style>
            :root {
                color-scheme: light;
                --ink: #173f35;
                --muted: #64776e;
                --line: #e2e9df;
                --green: #24634a;
            }

            * {
                box-sizing: border-box;
            }

            body {
                margin: 0;
                background: #f2f4ed;
                color: var(--ink);
                font: 15px/1.6 system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
            }

            .shell {
                max-width: 1040px;
                margin: auto;
                padding: 32px 28px 22px;
            }

            .brand {
                display: flex;
                align-items: center;
                gap: 10px;
                font-weight: 750;
                letter-spacing: -.5px;
                font-size: 20px;
            }

            .mark {
                display: grid;
                place-items: center;
                width: 36px;
                height: 36px;
                background: var(--ink);
                border-radius: 12px;
                color: #dbe9ac;
            }

            .mark svg {
                width: 23px;
                height: 23px;
            }

            main {
                display: grid;
                grid-template-columns: 1fr 1.05fr;
                gap: 64px;
                align-items: center;
                padding: 54px 0 42px;
            }

            .eyebrow {
                display: inline-flex;
                align-items: center;
                gap: 8px;
                font-size: 11px;
                letter-spacing: 1.8px;
                font-weight: 750;
                text-transform: uppercase;
            }

            .dot {
                width: 7px;
                height: 7px;
                border-radius: 50%;
                background: #7a9957;
            }

            h1 {
                font-size: clamp(34px, 4.5vw, 49px);
                line-height: 1.16;
                letter-spacing: -1.8px;
                margin: 20px 0;
            }

            h1 em {
                font-style: normal;
                color: #6c8756;
            }

            .intro {
                color: var(--muted);
                max-width: 340px;
                margin: 0 0 28px;
                font-size: 16px;
            }

            .garden {
                width: 100%;
                max-width: 340px;
                height: 150px;
                display: block;
                margin: 22px 0;
            }

            .steps {
                padding: 0;
                list-style: none;
                display: flex;
                gap: 20px;
                font-size: 12px;
                color: var(--muted);
            }

            .steps li {
                display: flex;
                align-items: center;
                gap: 7px;
            }

            .steps b {
                display: grid;
                place-items: center;
                width: 23px;
                height: 23px;
                border: 1px solid #ccd8c5;
                border-radius: 50%;
                color: var(--ink);
                font-size: 11px;
            }

            .steps li:first-child b {
                background: var(--ink);
                border-color: var(--ink);
                color: white;
            }

            .card {
                background: #fff;
                border: 1px solid var(--line);
                border-radius: 24px;
                padding: 30px;
                box-shadow: 0 18px 55px #234b3210;
            }

            .card-top {
                display: flex;
                align-items: center;
                justify-content: space-between;
                gap: 12px;
                margin-bottom: 22px;
            }

            .wifi-icon {
                background: #f0f4e9;
                border-radius: 14px;
                width: 48px;
                height: 48px;
                display: grid;
                place-items: center;
            }

            .wifi-icon svg {
                width: 25px;
                height: 25px;
            }

            .tag {
                font-size: 11px;
                color: #57714e;
                background: #f0f4e9;
                padding: 5px 10px;
                border-radius: 30px;
                font-weight: 650;
            }

            h2 {
                font-size: 24px;
                line-height: 1.3;
                letter-spacing: -.7px;
                margin: 0 0 7px;
            }

            .description {
                color: var(--muted);
                margin: 0 0 20px;
                font-size: 14px;
            }

            .status {
                display: flex;
                align-items: flex-start;
                gap: 10px;
                border: 1px solid #e0e8d6;
                background: #f4f7ef;
                border-radius: 12px;
                padding: 12px;
                margin: 0 0 22px;
                font-size: 13px;
                color: #506346;
            }

            .status-dot {
                flex-shrink: 0;
                margin-top: 6px;
                width: 7px;
                height: 7px;
                border-radius: 50%;
                background: currentColor;
            }

            .status.error {
                background: #fff4ef;
                border-color: #f0d9cd;
                color: #98512e;
            }

            .status.success {
                background: #ecf6ef;
                border-color: #cfe5d5;
                color: #24634a;
            }

            .status.busy .status-dot {
                width: 13px;
                height: 13px;
                margin-top: 4px;
                border: 2px solid #c8d8bf;
                border-top-color: var(--green);
                background: none;
                animation: spin 1s linear infinite;
            }

            @keyframes spin {
                to {
                    transform: rotate(360deg);
                }

            }

            label {
                display: block;
                font-size: 13px;
                font-weight: 650;
                margin-bottom: 7px;
            }

            input, textarea {
                font: inherit;
                width: 100%;
                padding: 13px 14px;
                background: #fbfcfa;
                border: 1px solid #d9e2d6;
                border-radius: 11px;
                color: var(--ink);
                outline: none;
                min-width: 0;
            }

            input::placeholder {
                color: #94a08f;
                font-size: 14px;
            }

            input:focus, textarea:focus {
                border-color: #4d805a;
                box-shadow: 0 0 0 3px #4d805a18;
            }

            .field {
                margin-bottom: 18px;
            }

            .password {
                position: relative;
            }

            .password input {
                padding-right: 65px;
            }

            .toggle {
                position: absolute;
                right: 5px;
                top: 5px;
                bottom: 5px;
                border: 0;
                background: transparent;
                color: #526c50;
                padding: 0 12px;
                font: 600 12px system-ui;
                cursor: pointer;
            }

            .hint {
                font-size: 12px;
                color: var(--muted);
                margin: 7px 0 0;
            }

            .apply-config {
                display: inline-flex;
                align-items: center;
                justify-content: center;
                gap: 10px;
                width: 100%;
                min-height: 44px;
                margin-top: 6px;
                padding: 9px 14px;
                border: 1px solid #cbded0;
                border-radius: 11px;
                background: #edf5ee;
                color: #245c42;
                font: 650 13px/1.4 system-ui, sans-serif;
                cursor: pointer;
                transition: background .15s;
            }

            .apply-config:hover, .apply-config:active {
                background: #e1efe3;
            }

            .apply-config:disabled {
                opacity: .55;
                cursor: default;
            }

            #mqtt-config-result:empty { display: none; }
            #mqtt-config-result[data-level="success"] { color: #24634a; }
            #mqtt-config-result[data-level="error"] { color: #98512e; }

            .submit {
                width: 100%;
                display: flex;
                justify-content: center;
                align-items: center;
                gap: 14px;
                padding: 14px;
                border: 0;
                border-radius: 11px;
                background: var(--green);
                color: white;
                font: 650 14px system-ui;
                cursor: pointer;
                transition: background .15s;
            }

            .submit:hover {
                background: #174c37;
            }

            .submit:disabled {
                opacity: .6;
                cursor: wait;
            }

            button:focus-visible {
                outline: 3px solid #91ab72;
                outline-offset: 3px;
            }

            fieldset {
                border: 0;
                padding: 0;
                margin: 0;
                min-width: 0;
            }

            fieldset:disabled {
                opacity: .65;
            }

            .note {
                border-top: 1px solid var(--line);
                padding-top: 18px;
                margin: 22px 0 0;
                color: var(--muted);
                font-size: 12px;
            }

            .address {
                display: flex;
                flex-wrap: wrap;
                justify-content: space-between;
                gap: 6px;
                margin-top: 20px;
                font-size: 11px;
                color: #7b8976;
            }

            .address code {
                font: 12px ui-monospace, monospace;
                color: #52674c;
            }

            footer {
                border-top: 1px solid #dfe6d8;
                padding-top: 18px;
                display: flex;
                justify-content: space-between;
                gap: 12px;
                font-size: 11px;
                color: #7b8976;
            }

            @media (max-width: 700px) {
                .shell {
                    max-width: 480px;
                    padding: 22px 20px;
                }

                main {
                    grid-template-columns: 1fr;
                    gap: 24px;
                    padding: 30px 0;
                }

                .garden, .steps {
                    display: none;
                }

                h1 {
                    font-size: 36px;
                    margin: 14px 0;
                }

                .intro {
                    margin: 0;
                    max-width: none;
                    font-size: 14px;
                }

                .card {
                    padding: 24px;
                    border-radius: 20px;
                }

                .card-top {
                    margin-bottom: 18px;
                }

                footer {
                    font-size: 10px;
                }

                .eyebrow {
                    font-size: 10px;
                }

            }

            @media (prefers-reduced-motion: reduce) {
                * {
                    animation: none!important;
                    transition: none!important;
                }

            }
        </style>
    </head>
    <body>
        <div class="shell">
            <header class="brand">
                <span class="mark">
                    <svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
                        <path
                            d="M16 27V15M16 21C7 22 4 16 5 10c8-1 12 3 11 11ZM16 16C15 7 21 3 28 4c1 8-4 13-12 12Z"
                            stroke="currentColor"
                            stroke-width="1.8"
                            stroke-linecap="round"
                            stroke-linejoin="round"
                        />
                    </svg>
                </span>
                Smart Garden
            </header>
            <main>
                <section>
                    <span class="eyebrow">
                        <span class="dot">
                        </span>
                        Một bước để bắt đầu
                    </span>
                    <h1>
                        Kết nối hôm nay
                        <br>
                        <em>
                            Vườn xanh mỗi ngày
                        </em>
                    </h1>
                    <p class="intro">
                        Đưa khu vườn của bạn lên mạng để theo dõi và chăm sóc cây dễ dàng hơn.
                    </p>
                    <svg class="garden" viewBox="0 0 340 150" fill="none" aria-hidden="true">
                        <ellipse cx="166" cy="137" rx="136" ry="7" fill="#e2e8d8"/>
                        <path d="M93 100V50m0 38C57 90 50 67 54 48c27-2 42 13 39 40Z" stroke="#62815a" stroke-width="2"/>
                        <path
                            d="M94 64C89 31 112 18 138 22c1 29-16 46-44 42Z"
                            fill="#c4d3a7"
                            stroke="#62815a"
                            stroke-width="2"
                        />
                        <path d="m67 102 9 34h36l9-34Z" fill="#a8b88c"/>
                        <path
                            d="M237 102V57m0 29c-28 1-38-19-34-35 23-1 36 12 34 35Z"
                            fill="#d9e3c7"
                            stroke="#62815a"
                            stroke-width="2"
                        />
                        <path
                            d="M238 70c-3-28 14-40 36-37 0 24-12 38-36 37Z"
                            fill="#b3c68f"
                            stroke="#62815a"
                            stroke-width="2"
                        />
                        <path d="m212 104 7 32h36l7-32Z" fill="#e1c3a5"/>
                        <rect x="152" y="88" width="37" height="48" rx="9" fill="#fff" stroke="#bac9a9"/>
                        <path
                            d="M161 104q10-10 19 0m-15 5q5-5 11 0"
                            stroke="#62815a"
                            stroke-width="2"
                            stroke-linecap="round"
                        />
                        <circle cx="171" cy="115" r="2" fill="#62815a"/>
                    </svg>
                    <ol class="steps">
                        <li>
                            <b>
                                1
                            </b>
                            Kết nối Wi-Fi
                        </li>
                        <li>
                            <b>
                                2
                            </b>
                            Lưu thiết lập
                        </li>
                        <li>
                            <b>
                                3
                            </b>
                            Sẵn sàng
                        </li>
                    </ol>
                </section>
                <section class="card" aria-labelledby="setup-title">
                    <div class="card-top">
                        <span class="wifi-icon">
                            <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
                                <path
                                    d="M3 8a14 14 0 0 1 18 0M6 12a9 9 0 0 1 12 0m-9 4a4 4 0 0 1 6 0"
                                    stroke="currentColor"
                                    stroke-width="1.8"
                                    stroke-linecap="round"
                                />
                                <circle cx="12" cy="20" r="1.4" fill="currentColor"/>
                            </svg>
                        </span>
                        <span class="tag">
                            Wi-Fi 2.4 GHz
                        </span>
                    </div>
                    <h2 id="setup-title">
                        %TITLE%
                    </h2>
                    <p class="description">
                        Nhập Wi-Fi và cấu hình MQTT do dashboard cấp cho thiết bị.
                    </p>
                    <div class="status %STATE%" role="status" aria-live="polite">
                        <span class="status-dot">
                        </span>
                        <span>
                            %MESSAGE%
                        </span>
                    </div>
                    <form method="post" action="/wifi/save" id="setup-form">
                        <fieldset %DISABLED%>
                            <div class="field">
                                <label for="mqtt-config">Cấu hình sao chép từ dashboard</label>
                                <textarea id="mqtt-config" rows="2" autocomplete="off" spellcheck="false"
                                          placeholder="Dán cấu hình rồi bấm Điền"></textarea>
                                <button id="apply-mqtt-config" class="apply-config" type="button">
                                    <span aria-hidden="true">↓</span>
                                    Điền cấu hình
                                </button>
                                <p id="mqtt-config-result" class="hint" role="status"></p>
                            </div>
                            <div class="field">
                                <label for="device-id">
                                    Device ID
                                </label>
                                <input
                                    id="device-id"
                                    name="deviceId"
                                    value="%DEVICE_ID%"
                                    maxlength="32"
                                    pattern="[A-Za-z0-9_\-]{1,32}"
                                    title="1–32 ký tự: chữ không dấu, số, dấu gạch ngang hoặc gạch dưới"
                                    placeholder="Ví dụ: vuon-ban-cong-01"
                                    autocomplete="off"
                                    autocapitalize="none"
                                    spellcheck="false"
                                    required
                                >
                                <p class="hint">
                                    Nhập ID trùng với thiết bị trên hệ thống. Mỗi ESP32 dùng một ID riêng.
                                </p>
                            </div>
                            <div class="field">
                                <label for="ssid">
                                    Tên Wi-Fi
                                </label>
                                <input
                                    id="ssid"
                                    name="ssid"
                                    value="%SSID%"
                                    maxlength="32"
                                    placeholder="Nhập chính xác tên mạng Wi-Fi"
                                    autocomplete="off"
                                    autocapitalize="none"
                                    spellcheck="false"
                                    required
                                >
                            </div>
                            <div class="field">
                                <label for="password">
                                    Mật khẩu
                                </label>
                                <div class="password">
                                    <input
                                        id="password"
                                        name="password"
                                        type="password"
                                        maxlength="64"
                                        placeholder="Mật khẩu mạng Wi-Fi"
                                        autocomplete="new-password"
                                    >
                                    <button class="toggle" id="toggle" type="button" aria-controls="password" aria-pressed="false">
                                        Hiện
                                    </button>
                                </div>
                                <p class="hint">
                                    Để trống nếu mạng không có mật khẩu.
                                </p>
                            </div>
                            <div class="field">
                                <label for="mqtt-host">Máy chủ MQTT</label>
                                <input id="mqtt-host" name="mqttHost" value="%MQTT_HOST%" maxlength="253"
                                       autocomplete="off" autocapitalize="none" spellcheck="false" required>
                            </div>
                            <div class="field">
                                <label for="mqtt-port">Cổng MQTT</label>
                                <input id="mqtt-port" name="mqttPort" value="%MQTT_PORT%" type="number"
                                       min="1" max="65535" required>
                            </div>
                            <div class="field">
                                <label for="mqtt-password">Mật khẩu MQTT</label>
                                <input id="mqtt-password" name="mqttPassword" type="text" maxlength="128"
                                       autocomplete="off" autocapitalize="none" spellcheck="false">
                                <p class="hint">Username MQTT là Device ID. %MQTT_PASSWORD_HINT%</p>
                            </div>
                            <button class="submit" type="submit" id="connect">
                                Kết nối và lưu
                                <span aria-hidden="true">
                                    →
                                </span>
                            </button>
                        </fieldset>
                    </form>
                    <p class="note">
                        Wi-Fi, Device ID và MQTT được lưu sau khi kết nối thành công.
                    </p>
                    <div class="address">
                        <span>
                            Địa chỉ thiết lập
                        </span>
                        <code>
                            http://%IP%
                        </code>
                    </div>
                </section>
            </main>
            <footer>
                <span>
                    SMART GARDEN · Chăm cây thông minh
                </span>
                <span>
                    Thiết lập ngay trên thiết bị
                </span>
            </footer>
        </div>
        <script>
            const password = document.getElementById('password');
            const toggle = document.getElementById('toggle');
            const configuration = document.getElementById('mqtt-config');
            const configurationResult = document.getElementById('mqtt-config-result');
            document.getElementById('apply-mqtt-config').addEventListener('click', () => {
                const fields = {};
                const labels = /(?:^|\s)(Device ID|Broker|Cổng|Username|Mật khẩu):\s*(\S+)/g;
                for (const match of configuration.value.matchAll(labels)) fields[match[1]] = match[2];
                const valid = fields['Device ID'] && fields.Broker && fields['Cổng'] && fields['Mật khẩu']
                    && fields.Username === fields['Device ID'];
                configurationResult.dataset.level = valid ? 'success' : 'error';
                configurationResult.textContent = valid
                    ? 'Đã điền cấu hình MQTT.' : 'Cấu hình chưa đầy đủ. Sao chép lại từ dashboard.';
                if (!valid) return;
                document.getElementById('device-id').value = fields['Device ID'];
                document.getElementById('mqtt-host').value = fields.Broker;
                document.getElementById('mqtt-port').value = fields['Cổng'];
                document.getElementById('mqtt-password').value = fields['Mật khẩu'];
                configuration.value = '';
            });

            toggle.addEventListener('click', () => {
                const show = password.type === 'password';

                password.type = show ? 'text' : 'password';
                toggle.textContent = show ? 'Ẩn' : 'Hiện';
                toggle.setAttribute('aria-pressed', String(show));
            });

            password.addEventListener('input', () => {
                password.setCustomValidity('');
            });

            document.getElementById('setup-form').addEventListener('submit', (event) => {
                if (password.value.length > 0 && password.value.length < 8) {
                    event.preventDefault();
                    password.setCustomValidity(
                        'Mật khẩu cần ít nhất 8 ký tự, hoặc để trống với mạng mở.'
                    );
                    password.reportValidity();
                    return;
                }

                const button = document.getElementById('connect');

                button.disabled = true;
                button.textContent = 'Đang gửi thiết lập…';
            });
        </script>
    </body>
</html>
)HTML";

#endif
