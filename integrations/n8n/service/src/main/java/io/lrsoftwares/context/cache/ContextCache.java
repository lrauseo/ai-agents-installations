package io.lrsoftwares.context.cache;

import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.value.ValueCommands;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Redis é opcional; o PostgreSQL permanece a fonte de verdade. */
@ApplicationScoped
public class ContextCache {
    private final ValueCommands<String, String> cache;
    private final ObjectMapper mapper;

    @Inject
    public ContextCache(RedisDataSource redis, ObjectMapper mapper) {
        this.cache = redis.value(String.class);
        this.mapper = mapper;
    }

    public JsonNode get(String key) {
        try {
            String raw = cache.get(key);
            return raw == null ? null : mapper.readTree(raw);
        } catch (RuntimeException e) { return null; }
    }

    public void put(String key, Object response) {
        try {
            cache.setex(key, 300, mapper.writeValueAsString(response));
        } catch (RuntimeException ignored) {
            // Uma falha de cache não torna uma resposta válida indisponível.
        }
    }
}
