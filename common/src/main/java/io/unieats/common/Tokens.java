package io.unieats.common;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Set;

public final class Tokens {
    private final byte[] key;

    public Tokens(String secret) {
        key = secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32)
            throw new IllegalArgumentException("JWT_SECRET requires at least 32 bytes");
    }

    public String issue(Actor actor) {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer("unieats-user").audience("unieats-api")
                .subject(Long.toString(actor.id())).issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600))).claim("role", actor.role())
                .claim("shop", actor.shopId()).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(new MACSigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("JWT signing failed", e);
        }
    }

    public Actor verifyBearer(String header) {
        try {
            if (header == null || !header.startsWith("Bearer ") || header.length() > 4096)
                throw invalid();
            SignedJWT jwt = SignedJWT.parse(header.substring(7));
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(key)))
                throw invalid();
            var claims = jwt.getJWTClaimsSet();
            if (!"unieats-user".equals(claims.getIssuer()) || !claims.getAudience().contains("unieats-api")
                    || !claims.getExpirationTime().toInstant().isAfter(Instant.now()))
                throw invalid();
            var actor = new Actor(Long.parseLong(claims.getSubject()), claims.getStringClaim("role"),
                    claims.getLongClaim("shop"));
            if (actor.id() <= 0 || !Set.of("STUDENT", "MERCHANT").contains(actor.role()))
                throw invalid();
            return actor;
        } catch (Exception e) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("登录已失效，请重新登录");
    }
}
