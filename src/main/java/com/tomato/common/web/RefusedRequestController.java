package com.tomato.common.web;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Answers requests that were refused before they reached a controller. */
@Hidden
@RestController
class RefusedRequestController implements ErrorController {
    @RequestMapping("/error")
    ResponseEntity<?> refused(HttpServletRequest request) {
        return request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer status
                ? ErrorHandler.refused(status)
                : ErrorHandler.refused(404);
    }
}
