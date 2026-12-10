package org.eclipse.slm.selfdescriptionservice.app.aas.auth;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Provides the {@link AuthRequestInterceptor} of the AAS clients if {@code aas.auth.enabled} is true. */
@Configuration
@EnableConfigurationProperties(AasAuthProperties.class)
public class AasAuthConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "aas.auth", name = "enabled", havingValue = "true")
    public AuthRequestInterceptor aasAuthRequestInterceptor(AasAuthProperties properties) {
        return new ClientCredentialsAuthRequestInterceptor(properties);
    }
}
