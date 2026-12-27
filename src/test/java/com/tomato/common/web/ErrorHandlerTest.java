package com.tomato.common.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.*;
import org.springframework.dao.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.*;

@ExtendWith(OutputCaptureExtension.class)
class ErrorHandlerTest {
    @RestController
    static class Failing {
        @GetMapping("/{what}")
        void fail(@PathVariable String what) {
            throw switch (what) {
                case "database-down" -> new CannotCreateTransactionException("no connection");
                case "redis-down" -> new DataAccessResourceFailureException("no connection");
                case "broken-query" -> new InvalidDataAccessResourceUsageException("secret column");
                default -> new NullPointerException("secret detail");
            };
        }
    }

    final MockMvc web = MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new ErrorHandler())
            .build();

    String fails(String path, int status, String code) throws Exception {
        return web.perform(get(path).requestAttr("request_id", "r-1"))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.request_id").value("r-1"))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    @Test
    void anOutageAsksToRetry() throws Exception {
        fails("/database-down", 503, "SERVICE_UNAVAILABLE");
        fails("/redis-down", 503, "SERVICE_UNAVAILABLE");
    }

    @Test
    void aBugIsLoggedInFullAndHiddenFromTheCaller(CapturedOutput output) throws Exception {
        assertFalse(fails("/bug", 500, "INTERNAL_ERROR").contains("secret"));
        assertTrue(output.getOut().contains("[r-1]"));
        assertTrue(output.getOut().contains("NullPointerException: secret detail"));
        assertTrue(output.getOut().contains("at " + Failing.class.getName() + ".fail(ErrorHandlerTest.java"));
        assertFalse(fails("/broken-query", 500, "INTERNAL_ERROR").contains("secret"));
    }
}
