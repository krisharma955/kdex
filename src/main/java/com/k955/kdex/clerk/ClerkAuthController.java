package com.k955.kdex.clerk;

import com.k955.kdex.dtos.Auth.AuthResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@ConditionalOnProperty(name = "clerk.enabled", havingValue = "true")
public class ClerkAuthController {
    private final ClerkIdentityVerifier verifier;
    private final ClerkAccountService accounts;

    public ClerkAuthController(ClerkIdentityVerifier verifier, ClerkAccountService accounts) {
        this.verifier = verifier;
        this.accounts = accounts;
    }

    // The existing filter treats Authorization: Bearer as a KDEX JWT. Keep the
    // Clerk credential in the JSON body of this dedicated, same-origin-safe exchange.
    @PostMapping("/api/auth/clerk")
    public ResponseEntity<AuthResponse> exchange(@Valid @RequestBody Exchange request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(accounts.signIn(verifier.verify(request.sessionToken())));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> exchangeError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", exception.getReason() == null ? "Google sign-in failed." : exception.getReason()));
    }

    public record Exchange(@NotBlank @Size(max = 8192) String sessionToken) {}
}
