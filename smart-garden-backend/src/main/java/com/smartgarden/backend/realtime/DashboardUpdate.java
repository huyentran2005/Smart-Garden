package com.smartgarden.backend.realtime;

public record DashboardUpdate(String deviceId, boolean notifications) {
	public static DashboardUpdate garden(String deviceId) {
		return new DashboardUpdate(deviceId, false);
	}

	public static DashboardUpdate notifications(String deviceId) {
		return new DashboardUpdate(deviceId, true);
	}
}
