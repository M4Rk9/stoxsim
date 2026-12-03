package com.stoxsim.finwiz.api;

import com.stoxsim.finwiz.service.FinwizAnswerReports;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/finwiz")
public class FinwizReportController {
    public record Submission(@NotBlank @Size(max = 120) String receipt,
        @NotBlank @Size(max = 6000) String answer, @NotNull FinwizAnswerReports.Reason reason) { }

    private final FinwizAnswerReports reports;

    public FinwizReportController(FinwizAnswerReports reports) {
        this.reports = reports;
    }

    @PostMapping("/reports")
    public ResponseEntity<Void> submit(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Submission body) {
        reports.submit(actor(jwt), body.receipt(), body.answer(), body.reason());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/reports")
    public ResponseEntity<List<FinwizAnswerReports.Report>> pending(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.pending(actor(jwt)));
    }

    @PostMapping("/admin/reports/{id}/review")
    public ResponseEntity<Void> review(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        reports.review(actor(jwt), id);
        return ResponseEntity.noContent().build();
    }

    private UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
