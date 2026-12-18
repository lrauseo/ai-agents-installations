package io.lrsoftwares.context;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContextAuthTest {
    private static final String READ = "r".repeat(32);
    private static final String WRITE = "w".repeat(32);
    private static final String ISSUER = "https://auth.example/realms/agents";
    private static final String AUD = "mcp-server";

    @Test
    void legacy() {
        var auth = new ContextAuth(READ, WRITE, null);
        auth.check("Bearer " + READ, false);
        auth.check("Bearer " + WRITE, true);
        assertThrows(ApiError.class, () -> auth.check(null, false));
        assertThrows(ApiError.class, () -> auth.check("Bearer " + WRITE, false));
        assertThrows(IllegalArgumentException.class, () -> ContextAuth.keycloak("http://example.com", AUD));
    }

    @Test
    void dualMode() throws Exception {
        var key = new RSAKeyGenerator(2048).generate();
        var oauth = new ContextAuth.OAuth(ISSUER, AUD, new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK())));
        var auth = new ContextAuth(READ, WRITE, oauth);
        auth.check("Bearer " + READ, false);
        auth.check("Bearer " + WRITE, true);
        assertThrows(ApiError.class, () -> auth.check("Bearer " + READ, true));
        var signer = new RSASSASigner(key);
        String read = token(signer, ISSUER, AUD, "mcp-read", 60000);
        auth.check(read, false);
        auth.check(token(signer, ISSUER, AUD, "mcp-write", 60000), true);
        assertEquals(403, assertThrows(ApiError.class, () -> auth.check(read, true)).status);
        assertThrows(ApiError.class, () -> new ContextAuth(READ, WRITE, null).check(read, false));
        for (String invalid : List.of("Bearer invalid", token(signer, ISSUER, AUD, "mcp-read", -5000),
                token(signer, ISSUER, "other", "mcp-read", 60000),
                token(signer, "other", AUD, "mcp-read", 60000),
                token(new RSASSASigner(new RSAKeyGenerator(2048).generate()), ISSUER, AUD, "mcp-read", 60000))) {
            assertEquals(401, assertThrows(ApiError.class, () -> auth.check(invalid, false)).status);
        }
    }

    private String token(RSASSASigner signer, String issuer, String audience, String role, long ttl) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("service")
                .expirationTime(new Date(System.currentTimeMillis() + ttl)).claim("typ", "Bearer")
                .claim("resource_access", Map.of(AUD, Map.of("roles", List.of(role)))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(signer);
        return "Bearer " + jwt.serialize();
    }
}
