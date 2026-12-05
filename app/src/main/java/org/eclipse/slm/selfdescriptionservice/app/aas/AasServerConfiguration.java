package org.eclipse.slm.selfdescriptionservice.app.aas;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AasServerConfiguration {

    /**
     * The submodel repository of the resource at the root of the service ({@code /submodels/{id}}). The shell of the
     * resource lives in the AAS repository of the SLM stack, which speaks API V3.0.
     */
    @Bean
    public AasEndpoint selfDescriptionEndpoint(DatasourceSubmodelProvider submodels) {
        return AasEndpoint.builder("")
                .apiVersion(ApiVersion.V3_0)
                .submodels(submodels)
                .build();
    }
}
