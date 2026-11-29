package com.sharkbuz.order.application;

import com.sharkbuz.cart.application.CartService;
import com.sharkbuz.cart.application.CartService.ItemView;
import com.sharkbuz.cart.domain.Cart;
import com.sharkbuz.cart.domain.CartItem;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.domain.CatalogueRepositories.ProductVariantRepository;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.catalogue.domain.ProductVariant;
import com.sharkbuz.design.domain.DesignVersion;
import com.sharkbuz.design.application.DesignService;
import com.sharkbuz.identity.api.IdentityDtos.AddressView;
import com.sharkbuz.identity.domain.Address;
import com.sharkbuz.identity.domain.IdentityRepositories.AddressRepository;
import com.sharkbuz.identity.domain.IdentityRepositories.UserRepository;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderItem;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.pricing.application.PricingEngine;
import com.sharkbuz.pricing.application.PricingEngine.Delivery;
import com.sharkbuz.pricing.application.PricingEngine.PricedLine;
import com.sharkbuz.pricing.application.PricingEngine.Totals;
import com.sharkbuz.pricing.application.PricingSettingsService;
import com.sharkbuz.pricing.application.QuoteService.QuoteView;
import com.sharkbuz.pricing.domain.Promotion;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.events.IdempotencyService;
import com.sharkbuz.shared.events.OutboxService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shipping.application.ShippingProvider;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Checkout: revalidates every cart line server-side (quote, availability, design readiness,
 * address serviceability) and creates the order idempotently (FR-CHK-03, SRS 8.4 step 7).
 */
@Service
@RequiredArgsConstructor
public class CheckoutService {
    public static final Set<String> PAYMENT_METHODS = Set.of("UPI", "CARD", "NETBANKING", "WALLET", "COD");
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final CartService carts;
    private final CatalogueService catalogue;
    private final ProductVariantRepository variants;
    private final DesignService designs;
    private final AddressRepository addresses;
    private final UserRepository users;
    private final PricingEngine engine;
    private final PricingSettingsService settings;
    private final Promotion.Repo promotions;
    private final Order.Repo orders;
    private final OrderService orderService;
    private final OutboxService outbox;
    private final IdempotencyService idempotency;
    private final ShippingProvider shipping;

    public record CheckoutRequest(@NotNull UUID addressId, Delivery delivery, @Size(max = 30) String promoCode,
                                  @NotBlank String paymentMethod, BigDecimal acceptedTotal,
                                  @Size(max = 500) String note) {
    }

    public record Issue(String code, String message, UUID itemId) {
    }

    public record CheckoutSummary(List<ItemView> items, Totals totals, AddressView address, boolean priceChanged,
                                  List<Issue> issues, boolean canPlaceOrder, LocalDate expectedDeliveryDate,
                                  boolean codAvailable, Set<String> paymentMethods) {
    }

    public record PlacedOrder(String orderNumber, String status, BigDecimal total, String paymentMethod,
                              boolean paymentRequired) {
    }

    @Transactional
    public CheckoutSummary validate(UUID userId, CheckoutRequest r) {
        return evaluate(userId, r, false);
    }

