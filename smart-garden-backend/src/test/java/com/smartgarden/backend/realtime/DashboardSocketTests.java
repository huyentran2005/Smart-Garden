package com.smartgarden.backend.realtime;

import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.service.GardenService;
import com.smartgarden.backend.service.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DashboardSocketTests {
	private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
	private final DeviceRepository devices = mock(DeviceRepository.class);
	private final GardenService gardens = mock(GardenService.class);
	private final DashboardSocket dashboard = new DashboardSocket(Clock.fixed(NOW, ZoneOffset.UTC),
			JsonMapper.builder().build(), devices, gardens, mock(NotificationService.class));

	@AfterEach
	void close() {
		dashboard.stop();
	}

	@Test
	void ticketCanBeRedeemedOnlyOnce() throws Exception {
		String ticket = dashboard.issue(1, NOW.plusSeconds(60));
		var request = request(ticket);
		var response = mock(ServerHttpResponse.class);
		assertTrue(dashboard.beforeHandshake(request, response, dashboard, new HashMap<>()));
		assertFalse(dashboard.beforeHandshake(request, response, dashboard, new HashMap<>()));
		verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void gardenAndNotificationUpdatesGoOnlyToDeviceOwner() throws Exception {
		WebSocketSession owner = connect(1);
		WebSocketSession other = connect(2);
		var device = mock(Device.class);
		when(device.getOwnerId()).thenReturn(1L);
		when(devices.findById("board")).thenReturn(Optional.of(device));
		when(gardens.forDevice(1L, "board")).thenReturn(Optional.of(
				new GardenService.GardenResponse(3L, "Ban công", NOW, "board", null, null, null)));

		dashboard.afterCommit(DashboardUpdate.garden("board"));
		dashboard.afterCommit(DashboardUpdate.notifications("board"));

		verify(owner, timeout(2000)).sendMessage(argThat(message -> contains(message, "\"type\":\"garden\"")));
		verify(owner, timeout(2000)).sendMessage(argThat(message -> contains(message, "\"type\":\"notifications\"")));
		verify(other, never()).sendMessage(argThat(message -> contains(message, "\"deviceId\"")));
	}

	private WebSocketSession connect(long owner) throws Exception {
		var attributes = new HashMap<String, Object>();
		var request = request(dashboard.issue(owner, NOW.plusSeconds(60)));
		assertTrue(dashboard.beforeHandshake(request, mock(ServerHttpResponse.class), dashboard, attributes));
		var session = mock(WebSocketSession.class);
		when(session.getId()).thenReturn(Long.toString(owner));
		when(session.getAttributes()).thenReturn(attributes);
		when(session.isOpen()).thenReturn(true);
		dashboard.afterConnectionEstablished(session);
		return session;
	}

	private ServerHttpRequest request(String ticket) {
		var request = mock(ServerHttpRequest.class);
		when(request.getURI()).thenReturn(URI.create("http://localhost/ws/dashboard?ticket=" + ticket));
		return request;
	}

	private boolean contains(Object message, String text) {
		return message instanceof TextMessage frame && frame.getPayload().contains(text);
	}
}
