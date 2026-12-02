package com.smartgarden.backend.client;

import com.smartgarden.backend.config.Esp32Properties;
import com.smartgarden.backend.entity.Device;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class Esp32PumpClientTests {

    @Test
    void usesEachDeviceAddressAndSkipsStaleOrInvalidAddresses() {
        Instant now = Instant.parse("2026-12-03T00:00:00Z");
        RestTemplate rest = new RestTemplate();
        var server = MockRestServiceServer.bindTo(rest).build();
        var properties = new Esp32Properties("test-pump-key", Duration.ofSeconds(3), Duration.ofSeconds(5));
        var client = new Esp32PumpClient(rest, properties, Clock.fixed(now, ZoneOffset.UTC), 120);

        server.expect(requestTo("http://192.168.5.10/api/pump/on"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("X-API-Key", "test-pump-key"))
                .andRespond(withSuccess("{\"pump\":true}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://10.50.1.11/api/pump"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("X-API-Key", "test-pump-key"))
                .andRespond(withSuccess("{\"pump\":false}", MediaType.APPLICATION_JSON));

        assertThat(client.turnOn(device(1L, "192.168.5.10", now)).body().pump()).isTrue();
        assertThat(client.getStatus(device(2L, "10.50.1.11", now)).body().pump()).isFalse();
        assertThat(client.getStatus(device(3L, "192.168.5.11", now.minusSeconds(121))).reachable()).isFalse();
        assertThat(client.getStatus(device(4L, "127.0.0.1", now)).reachable()).isFalse();
        assertThat(client.getStatus(device(5L, "192.168.5.1:8080", now)).reachable()).isFalse();
        server.verify();
    }

    private static Device device(long id, String lastIp, Instant lastSeenAt) {
        Device device = org.springframework.beans.BeanUtils.instantiateClass(Device.class);
        ReflectionTestUtils.setField(device, "id", id);
        ReflectionTestUtils.setField(device, "lastIp", lastIp);
        ReflectionTestUtils.setField(device, "lastSeenAt", lastSeenAt);
        return device;
    }
}
