package org.eclipse.slm.selfdescriptionservice.app.aas.auth;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AasAuthConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AasAuthConfiguration.class);

    @Test
    void noInterceptorByDefault() {
        this.runner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(AuthRequestInterceptor.class);
            assertThat(context.getBean(AasAuthProperties.class).isEnabled()).isFalse();
        });
    }

    @Test
    void clientCredentialsInterceptorIfEnabled() {
        // the environment variables the Ansible role sets
        this.runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                Map.of("AAS_AUTH_ENABLED", "true",
                                        "AAS_AUTH_TOKENURI", "http://keycloak/realms/slm/protocol/openid-connect/token",
                                        "AAS_AUTH_CLIENTID", "resource-client",
                                        "AAS_AUTH_CLIENTSECRET", "secret"))))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(AuthRequestInterceptor.class);
                    assertThat(context.getBean(AuthRequestInterceptor.class))
                            .isInstanceOf(ClientCredentialsAuthRequestInterceptor.class);
                    var properties = context.getBean(AasAuthProperties.class);
                    assertThat(properties.getTokenUri()).isEqualTo("http://keycloak/realms/slm/protocol/openid-connect/token");
                    assertThat(properties.getClientId()).isEqualTo("resource-client");
                    assertThat(properties.getClientSecret()).isEqualTo("secret");
                });
    }

    @Test
    void enabledWithoutClientFailsAtStartup() {
        this.runner.withPropertyValues("aas.auth.enabled=true", "aas.auth.token-uri=http://keycloak/token")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("aas.auth.client-id"));
    }
}
