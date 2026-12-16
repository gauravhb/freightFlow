package com.freightflow.ewb;

/**
 * A GSP failure. {@code transientFailure} = timeouts / 5xx (retry with backoff);
 * otherwise a business rejection from the portal (never retried, message shown to the user).
 */
public class GspException extends RuntimeException {
    private final String code;
    private final boolean transientFailure;

    public GspException(String code, String message, boolean transientFailure) {
        super(message);
        this.code = code;
        this.transientFailure = transientFailure;
    }

    public String code() { return code; }
    public boolean isTransient() { return transientFailure; }
}
