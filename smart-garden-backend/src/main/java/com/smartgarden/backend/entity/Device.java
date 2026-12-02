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
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 18)
    private String hardwareId;

    private Long ownerId;

    @Column(length = 100)
    private String displayName;

    @Column(length = 15)
    private String lastIp;

    private Instant lastSeenAt;
    private Instant claimedAt;

    @Column(nullable = false)
    private Instant createdAt;

    public void claim(Long ownerId, String displayName, Instant claimedAt) {
        this.ownerId = ownerId;
        this.displayName = displayName;
        this.claimedAt = claimedAt;
    }

    public void rename(String displayName) {
        this.displayName = displayName;
    }

    public void unclaim() {
        ownerId = null;
        displayName = null;
        claimedAt = null;
    }
}
