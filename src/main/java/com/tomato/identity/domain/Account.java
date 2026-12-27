package com.tomato.identity.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** An account that can sign in. */
@Entity
@Table(name = "accounts", schema = "identity")
@DynamicUpdate
class Account {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    String email;
    String passwordHash;
    String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    Role role;

    boolean evaluation;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    protected Account() {}

    static Account withPassword(Role role, String email, String passwordHash, String phone) {
        var account = new Account();
        account.role = role;
        account.email = email;
        account.passwordHash = passwordHash;
        account.phone = phone;
        account.evaluation = false;
        account.createdAt = Times.now();
        return account;
    }

    static Account forTests(Role role) {
        var account = new Account();
        account.role = role;
        account.evaluation = true;
        account.createdAt = Times.now();
        return account;
    }
}
