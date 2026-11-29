package com.sharkbuz.identity.api;

import com.sharkbuz.identity.api.IdentityDtos.*;
import com.sharkbuz.identity.application.AuthService;
import com.sharkbuz.identity.domain.Address;
import com.sharkbuz.identity.domain.IdentityRepositories.AddressRepository;
import com.sharkbuz.identity.domain.IdentityRepositories.UserRepository;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.notification.application.NotificationService;
import com.sharkbuz.notification.domain.Notification;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/account")
@RequiredArgsConstructor
public class AccountController {
    private final UserRepository users;
    private final AddressRepository addresses;
    private final AuthService auth;
    private final NotificationService notifications;

    @GetMapping("/me")
    public UserView me() {
        return UserView.of(user());
    }

    @PutMapping("/me")
    @Transactional
    public UserView update(@Valid @RequestBody UpdateProfileRequest r) {
        User u = user();
        String mobile = r.mobile() == null || r.mobile().isBlank() ? null : r.mobile().trim();
        if (mobile != null && !mobile.equals(u.getMobile()) && users.existsByMobile(mobile))
            throw ApiException.conflict("MOBILE_TAKEN", "This mobile number is already registered");
        u.setFullName(r.fullName().trim());
        u.setMobile(mobile);
        u.setMarketingConsent(r.marketingConsent());
        return UserView.of(u);
    }

    @PostMapping("/change-password")
    public Map<String, String> changePassword(@Valid @RequestBody ChangePasswordRequest r) {
        auth.changePassword(CurrentUser.require().id(), r);
        return Map.of("message", "Password updated");
    }

    @GetMapping("/addresses")
    public List<AddressView> addresses() {
        return addresses.findByUserIdOrderByIsDefaultDescCreatedAtDesc(CurrentUser.require().id())
                .stream().map(AddressView::of).toList();
    }

    @PostMapping("/addresses")
    @Transactional
    public AddressView addAddress(@Valid @RequestBody AddressRequest r) {
        UUID uid = CurrentUser.require().id();
        Address a = new Address();
        a.setUserId(uid);
        apply(a, r);
        List<Address> existing = addresses.findByUserIdOrderByIsDefaultDescCreatedAtDesc(uid);
        if (existing.isEmpty()) a.setDefault(true);
        if (a.isDefault()) existing.forEach(x -> x.setDefault(false));
        return AddressView.of(addresses.save(a));
    }

    @PutMapping("/addresses/{id}")
    @Transactional
    public AddressView updateAddress(@PathVariable UUID id, @Valid @RequestBody AddressRequest r) {
        UUID uid = CurrentUser.require().id();
        Address a = addresses.findByIdAndUserId(id, uid).orElseThrow(() -> ApiException.notFound("Address"));
        apply(a, r);
        if (a.isDefault()) addresses.findByUserIdOrderByIsDefaultDescCreatedAtDesc(uid)
                .forEach(x -> x.setDefault(x.getId().equals(id)));
        return AddressView.of(a);
    }

    @DeleteMapping("/addresses/{id}")
    @Transactional
    public void deleteAddress(@PathVariable UUID id) {
        Address a = addresses.findByIdAndUserId(id, CurrentUser.require().id()).orElseThrow(() -> ApiException.notFound("Address"));
        addresses.delete(a);
    }

    @GetMapping("/notifications")
    public Map<String, Object> notifications() {
        AuthPrincipal p = CurrentUser.require();
        List<Notification> list = notifications.forUser(p.id());
        return Map.of("unread", notifications.unread(p.id()), "items", list);
    }

    @PostMapping("/notifications/read")
    public void markRead() {
        notifications.markAllRead(CurrentUser.require().id());
    }

    private void apply(Address a, AddressRequest r) {
        a.setName(r.name().trim());
        a.setPhone(r.phone().trim());
        a.setLine1(r.line1().trim());
        a.setLine2(r.line2() == null ? null : r.line2().trim());
        a.setCity(r.city().trim());
        a.setState(r.state().trim());
        a.setPostalCode(r.postalCode().trim());
        a.setDefault(r.isDefault());
    }

    private User user() {
        return users.findById(CurrentUser.require().id()).orElseThrow(() -> ApiException.unauthorized("Account not found"));
    }
}
