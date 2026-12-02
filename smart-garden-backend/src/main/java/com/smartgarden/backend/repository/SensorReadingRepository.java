package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.SensorReading;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface SensorReadingRepository extends JpaRepository<SensorReading, Long> {

    Optional<SensorReading> findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(Long deviceId);

    @Modifying
    @Query("DELETE FROM SensorReading r WHERE r.deviceId = :deviceId")
    void deleteForDevice(Long deviceId);
}
