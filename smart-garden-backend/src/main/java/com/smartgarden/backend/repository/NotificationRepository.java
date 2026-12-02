package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Notification;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query("""
            SELECT n FROM Notification n WHERE n.userId = :userId
            AND (:zoneId IS NULL OR n.zoneId = :zoneId)
            AND (:unreadOnly = false OR n.readAt IS NULL)
            ORDER BY n.createdAt DESC, n.id DESC
            """)
    List<Notification> listForUser(Long userId, Long zoneId, boolean unreadOnly, Limit limit);

    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    long countByUserIdAndZoneIdAndReadAtIsNull(Long userId, Long zoneId);

    @Transactional
    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now WHERE n.userId = :userId AND n.readAt IS NULL")
    int markAllRead(Long userId, Instant now);

    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO notification (user_id, zone_id, type, message, created_at)
            VALUES (:userId, :zoneId, :type, :message, :now)
            ON CONFLICT (user_id, zone_id, type) WHERE read_at IS NULL DO NOTHING
            """, nativeQuery = true)
    void insertUnread(Long userId, Long zoneId, String type, String message, Instant now);
}
