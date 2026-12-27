package com.tomato.common.id;

import de.fxlae.typeid.TypeId;
import java.util.UUID;

/** Writes and reads IDs as TypeIDs: the kind of thing, an underscore, and the UUID in base32. */
final class Prefixed {
    private Prefixed() {}

    static String write(String prefix, UUID uuid) {
        return TypeId.of(prefix, uuid).toString();
    }

    static UUID read(String prefix, String text) {
        return TypeId.parseToOptional(text)
                .filter(id -> id.prefix().equals(prefix))
                .map(TypeId::uuid)
                .orElseThrow(() -> new IllegalArgumentException("must be an ID that starts with " + prefix + "_"));
    }
}
