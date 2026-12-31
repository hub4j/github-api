package org.kohsuke.github.v2.authorization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.JwtException;
import org.junit.Test;
import org.kohsuke.github.v2.GitHub;
import org.kohsuke.github.v2.GitHubBuilder;
import org.kohsuke.github.v2.connector.GitHubConnectorResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.InvalidKeySpecException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.Assert.assertThrows;

/**
 * Tests the credentials of a GitHub App.
 */
public class AuthorizationProvidersTest {

    private static JsonNode json(String part) throws IOException {
        return new ObjectMapper().readTree(Base64.getUrlDecoder().decode(part));
    }

    private static KeyPair keys() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    /** The provider asks for a token when it needs one, and keeps it until a few minutes before it expires. */
    @Test
    public void installationTokens() {
        AtomicInteger created = new AtomicInteger();
        Instant now = Instant.now();
        GitHub app = new GitHubBuilder().withJwtToken("app").withConnector(request -> {
            String token = created.incrementAndGet() == 1
                    ? "{\"token\":\"a\",\"expires_at\":\"" + now.plusSeconds(240) + "\"}"
                    : "{\"token\":\"b\",\"expires_at\":\"" + now.plusSeconds(3600) + "\"}";
            return new GitHubConnectorResponse(request, 201, Map.of()) {
                @Override
                protected InputStream rawBodyStream() {
                    return new ByteArrayInputStream(token.getBytes(StandardCharsets.UTF_8));
                }
            };
        }).build();
        AppInstallationAuthorizationProvider provider = new AppInstallationAuthorizationProvider(
                () -> app.app().installation(7).tokens().create());
        assertThat(created.get(), is(0));
        assertThat(provider.getEncodedAuthorization(), is("token a"));
        assertThat(provider.getEncodedAuthorization(), is("token b"));
        assertThat(provider.getEncodedAuthorization(), is("token b"));
        assertThat(created.get(), is(2));
    }

    /**
     * GitHub checks the signature with the public key, and rejects a token for more than ten minutes.
     *
     * @throws Exception
     *             if the test fails
     */
    @Test
    public void jwt() throws Exception {
        KeyPair keys = keys();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path file = Files.createTempFile("key", ".pem");
        try {
            Files.writeString(file, pem);
            JWTTokenProvider provider = new JWTTokenProvider("42", file.toFile());
            String authorization = provider.getEncodedAuthorization();
            assertThat(provider.getEncodedAuthorization(), is(authorization));

            assertThat(authorization.startsWith("Bearer "), is(true));
            String[] parts = authorization.substring("Bearer ".length()).split("\\.");
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(keys.getPublic());
            signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            assertThat(signature.verify(Base64.getUrlDecoder().decode(parts[2])), is(true));

            assertThat(json(parts[0]).get("alg").asText(), is("RS256"));
            JsonNode claims = json(parts[1]);
            assertThat(claims.get("iss").asText(), is("42"));
            Instant issued = Instant.ofEpochSecond(claims.get("iat").asLong());
            Instant expires = Instant.ofEpochSecond(claims.get("exp").asLong());
            assertThat(issued.isBefore(Instant.now()) && expires.isAfter(Instant.now()), is(true));
            assertThat(Duration.between(issued, expires), lessThanOrEqualTo(Duration.ofMinutes(10)));
        } finally {
            Files.delete(file);
        }
    }

    /**
     * A wrong key fails each time. The provider must not remember that it tried.
     *
     * @throws Exception
     *             if the test fails
     */
    @Test
    public void jwtWithWrongKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        JWTTokenProvider provider = new JWTTokenProvider("42", generator.generateKeyPair().getPrivate());
        for (int i = 0; i < 2; i++) {
            IOException e = assertThrows(IOException.class, provider::getEncodedAuthorization);
            assertThat(e.getCause(), instanceOf(JwtException.class));
        }
        assertThat(
                assertThrows(InvalidKeySpecException.class,
                        () -> new JWTTokenProvider("42", "-----BEGIN RSA PRIVATE KEY-----")).getMessage(),
                containsString("openssl pkcs8"));
        assertThat(assertThrows(InvalidKeySpecException.class, () -> new JWTTokenProvider("42", "!")).getMessage(),
                containsString("Failed to decode"));
    }
}
