package com.sharkbuz.cart.api;

import com.sharkbuz.cart.application.CartService;
import com.sharkbuz.cart.application.CartService.CartView;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/carts")
@RequiredArgsConstructor
public class CartController {
    private final CartService carts;

    public record AddItemRequest(@NotNull UUID quoteId) {
    }

    public record UpdateItemRequest(@Min(1) @Max(10000) Integer quantity, String preferredMethod) {
    }

    @GetMapping("/me")
    public CartView mine() {
        return carts.view(CurrentUser.require().id());
    }

    @PostMapping("/items")
    public CartView add(@Valid @RequestBody AddItemRequest r) {
        return carts.add(CurrentUser.require().id(), r.quoteId());
    }

    @PatchMapping("/items/{id}")
    public CartView update(@PathVariable UUID id, @Valid @RequestBody UpdateItemRequest r) {
        return carts.update(CurrentUser.require().id(), id, r.quantity(), r.preferredMethod());
    }

    @DeleteMapping("/items/{id}")
    public CartView remove(@PathVariable UUID id) {
        return carts.remove(CurrentUser.require().id(), id);
    }
}
