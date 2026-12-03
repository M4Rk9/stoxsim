package com.stoxsim.derivative;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import com.stoxsim.derivative.DerivativeBook.Action;
import com.stoxsim.derivative.DerivativeBasketService.Leg;

@RestController
@RequestMapping("/api/v1/derivatives")
class DerivativeController {
    private final DerivativeCatalog catalog;
    private final DerivativeTradingService trading;
    private final DerivativeBasketService baskets;
    private final DerivativeReports reports;
    private final DerivativePendingOrders pending;
    private final DerivativeMarketData marketData;
    private final com.stoxsim.market.provider.upstox.UpstoxOptionAnalytics analytics;

    DerivativeController(DerivativeCatalog catalog, DerivativeTradingService trading, DerivativeBasketService baskets, DerivativeReports reports,
        DerivativePendingOrders pending, DerivativeMarketData marketData, com.stoxsim.market.provider.upstox.UpstoxOptionAnalytics analytics) {
        this.catalog = catalog;
        this.trading = trading;
        this.baskets = baskets;
        this.reports=reports; this.pending=pending; this.marketData=marketData; this.analytics=analytics;
    }

    @GetMapping("/capability")
    Map<String, Boolean> capability() { return Map.of("enabled", catalog.enabled()); }

    @GetMapping("/expiries")
    List<LocalDate> expiries(@RequestParam String underlying) {
        requireUnderlying(underlying);
        return catalog.expiries(underlying, trading.today());
    }

    @GetMapping("/chain")
    List<DerivativeTradingService.ContractQuote> chain(@RequestParam String underlying, @RequestParam LocalDate expiry,
        @RequestParam(defaultValue = "0") int offset) {
        requireUnderlying(underlying);
        if (offset < 0 || offset > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid strike offset.");
        return trading.chain(underlying, expiry, offset);
    }

    @GetMapping("/portfolio")
    DerivativeTradingService.Portfolio portfolio(@AuthenticationPrincipal Jwt jwt) {
        requireEnabled();
        return trading.portfolio(UUID.fromString(jwt.getSubject()));
    }

    record OrderRequest(@NotNull UUID contractId, @NotNull UUID requestKey,
        @NotNull Action action, @Min(1) @Max(100) int lots) {}

    record PreviewRequest(@NotNull UUID contractId, @NotNull Action action, @Min(1) @Max(100) int lots) {}

    @PostMapping("/preview")
    DerivativeTradingService.Preview preview(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PreviewRequest order) {
        requireEnabled();
        return trading.preview(UUID.fromString(jwt.getSubject()), order.contractId(), order.action(), order.lots());
    }

    @PostMapping("/orders")
    DerivativeTradingService.Fill place(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OrderRequest order) {
        requireEnabled();
        return trading.place(UUID.fromString(jwt.getSubject()), order.contractId(), order.requestKey(), order.action(), order.lots());
    }

    record BasketPreviewRequest(@NotNull @jakarta.validation.constraints.Size(min=2, max=4)
        List<@NotNull @Valid Leg> legs) {}
    record BasketOrderRequest(@NotNull UUID requestKey, @NotNull @jakarta.validation.constraints.Size(min=2, max=4)
        List<@NotNull @Valid Leg> legs) {}

    @PostMapping("/baskets/preview")
    DerivativeBasketService.BasketPreview previewBasket(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BasketPreviewRequest body) {
        requireEnabled();
        return baskets.preview(UUID.fromString(jwt.getSubject()), body.legs());
    }

    @PostMapping("/baskets/orders")
    DerivativeBasketService.BasketFill placeBasket(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BasketOrderRequest body) {
        requireEnabled();
        return baskets.place(UUID.fromString(jwt.getSubject()), body.requestKey(), body.legs());
    }

    @GetMapping("/analytics")
    Object analytics(@RequestParam String underlying, @RequestParam LocalDate expiry) {
        requireUnderlying(underlying);
        if (!catalog.expiries(underlying,trading.today()).contains(expiry)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported expiry.");
        return analytics.get(underlying,expiry);
    }

    @GetMapping("/candles")
    Object candles(@RequestParam UUID contractId, @RequestParam(defaultValue="false") boolean underlying, @RequestParam(defaultValue="5m") String interval) {
        requireEnabled(); return marketData.history(contractId,underlying,interval);
    }

    @GetMapping("/history")
    Object history(@AuthenticationPrincipal Jwt jwt, @RequestParam LocalDate from,@RequestParam LocalDate to,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size) {
        requireEnabled(); return reports.history(UUID.fromString(jwt.getSubject()),from,to,page,size);
    }
    @GetMapping("/pnl")
    Object pnl(@AuthenticationPrincipal Jwt jwt,@RequestParam LocalDate from,@RequestParam LocalDate to) {
        requireEnabled(); return reports.report(UUID.fromString(jwt.getSubject()),from,to);
    }
    @GetMapping(value="/pnl.csv",produces="text/csv")
    org.springframework.http.ResponseEntity<String> export(@AuthenticationPrincipal Jwt jwt,@RequestParam LocalDate from,@RequestParam LocalDate to) {
        requireEnabled(); return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=stoxsim-fno-pnl.csv")
            .body(reports.export(UUID.fromString(jwt.getSubject()),from,to));
    }
    record PendingRequest(@NotNull UUID contractId,@NotNull UUID requestKey,@NotNull Action action,
        @Min(1) @Max(100) int lots,@NotNull String kind,@NotNull java.math.BigDecimal threshold) {}
    record PendingChange(@Min(0) int version,@Min(1) @Max(100) int lots,@NotNull java.math.BigDecimal threshold) {}
    @GetMapping("/pending")
    Object pending(@AuthenticationPrincipal Jwt jwt) {requireEnabled();return pending.list(UUID.fromString(jwt.getSubject()));}
    @PostMapping("/pending")
    Object pending(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody PendingRequest body) {
        requireEnabled();return pending.create(UUID.fromString(jwt.getSubject()),body.contractId(),body.requestKey(),body.action(),body.lots(),body.kind(),body.threshold());
    }
    @PatchMapping("/pending/{id}")
    Object change(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody PendingChange body) {
        requireEnabled();return pending.change(UUID.fromString(jwt.getSubject()),id,body.version(),body.lots(),body.threshold(),false);
    }
    @DeleteMapping("/pending/{id}")
    Object cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestParam int version) {
        requireEnabled();return pending.change(UUID.fromString(jwt.getSubject()),id,version,1,java.math.BigDecimal.ONE,true);
    }

    private void requireUnderlying(String key) {
        requireEnabled();
        if (!DerivativeCatalog.UNDERLYINGS.contains(key)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported index.");
    }

    private void requireEnabled() {
        if (!catalog.enabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
