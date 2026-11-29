package com.sharkbuz.shared.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * When the React build is bundled into the jar (monolith deployment), client-side routes
 * such as /shop or /admin/orders are forwarded to index.html.
 */
@Controller
public class SpaForwardController {
    @GetMapping({"/shop", "/shop/**", "/product/**", "/studio/**", "/cart", "/checkout", "/pay/**", "/orders",
            "/orders/**", "/account", "/account/**", "/login", "/register", "/forgot-password", "/reset-password",
            "/admin", "/admin/**", "/about", "/help", "/help/**"})
    public String forward() {
        return "forward:/index.html";
    }
}
