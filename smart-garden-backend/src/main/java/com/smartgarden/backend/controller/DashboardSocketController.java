package com.smartgarden.backend.controller;

import com.smartgarden.backend.realtime.DashboardSocket;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/realtime")
public class DashboardSocketController {
	private final DashboardSocket dashboard;

	public DashboardSocketController(DashboardSocket dashboard) {
		this.dashboard = dashboard;
	}

	@PostMapping("/ticket")
	public ResponseEntity<Map<String, String>> ticket(@AuthenticationPrincipal Jwt jwt) {
		String ticket = dashboard.issue(Long.valueOf(jwt.getSubject()), jwt.getExpiresAt());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("ticket", ticket));
	}
}
