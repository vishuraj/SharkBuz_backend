package com.sharkbuz.identity.api;

import com.sharkbuz.identity.domain.Address;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.shared.security.Role;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class IdentityDtos {
    private IdentityDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 160) String email,
            @Pattern(regexp = "^$|^[6-9]\\d{9}$", message = "Enter a valid 10-digit Indian mobile number") String mobile,
            @NotBlank @Size(min = 8, max = 72, message = "Password must be 8-72 characters")
            @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "Password must contain letters and numbers") String password,
            @AssertTrue(message = "Please accept the terms and privacy policy") boolean acceptTerms,
            boolean marketingConsent) {
    }

    public record LoginRequest(@NotBlank String identifier, @NotBlank String password) {
    }

    public record ForgotPasswordRequest(@NotBlank @Email String email) {
    }

    public record ResetPasswordRequest(@NotBlank String token,
                                       @NotBlank @Size(min = 8, max = 72)
                                       @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "Password must contain letters and numbers")
                                       String newPassword) {
    }

    public record ChangePasswordRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 8, max = 72) String newPassword) {
    }

    public record UpdateProfileRequest(@NotBlank @Size(max = 120) String fullName,
                                       @Pattern(regexp = "^$|^[6-9]\\d{9}$", message = "Enter a valid 10-digit Indian mobile number") String mobile,
                                       boolean marketingConsent) {
    }

    public record UserView(UUID id, String fullName, String email, String mobile, Set<Role> roles,
                           boolean marketingConsent, String status, Instant createdAt, Instant lastLoginAt) {
        public static UserView of(User u) {
            return new UserView(u.getId(), u.getFullName(), u.getEmail(), u.getMobile(), u.getRoles(),
                    u.isMarketingConsent(), u.getStatus().name(), u.getCreatedAt(), u.getLastLoginAt());
        }
    }

    public record AuthResponse(String token, long expiresIn, UserView user) {
    }

    public record AddressRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = "^[6-9]\\d{9}$", message = "Enter a valid 10-digit mobile number") String phone,
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String state,
            @NotBlank @Pattern(regexp = "^[1-9]\\d{5}$", message = "Enter a valid 6-digit PIN code") String postalCode,
            boolean isDefault) {
    }

    public record AddressView(UUID id, String name, String phone, String line1, String line2, String city,
                              String state, String postalCode, String country, boolean isDefault) {
        public static AddressView of(Address a) {
            return new AddressView(a.getId(), a.getName(), a.getPhone(), a.getLine1(), a.getLine2(), a.getCity(),
                    a.getState(), a.getPostalCode(), a.getCountry(), a.isDefault());
        }
    }
}
