package com.k955.kdex.clerk;

import com.k955.kdex.dtos.Auth.LoginRequest;
import com.k955.kdex.dtos.Auth.SignupRequest;
import com.k955.kdex.enums.User.Role;
import com.k955.kdex.repository.WalletRepository;
import com.k955.kdex.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = { "clerk.enabled=true", "CLERK_ISSUER=https://example.clerk.accounts.dev",
        "CLERK_SECRET_KEY=isolated-fixture-not-usable", "CLERK_AUTHORIZED_PARTIES=http://localhost:3000" })
@Transactional
class ClerkAccountServiceIntegrationTest {
    @Autowired ClerkAccountService accounts;
    @Autowired AuthService legacy;
    @Autowired WalletRepository wallets;

    @Test void firstAndRepeatGoogleLoginUseOneStandardAccountAndWallet() {
        var identity = new ClerkIdentityVerifier.Identity("https://example.clerk.accounts.dev", "user_first",
                "clerk-integration@example.com", "Integration Trader");
        var first = accounts.signIn(identity);
        var second = accounts.signIn(identity);
        assertEquals(first.user().id(), second.user().id());
        assertEquals(Role.USER, first.user().role());
        var wallet = wallets.findByUserId(first.user().id()).orElseThrow();
        assertEquals(0, new BigDecimal("1500").compareTo(wallet.getBalance()));
        assertFalse(second.token().isBlank());
    }

    @Test void matchingExistingEmailNeverLinksAndPasswordLoginStillWorks() {
        var local = legacy.signup(new SignupRequest("Password integration", "clerk-existing@example.com", "fixture-password"));
        var identity = new ClerkIdentityVerifier.Identity("https://example.clerk.accounts.dev", "user_different",
                "clerk-existing@example.com", "Separate Google identity");
        var conflict = assertThrows(ResponseStatusException.class, () -> accounts.signIn(identity));
        assertEquals(409, conflict.getStatusCode().value());
        var passwordLogin = legacy.login(new LoginRequest("clerk-existing@example.com", "fixture-password"));
        assertEquals(local.user().id(), passwordLogin.user().id());
    }
}
