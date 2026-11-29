package com.sharkbuz.production.application;

import com.sharkbuz.production.domain.Partner;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Print-partner adapter (SRS 12). The sandbox implementation accepts the job immediately and
 * returns an external reference; status updates arrive via the operations portal or the
 * signed partner webhook. Replace with a vendor API client (e.g. Qikink/Printrove) per partner.
 */
@Component
public class PartnerAdapter {
    private static final SecureRandom RANDOM = new SecureRandom();

    public String submit(Partner partner, String manifestJson) {
        if (partner.getStatus() != Partner.Status.ACTIVE) throw new IllegalStateException("Partner " + partner.getCode() + " is not active");
        return partner.getCode().toUpperCase() + "-" + (100000 + RANDOM.nextInt(899999));
    }
}
