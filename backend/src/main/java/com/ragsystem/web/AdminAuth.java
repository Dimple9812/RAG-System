package com.ragsystem.web;

import com.ragsystem.common.ApiException;
import com.ragsystem.config.RagProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Admin endpoints need "Authorization: Bearer <RAG_ADMIN_TOKEN>". With no token configured they are off. */
@Component
public class AdminAuth {

    private final RagProperties props;
    private final RateLimiter failures;

    public AdminAuth(RagProperties props, RateLimiter limiter) {
        this.props = props;
        this.failures = limiter;
    }

    public void require(HttpServletRequest req) {
        if (!props.adminEnabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ADMIN_DISABLED", "Admin API is disabled on this server");
        }
        String h = req.getHeader("Authorization");
        String given = h != null && h.startsWith("Bearer ") ? h.substring(7).trim() : "";
        boolean ok = MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), props.adminToken().getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            // failed attempts share the per-client question bucket, which slows guessing to a crawl
            failures.tryAsk("admin-fail:" + ClientIp.of(req));
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Missing or wrong admin token");
        }
    }
}
