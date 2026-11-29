package com.sharkbuz.notification.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "notifications", indexes = @Index(name = "ix_notifications_user", columnList = "userId,createdAt"))
@Getter
@Setter
public class Notification {
    public enum Channel { EMAIL, SMS, WHATSAPP, IN_APP }

    public enum Status { QUEUED, SENT, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID userId;
    private String recipient;
    @Enumerated(EnumType.STRING)
    private Channel channel = Channel.EMAIL;
    @Column(nullable = false)
    private String templateCode;
    private String subject;
    @Column(length = 2000)
    private String body;
    @Enumerated(EnumType.STRING)
    private Status status = Status.QUEUED;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
    private Instant sentAt;
    private Instant readAt;

    public interface Repo extends JpaRepository<Notification, UUID> {
        List<Notification> findTop30ByUserIdOrderByCreatedAtDesc(UUID userId);

        long countByUserIdAndReadAtIsNull(UUID userId);
    }
}
