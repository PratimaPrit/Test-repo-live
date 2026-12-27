package com.tomato.fulfillment.domain;

import com.tomato.common.Geo;
import java.util.*;

/** Traffic set by the test. */
class FakeTraffic extends TrafficClient {
    OptionalLong driving = OptionalLong.empty();
    List<Geo.Point> asked;

    FakeTraffic() {
        super("", "", 0, null);
    }

    @Override
    OptionalLong drivingSeconds(List<Geo.Point> route) {
        asked = route;
        return driving;
    }
}
