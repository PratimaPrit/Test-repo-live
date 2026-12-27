package com.tomato.fulfillment;

import io.swagger.v3.oas.annotations.media.Schema;

/** Who worked out an ETA. */
@Schema(description = "Show \"©TomTom\" next to an ETA with LIVE_TRAFFIC")
public enum EtaMethod {
    /** TomTom, with the traffic of the moment. */
    LIVE_TRAFFIC,
    /** Our own formula. */
    DISTANCE_ESTIMATE
}
