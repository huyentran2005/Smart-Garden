package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Zone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    @Column(nullable = false)
    private Long deviceId;

    @Column(nullable = false, length = 100)
    private String name;

    private Double latitude;
    private Double longitude;

    @Column(length = 500)
    private String note;

    @Column(nullable = false)
    private Instant createdAt;

    public Zone(Long ownerId, Long deviceId, String name, Double latitude, Double longitude,
            String note, Instant createdAt) {
        this.ownerId = ownerId;
        this.deviceId = deviceId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.createdAt = createdAt;
        update(name, note);
    }

    public void update(String name, String note) {
        this.name = name;
        this.note = note;
    }
}
