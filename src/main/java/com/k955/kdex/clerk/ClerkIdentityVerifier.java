package com.k955.kdex.clerk;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@ConditionalOnProperty(name = "clerk.enabled", havingValue = "true")
public class ClerkIdentityVerifier {
    private final JwtDecoder decoder;
    private final RestClient clerk;
    private final String issuer;
    private final Set<String> allowedParties;

    @Autowired
    public ClerkIdentityVerifier(
            @Value("${clerk.issuer:}") String issuer,
            @Value("${clerk.jwks-url:}") String jwksUrl,
            @Value("${clerk.secret-key:}") String secret,
            @Value("${clerk.authorized-parties:}") String parties) {
        this.issuer = issuer.strip().replaceFirst("/$", "");
        URI issuerUri = URI.create(this.issuer);
        if (!isOrigin(issuerUri, false) || secret.isBlank()) {
            throw new IllegalStateException("Clerk requires an HTTPS issuer origin and a backend secret key.");
        }
        URI keys = URI.create(jwksUrl.isBlank() ? this.issuer + "/.well-known/jwks.json" : jwksUrl.strip());
        if (!"https".equals(keys.getScheme()) || !issuerUri.getHost().equalsIgnoreCase(keys.getHost())
                || httpsPort(issuerUri) != httpsPort(keys) || keys.getUserInfo() != null
                || keys.getFragment() != null || keys.getQuery() != null
                || keys.getPath() == null || keys.getPath().isBlank() || "/".equals(keys.getPath())) {
            throw new IllegalStateException("Clerk JWKS must be an HTTPS URL on the configured issuer origin.");
        }
        this.allowedParties = Arrays.stream(parties.split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (allowedParties.isEmpty() || allowedParties.stream().anyMatch(part -> !isOrigin(URI.create(part), true))) {
            throw new IllegalStateException("Clerk requires exact authorized frontend origins.");
        }

        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        var jwksClient = new RestTemplate(requestFactory);
        NimbusJwtDecoder verifier = NimbusJwtDecoder.withJwkSetUri(keys.toString())
                .restOperations(jwksClient).build();
        verifier.setJwtValidator(JwtValidators.createDefaultWithIssuer(this.issuer));
        this.decoder = verifier;
        this.clerk = RestClient.builder().requestFactory(requestFactory).baseUrl("https://api.clerk.com/v1")
                .defaultHeaders(headers -> headers.setBearerAuth(secret.strip())).build();
    }

    ClerkIdentityVerifier(JwtDecoder decoder, RestClient clerk, String issuer, Set<String> allowedParties) {
        this.decoder = decoder;
        this.clerk = clerk;
        this.issuer = issuer;
        this.allowedParties = Set.copyOf(allowedParties);
    }

    Identity verify(String token) {
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
            if (!isSession(jwt)) throw invalidSession();
        } catch (JwtException | IllegalArgumentException exception) {
            throw invalidSession();
        }

        ClerkUser profile;
        try {
            profile = clerk.get().uri("/users/{id}", jwt.getSubject()).retrieve().body(ClerkUser.class);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) throw invalidSession();
            throw providerUnavailable();
        } catch (RestClientException exception) {
            throw providerUnavailable();
        }

        if (profile == null || !jwt.getSubject().equals(profile.id()) || profile.banned()
                || profile.locked() || profile.external_accounts() == null
                || profile.external_accounts().stream().noneMatch(ClerkIdentityVerifier::verifiedGoogleAccount)
                || profile.primary_email_address_id() == null || profile.email_addresses() == null) {
            throw invalidSession();
        }
        String email = profile.email_addresses().stream()
                .filter(entry -> profile.primary_email_address_id().equals(entry.id()))
                .filter(entry -> isVerified(entry.verification()))
                .map(ClerkEmail::email_address)
                .filter(value -> value != null && !value.isBlank() && value.length() <= 255)
                .findFirst().orElseThrow(ClerkIdentityVerifier::invalidSession).strip().toLowerCase(Locale.ROOT);
        String name = ((profile.first_name() == null ? "" : profile.first_name()) + " "
                + (profile.last_name() == null ? "" : profile.last_name())).strip();
        name = name.isEmpty() ? "KDEX Trader" : name;
        if (name.codePointCount(0, name.length()) > 255) {
            name = name.substring(0, name.offsetByCodePoints(0, 255));
        }
        return new Identity(issuer, jwt.getSubject(), email, name);
    }

    private boolean isSession(Jwt jwt) {
        String subject = jwt.getSubject();
        String sid = jwt.getClaimAsString("sid");
        String azp = jwt.getClaimAsString("azp");
        return subject != null && subject.matches("user_[A-Za-z0-9]{1,120}")
                && sid != null && sid.matches("sess_[A-Za-z0-9]{1,120}")
                && jwt.getExpiresAt() != null && jwt.getExpiresAt().isAfter(Instant.now())
                && azp != null && allowedParties.contains(azp)
                && !"pending".equals(jwt.getClaimAsString("sts"));
    }

    private static int httpsPort(URI uri) {
        return uri.getPort() == -1 ? 443 : uri.getPort();
    }

    private static boolean isOrigin(URI uri, boolean allowLoopbackHttp) {
        String host = uri.getHost();
        boolean loopback = "localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        return host != null && uri.getUserInfo() == null && uri.getFragment() == null && uri.getQuery() == null
                && "".equals(uri.getPath()) && ("https".equals(uri.getScheme())
                || allowLoopbackHttp && loopback && "http".equals(uri.getScheme()));
    }

    private static boolean verifiedGoogleAccount(ClerkExternalAccount account) {
        return ("google".equals(account.provider()) || "oauth_google".equals(account.provider()))
                && isVerified(account.verification());
    }

    private static boolean isVerified(Verification verification) {
        return verification != null && "verified".equals(verification.status());
    }

    private static ResponseStatusException invalidSession() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Couldn’t verify your Google session. Please sign in again.");
    }

    private static ResponseStatusException providerUnavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Google sign-in is temporarily unavailable.");
    }

    public record Identity(String issuer, String subject, String email, String name) {}
    public record ClerkUser(String id, String first_name, String last_name, boolean banned, boolean locked,
            String primary_email_address_id, List<ClerkEmail> email_addresses,
            List<ClerkExternalAccount> external_accounts) {}
    public record ClerkEmail(String id, String email_address, Verification verification) {}
    public record ClerkExternalAccount(String provider, Verification verification) {}
    public record Verification(String status) {}
}
