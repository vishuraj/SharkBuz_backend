package com.sharkbuz.shared.errors;

import java.time.Instant;
import java.util.Map;

/** Consistent problem response: code, message, correlationId and field errors (SRS 8.7). */
public record ApiError(int status, String code, String message, String correlationId,
                       Map<String, String> fieldErrors, Object details, Instant timestamp) {
}
