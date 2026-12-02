package com.smartgarden.backend.mqtt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.repository.SensorReadingRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class MqttSensorSubscriber {

    private static final Logger log = LoggerFactory.getLogger(MqttSensorSubscriber.class);

    private final SensorReadingRepository repository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String topic;
    private final String clientId;
    private final AtomicLong lastEntryId = new AtomicLong(System.currentTimeMillis() * 1000);

    private volatile boolean running = true;
    private MqttClient client;
    private Thread worker;

    public MqttSensorSubscriber(
            SensorReadingRepository repository,
            @Value("${mqtt.host:localhost}") String host,
            @Value("${mqtt.port:1883}") int port,
            @Value("${mqtt.username:}") String username,
            @Value("${mqtt.password:}") String password,
            @Value("${mqtt.topic:smartgarden/+/telemetry}") String topic,
            @Value("${mqtt.client-id:smart-garden-backend}") String clientId) {
        this.repository = repository;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
        this.topic = topic;
        this.clientId = clientId;
    }

    @PostConstruct
    void start() {
        worker = new Thread(this::connectUntilReady, "mqtt-sensor-subscriber");
        worker.setDaemon(true);
        worker.start();
    }

    private void connectUntilReady() {
        while (running) {
            try {
                connect();
                while (running && client != null && client.isConnected()) {
                    Thread.sleep(1000);
                }
            } catch (Exception e) {
                log.warn("MQTT subscriber unavailable: {}", e.getMessage());
            } finally {
                closeClient();
            }
            sleepBeforeRetry();
        }
    }

    private void connect() throws MqttException {
        String broker = "tcp://" + host + ":" + port;
        client = new MqttClient(broker, clientId, null);
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(5);
        if (!username.isBlank()) {
            options.setUserName(username);
            options.setPassword(password.toCharArray());
        }
        client.connect(options);
        client.subscribe(topic, 1, this::handleMessage);
        log.info("MQTT sensor subscriber connected to {} and subscribed to {}", broker, topic);
    }

    private void handleMessage(String messageTopic, MqttMessage message) {
        try {
            JsonNode json = objectMapper.readTree(message.getPayload());
            SensorReading reading = new SensorReading(
                    lastEntryId.incrementAndGet(),
                    Instant.now(),
                    requiredDouble(json, "temperature"),
                    requiredDouble(json, "airHumidity"),
                    requiredDouble(json, "soil"),
                    requiredDouble(json, "light"),
                    status(json, "pump"),
                    status(json, "water"));
            repository.save(reading);
            log.info("Saved sensor telemetry from {}", messageTopic);
        } catch (Exception e) {
            log.warn("Invalid MQTT sensor message on {}: {}", messageTopic, e.getMessage());
        }
    }

    private static double requiredDouble(JsonNode json, String field) {
        JsonNode value = json.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException("Missing numeric field: " + field);
        }
        return value.asDouble();
    }

    private static short status(JsonNode json, String field) {
        JsonNode value = json.get(field);
        if (value == null || !value.isBoolean()) {
            throw new IllegalArgumentException("Missing boolean field: " + field);
        }
        return (short) (value.asBoolean() ? 1 : 0);
    }

    private void sleepBeforeRetry() {
        try {
            Thread.sleep(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }

    private void closeClient() {
        if (client == null) return;
        try {
            if (client.isConnected()) client.disconnect();
            client.close();
        } catch (MqttException e) {
            log.debug("MQTT client close failed: {}", e.getMessage());
        } finally {
            client = null;
        }
    }

    @PreDestroy
    void stop() {
        running = false;
        if (worker != null) worker.interrupt();
        closeClient();
    }
}
