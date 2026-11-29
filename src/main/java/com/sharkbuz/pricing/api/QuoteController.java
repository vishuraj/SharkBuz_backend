package com.sharkbuz.pricing.api;

import com.sharkbuz.pricing.application.QuoteService;
import com.sharkbuz.pricing.application.QuoteService.QuoteRequest;
import com.sharkbuz.pricing.application.QuoteService.QuoteView;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/quotes")
@RequiredArgsConstructor
public class QuoteController {
    private final QuoteService quotes;

    /** Calculate an itemised dynamic quote (guest or signed-in). */
    @PostMapping
    public QuoteView quote(@Valid @RequestBody QuoteRequest r) {
        return quotes.quote(r, CurrentUser.get().map(AuthPrincipal::id).orElse(null));
    }
}
