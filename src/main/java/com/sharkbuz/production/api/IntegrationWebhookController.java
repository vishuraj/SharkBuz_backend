package com.sharkbuz.production.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.sharkbuz.production.application.ProductionService;
import com.sharkbuz.production.domain.Partner;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.shared.Hmac;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.events.IdempotencyService;
import com.sharkbuz.shipping.application.ShippingService;
import com.sharkbuz.shipping.domain.Shipment;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Signed, idempotent callbacks from print partners and couriers (SRS 10, 13).
 * Header {@code X-SharkBuz-Signature} = hex HMAC-SHA256(body, shared secret).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class IntegrationWebhookController {
    private final ProductionService production;
    private final ShippingService shipping;
    private final Partner.Repo partners;
    private final IdempotencyService idempotency;

    @Value("${sharkbuz.partner.webhook-secret}")
    private String partnerSecret;
    @Value("${sharkbuz.shipping.webhook-secret}")
    private String shippingSecret;

    /** Body: {"eventId":"...","externalJobRef":"...","status":"PRINTING","note":"..."} */
    @PostMapping("/partner/webhooks/{partner}")
    @Transactional
    public Map<String, String> partner(@PathVariable String partner, @RequestBody String body,
                                       @RequestHeader(value = "X-SharkBuz-Signature", required = false) String sig) {
        partners.findByCode(partner).orElseThrow(() -> ApiException.notFound("Partner"));
        JsonNode n = verified(partnerSecret, body, sig, "PARTNER_WEBHOOK:" + partner);
        if (n == null) return Map.of("status", "duplicate");
        production.applyPartnerUpdate(n.path("externalJobRef").asText(),
                ProductionJob.Status.valueOf(n.path("status").asText()), n.path("note").asText(null));
        return Map.of("status", "ok");
    }

    /** Body: {"eventId":"...","awb":"...","status":"IN_TRANSIT","location":"...","description":"..."} */
    @PostMapping("/shipping/webhooks/{provider}")
    @Transactional
    public Map<String, String> shipping(@PathVariable String provider, @RequestBody String body,
                                        @RequestHeader(value = "X-SharkBuz-Signature", required = false) String sig) {
        JsonNode n = verified(shippingSecret, body, sig, "SHIPPING_WEBHOOK:" + provider);
        if (n == null) return Map.of("status", "duplicate");
        shipping.applyByAwb(n.path("awb").asText(), Shipment.Status.valueOf(n.path("status").asText()),
                n.path("location").asText(null), n.path("description").asText(null));
        return Map.of("status", "ok");
    }

    private JsonNode verified(String secret, String body, String sig, String scope) {
        if (!Hmac.verify(secret, body, sig)) throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_SIGNATURE", "Invalid signature");
        JsonNode n;
        try {
            n = Json.MAPPER.readTree(body);
        } catch (Exception e) {
            throw ApiException.badRequest("MALFORMED", "Malformed body");
        }
        String eventId = n.path("eventId").asText();
        if (eventId.isBlank()) throw ApiException.badRequest("MALFORMED", "eventId is required");
        if (idempotency.seen(scope, eventId)) return null;
        idempotency.remember(scope, eventId, null, null);
        return n;
    }
}
