package com.sharkbuz.shared.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class JwtService {
    private final SecretKey key;
    private final long expiryMinutes;

    public JwtService(@Value("${sharkbuz.security.jwt-secret}") String secret,
                      @Value("${sharkbuz.security.jwt-expiry-minutes}") long expiryMinutes) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        this.expiryMinutes = expiryMinutes;
    }

    public String issue(AuthPrincipal p) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(p.id().toString())
                .issuer("sharkbuz")
                .id(UUID.randomUUID().toString())
                .claim("email", p.email())
                .claim("name", p.name())
                .claim("roles", p.roles().stream().map(Enum::name).toList())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expiryMinutes, ChronoUnit.MINUTES)))
                .signWith(key)
                .compact();
    }

    public Optional<AuthPrincipal> parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).requireIssuer("sharkbuz").build()
                    .parseSignedClaims(token).getPayload();
            @SuppressWarnings("unchecked")
            List<String> roles = c.get("roles", List.class);
            Set<Role> roleSet = roles == null ? Set.of() :
                    roles.stream().map(Role::valueOf).collect(Collectors.toUnmodifiableSet());
            return Optional.of(new AuthPrincipal(UUID.fromString(c.getSubject()), c.get("email", String.class),
                    c.get("name", String.class), roleSet));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public long expirySeconds() {
        return expiryMinutes * 60;
    }
}
