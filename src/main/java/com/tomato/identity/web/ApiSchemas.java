package com.tomato.identity.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.tomato.common.web.Docs.Point;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record Register(
            @Schema(requiredMode = REQUIRED, example = "asha@example.com")
            String email,

            @Schema(requiredMode = REQUIRED, minLength = 12, maxLength = 72)
            String password,

            @Schema(description = "10 to 16 digits") String phone) {}

    record Login(
            @Schema(requiredMode = REQUIRED) String email,
            @Schema(requiredMode = REQUIRED) String password) {}

    record RefreshToken(@Schema(requiredMode = REQUIRED) String refresh_token) {}

    record Credentials(
            @Schema(description = "Bearer token for every other endpoint")
            String access_token,

            String refresh_token,

            @Schema(description = "Seconds", example = "900")
            int expires_in,

            UUID id,

            @Schema(allowableValues = {"customer", "restaurant", "rider", "admin"})
            String role) {}

    record NewActor(
            @Schema(
                    requiredMode = REQUIRED,
                    allowableValues = {"restaurant", "rider"})
            String role,

            @Schema(requiredMode = REQUIRED) String email,

            @Schema(requiredMode = REQUIRED, minLength = 12, maxLength = 72)
            String password,

            String phone,

            @Schema(description = "Riders: orders carried at once", minimum = "1", maximum = "10", defaultValue = "2")
            Integer capacity,

            @Schema(description = "Restaurants: required") Double lat,
            @Schema(description = "Restaurants: required") Double lng) {}

    record ActorCreated(UUID id, String role) {}

    record EvalRequest(
            @Schema(minimum = "0", maximum = "1000", example = "100")
            int riders,

            @Schema(minimum = "0", maximum = "1000", example = "5")
            int restaurants,

            @Schema(minimum = "0", maximum = "1000", example = "50")
            int customers,

            @Schema(requiredMode = REQUIRED) Point near,

            @Schema(minimum = "1", maximum = "10", defaultValue = "2", example = "2")
            int rider_capacity) {}

    record EvalActors(List<EvalRider> riders, List<EvalActor> restaurants, List<EvalActor> customers) {}

    record EvalRider(UUID id, String token, int capacity) {}

    record EvalActor(UUID id, String token) {}
}
