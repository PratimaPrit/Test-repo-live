package com.tomato.location.domain;

import com.tomato.common.Json;
import com.tomato.location.RiderLocations;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.data.geo.*;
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

    /** A rider found on the map. */
    record Found(String riderId, double distanceKm, Map<String, String> position) {}

    /** Stores a ping and returns its time, or 0 if a newer one exists. */
    long store(
            String riderId,
            boolean evaluation,
            double lat,
            double lng,
            String recordedAt,
            String session,
            int sequence) {
        var keys = List.of(riderKey(riderId, evaluation), mapKey(evaluation), seenKey(evaluation));
        return redis.execute(
                STORE,
                keys,
                riderId,
                Double.toString(lat),
                Double.toString(lng),
                Boolean.toString(evaluation),
                recordedAt,
                session,
                Integer.toString(sequence));
    }

    void announce(Map<String, Object> position) {
        redis.convertAndSend(RiderLocations.CHANNEL, Json.write(position));
    }

    Map<String, String> read(String riderId, boolean evaluation) {
        return redis.<String, String>opsForHash().entries(riderKey(riderId, evaluation));
    }

    /** Finds riders nearby, nearest first. */
    @SuppressWarnings("unchecked")
    List<Found> near(double lat, double lng, double radiusKm, boolean evaluation) {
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
                        .hGetAll(
                                riderKey(hit.getContent().getName(), evaluation).getBytes(StandardCharsets.UTF_8));
            return null;
        });
        var found = new ArrayList<Found>();
        for (int i = 0; i < hits.size(); i++) {
            var hit = hits.get(i);
            found.add(new Found(
                    hit.getContent().getName(), hit.getDistance().getValue(), (Map<String, String>) positions.get(i)));
        }
        return found;
    }

    void removeSilentSince(long time) {
        for (boolean evaluation : List.of(false, true)) {
            var silent = redis.opsForZSet().rangeByScore(seenKey(evaluation), 0, time);
            if (silent == null || silent.isEmpty()) continue;
            var arguments = new ArrayList<Object>(List.of(Long.toString(time)));
            arguments.addAll(silent);
            redis.execute(REMOVE_SILENT, List.of(mapKey(evaluation), seenKey(evaluation)), arguments.toArray());
        }
    }

    private static String riderKey(String riderId, boolean evaluation) {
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
