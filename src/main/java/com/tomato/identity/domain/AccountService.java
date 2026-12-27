package com.tomato.identity.domain;

import com.tomato.common.*;
import com.tomato.common.security.Tokens;
import com.tomato.fulfillment.OrdersApi;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private static final int ACCESS_TOKEN_SECONDS = 900;
    private static final Set<String> CREATED_BY_ADMIN = Set.of("restaurant", "rider");
    private final AccountRepository accounts;
    private final RefreshSessionRepository sessions;
    private final PasswordEncoder passwords;
    private final Tokens tokens;
    private final OrdersApi orders;

    AccountService(
            AccountRepository accounts,
            RefreshSessionRepository sessions,
            PasswordEncoder passwords,
            Tokens tokens,
            OrdersApi orders) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.passwords = passwords;
        this.tokens = tokens;
        this.orders = orders;
    }

    @Transactional
    public Map<String, Object> register(Map<String, Object> body) {
        if (body.containsKey("role") && !"customer".equals(body.get("role")))
            throw new ApiException(403, "FORBIDDEN", "Only customers may self-register.");
        return credentials(accounts.saveAndFlush(newAccount(body, Role.CUSTOMER)));
    }

    @Transactional
    public Map<String, Object> login(String email, String password) {
        return accounts.findByEmail(normalized(email))
                .filter(account -> passwords.matches(password, account.passwordHash))
                .map(this::credentials)
                .orElseThrow(() -> new ApiException(401, "INVALID_CREDENTIALS", "Email or password is incorrect."));
    }

    /** Swaps a refresh token for new tokens. */
    @Transactional
    public Map<String, Object> refresh(String refreshToken) {
        var session = sessions.findLockedByTokenHashAndRevokedFalseAndExpiresAtAfter(hash(refreshToken), Times.now())
                .orElseThrow(
                        () -> new ApiException(401, "INVALID_REFRESH_TOKEN", "Refresh token is expired or revoked."));
        session.revoked = true;
        return credentials(accounts.findById(session.accountId).orElseThrow(ApiException::notFound));
    }

    @Transactional
    public void logout(String refreshToken) {
        sessions.revoke(hash(refreshToken));
    }

    /** Adds a restaurant or rider. */
    @Transactional
    public Map<String, Object> createActor(Map<String, Object> body) {
        String code = Json.text(body, "role");
        ApiException.require(CREATED_BY_ADMIN.contains(code), 400, "INVALID_ROLE", "Choose restaurant or rider.");
        var role = Role.valueOf(code.toUpperCase(Locale.ROOT));
        UUID id = accounts.saveAndFlush(newAccount(body, role)).id;
        if (role == Role.RIDER) orders.addRider(id, Json.integer(body, "capacity", 2, 1, 10), false);
        else orders.addRestaurant(id, Json.number(body, "lat", -85, 85), Json.number(body, "lng", -180, 180), false);
        return Json.map("id", id, "role", code);
    }

    @Transactional
    public void createFirstAdmin(String email, String password) {
        requireUsable(password);
        if (accounts.findByEmail(normalized(email)).isEmpty())
            accounts.saveAndFlush(
                    Account.withPassword(Role.ADMIN, normalized(email), passwords.encode(password), null));
    }

    private Account newAccount(Map<String, Object> body, Role role) {
        String email = normalized(Json.text(body, "email"));
        String password = Json.text(body, "password");
        String phone = Json.str(body.get("phone"));
        requireUsable(password);
        ApiException.require(
                email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") && email.length() <= 254,
                400,
                "INVALID_EMAIL",
                "Invalid email.");
        ApiException.require(
                phone == null || phone.matches("[0-9+]{10,16}"), 400, "INVALID_PHONE", "Invalid phone number.");
        return Account.withPassword(role, email, passwords.encode(password), phone);
    }

    private Map<String, Object> credentials(Account account) {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.save(new RefreshSession(hash(refreshToken), account.id));
        return Json.map(
                "access_token",
                tokens.issue(account.id.toString(), account.role.code(), account.evaluation, ACCESS_TOKEN_SECONDS),
                "refresh_token",
                refreshToken,
                "expires_in",
                ACCESS_TOKEN_SECONDS,
                "id",
                account.id,
                "role",
                account.role.code());
    }

    private static String normalized(String email) {
        return email.toLowerCase(Locale.ROOT);
    }

    private static void requireUsable(String password) {
        ApiException.require(
                password.length() >= 12 && password.getBytes(StandardCharsets.UTF_8).length <= 72,
                400,
                "INVALID_PASSWORD",
                "Password must contain 12 to 72 characters. Accented letters and emoji count as 2 to 4.");
    }

    private static String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
