package com.freightflow.auth;

/** Sends SMS (OTP). Real provider later; {@link LogSmsSender} for now. */
public interface SmsSender {
    void send(String mobile, String text);
}
