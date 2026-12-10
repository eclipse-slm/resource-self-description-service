package org.eclipse.slm.selfdescriptionservice.app.aas;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClientFactory;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClientFactory;
import org.eclipse.slm.selfdescriptionservice.app.aas.auth.AasAuthProperties;
import org.eclipse.slm.selfdescriptionservice.app.aas.auth.ClientCredentialsAuthRequestInterceptor;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceService;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

class AasServiceTest {

    private static final String AAS_ID = "Resource_dad1c0a5-b248-47a1-9aa8-a1e0e5b8c6dd";

    private FakeBasyx basyx;
    private AasService service;

    @BeforeAll
    static void initializeAasJson() {
        // the first client initializes the AAS JSON mapper (classpath scan, slow): not inside the timed tests
        new AasRegistryClientFactory("http://localhost", (DiscoveryClient) null).clientBuilder()
                .apiVersion(ApiVersion.V3_0).build();
    }

    @BeforeEach
    void setUp() throws Exception {
        this.basyx = new FakeBasyx(AAS_ID);
    }

    @AfterEach
    void tearDown() {
        if (this.service != null) {
            this.service.stop();
        }
        this.basyx.close();
    }

    private AasService service(Duration retryInterval, AuthRequestInterceptor auth) {
        var datasourceService = new DatasourceService(List.of(new StubDatasource()));
        var endpoint = new AasServerConfiguration().selfDescriptionEndpoint(new DatasourceSubmodelProvider(datasourceService));
        this.service = new AasService(AAS_ID, "http://device:48048", retryInterval, endpoint, datasourceService,
                new AasRegistryClientFactory(this.basyx.url("/registry"), (DiscoveryClient) null),
                new SubmodelRegistryClientFactory(this.basyx.url("/submodel-registry"), (DiscoveryClient) null),
                Optional.ofNullable(auth));
        return this.service;
    }

    private AuthRequestInterceptor clientCredentials() {
        var properties = new AasAuthProperties();
        properties.setEnabled(true);
        properties.setTokenUri(this.basyx.url("/token"));
        properties.setClientId("resource-client");
        properties.setClientSecret("secret");
        return new ClientCredentialsAuthRequestInterceptor(properties);
    }

    private List<FakeBasyx.Request> aasRequests() {
        return this.basyx.requests().stream().filter(r -> !r.path().equals("/token")).toList();
    }

    private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition not met within 10 s").isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    @Test
    void sendsBearerTokenToRegistriesAndAas() {
        var service = service(Duration.ofSeconds(60), clientCredentials());

        assertThat(service.registerOnce()).isTrue();

        assertThat(this.basyx.requestsTo("/registry")).isNotEmpty();
        assertThat(this.basyx.requestsTo("/submodel-registry")).hasSize(2);
        assertThat(this.basyx.requestsTo("/aas")).hasSize(3); // GET shell, 2x POST submodel reference
        assertThat(aasRequests()).allSatisfy(r -> assertThat(r.authorization()).isEqualTo("Bearer token-1"));
        // the token is fetched once and reused for all calls
        assertThat(this.basyx.requestsTo("/token")).hasSize(1);
    }

    @Test
    void sendsNoAuthorizationIfAuthIsDisabled() {
        var service = service(Duration.ofSeconds(60), null);

        assertThat(service.registerOnce()).isTrue();

        assertThat(aasRequests()).isNotEmpty().allSatisfy(r -> assertThat(r.authorization()).isNull());
        assertThat(this.basyx.requestsTo("/token")).isEmpty();
    }

    @Test
    void failedRegistrationDoesNotThrow() {
        this.basyx.tokenStatus(401);
        var service = service(Duration.ofSeconds(60), clientCredentials());

        assertThat(service.registerOnce()).isFalse();
        assertThat(aasRequests()).isEmpty();
    }

    @Test
    void retriesUntilRegistrationSucceededOnceThenStops() throws Exception {
        // AAS registry unavailable for the first two attempts
        this.basyx.shellDescriptorAvailable(n -> n > 2);
        var service = service(Duration.ofMillis(50), clientCredentials());

        service.startRegistration();

        assertThat(service.awaitRegistration(10, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(300);
        assertThat(this.basyx.requestsTo("/registry/shell-descriptors")).hasSize(3);
        assertThat(this.basyx.requestsTo("/aas/submodel-refs")).hasSize(2);
    }

    @Test
    void retriesWhileTokenCannotBeFetched() throws Exception {
        this.basyx.tokenStatus(503);
        var service = service(Duration.ofMillis(50), clientCredentials());

        service.startRegistration();
        awaitUntil(() -> this.basyx.requestsTo("/token").size() >= 3);
        assertThat(service.awaitRegistration(0, TimeUnit.SECONDS)).isFalse();
        assertThat(aasRequests()).isEmpty();

        this.basyx.tokenStatus(200);
        assertThat(service.awaitRegistration(10, TimeUnit.SECONDS)).isTrue();
        assertThat(aasRequests()).allSatisfy(r -> assertThat(r.authorization()).isEqualTo("Bearer token-1"));
    }
}
