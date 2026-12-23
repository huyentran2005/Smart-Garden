package com.smartgarden.backend.mqtt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartgarden.backend.entity.DeviceCommand;
import com.smartgarden.backend.service.DeviceRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Component
public class DeviceMqttGateway {
	private static final Logger log = LoggerFactory.getLogger(DeviceMqttGateway.class);
	private static final Set<String> MODES = Set.of("automatic", "automatic_locked", "manual_on", "manual_off");
	private static final Set<String> STOP_REASONS = Set.of("BOOT", "NONE", "MANUAL_OFF",
			"WATER_EMPTY", "MAX_RUN_TIME", "DURATION_REACHED", "SOIL_TARGET_REACHED",
			"SOIL_NO_RESPONSE", "SOIL_SENSOR_FAULT", "DEVICE_ERROR");
	private final ObjectMapper json = new ObjectMapper();
	private final Clock clock;
	private final ApplicationEventPublisher events;
	private final String broker;
	private final String username;
	private final String password;
	private final String clientId;
	private final String telemetryTopic;

	private volatile boolean stopping;
	private volatile Connection connection;
	private Thread worker;

	private record Connection(MqttClient client, String session) {}

	public record Telemetry(String deviceId, Instant receivedAt, double temperature, double airHumidity,
			double soil, double light, boolean pump, boolean water) {}

	public record Status(String deviceId, String session, Instant receivedAt, boolean retained,
			boolean online, Boolean pump, Boolean water, String mode, String stopReason, Integer remainingSeconds) {}

	public record Ack(String deviceId, String commandId, Instant receivedAt, boolean accepted, String code,
			String message, boolean pump, boolean water, String mode, boolean duplicate) {}

	public DeviceMqttGateway(Clock clock, ApplicationEventPublisher events,
			@Value("${mqtt.host}") String host, @Value("${mqtt.port}") int port,
			@Value("${mqtt.username}") String username, @Value("${mqtt.password}") String password,
			@Value("${mqtt.client-id}") String clientId, @Value("${mqtt.topic}") String telemetryTopic) {
		this.clock = clock;
		this.events = events;
		this.broker = "tcp://" + host + ":" + port;
		this.username = username;
		this.password = password;
		this.clientId = clientId;
		this.telemetryTopic = telemetryTopic;
	}

	@PostConstruct
	void start() {
		worker = Thread.ofPlatform().daemon().name("device-mqtt").start(this::connectLoop);
	}

