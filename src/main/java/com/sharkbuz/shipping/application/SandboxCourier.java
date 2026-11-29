package com.sharkbuz.shipping.application;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.LocalDate;

/** Sandbox courier used for development and demos; generates AWBs locally. */
@Component
public class SandboxCourier implements ShippingProvider {
    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    public String code() {
        return "SHARKSHIP";
    }

    /** Every valid 6-digit Indian PIN is serviceable except the reserved test prefix 999. */
    @Override
    public boolean serviceable(String postalCode) {
        return postalCode != null && postalCode.matches("[1-9]\\d{5}") && !postalCode.startsWith("999");
    }

    @Override
    public Booking book(String orderNumber, String postalCode, int weightGrams, String service) {
        String awb = "SBX" + (100000000L + (long) (RANDOM.nextDouble() * 899999999L));
        int days = "EXPRESS".equals(service) ? 2 : 5;
        return new Booking(awb, "labels/" + awb + ".pdf", LocalDate.now().plusDays(days));
    }
}
