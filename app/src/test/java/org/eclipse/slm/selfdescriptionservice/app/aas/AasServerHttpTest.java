package org.eclipse.slm.selfdescriptionservice.app.aas;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The submodel API of the service at the root path, served by the AAS SDK from the datasources' submodels. Runs the
 * real {@link AasServerConfiguration} and {@link DatasourceSubmodelProvider}; only the datasource is a stub.
 *
 * Security is switched off here; the paths are protected by the application's {@code WebSecurityConfig}.
 */
@SpringBootTest(classes = AasServerHttpTest.TestApplication.class)
@AutoConfigureMockMvc
class AasServerHttpTest {

    @Configuration
    @EnableAutoConfiguration(exclude = {SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class,
            OAuth2ResourceServerAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class, ManagementWebSecurityAutoConfiguration.class,
            ServletWebSecurityAutoConfiguration.class, OAuth2ResourceServerWebSecurityAutoConfiguration.class})
    @Import({AasServerConfiguration.class, DatasourceSubmodelProvider.class})
    static class TestApplication {
        @Bean
        DatasourceService datasourceService() {
            return new DatasourceService(List.of(new StubDatasource()));
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AasEndpoint endpoint;

    private static String encode(String id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void getsSubmodelAtItsRegisteredUrl() throws Exception {
        // the URL AasService puts into the submodel registry
        var url = URI.create(endpoint.submodelUrl(URI.create("http://localhost"), Map.of(), StubDatasource.SUBMODEL_A));
        assertEquals("/submodels/" + encode(StubDatasource.SUBMODEL_A), url.getPath());

        mvc.perform(get(url.getPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(StubDatasource.SUBMODEL_A))
                .andExpect(jsonPath("$.submodelElements[0].idShort").value("Name"))
                .andExpect(jsonPath("$.submodelElements[0].value").value("a"));
    }

    @Test
    void listsSubmodelsSortedById() throws Exception {
        mvc.perform(get("/submodels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].id").value(StubDatasource.SUBMODEL_A))
                .andExpect(jsonPath("$.result[1].id").value(StubDatasource.SUBMODEL_B));
    }

    @Test
    void getsSubmodelElementAndValue() throws Exception {
        var base = "/submodels/" + encode(StubDatasource.SUBMODEL_B);
        mvc.perform(get(base + "/submodel-elements/Name"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("b"));
        mvc.perform(get(base + "/$value"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Name").value("b"));
    }

    @Test
    void servesASubmodelSubclassWithoutItsOwnGetters() throws Exception {
        mvc.perform(get("/submodels/" + encode(StubDatasource.SUBMODEL_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idShort").value("StubB"))
                .andExpect(jsonPath("$.extra").doesNotExist());
    }

    @Test
    void unknownSubmodelIs404() throws Exception {
        mvc.perform(get("/submodels/" + encode("http://example.org/submodels/unknown")))
                .andExpect(status().isNotFound());
    }

    @Test
    void writesAreNotImplemented() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/submodels/" + encode(StubDatasource.SUBMODEL_A)))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void describesItself() throws Exception {
        mvc.perform(get("/description"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }

    @Test
    void servesOpenApiGroupOfTheEndpoint() throws Exception {
        mvc.perform(get("/v3/api-docs/aas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/submodels']").exists());
    }
}
