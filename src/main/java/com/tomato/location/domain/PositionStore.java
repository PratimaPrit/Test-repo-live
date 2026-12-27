package com.tomato.location.domain;

import com.tomato.common.Json;
import com.tomato.common.id.RiderId;
import com.tomato.location.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Component;

/** Keeps the riders' positions in Redis. */
@Component
class PositionStore {
    private static final int MOST_RIDERS_FOUND = 10_000;

    /** Stores a position, its time and its place on the map. */
    private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>("""
            local rider, map, seen = KEYS[1], KEYS[2], KEYS[3]
            local id, lat, lng, evaluation, recorded, session, sequence = unpack(ARGV)
            local clock = redis.call('TIME')
            local now = clock[1] * 1000 + math.floor(clock[2] / 1000)

            local lastRecorded = redis.call('HGET', rider, 'recorded')
            if recorded ~= '' and lastRecorded and tonumber(recorded) < tonumber(lastRecorded) then return 0 end
            local lastSession = redis.call('HGET', rider, 'session')
            local lastSequence = redis.call('HGET', rider, 'sequence')
            if session ~= '' and session == lastSession and lastSequence
              and tonumber(sequence) <= tonumber(lastSequence) then return 0 end

            redis.call('HSET', rider, 'lat', lat, 'lng', lng, 'seen', now, 'evaluation', evaluation)
            if recorded ~= '' then redis.call('HSET', rider, 'recorded', recorded) end
            if session ~= '' then redis.call('HSET', rider, 'session', session, 'sequence', sequence) end
            redis.call('EXPIRE', rider, 86400)
            redis.call('GEOADD', map, lng, lat, id)
            redis.call('ZADD', seen, now, id)
            return now
            """, Long.class);

    /** Takes silent riders off the map. */
    private static final DefaultRedisScript<Long> REMOVE_SILENT = new DefaultRedisScript<>("""
            local map, seen = KEYS[1], KEYS[2]
            local before = tonumber(ARGV[1])
            for i = 2, #ARGV do
              local id = ARGV[i]
              local last = redis.call('ZSCORE', seen, id)
              if last and tonumber(last) <= before then
                redis.call('ZREM', map, id)
                redis.call('ZREM', seen, id)
              end
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    PositionStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Stores a ping and returns its time, or nothing if a newer one exists. */
    Optional<Instant> store(UUID riderId, boolean evaluation, Ping ping) {
        boolean ordered = ping.session_id() != null && !ping.session_id().isEmpty();
        long seen = redis.execute(
                STORE,
                List.of(riderKey(riderId, evaluation), mapKey(evaluation), seenKey(evaluation)),
                riderId.toString(),
                ping.lat().toString(),
                ping.lng().toString(),
                Boolean.toString(evaluation),
                ping.recorded_at() == null
                        ? ""
                        : Long.toString(ping.recorded_at().toEpochMilli()),
                ordered ? ping.session_id() : "",
                Integer.toString(ordered && ping.sequence() != null ? ping.sequence() : 0));
        return seen == 0 ? Optional.empty() : Optional.of(Instant.ofEpochMilli(seen));
    }

    void announce(RiderMoved news) {
        redis.convertAndSend(RiderLocations.CHANNEL, Json.write(news));
    }

    RiderPosition read(UUID riderId, boolean evaluation) {
        return position(riderId, redis.<String, String>opsForHash().entries(riderKey(riderId, evaluation)));
    }

    private static RiderPosition position(UUID riderId, Map<String, String> stored) {
        var id = RiderId.of(riderId);
        if (stored.isEmpty()) return RiderPosition.unknown(id);
        return RiderPosition.seen(
                id,
                Double.parseDouble(stored.get("lat")),
                Double.parseDouble(stored.get("lng")),
                Instant.ofEpochMilli(Long.parseLong(stored.get("seen"))));
    }

    /** Finds riders nearby, nearest first. */
    @SuppressWarnings("unchecked")
    List<NearbyRider> near(double lat, double lng, double radiusKm, boolean evaluation) {
        var options = GeoSearchCommandArgs.newGeoSearchArgs()
                .includeDistance()
                .sortAscending()
                .limit(MOST_RIDERS_FOUND);
        var results = redis.opsForGeo()
                .search(
                        mapKey(evaluation),
                        GeoReference.fromCoordinate(lng, lat),
                        new Distance(radiusKm, Metrics.KILOMETERS),
                        options);
        if (results == null) return List.of();
        var hits = results.getContent();
        var positions = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (var hit : hits)
                connection
                        .hashCommands()
                        .hGetAll(riderKey(riderId(hit), evaluation).getBytes(StandardCharsets.UTF_8));
            return null;
        });
        var found = new ArrayList<NearbyRider>();
        for (int i = 0; i < hits.size(); i++) {
            var hit = hits.get(i);
            var position = position(riderId(hit), (Map<String, String>) positions.get(i));
            found.add(new NearbyRider(position, hit.getDistance().getValue()));
        }
        return found;
    }

    private static UUID riderId(GeoResult<RedisGeoCommands.GeoLocation<String>> hit) {
        return UUID.fromString(hit.getContent().getName());
    }

    void removeSilentSince(Instant time) {
        for (boolean evaluation : List.of(false, true)) {
            var silent = redis.opsForZSet().rangeByScore(seenKey(evaluation), 0, time.toEpochMilli());
            if (silent == null || silent.isEmpty()) continue;
            var arguments = new ArrayList<Object>(List.of(Long.toString(time.toEpochMilli())));
            arguments.addAll(silent);
            redis.execute(REMOVE_SILENT, List.of(mapKey(evaluation), seenKey(evaluation)), arguments.toArray());
        }
    }

    private static String riderKey(UUID riderId, boolean evaluation) {
        return "loc:" + scope(evaluation) + ":" + riderId;
    }

    private static String mapKey(boolean evaluation) {
        return "geo:" + scope(evaluation);
    }

    private static String seenKey(boolean evaluation) {
        return "seen:" + scope(evaluation);
    }

    /** Keeps test riders apart from real ones. */
    private static String scope(boolean evaluation) {
        return evaluation ? "{eval}" : "{live}";
    }
}
