package com.freightflow.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

/** A browser-like HTTP client for API integration tests: keeps cookies, speaks JSON. */
public class Api {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String base;
    private final HttpClient http;

    public record Res(int status, JsonNode body, byte[] bytes, HttpResponse<byte[]> raw) {
        public String code() { return body == null ? null : body.path("code").asText(null); }
        public JsonNode at(String pointer) { return body.at(pointer); }
        public String header(String name) { return raw.headers().firstValue(name).orElse(null); }
    }

    public Api(int port) {
        this.base = "http://localhost:" + port;
        this.http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    public Res get(String path) { return send(HttpRequest.newBuilder(uri(path)).GET()); }
    public Res post(String path, Object body) { return send(json(path, body).POST(pub(body))); }
    public Res put(String path, Object body) { return send(json(path, body).PUT(pub(body))); }
    public Res patch(String path, Object body) { return send(json(path, body).method("PATCH", pub(body))); }

    /** Sign in as a seeded user (password sign-in) and fail fast if it does not work. */
    public Api login(String username, String password) {
        Res r = post("/api/v1/auth/login", Map.of("username", username, "password", password));
        if (r.status() != 200) throw new IllegalStateException("login failed: " + r.status() + " " + r.body());
        return this;
    }

    private URI uri(String path) { return URI.create(base + path); }

    private HttpRequest.Builder json(String path, Object body) {
        return HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json");
    }

    private static HttpRequest.BodyPublisher pub(Object body) {
        try {
            return HttpRequest.BodyPublishers.ofString(body == null ? "{}" : JSON.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Res send(HttpRequest.Builder b) {
        try {
            HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            String ct = r.headers().firstValue("Content-Type").orElse("");
            JsonNode node = ct.contains("json") && r.body().length > 0 ? JSON.readTree(r.body()) : null;
            return new Res(r.statusCode(), node, r.body(), r);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
