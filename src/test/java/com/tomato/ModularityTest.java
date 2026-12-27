package com.tomato;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Checks the borders between the modules. */
class ModularityTest {
    @Test
    void modulesKeepToTheirBoundaries() {
        ApplicationModules.of(TomatoApplication.class).verify();
    }
}
