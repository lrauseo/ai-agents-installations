package io.lrsoftwares.context;

import io.lrsoftwares.context.dto.SearchMatch;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** SQL especializado: ranking híbrido pgvector/FTS e snapshot consistente da geração. */
@ApplicationScoped
class VectorSearchRepository {
    private static final String SEARCH = """
            SELECT revision,kind,entry_key,source,excerpt,similarity,lexical FROM (
                SELECT revision,kind,entry_key,source,left(body,1600) AS excerpt,updated_at,
                    CASE WHEN ? AND embedding_model=? AND vector_dims(embedding)=?
                        THEN 1-(embedding <=> ?::vector) ELSE 0 END AS similarity,
                    ts_rank(to_tsvector('simple',body),plainto_tsquery('simple',?)) AS lexical
                FROM agent_context.entries WHERE project=? AND kind=ANY(?)
                    AND (revision=? OR (? AND kind IN ('decision','issue','dependency')))
            ) AS candidates
            ORDER BY (revision=?) DESC, (similarity + lexical) DESC, updated_at DESC
            LIMIT ?
            """;


    private final DataSource database;
    private final ObjectMapper mapper;
    private final Adapters adapters;

    @Inject
    VectorSearchRepository(DataSource database, ObjectMapper mapper, Adapters adapters) {
        this.database = database;
        this.mapper = mapper;
        this.adapters = adapters;
    }

    @FunctionalInterface
    interface SnapshotReader<T> {
        T read(Connection connection, Long generation) throws SQLException;
    }

    /**
     * Mantém a leitura original em uma transação JDBC local, sem transação JTA externa.
     * O snapshot inclui a geração do cache e as linhas da busca.
     */
    <T> T readSnapshot(String project, SnapshotReader<T> reader) throws SQLException {
        try (var connection = database.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try {
                return reader.read(connection, generation(connection, project));
            } finally {
                connection.rollback();
            }
        }
    }

    private static Long generation(Connection connection, String project) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT generation FROM agent_context.projects WHERE project=?")) {
            statement.setString(1, project);
            try (var row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : null;
            }
        }
    }

    List<Map<String, Object>> matches(Connection connection, String project, String revision, String query,
                                               List<String> kinds, boolean historical, int limit) throws SQLException {
        double[] vector = query.isBlank() ? new double[0] : adapters.vector(query);
        String vectorJson = vector.length > 0 ? Core.json(mapper, vector) : "[1]";
        var kindArray = connection.createArrayOf("text", kinds.toArray(String[]::new));
        try (var statement = connection.prepareStatement(SEARCH)) {
            int i = 1;
            statement.setBoolean(i++, vector.length > 0);
            statement.setString(i++, adapters.modelId());
            statement.setInt(i++, vector.length);
            statement.setString(i++, vectorJson);
            statement.setString(i++, query);
            statement.setString(i++, project);
            statement.setArray(i++, kindArray);
            statement.setString(i++, revision);
            statement.setBoolean(i++, historical);
            statement.setString(i++, revision);
            statement.setInt(i, limit);
            try (var rows = statement.executeQuery()) {
                return excerpts(rows, revision);
            }
        } finally {
            kindArray.free();
        }
    }

    private static List<Map<String, Object>> excerpts(ResultSet rows, String revision) throws SQLException {
        int remaining = 6000;
        var records = new ArrayList<Map<String, Object>>();
        while (remaining > 0 && rows.next()) {
            String excerpt = Core.truncate(rows.getString("excerpt"), remaining);
            remaining -= excerpt.codePointCount(0, excerpt.length());
            records.add(new SearchMatch(rows.getString("revision"), rows.getString("kind"), rows.getString("entry_key"),
                    rows.getString("source"), excerpt, rows.getDouble("similarity"), rows.getDouble("lexical"),
                    !revision.equals(rows.getString("revision"))).toResponse());
        }
        return records;
    }

}
