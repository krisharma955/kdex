package com.k955.kdex.clerk;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ClerkIdentityVerifierTest {
    private static final String ISSUER = "https://example.clerk.accounts.dev";
    private static final String APP = "http://localhost:3000";
    private final JwtDecoder decoder = mock(JwtDecoder.class);
    private final RestClient.Builder client = RestClient.builder().baseUrl("https://api.clerk.com/v1");
    private final MockRestServiceServer provider = MockRestServiceServer.bindTo(client).build();
    private final ClerkIdentityVerifier verifier = new ClerkIdentityVerifier(decoder, client.build(), ISSUER, Set.of(APP));

    @Test void acceptsVerifiedGoogleProfile() {
        when(decoder.decode("test")).thenReturn(token(APP, "active", Instant.now().plusSeconds(60)));
        profile("verified");
        var identity = verifier.verify("test");
        assertEquals("trader@example.com", identity.email());
        assertEquals("Example Trader", identity.name());
        provider.verify();
    }

    @Test void rejectsWrongOriginExpiredAndPendingSessionsBeforeCallingProvider() {
        var goodExpiry = Instant.now().plusSeconds(60);
        when(decoder.decode("wrong-origin")).thenReturn(token("https://another.example", "active", goodExpiry));
        when(decoder.decode("pending")).thenReturn(token(APP, "pending", goodExpiry));
        when(decoder.decode("expired")).thenReturn(token(APP, "active", Instant.now().minusSeconds(1)));
        for (String credential : Set.of("wrong-origin", "pending", "expired")) {
            assertEquals(401, assertThrows(ResponseStatusException.class, () -> verifier.verify(credential)).getStatusCode().value());
        }
        provider.verify();
    }

    @Test void rejectsAnUnverifiedGoogleAccount() {
        when(decoder.decode("test")).thenReturn(token(APP, "active", Instant.now().plusSeconds(60)));
        profile("unverified");
        assertEquals(401, assertThrows(ResponseStatusException.class, () -> verifier.verify("test")).getStatusCode().value());
        provider.verify();
    }

    private void profile(String externalStatus) {
        provider.expect(requestTo("https://api.clerk.com/v1/users/user_example")).andRespond(withSuccess("""
                {"id":"user_example","first_name":"Example","last_name":"Trader","banned":false,"locked":false,
                 "primary_email_address_id":"idn_example",
                 "email_addresses":[{"id":"idn_example","email_address":"Trader@Example.com","verification":{"status":"verified"}}],
                 "external_accounts":[{"provider":"oauth_google","verification":{"status":"%s"}}]}
                """.formatted(externalStatus), MediaType.APPLICATION_JSON));
    }

    private static Jwt token(String origin, String status, Instant expires) {
        return Jwt.withTokenValue("fixture").header("alg", "RS256").issuer(ISSUER)
                .issuedAt(Instant.now().minusSeconds(5)).expiresAt(expires).subject("user_example")
                .claim("sid", "sess_example").claim("azp", origin).claim("sts", status).build();
    }
}
