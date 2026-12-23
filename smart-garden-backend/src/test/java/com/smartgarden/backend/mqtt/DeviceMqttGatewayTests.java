package com.smartgarden.backend.mqtt;

import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class DeviceMqttGatewayTests {
	private static final Instant NOW = Instant.parse("2026-12-24T00:00:00Z");
	private static final String COMMAND_ID = "11111111-1111-1111-1111-111111111111";
	private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
	private final DeviceMqttGateway gateway = new DeviceMqttGateway(Clock.fixed(NOW, ZoneOffset.UTC), events,
			"localhost", 1883, "", "", "test", "smartgarden/+/telemetry");

	@ParameterizedTest
	@CsvSource({
			"automatic_locked, SOIL_NO_RESPONSE",
			"automatic_locked, NONE",
			"automatic, SOIL_SENSOR_FAULT",
			"automatic, DEVICE_ERROR"
	})
	void acceptsFirmwareStatus(String mode, String reason) {
		receive("status", status(mode, reason));

		verify(events).publishEvent(new DeviceMqttGateway.Status("board", "session", NOW, false,
				true, false, true, mode, reason, 0));
	}

	@ParameterizedTest
	@CsvSource({"unknown_mode, NONE", "automatic, UNKNOWN_STOP_REASON"})
	void stillRejectsUnknownStatusValues(String mode, String reason) {
		receive("status", status(mode, reason));

		verifyNoInteractions(events);
	}

	@Test
	void acceptsAcknowledgmentWhileAutomaticWateringIsLocked() {
		receive("acks", """
				{"deviceId":"board","commandId":"%s","accepted":false,"code":"WATER_EMPTY",
				"message":"water tank is empty","pump":false,"water":false,"mode":"automatic_locked","duplicate":false}
				""".formatted(COMMAND_ID));

		verify(events).publishEvent(new DeviceMqttGateway.Ack("board", COMMAND_ID, NOW, false, "WATER_EMPTY",
				"water tank is empty", false, false, "automatic_locked", false));
	}

	private static String status(String mode, String reason) {
		return """
				{"online":true,"deviceId":"board","pump":false,"water":true,
				"mode":"%s","stopReason":"%s","remainingSeconds":0}
				""".formatted(mode, reason);
	}

	private void receive(String topic, String payload) {
		ReflectionTestUtils.invokeMethod(gateway, "receive", "session", "smartgarden/board/" + topic,
				new MqttMessage(payload.getBytes(StandardCharsets.UTF_8)));
	}
}