    private CheckoutSummary evaluate(UUID userId, CheckoutRequest r, boolean strict) {
        Cart cart = carts.cart(userId);
        List<Issue> issues = new ArrayList<>();
        if (cart.getItems().isEmpty()) issues.add(new Issue("EMPTY_CART", "Your cart is empty", null));

        Address address = addresses.findByIdAndUserId(r.addressId(), userId).orElse(null);
        if (address == null) issues.add(new Issue("ADDRESS_REQUIRED", "Please choose a delivery address", null));
        else if (!shipping.serviceable(address.getPostalCode()))
            issues.add(new Issue("NOT_SERVICEABLE", "We don't deliver to PIN code " + address.getPostalCode() + " yet", null));

        boolean cod = "COD".equalsIgnoreCase(r.paymentMethod());
        if (!PAYMENT_METHODS.contains(r.paymentMethod() == null ? "" : r.paymentMethod().toUpperCase()))
            issues.add(new Issue("PAYMENT_METHOD", "Choose a valid payment method", null));

        boolean priceChanged = false;
        List<ItemView> items = new ArrayList<>();
        List<PricedLine> lines = new ArrayList<>();
        for (CartItem item : cart.getItems()) {
            BigDecimal before = item.getItemNet();
            try {
                QuoteView qv = carts.requote(item, userId);
                if (!qv.printable()) {
                    issues.add(new Issue("NOT_PRINTABLE", qv.blockingReason(), item.getId()));
                    continue;
                }
                carts.apply(item, qv);
            } catch (ApiException e) {
                issues.add(new Issue(e.getCode(), e.getMessage(), item.getId()));
                continue;
            }
            if (before != null && before.compareTo(item.getItemNet()) != 0) priceChanged = true;
            if (item.getDesignVersionId() != null) {
                DesignVersion v = designs.version(item.getDesignVersionId());
                if (v.getValidationStatus() == DesignVersion.ValidationStatus.INVALID)
                    issues.add(new Issue("DESIGN_INVALID", "A design in your cart needs attention before checkout", item.getId()));
            }
            ItemView iv = carts.itemView(item);
            items.add(iv);
            lines.add(new PricedLine(item.getItemNet(), iv.taxRate()));
        }

        Totals totals = engine.totals(lines, r.promoCode(), r.delivery() == null ? Delivery.STANDARD : r.delivery(),
                cod, settings.current(), strict);
        if (r.promoCode() != null && !r.promoCode().isBlank() && totals.promoCode() == null)
            issues.add(new Issue("PROMO", totals.promoMessage(), null));
        BigDecimal codLimit = new BigDecimal("5000");
        boolean codAvailable = totals.total().compareTo(codLimit) <= 0;
        if (cod && !codAvailable) issues.add(new Issue("COD_LIMIT", "Cash on delivery is available for orders up to ₹5,000", null));

        LocalDate eta = LocalDate.now(IST).plusDays(totals.deliveryDays() + maxLeadTime(cart));
        boolean blocking = issues.stream().anyMatch(i -> !"PROMO".equals(i.code()));
        return new CheckoutSummary(items, totals, address == null ? null : AddressView.of(address), priceChanged,
                issues, !blocking, eta, codAvailable, PAYMENT_METHODS);
    }

