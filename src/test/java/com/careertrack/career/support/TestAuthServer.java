package com.careertrack.career.support;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Stands in for Auth Service: serves a real JWKS over HTTP and issues
 * tokens exactly like Auth does (ADR 0001), so tests exercise the same
 * path as production (fetch JWKS, match kid, verify RS256).
 */
public final class TestAuthServer {

    private static final TestAuthServer INSTANCE = new TestAuthServer();

    private final RSAKey key;
    private final RSAKey otherKeySameKid;
    private final HttpServer server;

    private TestAuthServer() {
        try {
            key = new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyIDFromThumbprint(true).generate();
            // An attacker's key carrying our kid.
            otherKeySameKid = new RSAKeyGenerator(2048).keyID(key.getKeyID()).generate();

            byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/.well-known/jwks.json", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                try (OutputStream body = exchange.getResponseBody()) {
                    body.write(jwks);
                }
            });
            server.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static TestAuthServer get() {
        return INSTANCE;
    }

    public String jwksUri() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
    }

    // ------------------------------------------------------------------
    // Tokens
    // ------------------------------------------------------------------

    /** Claims exactly as Auth issues an access token. */
    public static JWTClaimsSet.Builder accessClaims(UUID userId) {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .jwtID(UUID.randomUUID().toString())
                .issuer("careertrack-auth")
                .audience("careertrack-api")
                .subject(userId.toString())
                .claim("sid", UUID.randomUUID().toString())
                .claim("username", "user-" + userId.toString().substring(0, 8))
                .claim("type", "ACCESS")
                .claim("tokenVersion", 0)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)));
    }

    public String accessToken(UUID userId) {
        return sign(accessClaims(userId).build());
    }

    public String accessToken(UUID userId, Consumer<JWTClaimsSet.Builder> customize) {
        JWTClaimsSet.Builder claims = accessClaims(userId);
        customize.accept(claims);
        return sign(claims.build());
    }

    public String sign(JWTClaimsSet claims) {
        return sign(claims, key, key.getKeyID());
    }

    public String signWithUnknownKid(JWTClaimsSet claims) {
        return sign(claims, key, "unknown-kid");
    }

    public String signWithAttackerKeyUsingOurKid(JWTClaimsSet claims) {
        return sign(claims, otherKeySameKid, key.getKeyID());
    }

    public String hs256(JWTClaimsSet claims, byte[] secret) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String unsigned(JWTClaimsSet claims) {
        return new PlainJWT(claims).serialize();
    }

    private static String sign(JWTClaimsSet claims, RSAKey signingKey, String kid) {
        try {
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(kid)
                    .type(JOSEObjectType.JWT)
                    .build();
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner(signingKey));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void stopForTests() throws IOException {
        server.stop(0);
    }
}
