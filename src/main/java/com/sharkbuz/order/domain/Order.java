package com.sharkbuz.order.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Entity(name = "CustomerOrder")
@Table(name = "orders",
        uniqueConstraints = @UniqueConstraint(name = "uk_orders_number", columnNames = "orderNumber"),
        indexes = {@Index(name = "ix_orders_user_created", columnList = "userId,createdAt"),
                @Index(name = "ix_orders_status_created", columnList = "status,createdAt")})
@Getter
@Setter
public class Order extends BaseEntity {
    public enum PaymentStatus { INITIATED, PENDING, CAPTURED, FAILED, CANCELLED, COD_PENDING, COD_COLLECTED,
        REFUND_PENDING, PARTIALLY_REFUNDED, REFUNDED }

    @Column(nullable = false, length = 24)
    private String orderNumber;
    @Column(nullable = false)
    private UUID userId;
    private String customerName;
    private String customerEmail;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String addressSnapshotJson;
    @Column(length = 12)
    private String shipPostalCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus paymentStatus;
    @Column(nullable = false, length = 20)
    private String paymentMethod;
    @Column(nullable = false, length = 3)
    private String currency = "INR";
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal subtotal;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal discount;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal tax;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal shipping;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal codFee;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal total;
    @Column(precision = 12, scale = 2)
    private BigDecimal refundedAmount = BigDecimal.ZERO;
    @Column(length = 30)
    private String promoCode;
    @Column(length = 12)
    private String delivery;
    private int ruleVersion;
    private LocalDate expectedDeliveryDate;
    private Instant paidAt;
    private Instant cancelledAt;
    @Column(length = 300)
    private String cancelReason;
    @Column(length = 500)
    private String customerNote;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    private List<OrderItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    private List<OrderEvent> events = new ArrayList<>();

    public interface Repo extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {
        Optional<Order> findByOrderNumber(String orderNumber);

        Page<Order> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

        long countByStatus(OrderStatus status);

        boolean existsByOrderNumber(String orderNumber);

        @Query("select coalesce(sum(o.total), 0) from CustomerOrder o where o.paymentStatus in :statuses and o.createdAt >= :from")
        BigDecimal revenueSince(List<PaymentStatus> statuses, Instant from);

        @Query("select count(o) from CustomerOrder o where o.createdAt >= :from")
        long countSince(Instant from);

        List<Order> findByCreatedAtBetweenOrderByCreatedAtAsc(Instant from, Instant to);

        List<Order> findTop8ByOrderByCreatedAtDesc();
    }
}
