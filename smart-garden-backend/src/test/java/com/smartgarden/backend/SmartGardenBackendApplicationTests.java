package com.smartgarden.backend;

import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.service.WateringScheduleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.AbstractTestExecutionListener;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "SMART_GARDEN_TEST_DB_URL", matches = ".+")
@DirtiesContext
@TestExecutionListeners(listeners = SmartGardenBackendApplicationTests.TestSchemaCleanup.class,
		mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class SmartGardenBackendApplicationTests {
	private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);
	private static final String SCHEMA = "sg_test_" + SUFFIX;
	private static final String A = "test-a-" + SUFFIX;
	private static final String B = "test-b-" + SUFFIX;
	private static final String DB_URL = System.getenv("SMART_GARDEN_TEST_DB_URL");
	private static final String DB_USER = System.getenv("SMART_GARDEN_TEST_DB_USER");
	private static final String DB_PASSWORD = System.getenv("SMART_GARDEN_TEST_DB_PASSWORD");
	private static final String MQTT_HOST = System.getenv().getOrDefault("SMART_GARDEN_TEST_MQTT_HOST", "localhost");
	private static final String MQTT_PORT = System.getenv().getOrDefault("SMART_GARDEN_TEST_MQTT_PORT", "1883");
	private static final String MQTT_USER = System.getenv().getOrDefault("SMART_GARDEN_TEST_MQTT_USER", "");
	private static final String MQTT_PASSWORD = System.getenv().getOrDefault("SMART_GARDEN_TEST_MQTT_PASSWORD", "");
	private static final ObjectMapper JSON = new ObjectMapper();
	private static boolean schemaCreated;

	@LocalServerPort
	int port;

	@Autowired
	WateringScheduleService schedules;

	@Autowired
	SensorReadingRepository sensorReadings;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) throws Exception {
		try (var connection = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
				var statement = connection.createStatement()) {
			statement.execute("CREATE SCHEMA " + SCHEMA);
			schemaCreated = true;
			statement.execute("SET search_path TO " + SCHEMA);
			for (String file : new String[] {"01-schema.sql", "02-schema.sql", "03-preserve-watering-history.sql"}) {
				statement.execute(Files.readString(Path.of("../db/init", file)));
			}
			String migration = Files.readString(Path.of("src/main/resources/db/04-mqtt-devices.sql"));
			statement.execute(migration);
			statement.execute(migration);
			String gardensMigration = Files.readString(Path.of("src/main/resources/db/05-users-and-gardens.sql"));
			statement.execute(gardensMigration);
			statement.execute(gardensMigration);
		}
		properties.add("spring.datasource.url", () -> DB_URL + (DB_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
		properties.add("spring.datasource.username", () -> DB_USER);
		properties.add("spring.datasource.password", () -> DB_PASSWORD);
		properties.add("app.default-device-id", () -> A);
		properties.add("app.timezone", () -> "Asia/Ho_Chi_Minh");
		properties.add("sensor-reading.retention-cron", () -> "-");
		properties.add("mqtt.host", () -> MQTT_HOST);
		properties.add("mqtt.port", () -> MQTT_PORT);
		properties.add("mqtt.username", () -> MQTT_USER);
		properties.add("mqtt.password", () -> MQTT_PASSWORD);
		properties.add("mqtt.client-id", () -> "sg-api-test-" + SUFFIX);
		properties.add("mqtt.topic", () -> "smartgarden/+/telemetry");
	}

	@Test
	void deletesOnlySensorReadingsOlderThanTheCutoff() {
		Instant cutoff = Instant.parse("2025-01-01T00:00:00Z");
		var older = sensorReadings.save(new SensorReading(null, cutoff.minusSeconds(1), 25.0, null, null, null, null, null));
		var atCutoff = sensorReadings.save(new SensorReading(null, cutoff, 25.0, null, null, null, null, null));
		var newer = sensorReadings.save(new SensorReading(null, cutoff.plusSeconds(1), 25.0, null, null, null, null, null));

		sensorReadings.deleteRecordedBefore(cutoff);

		assertFalse(sensorReadings.existsById(older.getEntryId()));
		assertTrue(sensorReadings.existsById(atCutoff.getEntryId()));
		assertTrue(sensorReadings.existsById(newer.getEntryId()));
	}

	@Test
	void convertsUuidKeysAndKeepsExistingRelationships() throws Exception {
		String schema = SCHEMA + "_uuid";
		try (var connection = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
				var statement = connection.createStatement()) {
			statement.execute("CREATE SCHEMA " + schema);
			try {
				statement.execute("SET search_path TO " + schema);
				statement.execute("""
						CREATE TABLE app_user (id UUID PRIMARY KEY, email TEXT NOT NULL);
						CREATE TABLE device (device_id VARCHAR(32) PRIMARY KEY, owner_id UUID REFERENCES app_user (id));
						CREATE TABLE garden (id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES app_user (id));
						CREATE TABLE garden_device_assignment (
						    id UUID PRIMARY KEY, garden_id UUID NOT NULL REFERENCES garden (id),
						    device_id VARCHAR(32) NOT NULL REFERENCES device (device_id),
						    started_at TIMESTAMPTZ NOT NULL, ended_at TIMESTAMPTZ
						);
						CREATE TABLE watering_schedule (id BIGINT PRIMARY KEY, archived_garden_id UUID REFERENCES garden (id));
						CREATE INDEX idx_device_owner ON device (owner_id);
						CREATE INDEX idx_garden_owner ON garden (owner_id);
						CREATE UNIQUE INDEX uq_garden_current_device ON garden_device_assignment (garden_id) WHERE ended_at IS NULL;
						CREATE INDEX idx_garden_assignment_history ON garden_device_assignment (garden_id, started_at);
						INSERT INTO app_user VALUES ('00000000-0000-0000-0000-000000000001', 'existing@example.com');
						INSERT INTO device SELECT 'existing-device', id FROM app_user;
						INSERT INTO garden SELECT '00000000-0000-0000-0000-000000000002', id FROM app_user;
						INSERT INTO garden_device_assignment
						    SELECT '00000000-0000-0000-0000-000000000003', id, 'existing-device', now(), NULL FROM garden;
						INSERT INTO watering_schedule SELECT 7, id FROM garden;
						""");
				String migration = Files.readString(Path.of("src/main/resources/db/06-convert-uuid-ids-to-bigint.sql"));
				statement.execute(migration);
				statement.execute(migration);
				try (var result = statement.executeQuery("""
						SELECT u.id, g.id, a.id, u.email FROM app_user u JOIN device d ON d.owner_id = u.id
						JOIN garden g ON g.owner_id = u.id
						JOIN garden_device_assignment a ON a.garden_id = g.id AND a.device_id = d.device_id
						JOIN watering_schedule s ON s.archived_garden_id = g.id
						WHERE d.device_id = 'existing-device' AND s.id = 7
						""")) {
					assertTrue(result.next());
					assertTrue(result.getLong(1) > 0 && result.getLong(2) > 0 && result.getLong(3) > 0);
					assertEquals("existing@example.com", result.getString(4));
				}
				assertEquals(1, statement.executeUpdate("INSERT INTO app_user (email) VALUES ('new@example.com')"));
			} finally {
				statement.execute("DROP SCHEMA " + schema + " CASCADE");
			}
		}
	}

	@Test
	void authorizesDeviceAssignmentAndKeepsGardenHistoryAfterMove() throws Exception {
		String ownerEmail = "owner-" + SUFFIX + "@example.com";
		String otherEmail = "other-" + SUFFIX + "@example.com";
		String credentials = "{\"email\":\"%s\",\"password\":\"garden-test-password\"}";
		var newOwner = request("POST", "/api/auth/register", credentials.formatted(ownerEmail), null);
		assertEquals(201, newOwner.statusCode(), newOwner.body());
		assertTrue(JSON.readTree(newOwner.body()).path("userId").isIntegralNumber());
		assertEquals(409, request("POST", "/api/auth/register", credentials.formatted(ownerEmail), null).statusCode());
		var login = request("POST", "/api/auth/login", credentials.formatted(ownerEmail), null);
		assertEquals(200, login.statusCode(), login.body());
		assertEquals(401, request("POST", "/api/auth/login",
				credentials.formatted(ownerEmail).replace("garden-test-password", "incorrect-password"), null).statusCode());
		String owner = JSON.readTree(login.body()).path("accessToken").asText();
		var otherAccount = request("POST", "/api/auth/register", credentials.formatted(otherEmail), null);
		assertEquals(201, otherAccount.statusCode(), otherAccount.body());
		String other = JSON.readTree(otherAccount.body()).path("accessToken").asText();

		String first = createGarden(owner, "Balcony");
		String second = createGarden(owner, "Roof");
		String foreign = createGarden(other, "Patio");
		String esp32 = "garden-" + SUFFIX;
		String anotherEsp32 = "spare-" + SUFFIX;
		String firstDevice = "{\"deviceId\":\"" + esp32 + "\"}";
		String anotherDevice = "{\"deviceId\":\"" + anotherEsp32 + "\"}";

		assertEquals(401, request("GET", "/api/gardens", null, null).statusCode());
		assertEquals(404, bearer("PUT", first + "/device", firstDevice, owner).statusCode());
		register(esp32, owner);
		register(anotherEsp32, owner);
		var duplicate = request("POST", "/api/devices", """
				{"deviceId":"%s","displayName":"Duplicate"}
				""".formatted(esp32), other);
		assertEquals(409, duplicate.statusCode(), duplicate.body());
		assertEquals("DEVICE_ALREADY_REGISTERED", JSON.readTree(duplicate.body()).path("code").asText());
		assertEquals(2, JSON.readTree(bearer("GET", "/api/devices", null, owner).body()).size());
		assertEquals(0, JSON.readTree(bearer("GET", "/api/devices", null, other).body()).size());
		assertEquals(404, bearer("PUT", foreign + "/device", firstDevice, other).statusCode());
		assertEquals(404, bearer("PUT", foreign + "/device", firstDevice, owner).statusCode());
		assertEquals(204, bearer("PUT", first + "/device", firstDevice, owner).statusCode());
		assertEquals(409, bearer("PUT", first + "/device", anotherDevice, owner).statusCode());
		assertEquals(404, bearer("GET", device(esp32, "/pump/status"), null, other).statusCode());
		assertEquals(404, bearer("GET", first + "/pump/status", null, other).statusCode());
		assertEquals(404, bearer("GET", first, null, other).statusCode());

		int dayOfWeek = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).getDayOfWeek().plus(2).getValue();
		String schedule = """
				{"daysOfWeek":[%d],"startTime":"12:30","durationSeconds":30,"enabled":true}
				""".formatted(dayOfWeek);
		var scheduled = bearer("POST", first + "/schedules", schedule, owner);
		assertEquals(201, scheduled.statusCode(), scheduled.body());
		String singleSchedule = "/api/schedules/" + JSON.readTree(scheduled.body()).get(0).path("id").asLong();
		String edit = """
				{"dayOfWeek":%d,"startTime":"12:45","durationSeconds":45,"enabled":true}
				""".formatted(dayOfWeek);
		assertEquals(401, request("PUT", singleSchedule, edit, null).statusCode());
		assertEquals(404, bearer("PUT", singleSchedule, edit, other).statusCode());
		assertEquals(404, bearer("PATCH", singleSchedule + "/enabled", "{\"enabled\":false}", other).statusCode());
		assertEquals(404, bearer("DELETE", singleSchedule, null, other).statusCode());
		var edited = bearer("PUT", singleSchedule, edit, owner);
		assertEquals(200, edited.statusCode(), edited.body());
		assertEquals(45, JSON.readTree(edited.body()).path("durationSeconds").asInt());
		assertEquals(200, bearer("PATCH", singleSchedule + "/enabled", "{\"enabled\":false}", owner).statusCode());
		assertEquals(204, bearer("DELETE", singleSchedule + "/skip?date=2026-12-14", null, owner).statusCode());
		try (var connection = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
				var run = connection.prepareStatement(
						"INSERT INTO " + SCHEMA + ".watering_log (device_id, source, status, started_at) VALUES (?, 'AUTO', 'FINISHED', now())");
				var reading = connection.prepareStatement(
						"INSERT INTO " + SCHEMA + ".sensor_reading (device_id, recorded_at, temp) VALUES (?, now(), 24)")) {
			run.setString(1, esp32);
			run.executeUpdate();
			reading.setString(1, esp32);
			reading.executeUpdate();
		}
		assertEquals(24, JSON.readTree(bearer("GET", first, null, owner).body())
				.path("latestReading").path("temperature").asInt());
		assertEquals(204, bearer("PUT", second + "/device", firstDevice, owner).statusCode());
		assertEquals(404, bearer("PUT", singleSchedule, edit, owner).statusCode());
		var oldHistory = bearer("GET", first + "/watering/runs", null, owner);
		assertEquals(200, oldHistory.statusCode(), oldHistory.body());
		assertEquals(1, JSON.readTree(oldHistory.body()).size());
		var sensorHistory = bearer("GET", first + "/sensor-readings/history", null, owner);
		assertEquals(200, sensorHistory.statusCode(), sensorHistory.body());
		assertEquals(24, JSON.readTree(sensorHistory.body()).get(0).path("temperature").asInt());
		assertTrue(JSON.readTree(bearer("GET", second, null, owner).body()).path("latestReading").isNull());
		assertEquals(0, JSON.readTree(bearer("GET", second + "/watering/runs", null, owner).body()).size());
		assertEquals(409, bearer("POST", first + "/pump/off", null, owner).statusCode());
		assertEquals(0, JSON.readTree(bearer("GET", second + "/schedules", null, owner).body()).size());
		var replacement = bearer("POST", second + "/schedules", schedule, owner);
		assertEquals(201, replacement.statusCode(), replacement.body());
		long replacementId = JSON.readTree(replacement.body()).get(0).path("id").asLong();
		assertEquals(204, bearer("DELETE", "/api/schedules/" + replacementId, null, owner).statusCode());
		assertEquals(2, JSON.readTree(bearer("GET", "/api/gardens", null, owner).body()).size());
		var stop = bearer("POST", second + "/pump/off", null, owner);
		assertEquals(202, stop.statusCode(), stop.body());
		String commandId = JSON.readTree(stop.body()).path("commandId").asText();
		assertEquals(200, bearer("GET", second + "/commands/" + commandId, null, owner).statusCode());
		assertEquals(404, bearer("GET", first + "/commands/" + commandId, null, owner).statusCode());
	}

	private String createGarden(String token, String name) throws Exception {
		var response = bearer("POST", "/api/gardens", "{\"name\":\"" + name + "\"}", token);
		assertEquals(201, response.statusCode(), response.body());
		JsonNode id = JSON.readTree(response.body()).path("id");
		assertTrue(id.isIntegralNumber());
		return "/api/gardens/" + id.asText();
	}

	public static class TestSchemaCleanup extends AbstractTestExecutionListener {
		@Override
		public int getOrder() {
			// afterTestClass listeners unwind in reverse order. DirtiesContext closes the app first.
			return Ordered.HIGHEST_PRECEDENCE;
		}

		@Override
		public void afterTestClass(TestContext testContext) throws Exception {
			if (!schemaCreated) return;
			try (var connection = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
					var statement = connection.createStatement()) {
				statement.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
			}
		}
	}

	@Test
	void keepsCommandsTelemetrySchedulesAndRunsSeparatedByDevice() throws Exception {
		assertEquals(401, request("POST", "/api/devices", "{}", null).statusCode());
		String tokenA = createAccount("mqtt-a-" + SUFFIX + "@example.com");
		String tokenB = createAccount("mqtt-b-" + SUFFIX + "@example.com");
		register(A, tokenA);
		register(B, tokenB);
		assertEquals(409, request("POST", "/api/devices", """
				{"deviceId":"%s","displayName":"Duplicate"}
				""".formatted(A), tokenA).statusCode());
		assertEquals(404, request("POST", device("unregistered-" + SUFFIX, "/pump/off"), null, tokenA).statusCode());
		assertEquals(200, request("GET", "/api/pump/status", null, tokenA).statusCode());
		assertEquals(404, request("GET", "/api/pump/status", null, tokenB).statusCode());

		try (MqttClient simulatedBoards = new MqttClient("tcp://" + MQTT_HOST + ":" + MQTT_PORT, "sg-test-" + SUFFIX, null)) {
			MqttConnectOptions options = new MqttConnectOptions();
			if (!MQTT_USER.isBlank()) {
				options.setUserName(MQTT_USER);
				options.setPassword(MQTT_PASSWORD.toCharArray());
			}
			simulatedBoards.connect(options);
			try {
				LinkedBlockingQueue<MqttMessage> forA = subscribe(simulatedBoards, A);
				LinkedBlockingQueue<MqttMessage> forB = subscribe(simulatedBoards, B);
				online(simulatedBoards, A, tokenA);
				online(simulatedBoards, B, tokenB);
				publish(simulatedBoards, A, "telemetry", telemetry(23));
				publish(simulatedBoards, B, "telemetry", telemetry(29));
				await(device(A, "/sensor-readings/latest"), json -> json.path("temperature").asDouble() == 23, tokenA);
				await(device(B, "/sensor-readings/latest"), json -> json.path("temperature").asDouble() == 29, tokenB);

				String day = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString();
				String period = "?from=" + day + "&to=" + day;
				assertEquals(200, request("GET", device(A, "/statistics/sensors") + period, null, tokenA).statusCode());
				assertEquals(404, request("GET", device(A, "/statistics/sensors") + period, null, tokenB).statusCode());

				String schedule = """
						{"daysOfWeek":[1],"startTime":"06:00","durationSeconds":20,"enabled":false}
						""";
				var created = request("POST", device(A, "/schedules"), schedule, tokenA);
				assertEquals(201, created.statusCode(), created.body());
				assertEquals(201, request("POST", device(B, "/schedules"), schedule, tokenB).statusCode());
				long scheduleId = JSON.readTree(created.body()).get(0).path("id").asLong();
				assertEquals(404, request("DELETE", device(B, "/schedules/" + scheduleId), null, tokenB).statusCode());
				assertEquals(404, request("POST", device(A, "/pump/on"), "{\"durationSeconds\":30}", tokenB).statusCode());

				String idA = start(A, 30, tokenA);
				assertEquals(idA, expectOn(forA, 30));
				assertNull(forB.poll(400, TimeUnit.MILLISECONDS));
				ack(simulatedBoards, B, idA, true, "manual_on", false);
				assertEquals(404, request("GET", device(B, "/commands/" + idA), null, tokenB).statusCode());
				assertEquals("PUBLISHED", read(device(A, "/commands/" + idA), tokenA).path("state").asText());
				ack(simulatedBoards, A, idA, true, "manual_on", false);
				await(device(A, "/commands/" + idA), json -> "ACCEPTED".equals(json.path("state").asText()), tokenA);
				ack(simulatedBoards, A, idA, true, "manual_on", true);

				String idB = start(B, 40, tokenB);
				assertEquals(idB, expectOn(forB, 40));
				ack(simulatedBoards, B, idB, true, "manual_on", false);
				await(device(B, "/commands/" + idB), json -> "ACCEPTED".equals(json.path("state").asText()), tokenB);
				status(simulatedBoards, A, false, "manual_off", "DURATION_REACHED");
				await(device(A, "/pump/status"), json -> "DURATION_REACHED".equals(json.path("stopReason").asText()), tokenA);
				assertFalse(read(device(B, "/pump/status"), tokenB).path("activeRun").isNull());
				JsonNode history = read(device(A, "/statistics/watering/runs") + period, tokenA);
				assertEquals(1, history.size());
				assertEquals("DURATION_REACHED", history.get(0).path("stopReason").asText());

				var stop = request("POST", device(B, "/pump/off"), null, tokenB);
				assertEquals(202, stop.statusCode(), stop.body());
				MqttMessage wire = forB.poll(8, TimeUnit.SECONDS);
				assertNotNull(wire);
				JsonNode off = JSON.readTree(wire.getPayload());
				assertEquals("pump_off", off.path("action").asText());
				assertFalse(off.has("expiresAt"));
				ack(simulatedBoards, B, off.path("commandId").asText(), false, "manual_off", false);
				status(simulatedBoards, B, false, "manual_off", "MANUAL_OFF");
				await(device(B, "/pump/status"), json -> "MANUAL_OFF".equals(json.path("stopReason").asText()), tokenB);

				var automatic = request("POST", device(B, "/pump/auto"), null, tokenB);
				assertEquals(202, automatic.statusCode(), automatic.body());
				MqttMessage first = forB.poll(8, TimeUnit.SECONDS);
				MqttMessage retry = forB.poll(8, TimeUnit.SECONDS);
				assertNotNull(first);
				assertNotNull(retry);
				assertArrayEquals(first.getPayload(), retry.getPayload());
				JsonNode auto = JSON.readTree(retry.getPayload());
				assertEquals("pump_auto", auto.path("action").asText());
				String autoId = auto.path("commandId").asText();
				ack(simulatedBoards, B, autoId, false, "automatic", true);
				await(device(B, "/commands/" + autoId), json -> "ACCEPTED".equals(json.path("state").asText()), tokenB);

				ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
				String due = """
						{"daysOfWeek":[%d],"startTime":"%02d:%02d","durationSeconds":15,"enabled":true}
						""".formatted(now.getDayOfWeek().getValue(), now.getHour(), now.getMinute());
				var dueResponse = request("POST", device(A, "/schedules"), due, tokenA);
				assertEquals(201, dueResponse.statusCode(), dueResponse.body());
				schedules.triggerDueSchedules();
				String scheduled = expectOn(forA, 15);
				ack(simulatedBoards, A, scheduled, true, "manual_on", false);
				await(device(A, "/commands/" + scheduled), json -> "ACCEPTED".equals(json.path("state").asText()), tokenA);
				schedules.triggerDueSchedules();
				assertNull(forA.poll(400, TimeUnit.MILLISECONDS));
				assertNull(forB.poll(400, TimeUnit.MILLISECONDS));

				publish(simulatedBoards, A, "status", "{\"online\":false}");
				await(device(A, "/pump/status"), json -> !json.path("deviceReachable").asBoolean(), tokenA);
			} finally {
				simulatedBoards.disconnect();
			}
		}
	}

	private String createAccount(String email) throws Exception {
		var response = request("POST", "/api/auth/register",
				"{\"email\":\"" + email + "\",\"password\":\"garden-test-password\"}", null);
		assertEquals(201, response.statusCode(), response.body());
		return JSON.readTree(response.body()).path("accessToken").asText();
	}

	private void register(String id, String token) throws Exception {
		var response = request("POST", "/api/devices", """
				{"deviceId":"%s","displayName":"Integration board"}
				""".formatted(id), token);
		assertEquals(201, response.statusCode(), response.body());
	}

	private LinkedBlockingQueue<MqttMessage> subscribe(MqttClient client, String id) throws Exception {
		LinkedBlockingQueue<MqttMessage> messages = new LinkedBlockingQueue<>();
		client.subscribe("smartgarden/" + id + "/commands", 1, (topic, message) -> messages.add(message));
		return messages;
	}

	private void online(MqttClient client, String id, String token) throws Exception {
		for (int i = 0; i < 15; i++) {
			status(client, id, false, "automatic", "BOOT");
			if (read(device(id, "/pump/status"), token).path("deviceReachable").asBoolean()) return;
			Thread.sleep(200);
		}
		fail("Backend did not receive live status for " + id);
	}

	private void status(MqttClient client, String id, boolean pump, String mode, String reason) throws Exception {
		publish(client, id, "status", """
				{"deviceId":"%s","online":true,"pump":%b,"water":true,"mode":"%s","stopReason":"%s","remainingSeconds":0}
				""".formatted(id, pump, mode, reason));
	}

	private static String telemetry(int temperature) {
		return """
				{"temperature":%d,"airHumidity":55,"soil":50,"light":123,"pump":false,"water":true}
				""".formatted(temperature);
	}

	private void ack(MqttClient client, String id, String command, boolean pump, String mode, boolean duplicate) throws Exception {
		publish(client, id, "acks", """
				{"deviceId":"%s","commandId":"%s","accepted":true,"code":"OK","message":"Simulated",
				 "duplicate":%b,"pump":%b,"water":true,"mode":"%s"}
				""".formatted(id, command, duplicate, pump, mode));
	}

	private void publish(MqttClient client, String id, String type, String payload) throws Exception {
		client.publish("smartgarden/" + id + "/" + type, payload.getBytes(StandardCharsets.UTF_8), 0, false);
	}

	private String expectOn(LinkedBlockingQueue<MqttMessage> messages, int duration) throws Exception {
		MqttMessage message = messages.poll(8, TimeUnit.SECONDS);
		assertNotNull(message);
		assertEquals(1, message.getQos());
		assertFalse(message.isRetained());
		JsonNode payload = JSON.readTree(message.getPayload());
		assertEquals("pump_on", payload.path("action").asText());
		assertEquals(duration, payload.path("durationSeconds").asInt());
		assertTrue(payload.path("expiresAt").asLong() > Instant.now().getEpochSecond());
		return payload.path("commandId").asText();
	}

	private String start(String id, int duration, String token) throws Exception {
		var response = request("POST", device(id, "/pump/on"), "{\"durationSeconds\":" + duration + "}", token);
		assertEquals(202, response.statusCode(), response.body());
		return JSON.readTree(response.body()).path("commandId").asText();
	}

	private static String device(String id, String route) {
		return "/api/devices/" + id + route;
	}

	private JsonNode await(String route, Predicate<JsonNode> condition, String token) throws Exception {
		JsonNode last = null;
		for (int i = 0; i < 50; i++) {
			var response = request("GET", route, null, token);
			if (response.statusCode() == 200) {
				last = JSON.readTree(response.body());
				if (condition.test(last)) return last;
			}
			Thread.sleep(100);
		}
		return fail("Condition not met for " + route + " (last response: " + last + ")");
	}

	private JsonNode read(String route, String token) throws Exception {
		var response = request("GET", route, null, token);
		assertEquals(200, response.statusCode(), response.body());
		return JSON.readTree(response.body());
	}

	private HttpResponse<String> bearer(String method, String route, String body, String token) throws Exception {
		return request(method, route, body, token);
	}

	private HttpResponse<String> request(String method, String route, String body, String token) throws Exception {
		var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + route)).timeout(Duration.ofSeconds(8))
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		if (body != null) builder.header("Content-Type", "application/json");
		if (token != null) builder.header("Authorization", "Bearer " + token);
		return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}
}
