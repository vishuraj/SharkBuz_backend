package com.sharkbuz.identity.domain;

import com.sharkbuz.shared.security.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class IdentityRepositories {
    private IdentityRepositories() {
    }

    public interface UserRepository extends JpaRepository<User, UUID> {
        Optional<User> findByEmailIgnoreCase(String email);

        Optional<User> findByMobile(String mobile);

        boolean existsByEmailIgnoreCase(String email);

        boolean existsByMobile(String mobile);

        @Query("select u from User u where lower(u.email) like lower(concat('%', :q, '%')) or lower(u.fullName) like lower(concat('%', :q, '%'))")
        Page<User> search(String q, Pageable pageable);

        @Query("select distinct u from User u join u.roles r where r = :role")
        List<User> findByRole(Role role);
    }

    public interface AddressRepository extends JpaRepository<Address, UUID> {
        List<Address> findByUserIdOrderByIsDefaultDescCreatedAtDesc(UUID userId);

        Optional<Address> findByIdAndUserId(UUID id, UUID userId);
    }

    public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {
        Optional<PasswordResetToken> findByTokenHash(String tokenHash);
    }
}
