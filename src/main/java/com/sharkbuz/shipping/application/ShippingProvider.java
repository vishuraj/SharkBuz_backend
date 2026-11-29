package com.sharkbuz.shipping.application;

import java.time.LocalDate;

/** Courier / aggregator adapter (SRS 12). Implement for Shiprocket or a direct courier. */
public interface ShippingProvider {
    record Booking(String awb, String labelKey, LocalDate expectedDelivery) {
    }

    String code();

    boolean serviceable(String postalCode);

    Booking book(String orderNumber, String postalCode, int weightGrams, String service);
}
