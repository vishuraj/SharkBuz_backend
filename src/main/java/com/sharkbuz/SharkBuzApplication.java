package com.sharkbuz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SharkBuz print-on-demand platform.
 * <p>
 * Modular monolith: one deployable with strict module packages (identity, catalogue, design,
 * pricing, cart, order, payment, production, shipping, notification, support, admin) and a
 * shared kernel (security, errors, audit, outbox events, storage).
 */
@SpringBootApplication
@EnableScheduling
@EnableJpaRepositories(considerNestedRepositories = true)
public class SharkBuzApplication {
    public static void main(String[] args) {
        SpringApplication.run(SharkBuzApplication.class, args);
    }
}
