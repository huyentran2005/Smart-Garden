package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Device;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {

    List<Device> findAllByOwnerIdOrderById(Long ownerId);

    Optional<Device> findByIdAndOwnerId(Long id, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Device d WHERE d.id = :id AND d.ownerId = :ownerId")
    Optional<Device> lockOwned(Long id, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Device d WHERE d.hardwareId = :hardwareId")
    Optional<Device> lockByHardwareId(String hardwareId);

    @Modifying
    @Query(value = """
            INSERT INTO device (hardware_id, last_ip, last_seen_at, created_at)
            VALUES (:hardwareId, :ip, :now, :now)
            ON CONFLICT (hardware_id) DO UPDATE
            SET last_ip = excluded.last_ip, last_seen_at = excluded.last_seen_at
            WHERE device.last_seen_at IS NULL OR device.last_seen_at <= excluded.last_seen_at
            """, nativeQuery = true)
    void recordSeen(String hardwareId, String ip, Instant now);
}
