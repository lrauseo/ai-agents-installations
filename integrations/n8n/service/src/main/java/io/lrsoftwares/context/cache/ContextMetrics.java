package io.lrsoftwares.context.cache;

import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.Map;

@ApplicationScoped
public class ContextMetrics {
    private final HashCommands<String, String, String> counters;

    @Inject
    public ContextMetrics(RedisDataSource redis) { counters = redis.hash(String.class, String.class, String.class); }

    public void metric(String project, String key, long amount) {
        try { counters.hincrby("ctx:metrics:" + project, key, amount); }
        catch (RuntimeException ignored) { /* Redis é opcional. */ }
    }

    public Map<String, Object> metrics(String project) {
        try {
            return Map.of("metrics", counters.hgetall("ctx:metrics:" + project),
                    "notice", "operational counters, not provider billing");
        } catch (RuntimeException e) {
            var response = new LinkedHashMap<String, Object>();
            response.put("metrics", null);
            response.put("notice", "Redis unavailable");
            return response;
        }
    }
}
