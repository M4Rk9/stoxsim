package com.stoxsim.billing;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/billing/membership")
public class RazorpayMembershipController {
    public record CreateOrder(@NotNull UUID requestKey) { }
    public record VerifyPayment(
        @NotBlank @Pattern(regexp = "order_[A-Za-z0-9]+") String razorpay_order_id,
        @NotBlank @Pattern(regexp = "pay_[A-Za-z0-9]+") String razorpay_payment_id,
        @NotBlank @Pattern(regexp = "[A-Fa-f0-9]{64}") String razorpay_signature
    ) { }

    private final RazorpayMembershipService membership;

    public RazorpayMembershipController(RazorpayMembershipService membership) {
        this.membership = membership;
    }

    @GetMapping
    public RazorpayMembershipService.Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return membership.overview(actor(jwt));
    }

    @PostMapping("/orders")
    public RazorpayMembershipService.Order createOrder(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody CreateOrder body
    ) {
        return membership.createOrder(actor(jwt), body.requestKey());
    }

    @PostMapping("/verify")
    public RazorpayMembershipService.Verified verify(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody VerifyPayment body
    ) {
        return membership.verify(actor(jwt), body.razorpay_order_id(), body.razorpay_payment_id(), body.razorpay_signature());
    }

    private UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
