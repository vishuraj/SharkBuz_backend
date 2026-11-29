package com.sharkbuz.cart.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Entity
@Table(name = "carts", uniqueConstraints = @UniqueConstraint(name = "uk_carts_user", columnNames = "userId"))
@Getter
@Setter
public class Cart extends BaseEntity {
    @Column(nullable = false)
    private UUID userId;
    @Column(nullable = false, length = 12)
    private String status = "ACTIVE";

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    private List<CartItem> items = new ArrayList<>();

    public interface Repo extends JpaRepository<Cart, UUID> {
        Optional<Cart> findByUserId(UUID userId);
    }
}
