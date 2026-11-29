package com.sharkbuz.cart.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.cart.domain.Cart;
import com.sharkbuz.cart.domain.CartItem;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.design.application.AssetService;
import com.sharkbuz.design.application.DesignService;
import com.sharkbuz.design.domain.DesignVersion;
import com.sharkbuz.pricing.application.PricingEngine;
import com.sharkbuz.pricing.application.PricingEngine.Delivery;
import com.sharkbuz.pricing.application.PricingEngine.PricedLine;
import com.sharkbuz.pricing.application.PricingEngine.Totals;
import com.sharkbuz.pricing.application.PricingSettingsService;
import com.sharkbuz.pricing.application.QuoteService;
import com.sharkbuz.pricing.application.QuoteService.QuoteRequest;
import com.sharkbuz.pricing.application.QuoteService.QuoteView;
import com.sharkbuz.pricing.domain.Quote;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.errors.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CartService {
    private static final int MAX_LINES = 25;

    private final Cart.Repo carts;
    private final QuoteService quotes;
    private final CatalogueService catalogue;
    private final DesignService designs;
    private final AssetService assets;
    private final PricingEngine engine;
    private final PricingSettingsService settings;

    public record ItemView(UUID id, UUID productId, String productName, String productSlug, String mockupType,
                           String sku, Map<String, String> selections, Map<String, String> selectionLabels,
                           String colorHex, UUID designId, UUID designVersionId, Integer designVersionNo,
                           String previewUrl, int quantity, BigDecimal unitPrice, BigDecimal lineTotal,
                           BigDecimal taxRate, String printMethodCode, String printMethodLabel, UUID quoteId,
                           String preferredMethod) {
    }

    public record CartView(UUID id, List<ItemView> items, int itemCount, Totals totals, String currency) {
    }

    @Transactional
    public CartView view(UUID userId) {
        return toView(cart(userId));
    }

    @Transactional
    public CartView add(UUID userId, UUID quoteId) {
        Quote q = quotes.get(quoteId);
        if (q.getUserId() != null && !q.getUserId().equals(userId)) throw ApiException.forbidden("Quote does not belong to you");
        if (q.isExpired()) throw ApiException.badRequest("QUOTE_EXPIRED", "Price has expired - please refresh and try again");
        if (!q.isPrintable()) throw ApiException.unprocessable("NOT_PRINTABLE",
                q.getBlockingReason() == null ? "This design cannot be printed yet" : q.getBlockingReason(), null);
        Product p = catalogue.get(q.getProductId());
        if (p.isCustomisable() && q.getDesignVersionId() == null)
            throw ApiException.badRequest("DESIGN_REQUIRED", "Please save your design before adding it to the cart");
        if (q.getDesignVersionId() != null) {
            DesignVersion v = designs.version(q.getDesignVersionId());
            if (!designs.design(v.getDesignId()).getUserId().equals(userId)) throw ApiException.forbidden("Design does not belong to you");
        }
        Cart cart = cart(userId);
        if (cart.getItems().size() >= MAX_LINES) throw ApiException.badRequest("CART_FULL", "Your cart is full");
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setProductId(q.getProductId());
        item.setVariantId(q.getVariantId());
        item.setSku(q.getSku());
        item.setSelectionsJson(q.getSelectionsJson());
        item.setDesignVersionId(q.getDesignVersionId());
        item.setQuoteId(q.getId());
        item.setQuantity(q.getQuantity());
        item.setPreferredMethod(q.isMethodOverridden() ? q.getPrintMethodCode() : null);
        item.setUnitPrice(q.getUnitPrice());
        item.setItemNet(q.getItemNet());
        cart.getItems().add(item);
        carts.save(cart);
        return toView(cart);
    }

    @Transactional
    public CartView update(UUID userId, UUID itemId, Integer quantity, String preferredMethod) {
        Cart cart = cart(userId);
        CartItem item = cart.getItems().stream().filter(i -> i.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Cart item"));
        if (quantity != null) item.setQuantity(quantity);
        if (preferredMethod != null) item.setPreferredMethod(preferredMethod.isBlank() ? null : preferredMethod);
        QuoteView qv = requote(item, userId);
        if (!qv.printable()) throw ApiException.unprocessable("NOT_PRINTABLE", qv.blockingReason(), null);
        apply(item, qv);
        return toView(cart);
    }

    @Transactional
    public CartView remove(UUID userId, UUID itemId) {
        Cart cart = cart(userId);
        cart.getItems().removeIf(i -> i.getId().equals(itemId));
        return toView(cart);
    }

    @Transactional
    public void clear(UUID userId) {
        carts.findByUserId(userId).ifPresent(c -> c.getItems().clear());
    }

    /** Server-side re-pricing used at checkout (FR-PRICE-03). */
    public QuoteView requote(CartItem item, UUID userId) {
        return quotes.quote(new QuoteRequest(item.getProductId(), selections(item), item.getQuantity(),
                item.getDesignVersionId(), null, item.getPreferredMethod(), null, Delivery.STANDARD), userId);
    }

    public void apply(CartItem item, QuoteView qv) {
        item.setQuoteId(qv.id());
        item.setVariantId(qv.variantId());
        item.setSku(qv.sku());
        item.setUnitPrice(qv.unitPrice());
        item.setItemNet(qv.lines().stream().filter(l -> !Set.of("TAX", "SHIPPING", "PROMO").contains(l.code()))
                .map(QuoteService.Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    public Quote quoteOf(CartItem i) {
        return quotes.get(i.getQuoteId());
    }

    public Cart cart(UUID userId) {
        return carts.findByUserId(userId).orElseGet(() -> {
            Cart c = new Cart();
            c.setUserId(userId);
            return carts.save(c);
        });
    }

    public Map<String, String> selections(CartItem i) {
        Map<String, String> m = Json.read(i.getSelectionsJson(), new TypeReference<Map<String, String>>() {
        });
        return m == null ? Map.of() : m;
    }

    public ItemView itemView(CartItem i) {
        Product p = catalogue.get(i.getProductId());
        Quote q = quotes.get(i.getQuoteId());
        CatalogueService.ResolvedConfiguration cfg = catalogue.resolve(p, selections(i));
        DesignVersion v = i.getDesignVersionId() == null ? null : designs.version(i.getDesignVersionId());
        String methodLabel = p.getPrintMethods().stream()
                .filter(m -> m.getPrintMethod().getCode().equals(q.getPrintMethodCode()))
                .map(m -> m.getPrintMethod().getCustomerLabel()).findFirst().orElse(null);
        return new ItemView(i.getId(), p.getId(), p.getName(), p.getSlug(), p.getMockupType(), i.getSku(),
                cfg.selections(), cfg.labels(), cfg.colorHex(), v == null ? null : v.getDesignId(),
                i.getDesignVersionId(), v == null ? null : v.getVersionNo(),
                v == null ? null : assets.url(v.getPreviewAssetId()), i.getQuantity(), i.getUnitPrice(), i.getItemNet(),
                p.getTaxRate(), q.getPrintMethodCode(), methodLabel, i.getQuoteId(), i.getPreferredMethod());
    }

    private CartView toView(Cart cart) {
        List<ItemView> items = new ArrayList<>();
        List<PricedLine> lines = new ArrayList<>();
        for (CartItem i : cart.getItems()) {
            ItemView iv = itemView(i);
            items.add(iv);
            lines.add(new PricedLine(i.getItemNet(), iv.taxRate()));
        }
        Totals totals = engine.totals(lines, null, Delivery.STANDARD, false, settings.current(), false);
        int count = cart.getItems().stream().mapToInt(CartItem::getQuantity).sum();
        return new CartView(cart.getId(), items, count, totals, "INR");
    }
}
