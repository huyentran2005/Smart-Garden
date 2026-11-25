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

public interface NotificationRepository extends JpaRepository<Notification, Long> {

	List<Notification> findTop50ByOrderByCreatedAtDesc();

	List<Notification> findTop50ByReadAtIsNullOrderByCreatedAtDesc();

	boolean existsByTypeAndReadAtIsNull(NotificationType type);

	@Transactional
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Notification n SET n.readAt = :now WHERE n.readAt IS NULL")
	int markAllRead(@Param("now") Instant now);
}
