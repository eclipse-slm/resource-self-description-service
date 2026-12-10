package org.eclipse.slm.selfdescriptionservice.app.aas.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Authentication of the service at the AAS registry, the submodel registry and the AAS of the resource
 * ({@code aas.auth.*}). If enabled, an access token is fetched with the OAuth2 client credentials grant from
 * {@code token-uri} and sent as bearer token.
 */
@ConfigurationProperties(prefix = "aas.auth")
public class AasAuthProperties {

    private boolean enabled = false;
    private String tokenUri;
    private String clientId;
    private String clientSecret;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTokenUri() {
        return tokenUri;
    }

    public void setTokenUri(String tokenUri) {
        this.tokenUri = tokenUri;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    @Override
    public String toString() {
        // never print the secret
        return "AasAuthProperties{enabled=" + enabled + ", tokenUri='" + tokenUri + "', clientId='" + clientId + "'}";
    }
}
