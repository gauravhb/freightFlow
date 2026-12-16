package com.freightflow.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * Mock SMS: writes messages to the log and keeps the last 50 in memory so tests (and the
 * e2e profile) can read the OTP. Replace with a DLT-registered SMS provider before go-live.
 */
@Component
public class LogSmsSender implements SmsSender {
    private static final Logger log = LoggerFactory.getLogger(LogSmsSender.class);

    public record Sms(String mobile, String text) {}

    private final Deque<Sms> outbox = new ArrayDeque<>();

    @Override
    public synchronized void send(String mobile, String text) {
        log.info("SMS to {}: {}", mobile, text);
        outbox.addFirst(new Sms(mobile, text));
        while (outbox.size() > 50) outbox.removeLast();
    }

    public synchronized List<Sms> outbox() { return List.copyOf(outbox); }

    /** The newest 6-digit code sent to this mobile, if any. */
    public synchronized Optional<String> lastCode(String mobile) {
        return outbox.stream().filter(s -> s.mobile().equals(mobile)).findFirst()
                .map(s -> s.text().replaceAll("\\D*(\\d{6}).*", "$1"));
    }
}
