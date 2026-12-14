package com.smartgarden.backend.util;

public final class WeatherCodes {

	private WeatherCodes() {
	}

	public static String describe(Integer code) {
		if (code == null) {
			return "Không có dữ liệu";
		}
		return switch (code) {
			case 0 -> "Trời quang";
			case 1 -> "Ít mây";
			case 2 -> "Có mây";
			case 3 -> "Nhiều mây";
			case 45, 48 -> "Sương mù";
			case 51, 53, 55 -> "Mưa phùn";
			case 56, 57 -> "Mưa phùn lạnh";
			case 61 -> "Mưa nhỏ";
			case 63 -> "Mưa vừa";
			case 65 -> "Mưa to";
			case 66, 67 -> "Mưa lạnh";
			case 71, 73, 75, 77 -> "Tuyết";
			case 80 -> "Mưa rào nhẹ";
			case 81 -> "Mưa rào";
			case 82 -> "Mưa rào lớn";
			case 85, 86 -> "Mưa tuyết";
			case 95 -> "Dông";
			case 96, 99 -> "Dông kèm mưa đá";
			default -> "Không xác định";
		};
	}
}
