package com.k955.kdex.clerk;

import com.k955.kdex.dtos.Auth.AuthResponse;
import com.k955.kdex.dtos.Auth.SignupRequest;
import com.k955.kdex.enums.User.Status;
import com.k955.kdex.mapper.UserMapper;
import com.k955.kdex.repository.UserRepository;
import com.k955.kdex.security.JwtAuthUtil;
import com.k955.kdex.service.AuthService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
@ConditionalOnProperty(name = "clerk.enabled", havingValue = "true")
public class ClerkAccountService {
    private final JdbcClient db;
    private final UserRepository users;
    private final AuthService auth;
    private final JwtAuthUtil tokens;
    private final UserMapper mapper;

    public ClerkAccountService(JdbcClient db, UserRepository users, AuthService auth, JwtAuthUtil tokens, UserMapper mapper) {
        this.db = db;
        this.users = users;
        this.auth = auth;
        this.tokens = tokens;
        this.mapper = mapper;
    }

    @Transactional
    public AuthResponse signIn(ClerkIdentityVerifier.Identity identity) {
        var linkedId = db.sql("select user_id from clerk_identities where issuer = :issuer and subject = :subject")
                .param("issuer", identity.issuer()).param("subject", identity.subject())
                .query(UUID.class).optional();
        if (linkedId.isPresent()) {
            var user = users.findById(linkedId.get()).filter(account -> account.getStatus() == Status.ACTIVE)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "This KDEX account is not active."));
            return new AuthResponse(tokens.generateToken(user), mapper.toUserProfileResponse(user));
        }

        // Email ownership does not grant access to an existing KDEX account or wallet.
        if (users.findByEmailIgnoreCase(identity.email()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This email already has a KDEX account. Sign in with your existing password instead.");
        }

        // Reuse the existing signup transaction: normal USER role, wallet and welcome credit.
        // The generated password is never retained or presented to the user.
        var signup = auth.signup(new SignupRequest(identity.name(), identity.email(),
                UUID.randomUUID().toString() + UUID.randomUUID()));
        // JDBC needs the JPA inserts to be visible in this same transaction.
        users.flush();
        db.sql("insert into clerk_identities (issuer, subject, user_id) values (:issuer, :subject, :userId)")
                .param("issuer", identity.issuer()).param("subject", identity.subject())
                .param("userId", signup.user().id()).update();
        return signup;
    }
}
