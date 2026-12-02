package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Zone;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ZoneRepository extends JpaRepository<Zone, Long> {

    List<Zone> findAllByOwnerIdOrderById(Long ownerId);

    Optional<Zone> findByIdAndOwnerId(Long id, Long ownerId);

    Optional<Zone> findByDeviceId(Long deviceId);

    boolean existsByDeviceId(Long deviceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT z FROM Zone z WHERE z.id = :id")
    Optional<Zone> lockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT z FROM Zone z WHERE z.id = :id AND z.ownerId = :ownerId")
    Optional<Zone> lockOwned(Long id, Long ownerId);
}
