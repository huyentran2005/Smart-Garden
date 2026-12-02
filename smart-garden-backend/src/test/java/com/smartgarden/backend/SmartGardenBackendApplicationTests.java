package com.smartgarden.backend;

import com.smartgarden.backend.client.Esp32PumpClient;
import com.smartgarden.backend.client.Esp32Result;
import com.smartgarden.backend.dto.Esp32PumpStatusDto;
import com.smartgarden.backend.mqtt.MqttSensorSubscriber;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.service.WateringScheduleService;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import com.smartgarden.backend.entity.Device;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.smartgarden.backend.entity.WateringStatus.RUNNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "debug=false",
        "security.jwt-secret=integration-test-only-key-with-more-than-32-bytes",
        "devices.claim-secret=integration-test-claim-key",
        "security.cors-allowed-origins=http://localhost:5173",
        "watering.scheduler-interval-ms=3600000",
        "pump.monitor-interval-ms=3600000"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "SMART_GARDEN_TEST_DB_URL", matches = ".+")
class SmartGardenBackendApplicationTests {

    private static final ZoneId GARDEN_TIME = ZoneId.of("Asia/Ho_Chi_Minh");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("SMART_GARDEN_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("SMART_GARDEN_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("SMART_GARDEN_TEST_DB_PASSWORD"));
        registry.add("mqtt.client-id", () -> "smart-garden-test-" + UUID.randomUUID());
        registry.add("mqtt.port", () -> 1);
    }

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired MqttSensorSubscriber subscriber;
    @Autowired SensorReadingRepository readings;
    @Autowired WateringLogRepository logs;
    @Autowired WateringScheduleService schedules;

    @MockitoBean Esp32PumpClient pumpClient;

    @Test
    void registerLoginAndProtectRoutes() throws Exception {
        String email = randomEmail();
        register(email.toUpperCase(Locale.ROOT)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));
        register(email).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        jsonRequest(post("/api/auth/login"), """
                {"email":"%s","password":"wrong_password"}
                """.formatted(email)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/zones").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(options("/api/auth/login").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        request(get("/api/auth/me"), login(email)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void scopeDevicesZonesTelemetryStatisticsAndNotificationsToTheirOwner() throws Exception {
        String a = account();
        String b = account();
        String hardwareA = hardwareId();
        String hardwareB = hardwareId();
        send(hardwareA, hardwareB, "192.168.5.10", 99);
        claim(a, hardwareA, claimCode(hardwareA)).andExpect(status().isNotFound());
        send(hardwareA, hardwareA, "192.168.5.10", 20);
        String wrongCode = claimCode(hardwareA).equals("00000000") ? "FFFFFFFF" : "00000000";
        claim(a, hardwareA, wrongCode).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_CLAIM_CODE"));
        long deviceA = body(claim(a, hardwareA, claimCode(hardwareA))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.online").value(true))).path("id").asLong();
        assertThat(readings.findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(deviceA)).isEmpty();
        claim(b, hardwareA, claimCode(hardwareA)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_ALREADY_CLAIMED"));
        long deviceB = ownedDevice(b, hardwareB);
        String rename = """
                {"deviceId":%d,"displayName":"Updated"}
                """.formatted(deviceA);
        request(patch("/api/devices"), b, rename).andExpect(status().isNotFound());
        request(patch("/api/devices"), a, rename).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Updated"));

        createZone(b, deviceA).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
        long zoneA = zone(a, deviceA);
        long zoneB = zone(b, deviceB);
        createZone(a, deviceA).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_ALREADY_ASSIGNED"));
        send(hardwareA, hardwareA, "192.168.5.10", 21);
        send(hardwareB, hardwareB, "192.168.5.11", 33);
        for (String path : new String[] {"/api/zones", "/api/sensor-readings/latest", "/api/pump/status",
                "/api/schedules", "/api/weather/forecast", "/api/statistics/sensors?from=2026-01-01&to=2026-01-01"}) {
            request(get(path).queryParam("zoneId", Long.toString(zoneA)), b).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ZONE_NOT_FOUND"));
        }
        request(get("/api/zones"), a).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(zoneA));
        request(get("/api/zones?zoneId=" + zoneA), a).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(zoneA));
        String updateZone = """
                {"zoneId":%d,"name":"Updated zone"}
                """.formatted(zoneA);
        request(put("/api/zones?zoneId=" + zoneB), b, updateZone).andExpect(status().isNotFound());
        request(put("/api/zones"), a, updateZone).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated zone"));
        request(get("/api/sensor-readings/latest"), a).andExpect(status().isBadRequest());
        request(get("/api/zones/" + zoneA + "/sensor-readings/latest"), a).andExpect(status().isNotFound());
        request(get("/api/sensor-readings/latest?zoneId=" + zoneA), a).andExpect(status().isOk())
                .andExpect(jsonPath("$.temperature").value(21));
        LocalDate today = LocalDate.now(GARDEN_TIME);
        String dates = "?from=" + today + "&to=" + today;
        request(get("/api/statistics/sensors" + dates + "&zoneId=" + zoneA), a).andExpect(status().isOk())
                .andExpect(jsonPath("$.sampleCount").value(1)).andExpect(jsonPath("$.summary.temperature.max").value(21));
        request(get("/api/statistics/watering/runs" + dates + "&zoneId=" + zoneB), b).andExpect(status().isOk());
        clearInvocations(pumpClient);
        request(get("/api/dashboard/overview"), b).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].zone.id").value(zoneB))
                .andExpect(jsonPath("$[0].latestReading.temperature").value(33));
        verifyNoInteractions(pumpClient);
        request(get("/api/notifications?zoneId=" + zoneA), b).andExpect(status().isNotFound());

        request(delete("/api/devices?deviceId=" + deviceA), a).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_IN_USE"));
        request(delete("/api/zones?zoneId=" + zoneA), a).andExpect(status().isNoContent());
        assertThat(readings.findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(deviceA)).isPresent();
        request(delete("/api/devices?deviceId=" + deviceA), a).andExpect(status().isNoContent());
        assertThat(readings.findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(deviceA)).isEmpty();
        claim(b, hardwareA, claimCode(hardwareA)).andExpect(status().isCreated());
    }

    @Test
    void twoZonesCanRunConcurrentlyAndRunningZoneCannotBeDeleted() throws Exception {
        String token = account();
        long firstDevice = ownedDevice(token, hardwareId());
        long secondDevice = ownedDevice(token, hardwareId());
        long firstZone = zone(token, firstDevice);
        long secondZone = zone(token, secondDevice);
        var turningOn = new CyclicBarrier(2);
        var running = ConcurrentHashMap.<Long>newKeySet();
        when(pumpClient.getStatus(any())).thenAnswer(call -> {
            Device device = call.getArgument(0);
            return pumpState(running.contains(device.getId()));
        });
        when(pumpClient.turnOn(any())).thenAnswer(call -> {
            Device device = call.getArgument(0);
            turningOn.await(5, TimeUnit.SECONDS);
            running.add(device.getId());
            return pumpState(true);
        });
        when(pumpClient.turnOff(any())).thenAnswer(call -> {
            Device device = call.getArgument(0);
            running.remove(device.getId());
            return pumpState(false);
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> request(post("/api/pump/on"), token, "{\"zoneId\":" + firstZone + "}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.pumpRunning").value(true)));
            var second = executor.submit(() -> request(post("/api/pump/on"), token, "{\"zoneId\":" + secondZone + "}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.pumpRunning").value(true)));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(running).containsExactlyInAnyOrder(firstDevice, secondDevice);
        request(delete("/api/zones?zoneId=" + firstZone), token).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ZONE_PUMP_RUNNING"));
        request(post("/api/pump/off?zoneId=" + firstZone), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.pumpRunning").value(false));
        assertThat(running).containsExactly(secondDevice);
        assertThat(logs.existsByZoneIdAndStatus(secondZone, RUNNING)).isTrue();
        request(delete("/api/zones?zoneId=" + firstZone), token).andExpect(status().isNoContent());
        request(post("/api/pump/off?zoneId=" + secondZone), token).andExpect(status().isOk());
    }

    @Test
    void jobSkipsOfflineZoneAndKeepsSchedulesAndAlertsScoped() throws Exception {
        String token = account();
        String other = account();
        long offlineDevice = ownedDevice(token, hardwareId());
        long onlineDevice = ownedDevice(token, hardwareId());
        long offlineZone = zone(token, offlineDevice);
        long onlineZone = zone(token, onlineDevice);
        var now = ZonedDateTime.now(GARDEN_TIME).truncatedTo(ChronoUnit.MINUTES);
        var running = ConcurrentHashMap.<Long>newKeySet();
        when(pumpClient.getStatus(any())).thenAnswer(call -> {
            Device device = call.getArgument(0);
            return device.getId() == offlineDevice ? Esp32Result.unreachable("offline")
                    : pumpState(running.contains(device.getId()));
        });
        when(pumpClient.turnOn(any())).thenAnswer(call -> {
            Device device = call.getArgument(0);
            running.add(device.getId());
            return pumpState(true);
        });
        when(pumpClient.turnOff(any())).thenReturn(pumpState(false));

        String schedule = """
                {"zoneId":%d,"daysOfWeek":[%d],"startTime":"%s","durationSeconds":120}
                """;
        int dayOfWeek = now.getDayOfWeek().getValue();
        long scheduleId = body(request(post("/api/schedules"), token,
                schedule.formatted(offlineZone, dayOfWeek, now.toLocalTime()))
                .andExpect(status().isCreated())).get(0).path("id").asLong();
        request(post("/api/schedules"), token, schedule.formatted(onlineZone, dayOfWeek, now.toLocalTime()))
                .andExpect(status().isCreated());
        request(delete("/api/schedules?zoneId=" + offlineZone), token).andExpect(status().isBadRequest());
        request(delete("/api/schedules?zoneId=" + onlineZone + "&scheduleId=" + scheduleId), token)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SCHEDULE_NOT_FOUND"));
        schedules.triggerDueSchedules();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(running).containsExactly(onlineDevice);
            request(get("/api/notifications?zoneId=" + offlineZone), token).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].type").value("SCHEDULE_MISSED"));
        });
        String date = now.toLocalDate().toString();
        String dates = "?from=" + date + "&to=" + date + "&includeAttempts=true";
        request(get("/api/statistics/watering/runs" + dates + "&zoneId=" + offlineZone), token)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("SKIPPED"));
        request(post("/api/notifications/read-all"), other).andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(0));
        long id = body(request(get("/api/notifications?unreadOnly=true"), token)
                .andExpect(status().isOk())).get(0).path("id").asLong();
        request(post("/api/notifications/read?notificationId=" + id), other).andExpect(status().isNotFound());
        request(post("/api/notifications/read-all"), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1));
        request(patch("/api/schedules/all/enabled"), token, "{\"zoneId\":" + offlineZone + ",\"enabled\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
        request(get("/api/schedules?zoneId=" + onlineZone), token).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].enabled").value(true));
        String enableOne = """
                {"zoneId":%d,"scheduleId":%d,"enabled":true}
                """.formatted(offlineZone, scheduleId);
        request(patch("/api/schedules/enabled"), token, enableOne).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));
        request(delete("/api/schedules/all?zoneId=" + offlineZone), token).andExpect(status().isNoContent());
        request(get("/api/schedules?zoneId=" + onlineZone), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        request(delete("/api/zones?zoneId=" + offlineZone), token).andExpect(status().isNoContent());
        request(get("/api/notifications"), token).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        request(post("/api/pump/off?zoneId=" + onlineZone), token).andExpect(status().isOk());
    }

    private String account() throws Exception {
        String email = randomEmail();
        register(email).andExpect(status().isCreated());
        return login(email);
    }

    private ResultActions register(String email) throws Exception {
        return jsonRequest(post("/api/auth/register"), """
                {"email":"%s","password":"test_password","displayName":"Test"}
                """.formatted(email));
    }

    private String login(String email) throws Exception {
        return body(jsonRequest(post("/api/auth/login"), """
                {"email":"%s","password":"test_password"}
                """.formatted(email)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").isString())).path("accessToken").asText();
    }

    private long ownedDevice(String token, String hardwareId) throws Exception {
        send(hardwareId, hardwareId, "192.168.5.12", 20);
        return body(claim(token, hardwareId, claimCode(hardwareId))
                .andExpect(status().isCreated())).path("id").asLong();
    }

    private ResultActions claim(String token, String hardwareId, String code) throws Exception {
        return request(post("/api/devices/claim").contentType(MediaType.APPLICATION_JSON).content("""
                {"hardwareId":"%s","claimCode":"%s","displayName":"ESP32 Test"}
                """.formatted(hardwareId, code)), token);
    }

    private long zone(String token, long deviceId) throws Exception {
        return body(createZone(token, deviceId).andExpect(status().isCreated())).path("id").asLong();
    }

    private ResultActions createZone(String token, long deviceId) throws Exception {
        return request(post("/api/zones").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Test zone","deviceId":%d}
                """.formatted(deviceId)), token);
    }

    private void send(String hardwareId, String payloadId, String ip, int temperature) {
        var message = new MqttMessage("""
                {"deviceId":"%s","ip":"%s","temperature":%d,"airHumidity":54,"soil":42,"light":500,"pump":false,"water":true}
                """.formatted(payloadId, ip, temperature).getBytes(StandardCharsets.UTF_8));
        ReflectionTestUtils.invokeMethod(subscriber, "handleMessage", "smartgarden/" + hardwareId + "/telemetry", message);
    }

    private ResultActions jsonRequest(MockHttpServletRequestBuilder request, String payload) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(payload));
    }

    private ResultActions request(MockHttpServletRequestBuilder request, String token, String payload) throws Exception {
        return request(request.contentType(MediaType.APPLICATION_JSON).content(payload), token);
    }

    private ResultActions request(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static Esp32Result pumpState(boolean running) {
        return new Esp32Result(true, 200, new Esp32PumpStatusDto(running, true, "manual_off", null, null), null);
    }

    private static String hardwareId() {
        return "ESP32-" + UUID.randomUUID().toString().substring(24).toUpperCase(Locale.ROOT);
    }

    private static String claimCode(String hardwareId) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("integration-test-claim-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(hardwareId.getBytes(StandardCharsets.US_ASCII)), 0, 4);
    }

    private static String randomEmail() {
        return UUID.randomUUID() + "@example.test";
    }
}
