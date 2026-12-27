package com.tomato.identity.domain;

import com.tomato.common.id.AccountId;
import com.tomato.common.security.Role;

public record ActorCreated(AccountId id, Role role) {}
