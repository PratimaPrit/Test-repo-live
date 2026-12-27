package com.tomato.identity.domain;

import com.tomato.common.*;
import com.tomato.common.id.AccountId;
import com.tomato.common.security.*;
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
    private static final Set<Role> CREATED_BY_ADMIN = Set.of(Role.RESTAURANT, Role.RIDER);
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
    public Credentials register(NewCustomer customer) {
        if (customer.role() != null && customer.role() != Role.CUSTOMER)
            throw new ApiException(403, "FORBIDDEN", "Only customers may self-register.");
        Checks.valid(customer);
        return credentials(accounts.saveAndFlush(
                newAccount(Role.CUSTOMER, customer.email(), customer.password(), customer.phone())));
    }

    @Transactional
    public Credentials login(String email, String password) {
        return accounts.findByEmail(normalized(email))
                .filter(account -> passwords.matches(password, account.passwordHash))
                .map(this::credentials)
                .orElseThrow(() -> new ApiException(401, "INVALID_CREDENTIALS", "Email or password is incorrect."));
    }

    /** Swaps a refresh token for new tokens. */
    @Transactional
    public Credentials refresh(String refreshToken) {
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
    public ActorCreated createActor(NewActor actor) {
        var role = Checks.valid(actor).role();
        ApiException.require(CREATED_BY_ADMIN.contains(role), 400, "INVALID_ROLE", "Choose restaurant or rider.");
        if (role == Role.RESTAURANT) {
            requirePresent(actor.lat(), "lat");
            requirePresent(actor.lng(), "lng");
        }
        UUID id = accounts.saveAndFlush(newAccount(role, actor.email(), actor.password(), actor.phone())).id;
        if (role == Role.RIDER) orders.addRider(id, actor.capacity(), false);
        else orders.addRestaurant(id, actor.lat(), actor.lng(), false);
        return new ActorCreated(new AccountId(role, id), role);
    }

    private static void requirePresent(Double value, String field) {
        if (value == null) throw ApiException.invalid(field, "INVALID_INPUT", field + " is required.");
    }

    @Transactional
    public void createFirstAdmin(String email, String password) {
        requireUsable(password);
        if (accounts.findByEmail(normalized(email)).isEmpty())
            accounts.saveAndFlush(
                    Account.withPassword(Role.ADMIN, normalized(email), passwords.encode(password), null));
    }

    private Account newAccount(Role role, String address, String password, String phone) {
        String email = normalized(address);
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

    private Credentials credentials(Account account) {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.save(new RefreshSession(hash(refreshToken), account.id));
        return new Credentials(
                tokens.issue(account.id, account.role, account.evaluation, ACCESS_TOKEN_SECONDS),
                refreshToken,
                ACCESS_TOKEN_SECONDS,
                new AccountId(account.role, account.id),
                account.role);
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