    @Transactional
    public PlacedOrder placeOrder(UUID userId, String idempotencyKey, CheckoutRequest r) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100)
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        String scopedKey = userId + ":" + idempotencyKey;
        var prior = idempotency.find("ORDER_CREATE", scopedKey);
        if (prior.isPresent()) return Json.read(prior.get().getResponseJson(), PlacedOrder.class);

        CheckoutSummary s = evaluate(userId, r, true);
        if (!s.canPlaceOrder()) throw ApiException.unprocessable("CHECKOUT_INVALID", s.issues().get(0).message(), s);
        if (r.acceptedTotal() == null || r.acceptedTotal().compareTo(s.totals().total()) != 0)
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_CHANGED",
                    "The total has changed to ₹" + s.totals().total() + ". Please review and confirm.", s);

        User user = users.findById(userId).orElseThrow(() -> ApiException.unauthorized("Account not found"));
        Address address = addresses.findByIdAndUserId(r.addressId(), userId).orElseThrow();
        Cart cart = carts.cart(userId);
        boolean cod = "COD".equalsIgnoreCase(r.paymentMethod());

        Order o = new Order();
        o.setOrderNumber(newOrderNumber());
        o.setUserId(userId);
        o.setCustomerName(user.getFullName());
        o.setCustomerEmail(user.getEmail());
        o.setAddressSnapshotJson(Json.write(AddressView.of(address)));
        o.setShipPostalCode(address.getPostalCode());
        o.setStatus(OrderStatus.PENDING_PAYMENT);
        o.setPaymentStatus(cod ? Order.PaymentStatus.COD_PENDING : Order.PaymentStatus.INITIATED);
        o.setPaymentMethod(r.paymentMethod().toUpperCase());
        Totals t = s.totals();
        o.setSubtotal(t.subtotal());
        o.setDiscount(t.discount());
        o.setTax(t.tax());
        o.setShipping(t.shipping());
        o.setCodFee(t.codFee());
        o.setTotal(t.total());
        o.setPromoCode(t.promoCode());
        o.setDelivery((r.delivery() == null ? Delivery.STANDARD : r.delivery()).name());
        o.setRuleVersion(t.ruleVersion());
        o.setExpectedDeliveryDate(s.expectedDeliveryDate());
        o.setCustomerNote(r.note());

        for (CartItem ci : cart.getItems()) {
            ItemView iv = carts.itemView(ci);
            Product p = catalogue.get(ci.getProductId());
            ProductVariant variant = variants.findById(ci.getVariantId()).orElseThrow();
            if (variant.getStock() < ci.getQuantity())
                throw ApiException.conflict("OUT_OF_STOCK", p.getName() + " just went out of stock in this option");
            variant.setStock(variant.getStock() - ci.getQuantity());

            OrderItem oi = new OrderItem();
            oi.setOrder(o);
            oi.setProductId(p.getId());
            oi.setProductName(p.getName());
            oi.setMockupType(p.getMockupType());
            oi.setColorHex(iv.colorHex());
            oi.setVariantId(variant.getId());
            oi.setSku(variant.getSku());
            oi.setVariantSnapshotJson(Json.write(Map.of("selections", iv.selections(), "labels", iv.selectionLabels(),
                    "supplierSku", String.valueOf(variant.getSupplierSku()), "weightGrams", variant.getWeightGrams())));
            oi.setDesignId(iv.designId());
            oi.setDesignVersionId(ci.getDesignVersionId());
            oi.setQuantity(ci.getQuantity());
            oi.setUnitPrice(ci.getUnitPrice());
            oi.setLineTotal(ci.getItemNet());
            oi.setTaxRate(p.getTaxRate());
            oi.setRuleVersion(t.ruleVersion());
            var quote = carts.quoteOf(ci);
            oi.setPrintMethodCode(quote.getPrintMethodCode());
            oi.setPrintMethodLabel(iv.printMethodLabel());
            oi.setRecommendationReason(quote.getRecommendationReason());
            oi.setPriceLinesJson(quote.getLinesJson());
            if (ci.getDesignVersionId() != null) {
                DesignVersion v = designs.version(ci.getDesignVersionId());
                oi.setPreviewAssetId(v.getPreviewAssetId());
                oi.setProductionSnapshotJson(Json.write(Map.of(
                        "designVersionId", v.getId().toString(), "versionNo", v.getVersionNo(),
                        "canvas", Json.MAPPER.valueToTree(Json.read(v.getCanvasJson(), Object.class)),
                        "printAreas", p.getPrintAreas().stream().map(a -> Map.of("code", a.getCode(), "name", a.getName(),
                                "widthMm", a.getWidthMm(), "heightMm", a.getHeightMm(), "minDpi", a.getMinDpi())).toList())));
            }
            o.getItems().add(oi);
        }
        orderService.event(o, OrderStatus.PENDING_PAYMENT.name(), "Order placed", true);
        orders.save(o);

        if (t.promoCode() != null) promotions.findByCodeIgnoreCase(t.promoCode()).ifPresent(p -> p.setUsedCount(p.getUsedCount() + 1));
        if (cod) {
            // Approved credit terms: COD orders go straight to production (FR-FUL-01).
            orderService.transition(o, OrderStatus.ACCEPTED, "Order confirmed - pay ₹" + o.getTotal() + " in cash on delivery.");
            outbox.publish("Order", o.getId(), "ORDER_READY_FOR_PRODUCTION", Map.of("orderId", o.getId().toString()));
        }
        cart.getItems().clear();

        PlacedOrder placed = new PlacedOrder(o.getOrderNumber(), o.getStatus().name(), o.getTotal(), o.getPaymentMethod(), !cod);
        idempotency.remember("ORDER_CREATE", scopedKey, null, Json.write(placed));
        return placed;
    }

    private int maxLeadTime(Cart cart) {
        return cart.getItems().stream().mapToInt(i -> catalogue.get(i.getProductId()).getLeadTimeDays()).max().orElse(0);
    }

    private String newOrderNumber() {
        String date = DateTimeFormatter.ofPattern("yyMMdd").format(LocalDate.now(IST));
        String n;
        do {
            StringBuilder sb = new StringBuilder("SB").append(date).append('-');
            for (int i = 0; i < 5; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            n = sb.toString();
        } while (orders.existsByOrderNumber(n));
        return n;
    }
}
