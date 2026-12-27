package com.tomato.common.id;

import com.fasterxml.jackson.annotation.JsonValue;
import com.tomato.common.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of an account. Its prefix is the role. */
@Schema(type = "string", example = "customer_01h455vb4pex5vsknk084sn02q")
public record AccountId(Role role, UUID uuid) {
    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(role.code(), uuid);
    }
}
