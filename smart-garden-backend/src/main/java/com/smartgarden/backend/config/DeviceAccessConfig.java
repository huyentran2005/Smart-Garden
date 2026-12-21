package com.smartgarden.backend.config;

import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.service.DeviceRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;
import java.util.Set;

@Configuration
public class DeviceAccessConfig implements WebMvcConfigurer {
	private static final Set<String> SCHEDULE_ID_ROUTES = Set.of(
			"/api/schedules/{id}", "/api/schedules/{id}/enabled", "/api/schedules/{id}/skip");
	private final DeviceRegistry devices;

	public DeviceAccessConfig(DeviceRegistry devices) {
		this.devices = devices;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
				if (!(request.getUserPrincipal() instanceof JwtAuthenticationToken user)) {
					throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Đăng nhập để truy cập thiết bị.");
				}
				String pattern = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
				if ("/api/devices".equals(pattern) || "/api/devices/provision".equals(pattern)
						|| SCHEDULE_ID_ROUTES.contains(pattern)) {
					return true;
				}
				Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
				String deviceId = variables instanceof Map<?, ?> values ? (String) values.get("deviceId") : null;
				devices.requireOwned(deviceId, Long.valueOf(user.getToken().getSubject()));
				return true;
			}
		}).addPathPatterns("/api/devices", "/api/devices/**", "/api/pump", "/api/pump/**",
				"/api/schedules", "/api/schedules/**", "/api/sensor-readings/**",
				"/api/statistics/**", "/api/notifications", "/api/notifications/**");
	}
}