	@PreDestroy
	void stop() {
		stopping = true;
		worker.interrupt();
		try {
			worker.join(6000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public String activeSession() {
		Connection current = connection;
		return current != null && current.client().isConnected() ? current.session() : null;
	}

	public void publish(DeviceCommand command, String session) throws MqttException {
		Connection current = connection;
		if (current == null || !session.equals(current.session()) || !current.client().isConnected()) {
			throw new MqttException(MqttException.REASON_CODE_CLIENT_NOT_CONNECTED);
		}
		ObjectNode payload = json.createObjectNode()
				.put("commandId", command.getCommandId())
				.put("action", command.getAction().wireName());
		if (command.getDurationSeconds() != null) {
			payload.put("durationSeconds", command.getDurationSeconds());
		}
		if (command.getAction() != DeviceCommand.Action.OFF) {
			payload.put("expiresAt", command.getExpiresAt().getEpochSecond());
		}
		current.client().publish("smartgarden/" + command.getDeviceId() + "/commands",
				payload.toString().getBytes(StandardCharsets.UTF_8), 1, false);
	}

	private void connectLoop() {
		while (!stopping) {
			MqttClient client = null;
			try {
				String session = UUID.randomUUID().toString();
				client = new MqttClient(broker, clientId, null);
				client.setTimeToWait(3000);
				MqttConnectOptions options = new MqttConnectOptions();
				options.setCleanSession(true);
				options.setConnectionTimeout(5);
				if (!username.isBlank()) {
					options.setUserName(username);
					options.setPassword(password.toCharArray());
				}
				client.connect(options);
				client.subscribe("smartgarden/+/acks", 1, (topic, message) -> receive(session, topic, message));
				client.subscribe("smartgarden/+/status", 1, (topic, message) -> receive(session, topic, message));
				client.subscribe(telemetryTopic, 1, (topic, message) -> receive(session, topic, message));
				connection = new Connection(client, session);
				log.info("Connected to MQTT broker {}", broker);
				while (!stopping && client.isConnected()) {
					Thread.sleep(500);
				}
			} catch (MqttException e) {
				if (!stopping) log.warn("MQTT connection failed: {}", e.getMessage());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			} finally {
				connection = null;
				close(client);
			}
			try {
				Thread.sleep(5000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	private void close(MqttClient client) {
		if (client == null) return;
		try {
			if (client.isConnected()) client.disconnectForcibly(0, 500, false);
			client.close(true);
		} catch (MqttException e) {
			log.debug("Could not close MQTT client", e);
		}
	}

	private void receive(String session, String topic, MqttMessage message) {
		String[] parts = topic.split("/", -1);
		if (parts.length != 3 || !"smartgarden".equals(parts[0])
				|| !DeviceRegistry.validId(parts[1]) || message.getPayload().length > 1024) return;
		String id = parts[1];
		Instant receivedAt = clock.instant();
		try {
			JsonNode payload = json.readTree(message.getPayload());
			if (payload == null || !payload.isObject()) return;
			if (payload.has("deviceId") && !id.equals(requiredText(payload, "deviceId", 32))) return;
			switch (parts[2]) {
				case "telemetry" -> {
					if (!message.isRetained()) events.publishEvent(new Telemetry(id, receivedAt,
							number(payload, "temperature"), number(payload, "airHumidity"),
							number(payload, "soil"), number(payload, "light"),
							bool(payload, "pump"), bool(payload, "water")));
				}
				case "status" -> events.publishEvent(status(id, session, receivedAt, message.isRetained(), payload));
				case "acks" -> {
					if (!message.isRetained() && payload.hasNonNull("commandId") && payload.has("deviceId")) {
						events.publishEvent(new Ack(id, requiredText(payload, "commandId", 36), receivedAt,
								bool(payload, "accepted"), requiredText(payload, "code", 40),
								requiredText(payload, "message", 255), bool(payload, "pump"),
								bool(payload, "water"), mode(payload), bool(payload, "duplicate")));
					}
				}
				default -> { }
			}
		} catch (Exception e) {
			log.warn("Could not process MQTT message on {}: {}", topic, e.getMessage());
		}
	}

	private Status status(String id, String session, Instant at, boolean retained, JsonNode payload) {
		if (!bool(payload, "online")) {
			return new Status(id, session, at, retained, false, null, null, null, null, null);
		}
		if (!id.equals(requiredText(payload, "deviceId", 32))) throw invalid("deviceId");
		JsonNode remaining = payload.path("remainingSeconds");
		if (!remaining.isIntegralNumber() || !remaining.canConvertToInt()
				|| remaining.intValue() < 0 || remaining.intValue() > 900) throw invalid("remainingSeconds");
		String reason = requiredText(payload, "stopReason", 30);
		if (!STOP_REASONS.contains(reason)) throw invalid("stopReason");
		return new Status(id, session, at, retained, true, bool(payload, "pump"),
				bool(payload, "water"), mode(payload), reason, remaining.intValue());
	}

	private static boolean bool(JsonNode json, String key) {
		JsonNode value = json.path(key);
		if (!value.isBoolean()) throw invalid(key);
		return value.booleanValue();
	}

	private static double number(JsonNode json, String key) {
		JsonNode value = json.path(key);
		if (!value.isNumber() || !Double.isFinite(value.doubleValue())) throw invalid(key);
		return value.doubleValue();
	}

	private static String mode(JsonNode json) {
		String value = requiredText(json, "mode", 20);
		if (!MODES.contains(value)) throw invalid("mode");
		return value;
	}

	private static String requiredText(JsonNode json, String key, int max) {
		JsonNode value = json.path(key);
		if (!value.isTextual() || value.textValue().isEmpty() || value.textValue().length() > max) throw invalid(key);
		return value.textValue();
	}

	private static IllegalArgumentException invalid(String key) {
		return new IllegalArgumentException("Invalid MQTT field " + key);
	}
}
