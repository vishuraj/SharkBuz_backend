package com.sharkbuz.order.api;

import com.sharkbuz.order.application.CheckoutService;
import com.sharkbuz.order.application.CheckoutService.CheckoutRequest;
import com.sharkbuz.order.application.CheckoutService.CheckoutSummary;
import com.sharkbuz.order.application.CheckoutService.PlacedOrder;
import com.sharkbuz.order.application.OrderActionsService;
import com.sharkbuz.order.application.OrderQueryService;
import com.sharkbuz.order.application.OrderQueryService.OrderDetail;
import com.sharkbuz.order.application.OrderQueryService.OrderSummary;
import com.sharkbuz.order.application.OrderQueryService.TrackingView;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrderController {
    private final CheckoutService checkout;
    private final OrderQueryService queries;
    private final OrderActionsService actions;

    public record CancelRequest(@Size(max = 300) String reason) {
    }

    @PostMapping("/checkout/validate")
    public CheckoutSummary validate(@Valid @RequestBody CheckoutRequest r) {
        return checkout.validate(CurrentUser.require().id(), r);
    }

    /** Create order. Requires an Idempotency-Key header; retries return the same order. */
    @PostMapping("/orders")
    public PlacedOrder place(@Valid @RequestBody CheckoutRequest r,
                             @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return checkout.placeOrder(CurrentUser.require().id(), key, r);
    }

    @GetMapping("/orders")
    public PageResponse<OrderSummary> mine(@RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return queries.mine(CurrentUser.require().id(), page, size);
    }

    @GetMapping("/orders/{orderNumber}")
    public OrderDetail detail(@PathVariable String orderNumber) {
        return queries.detail(orderNumber, false);
    }

    @GetMapping("/orders/{orderNumber}/tracking")
    public TrackingView tracking(@PathVariable String orderNumber) {
        return queries.tracking(orderNumber);
    }

    @PostMapping("/orders/{orderNumber}/cancel")
    public OrderDetail cancel(@PathVariable String orderNumber, @Valid @RequestBody(required = false) CancelRequest r) {
        actions.cancel(orderNumber, r == null ? null : r.reason(), false);
        return queries.detail(orderNumber, false);
    }
}
