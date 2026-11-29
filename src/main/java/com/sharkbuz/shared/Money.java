package com.sharkbuz.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Money helpers - always BigDecimal, never floating point (SRS 7.4). */
public final class Money {
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private Money() {
    }

    public static BigDecimal of(String v) {
        return new BigDecimal(v).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal round(BigDecimal v) {
        return v == null ? ZERO : v.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal percent(BigDecimal amount, BigDecimal pct) {
        return round(amount.multiply(pct).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
    }

    public static BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO : v;
    }
}
