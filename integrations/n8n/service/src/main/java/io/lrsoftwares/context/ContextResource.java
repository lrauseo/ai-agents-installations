package io.lrsoftwares.context;

import tools.jackson.databind.JsonNode;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import io.quarkus.runtime.Startup;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

@Path("/")
@Produces(MediaType.APPLICATION_JSON)
@Startup
public class ContextResource {
    private static final Logger LOG = Logger.getLogger(ContextResource.class);
    static final Map<String, String> WRITE_KINDS = Map.of(
            "ingest_document", "document", "save_architecture_decision", "decision",
            "save_known_issue", "issue", "save_dependency", "dependency",
            "save_test_evidence", "test", "save_ci_evidence", "ci"
    );
    private static final Set<String> READ_OPERATIONS = Set.of(
            "get_project_context", "search_project_knowledge", "get_architecture_decisions",
            "get_known_issues", "get_project_dependencies", "get_test_evidence", "get_git_context",
            "get_ci_context", "analyze_service_logs", "get_context_metrics"
    );
    private static final int MAX_BODY = 150_000;

    private final ContextStore store;
    private final Adapters adapters;
    private final ObjectMapper mapper;
    private final JsonNode projects;
    private final byte[] readToken;
    private final byte[] writeToken;

    @Inject
    ContextResource(ContextStore store, Adapters adapters, ObjectMapper mapper,
                    @ConfigProperty(name = "context.read.token") String readToken,
                    @ConfigProperty(name = "context.write.token") String writeToken,
                    @ConfigProperty(name = "projects.json", defaultValue = "{}") String projects) {
        if (readToken.length() < 32 || writeToken.length() < 32 || readToken.equals(writeToken)) {
            throw new IllegalArgumentException("Distinct read/write tokens of at least 32 characters required");
        }
        this.readToken = bearer(readToken);
        this.writeToken = bearer(writeToken);
        this.store = store;
        this.adapters = adapters;
        this.mapper = mapper;
        try {
            this.projects = mapper.readTree(projects);
            if (this.projects == null || !this.projects.isObject()) throw new IllegalArgumentException();
            for (JsonNode config : this.projects) if (!config.isObject()) throw new IllegalArgumentException();
        } catch (JacksonException | IllegalArgumentException e) {
            throw new IllegalArgumentException("PROJECTS_JSON must contain a JSON object of project configurations");
        }
    }

    @GET
    @Path("health")
    public Response health() {
        try {
            store.checkDatabase();
            return Response.ok(Map.of("status", "ok", "embedding_model", adapters.modelId())).build();
        } catch (SQLException e) {
            return failure(503, "database unavailable");
        }
    }

    @POST
    @Path("v1/{operation}")
    @Consumes(MediaType.WILDCARD)
    public Response execute(@PathParam("operation") String operation,
                            @HeaderParam("Authorization") String authorization, InputStream body) {
        try {
            boolean write = WRITE_KINDS.containsKey(operation);
            if (!write && !READ_OPERATIONS.contains(operation)) throw new ApiError(404, "unknown operation");
            byte[] supplied = authorization == null ? new byte[0] : authorization.getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(write ? writeToken : readToken, supplied)) throw new ApiError(401, "unauthorized");
            byte[] bytes = body == null ? new byte[0] : body.readNBytes(MAX_BODY + 1);
            if (bytes.length > MAX_BODY) throw new ApiError(413, "body too large");
            JsonNode payload = parse(bytes);
            String project = field(payload, "project", 120, true);
            JsonNode config = projects.get(project);
            if (config == null) throw new ApiError(403, "project not registered");
            store.metric(project, "requests", 1);
            Object result;
            if (operation.equals("get_context_metrics")) {
                result = store.metrics(project);
            } else if (operation.equals("analyze_service_logs")) {
                result = adapters.logs(payload, config);
            } else {
                String revision = field(payload, "revision", 128, true);
                result = switch (operation) {
                    case "get_test_evidence" -> store.evidence(payload, project, revision);
                    case "get_git_context", "get_ci_context" -> adapters.git(operation, config, project, revision, store);
                    default -> write ? store.write(WRITE_KINDS.get(operation), payload, project, revision)
                            : store.search(operation, payload, project, revision);
                };
            }
            return Response.ok(result).build();
        } catch (ApiError e) {
            return failure(e.status, e.getMessage());
        } catch (SQLException e) {
            LOG.warnf("Context storage error for %s (SQLSTATE %s)", operation, e.getSQLState());
            return failure(503, "database unavailable");
        } catch (IOException e) {
            return failure(400, "invalid request body");
        }
    }

    private JsonNode parse(byte[] bytes) {
        try (var parser = mapper.createParser(bytes)) {
            JsonNode node = mapper.readTree(parser);
            if (node == null || node.isMissingNode() || parser.nextToken() != null) throw ApiError.invalid("invalid JSON");
            if (!node.isObject()) throw ApiError.invalid("JSON object required");
            return node;
        } catch (JacksonException e) {
            throw ApiError.invalid("invalid JSON");
        }
    }

    static String field(JsonNode payload, String name, int max, boolean required) {
        JsonNode node = payload.get(name);
        if (node == null && !required) return "";
        if (node == null || !node.isTextual()) throw ApiError.invalid("invalid " + name);
        String value = node.textValue();
        if (value.codePointCount(0, value.length()) > max || (required && value.isBlank())) {
            throw ApiError.invalid("invalid " + name);
        }
        return value;
    }

    static boolean enabled(JsonNode payload, String name) {
        return payload.path(name).isBoolean() && payload.path(name).booleanValue();
    }

    private static byte[] bearer(String token) {
        return ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
    }

    private static Response failure(int status, String reason) {
        return Response.status(status).entity(Map.of("detail", reason)).build();
    }
}
