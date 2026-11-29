package com.sharkbuz.support.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

/** Support case linked to customer/order with priority, owner and resolution (FR-ADM-04). */
@Entity
@Table(name = "support_cases", uniqueConstraints = @UniqueConstraint(name = "uk_cases_number", columnNames = "caseNumber"))
@Getter
@Setter
public class SupportCase extends BaseEntity {
    public enum Status { OPEN, IN_PROGRESS, WAITING_ON_CUSTOMER, RESOLVED, CLOSED }

    public enum Priority { LOW, MEDIUM, HIGH, URGENT }

    @Column(nullable = false, length = 20)
    private String caseNumber;
    private UUID userId;
    @Column(length = 160)
    private String customerEmail;
    private UUID orderId;
    @Column(length = 24)
    private String orderNumber;
    @Column(nullable = false, length = 160)
    private String subject;
    @Column(nullable = false, length = 40)
    private String category = "GENERAL";
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Status status = Status.OPEN;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority priority = Priority.MEDIUM;
    private UUID assignedTo;
    @Column(length = 160)
    private String assignedToEmail;
    @Column(length = 1000)
    private String resolution;
    private boolean systemGenerated;

    @OneToMany(mappedBy = "supportCase", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    private List<CaseMessage> messages = new ArrayList<>();

    public interface Repo extends JpaRepository<SupportCase, UUID> {
        List<SupportCase> findByUserIdOrderByCreatedAtDesc(UUID userId);

        Page<SupportCase> findAllByOrderByCreatedAtDesc(Pageable p);

        Page<SupportCase> findByStatusOrderByCreatedAtDesc(Status status, Pageable p);

        long countByStatusIn(Collection<Status> statuses);

        boolean existsByCaseNumber(String n);
    }
}
