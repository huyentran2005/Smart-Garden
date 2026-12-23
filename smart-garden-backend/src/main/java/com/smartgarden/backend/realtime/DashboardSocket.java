package com.smartgarden.backend.realtime;

import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.service.GardenService;
import com.smartgarden.backend.service.NotificationService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class DashboardSocket extends TextWebSocketHandler implements HandshakeInterceptor {
	private static final Logger log = LoggerFactory.getLogger(DashboardSocket.class);
	private static final String AUTH = "dashboardAuth";
	private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
	private final Map<String, Client> clients = new ConcurrentHashMap<>();
	private final Set<DashboardUpdate> queued = ConcurrentHashMap.newKeySet();
	private final ExecutorService delivery = Executors.newSingleThreadExecutor(
			Thread.ofPlatform().daemon().name("dashboard-websocket").factory());
	private final Clock clock;
	private final JsonMapper json;
	private final DeviceRepository devices;
	private final GardenService gardens;
	private final NotificationService notifications;

	private record Ticket(long owner, Instant redeemUntil, Instant sessionUntil) {}
	private record Client(Ticket auth, WebSocketSession socket) {}

	public DashboardSocket(Clock clock, JsonMapper json, DeviceRepository devices, GardenService gardens,
			NotificationService notifications) {
		this.clock = clock;
		this.json = json;
		this.devices = devices;
		this.gardens = gardens;
		this.notifications = notifications;
	}

	public String issue(long owner, Instant sessionUntil) {
		String id = UUID.randomUUID().toString();
		tickets.put(id, new Ticket(owner, clock.instant().plusSeconds(30), sessionUntil));
		return id;
	}

	@Override
	public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler handler, Map<String, Object> attributes) {
		String id = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst("ticket");
		Ticket ticket = id == null ? null : tickets.remove(id);
		Instant now = clock.instant();
		if (ticket == null || !now.isBefore(ticket.redeemUntil()) || !now.isBefore(ticket.sessionUntil())) {
			response.setStatusCode(HttpStatus.UNAUTHORIZED);
			return false;
		}
		attributes.put(AUTH, ticket);
		return true;
	}

	@Override
	public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler handler, Exception failure) {}

	@Override
	public void afterConnectionEstablished(WebSocketSession socket) {
		Ticket auth = (Ticket) socket.getAttributes().get(AUTH);
		var client = new Client(auth, new ConcurrentWebSocketSessionDecorator(socket, 5000, 256_000));
		clients.put(socket.getId(), client);
		try {
			client.socket().sendMessage(new TextMessage("{\"type\":\"ready\"}"));
		} catch (IOException | RuntimeException e) {
			close(client, CloseStatus.SERVER_ERROR);
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
		clients.remove(socket.getId());
	}

	@TransactionalEventListener
	public void afterCommit(DashboardUpdate event) {
		if (event.deviceId() == null || clients.isEmpty() || !queued.add(event)) return;
		delivery.execute(() -> {
			queued.remove(event);
			try {
				broadcast(event);
			} catch (RuntimeException e) {
				log.warn("Could not send dashboard update for {}", event.deviceId(), e);
			}
		});
	}

	private void broadcast(DashboardUpdate event) {
		Long owner = devices.findById(event.deviceId()).map(device -> device.getOwnerId()).orElse(null);
		if (owner == null) return;
		Instant now = clock.instant();
		var recipients = clients.values().stream().filter(client -> client.auth().owner() == owner
				&& now.isBefore(client.auth().sessionUntil())).toList();
		if (recipients.isEmpty()) return;
		var garden = gardens.forDevice(owner, event.deviceId()).orElse(null);
		if (garden == null) return;
		var data = event.notifications()
				? Map.of("type", "notifications", "deviceId", event.deviceId(),
						"items", notifications.list(event.deviceId(), false),
						"unread", notifications.list(event.deviceId(), true))
				: Map.of("type", "garden", "garden", garden);
		var message = new TextMessage(json.writeValueAsString(data));
		for (Client recipient : recipients) {
			try {
				recipient.socket().sendMessage(message);
			} catch (IOException | RuntimeException e) {
				close(recipient, CloseStatus.SERVER_ERROR);
			}
		}
	}

	@Scheduled(fixedDelay = 15_000)
	public void maintainConnections() {
		Instant now = clock.instant();
		tickets.values().removeIf(ticket -> !now.isBefore(ticket.redeemUntil()));
		for (Client client : clients.values()) {
			if (!now.isBefore(client.auth().sessionUntil())) {
				close(client, CloseStatus.POLICY_VIOLATION);
				continue;
			}
			try {
				client.socket().sendMessage(new PingMessage());
			} catch (IOException | RuntimeException e) {
				close(client, CloseStatus.SERVER_ERROR);
			}
		}
	}

	private void close(Client client, CloseStatus status) {
		clients.remove(client.socket().getId(), client);
		try {
			client.socket().close(status);
		} catch (IOException e) {
			log.debug("Could not close dashboard socket", e);
		}
	}

	@PreDestroy
	void stop() {
		delivery.shutdownNow();
		clients.values().forEach(client -> close(client, CloseStatus.GOING_AWAY));
	}
}
