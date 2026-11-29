package com.sharkbuz.identity.application;

import com.sharkbuz.identity.api.IdentityDtos.*;
import com.sharkbuz.identity.domain.IdentityRepositories.PasswordResetTokenRepository;
import com.sharkbuz.identity.domain.IdentityRepositories.UserRepository;
import com.sharkbuz.identity.domain.PasswordResetToken;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.notification.application.NotificationService;
import com.sharkbuz.shared.Hmac;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.JwtService;
import com.sharkbuz.shared.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final NotificationService notifications;
    private final AuditService audit;

    @Transactional
    public AuthResponse register(RegisterRequest r) {
        String email = r.email().trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(email)) throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        String mobile = blankToNull(r.mobile());
        if (mobile != null && users.existsByMobile(mobile)) throw ApiException.conflict("MOBILE_TAKEN", "This mobile number is already registered");
        User u = new User();
        u.setFullName(r.fullName().trim());
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPasswordHash(encoder.encode(r.password()));
        u.setRoles(EnumSet.of(Role.CUSTOMER));
        u.setMarketingConsent(r.marketingConsent());
        u.setTermsAcceptedAt(Instant.now());
        u.setLastLoginAt(Instant.now());
        users.save(u);
        notifications.notify(u.getId(), u.getEmail(), "WELCOME", "Welcome to SharkBuz",
                "Hi " + u.getFullName() + ", your SharkBuz account is ready. Start designing your first custom tee!");
        return token(u);
    }

    @Transactional
    public AuthResponse login(LoginRequest r) {
        String id = r.identifier().trim();
        User u = (id.contains("@") ? users.findByEmailIgnoreCase(id) : users.findByMobile(id))
                .orElseThrow(() -> new BadCredentialsException("bad"));
        if (!encoder.matches(r.password(), u.getPasswordHash())) throw new BadCredentialsException("bad");
        if (u.getStatus() != User.Status.ACTIVE) throw new DisabledException("disabled");
        u.setLastLoginAt(Instant.now());
        return token(u);
    }

    /** Always succeeds from the caller's view to avoid account enumeration. */
    @Transactional
    public void forgotPassword(ForgotPasswordRequest r) {
        users.findByEmailIgnoreCase(r.email().trim()).ifPresent(u -> {
            byte[] raw = new byte[32];
            RANDOM.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            PasswordResetToken t = new PasswordResetToken();
            t.setUserId(u.getId());
            t.setTokenHash(Hmac.sha256(token.getBytes(StandardCharsets.UTF_8)));
            t.setExpiresAt(Instant.now().plus(30, ChronoUnit.MINUTES));
            resetTokens.save(t);
            notifications.notify(u.getId(), u.getEmail(), "PASSWORD_RESET", "Reset your SharkBuz password",
                    "Use this link within 30 minutes: /reset-password?token=" + token);
        });
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest r) {
        PasswordResetToken t = resetTokens.findByTokenHash(Hmac.sha256(r.token().getBytes(StandardCharsets.UTF_8)))
                .filter(x -> x.getUsedAt() == null && x.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.badRequest("INVALID_TOKEN", "This reset link is invalid or has expired"));
        User u = users.findById(t.getUserId()).orElseThrow(() -> ApiException.notFound("User"));
        u.setPasswordHash(encoder.encode(r.newPassword()));
        t.setUsedAt(Instant.now());
        audit.record("PASSWORD_RESET", "User", u.getId(), null, null);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest r) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (!encoder.matches(r.currentPassword(), u.getPasswordHash()))
            throw ApiException.badRequest("WRONG_PASSWORD", "Current password is incorrect");
        u.setPasswordHash(encoder.encode(r.newPassword()));
    }

    public AuthResponse token(User u) {
        Set<Role> roles = u.getRoles().isEmpty() ? EnumSet.of(Role.CUSTOMER) : EnumSet.copyOf(u.getRoles());
        AuthPrincipal p = new AuthPrincipal(u.getId(), u.getEmail(), u.getFullName(), roles);
        return new AuthResponse(jwt.issue(p), jwt.expirySeconds(), UserView.of(u));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
