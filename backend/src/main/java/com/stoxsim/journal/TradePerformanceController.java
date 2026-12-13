package com.stoxsim.journal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/accounts/{accountId}/journal/performance")
public class TradePerformanceController {
    private final TradePerformanceService service;
    public TradePerformanceController(TradePerformanceService service) { this.service=service; }
    @GetMapping public ResponseEntity<?> get(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID accountId,
        @RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) String symbol,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.report(UUID.fromString(jwt.getSubject()),accountId,from,to,symbol,page,size));
    }
}
