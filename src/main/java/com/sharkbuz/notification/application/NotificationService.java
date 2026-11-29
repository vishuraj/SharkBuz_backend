package com.sharkbuz.notification.application;

import com.sharkbuz.notification.domain.Notification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Transactional notifications (FR-FUL-06). The dev adapter records the message and logs it;
 * plug an email/SMS/WhatsApp provider adapter in {@link #deliver(Notification)} for production.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {
    private final Notification.Repo repo;

    @Transactional
    public void notify(UUID userId, String recipient, String template, String subject, String body) {
        Notification n = new Notification();
        n.setUserId(userId);
        n.setRecipient(recipient);
        n.setTemplateCode(template);
        n.setSubject(subject);
        n.setBody(body);
        deliver(n);
        repo.save(n);
    }

    private void deliver(Notification n) {
        log.info("[NOTIFY {}] to={} subject=\"{}\" body=\"{}\"", n.getChannel(), n.getRecipient(), n.getSubject(), n.getBody());
        n.setStatus(Notification.Status.SENT);
        n.setSentAt(Instant.now());
    }

    public List<Notification> forUser(UUID userId) {
        return repo.findTop30ByUserIdOrderByCreatedAtDesc(userId);
    }

    public long unread(UUID userId) {
        return repo.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    public void markAllRead(UUID userId) {
        repo.findTop30ByUserIdOrderByCreatedAtDesc(userId).forEach(n -> {
            if (n.getReadAt() == null) n.setReadAt(Instant.now());
        });
    }
}
