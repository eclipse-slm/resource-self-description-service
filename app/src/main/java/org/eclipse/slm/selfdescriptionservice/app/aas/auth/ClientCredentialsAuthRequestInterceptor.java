package org.eclipse.slm.selfdescriptionservice.app.aas.auth;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;

/**
 * Sets {@code Authorization: Bearer <token>} on every request of the AAS clients. The token is fetched with the
 * OAuth2 client credentials grant and cached by Spring Security's {@link OAuth2AuthorizedClientManager} until
 * {@link #CLOCK_SKEW} before it expires; then a new one is fetched.
 */
public class ClientCredentialsAuthRequestInterceptor extends AuthRequestInterceptor {

    static final String REGISTRATION_ID = "aas";
    static final String PRINCIPAL = "resource-self-description-service";
    /** A token is renewed this long before it expires. */
    static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    private final OAuth2AuthorizedClientManager authorizedClientManager;

    public ClientCredentialsAuthRequestInterceptor(AasAuthProperties properties) {
        this(properties, Clock.systemUTC());
    }

    ClientCredentialsAuthRequestInterceptor(AasAuthProperties properties, Clock clock) {
        var registrations = new InMemoryClientRegistrationRepository(clientRegistration(properties));
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                new InMemoryOAuth2AuthorizedClientService(registrations));
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(c -> c.clockSkew(CLOCK_SKEW).clock(clock))
                .build());
        this.authorizedClientManager = manager;
    }

    static ClientRegistration clientRegistration(AasAuthProperties properties) {
        require(properties.getTokenUri(), "aas.auth.token-uri");
        require(properties.getClientId(), "aas.auth.client-id");
        require(properties.getClientSecret(), "aas.auth.client-secret");
        return ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                // form parameters: no URL encoding of id and secret in a Basic header, works with every Keycloak
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .tokenUri(properties.getTokenUri())
                .clientId(properties.getClientId())
                .clientSecret(properties.getClientSecret())
                .build();
    }

    private static void require(String value, String property) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("'" + property + "' must be set if 'aas.auth.enabled' is true");
        }
    }

    @Override
    public String getAuthorizationHeaderValue() {
        var request = OAuth2AuthorizeRequest.withClientRegistrationId(REGISTRATION_ID).principal(PRINCIPAL).build();
        var authorizedClient = this.authorizedClientManager.authorize(request);
        if (authorizedClient == null) {
            throw new IllegalStateException("No access token received for the AAS clients");
        }
        return "Bearer " + authorizedClient.getAccessToken().getTokenValue();
    }
}
