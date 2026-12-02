package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.Device;

import java.time.Instant;
import java.util.regex.Pattern;

public final class DeviceNetwork {

    private static final Pattern IPV4 = Pattern.compile("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}");

    private DeviceNetwork() {}

    public static boolean isOnline(Device device, Instant now, long onlineSeconds) {
        Instant seen = device.getLastSeenAt();
        return seen != null && !seen.isBefore(now.minusSeconds(onlineSeconds));
    }

    public static boolean isLanAddress(String ip) {
        if (ip == null || !IPV4.matcher(ip).matches()) {
            return false;
        }
        String[] octets = ip.split("\\.");
        int first = Integer.parseInt(octets[0]);
        int second = Integer.parseInt(octets[1]);
        if (second > 255 || Integer.parseInt(octets[2]) > 255 || Integer.parseInt(octets[3]) > 255) {
            return false;
        }
        return first == 10 || (first == 172 && second >= 16 && second <= 31)
                || (first == 192 && second == 168);
    }
}
