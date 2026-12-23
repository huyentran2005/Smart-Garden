package com.smartgarden.backend.service;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeviceProvisioningTests {
	@Test
	void matchesPublishedHiveMqFileRbacExample() throws Exception {
		// The public File RBAC README uses this salt and 100 rounds for its "pass1" example.
		String encodedSalt = "WFNQUVB0UkxjM04xa0hSR1BQNGhuOTJKVzdlbXA4bjk=";
		byte[] salt = Base64.getDecoder().decode(encodedSalt);
		String expectedHash = "FY12nwpUEbBK9EKQ/Aw/rQKSoA7jXsC0HKELwU2mLCVU39bJVK0zf4NemuFeDOHPO4BW1nOjxi6NporkC6rUog==";

		assertEquals(encodedSalt + ":100:" + expectedHash, DeviceProvisioning.formatPasswordHash("pass1", salt, 100));
	}
}
