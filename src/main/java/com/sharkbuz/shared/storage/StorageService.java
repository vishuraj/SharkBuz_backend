package com.sharkbuz.shared.storage;

import com.sharkbuz.shared.Hmac;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/**
 * Object storage adapter. Local filesystem implementation for development; swap with an
 * S3-compatible adapter (private bucket + presigned URLs) in production. Objects are private:
 * they are only served through short-lived HMAC-signed URLs.
 */
@Slf4j
@Service
public class StorageService {
    private final Path root;
    private final String urlSecret;
    private final long ttlMinutes;

    public StorageService(@Value("${sharkbuz.storage.root}") String root,
                          @Value("${sharkbuz.security.asset-url-secret}") String urlSecret,
                          @Value("${sharkbuz.security.asset-url-ttl-minutes}") long ttlMinutes) throws IOException {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.urlSecret = urlSecret;
        this.ttlMinutes = ttlMinutes;
        Files.createDirectories(this.root);
        log.info("Asset storage root: {}", this.root);
    }

    public String put(String prefix, String extension, byte[] data) {
        String key = prefix + "/" + UUID.randomUUID() + "." + extension;
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, data);
        } catch (IOException e) {
            throw new IllegalStateException("Could not store file", e);
        }
        return key;
    }

    public byte[] get(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read file", e);
        }
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Invalid object key");
        return p;
    }

    public String signedUrl(UUID assetId) {
        long exp = Instant.now().plusSeconds(ttlMinutes * 60).getEpochSecond();
        return "/api/v1/assets/" + assetId + "/content?exp=" + exp + "&sig=" + Hmac.sign(urlSecret, assetId + ":" + exp);
    }

    public boolean verify(UUID assetId, long exp, String sig) {
        return exp >= Instant.now().getEpochSecond() && Hmac.verify(urlSecret, assetId + ":" + exp, sig);
    }
}
