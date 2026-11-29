package com.sharkbuz.shared.security;

import java.util.EnumSet;
import java.util.Set;

/** Actors from SRS section 4. */
public enum Role {
    CUSTOMER,
    ADMIN,
    CATALOGUE_MANAGER,
    ARTWORK_OPERATOR,
    PRODUCTION_MANAGER,
    PRINT_PARTNER,
    QC_OPERATOR,
    SUPPORT_AGENT,
    FINANCE_OPERATOR,
    SYSTEM_ADMIN;

    public static final Set<Role> STAFF = EnumSet.complementOf(EnumSet.of(CUSTOMER));
}
