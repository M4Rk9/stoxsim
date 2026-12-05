package com.stoxsim.billing;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class RazorpayMembershipClient {
    private final RazorpayMembershipConfig config;
    private final ObjectMapper json;
    private final BillingHttp http;

    public RazorpayMembershipClient(RazorpayMembershipConfig config, ObjectMapper json, BillingHttp http) {
        this.config = config;
        this.json = json;
        this.http = http;
    }

    public JsonNode createOrder(UUID reference, int amountPaise) {
        return request("POST", "/orders", Map.of(
            "amount", amountPaise,
            "currency", "INR",
            "receipt", reference.toString(),
            "notes", Map.of("stoxsim_membership_reference", reference.toString())
        ));
    }

    public JsonNode order(String id) {
        return request("GET", "/orders/" + id(id, "order"), null);
    }

    public JsonNode payment(String id) {
        return request("GET", "/payments/" + id(id, "pay"), null);
    }

    private JsonNode request(String method, String path, Object body) {
        var authorization = Base64.getEncoder().encodeToString(
            (config.keyId + ":" + config.keySecret).getBytes(StandardCharsets.UTF_8)
        );
        var request = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1" + path))
            .timeout(Duration.ofSeconds(12))
            .header("Content-Type", "application/json")
            .header("Authorization", "Basic " + authorization)
            .method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
            .build();
        return http.send(request);
    }

    private String id(String value, String prefix) {
        if (value == null || !value.matches(prefix + "_[A-Za-z0-9]+")) {
            throw BillingHttp.unavailable();
        }
        return value;
    }
}
