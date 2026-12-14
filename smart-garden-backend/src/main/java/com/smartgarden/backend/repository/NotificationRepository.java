package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Notification;
import com.smartgarden.backend.entity.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

	List<Notification> findTop50ByDeviceIdOrderByCreatedAtDesc(String deviceId);

	List<Notification> findTop50ByDeviceIdAndReadAtIsNullOrderByCreatedAtDesc(String deviceId);

	boolean existsByDeviceIdAndTypeAndReadAtIsNull(String deviceId, NotificationType type);

	Optional<Notification> findByIdAndDeviceId(Long id, String deviceId);

	@Transactional
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Notification n SET n.readAt = :now WHERE n.deviceId IS NOT DISTINCT FROM :deviceId AND n.readAt IS NULL")
	int markAllRead(@Param("deviceId") String deviceId, @Param("now") Instant now);
}
