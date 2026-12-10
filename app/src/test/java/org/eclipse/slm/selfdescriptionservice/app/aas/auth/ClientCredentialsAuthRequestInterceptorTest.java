package org.eclipse.slm.selfdescriptionservice.app.aas.auth;

import org.eclipse.slm.selfdescriptionservice.app.aas.FakeBasyx;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientCredentialsAuthRequestInterceptorTest {

    private static final String SECRET = "s3cr3t-value";

    private FakeBasyx keycloak;
    private MutableClock clock;

    @BeforeEach
    void setUp() throws Exception {
        this.keycloak = new FakeBasyx("unused");
        this.clock = new MutableClock(Instant.now());
    }

    @AfterEach
    void tearDown() {
        this.keycloak.close();
    }

    private AasAuthProperties properties() {
        var properties = new AasAuthProperties();
        properties.setEnabled(true);
        properties.setTokenUri(this.keycloak.url("/token"));
        properties.setClientId("resource-client");
        properties.setClientSecret(SECRET);
        return properties;
    }

    @Test
    void fetchesTokenWithClientCredentialsAndSendsItAsBearer() {
        var interceptor = new ClientCredentialsAuthRequestInterceptor(properties(), this.clock);

        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-1");

        var tokenRequests = this.keycloak.requestsTo("/token");
        assertThat(tokenRequests).hasSize(1);
        assertThat(tokenRequests.getFirst().method()).isEqualTo("POST");
        assertThat(tokenRequests.getFirst().body())
                .contains("grant_type=client_credentials")
                .contains("client_id=resource-client")
                .contains("client_secret=" + SECRET);
    }

    @Test
    void cachesTokenUntilShortlyBeforeExpiry() {
        this.keycloak.tokenExpiresIn(300);
        var interceptor = new ClientCredentialsAuthRequestInterceptor(properties(), this.clock);

        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-1");
        this.clock.advance(Duration.ofSeconds(300).minus(ClientCredentialsAuthRequestInterceptor.CLOCK_SKEW)
                .minusSeconds(1));
        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-1");
        assertThat(this.keycloak.requestsTo("/token")).hasSize(1);

        // Spring takes the issue time of a token from the system clock: the next token must outlive the test clock
        this.keycloak.tokenExpiresIn(3600);
        this.clock.advance(Duration.ofSeconds(2));
        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-2");
        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-2");
        assertThat(this.keycloak.requestsTo("/token")).hasSize(2);
    }

    @Test
    void failedTokenRequestThrowsWithoutSecret() {
        this.keycloak.tokenStatus(401);
        var interceptor = new ClientCredentialsAuthRequestInterceptor(properties(), this.clock);

        assertThatThrownBy(interceptor::getAuthorizationHeaderValue)
                .satisfies(e -> assertThat(e.toString()).doesNotContain(SECRET));

        // a later attempt fetches a token again
        this.keycloak.tokenStatus(200);
        assertThat(interceptor.getAuthorizationHeaderValue()).isEqualTo("Bearer token-1");
    }

    @Test
    void requiresTokenUriClientIdAndSecret() {
        for (var property : new String[]{"token-uri", "client-id", "client-secret"}) {
            var properties = properties();
            switch (property) {
                case "token-uri" -> properties.setTokenUri(" ");
                case "client-id" -> properties.setClientId(null);
                default -> properties.setClientSecret("");
            }
            assertThatThrownBy(() -> new ClientCredentialsAuthRequestInterceptor(properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("aas.auth." + property);
        }
        assertThat(properties().toString()).doesNotContain(SECRET);
    }

    static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            this.now = this.now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return this.now;
        }
    }
}
