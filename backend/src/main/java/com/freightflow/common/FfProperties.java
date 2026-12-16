package com.freightflow.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings (application.yml, prefix "freightflow").
 *
 * @param publicBaseUrl base URL used in tracking links and LR QR codes
 * @param secretKey     base64 AES key for encrypting tenant credentials
 * @param bootstrapPassword password for the first tenant user created on an empty database
 * @param jobsEnabled   whether scheduled jobs run on their timers
 */
@ConfigurationProperties(prefix = "freightflow")
public record FfProperties(String publicBaseUrl, String secretKey, String bootstrapPassword, boolean jobsEnabled) {
}
