package com.smartgarden.backend.config;

import com.smartgarden.backend.realtime.DashboardSocket;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class DashboardWebSocketConfig implements WebSocketConfigurer {
	private final DashboardSocket dashboard;

	public DashboardWebSocketConfig(DashboardSocket dashboard) {
		this.dashboard = dashboard;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		registry.addHandler(dashboard, "/ws/dashboard").addInterceptors(dashboard);
	}
}
