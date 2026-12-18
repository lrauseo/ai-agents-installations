package io.lrsoftwares.context;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;

import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ContextAuth {
    private final byte[] read;
    private final byte[] write;
    private final OAuth oauth;

    ContextAuth(String readToken, String writeToken, OAuth oauth) {
        if (readToken.length() < 32 || writeToken.length() < 32 || readToken.equals(writeToken)) {
            throw new IllegalArgumentException("Distinct read/write tokens of at least 32 characters required");
        }
        read = ("Bearer " + readToken).getBytes(StandardCharsets.UTF_8);
        write = ("Bearer " + writeToken).getBytes(StandardCharsets.UTF_8);
        this.oauth = oauth;
    }

    void check(String header, boolean writing) {
        if (header == null || !header.startsWith("Bearer ")) throw unauthorized();
        byte[] supplied = header.getBytes(StandardCharsets.UTF_8);
        if (MessageDigest.isEqual(writing ? write : read, supplied)) return;
        if (oauth == null || MessageDigest.isEqual(writing ? read : write, supplied)) throw unauthorized();
        oauth.check(header.substring(7), writing ? "mcp-write" : "mcp-read");
    }

    static OAuth keycloak(String issuer, String audience) {
        URI uri = URI.create(issuer);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getQuery() != null
                || uri.getFragment() != null || uri.getUserInfo() != null || issuer.endsWith("/")) {
            throw new IllegalArgumentException("Expected HTTPS Keycloak realm issuer without trailing slash");
        }
        try {
            var url = URI.create(issuer + "/protocol/openid-connect/certs").toURL();
            return new OAuth(issuer, audience, JWKSourceBuilder.<SecurityContext>create(url,
                    new DefaultResourceRetriever(2000, 3000, 262144)).rateLimited(true).build());
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid Keycloak URL", e);
        }
    }

    private static ApiError unauthorized() {
        return new ApiError(401, "unauthorized");
    }

    static final class OAuth {
        private final DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        private final String audience;

        OAuth(String issuer, String audience, JWKSource<SecurityContext> keys) {
            this.audience = audience;
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
            var expected = new JWTClaimsSet.Builder().issuer(issuer).claim("typ", "Bearer").build();
            var verifier = new DefaultJWTClaimsVerifier<SecurityContext>(audience, expected, Set.of("exp", "sub"));
            verifier.setMaxClockSkew(0);
            processor.setJWTClaimsSetVerifier(verifier);
        }

        void check(String token, String role) {
            try {
                var claims = processor.process(SignedJWT.parse(token), null);
                if (!(claims.getClaim("resource_access") instanceof Map<?, ?> access)
                        || !(access.get(audience) instanceof Map<?, ?> client)
                        || !(client.get("roles") instanceof List<?> roles) || !roles.contains(role)) {
                    throw new ApiError(403, "insufficient permissions");
                }
            } catch (ParseException | BadJOSEException | JOSEException e) {
                throw unauthorized();
            }
        }
    }
}
