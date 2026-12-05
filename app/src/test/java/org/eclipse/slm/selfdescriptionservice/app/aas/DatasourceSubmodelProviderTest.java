package org.eclipse.slm.selfdescriptionservice.app.aas;

import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatasourceSubmodelProviderTest {

    private final DatasourceSubmodelProvider provider =
            new DatasourceSubmodelProvider(new DatasourceService(List.of(new StubDatasource())));
    private final RequestContext ctx = RequestContext.builder().apiVersion(ApiVersion.V3_0).build();

    @Test
    void handlesOnlySubmodelsOfTheDatasources() {
        assertTrue(provider.handles(StubDatasource.SUBMODEL_A));
        assertFalse(provider.handles("http://example.org/submodels/unknown"));
    }

    @Test
    void getsSubmodelFromTheDatasource() {
        var submodel = provider.getSubmodel(StubDatasource.SUBMODEL_A, ctx);

        assertTrue(submodel.isPresent());
        assertEquals("StubA", submodel.get().getIdShort());
    }

    @Test
    void unknownSubmodelIsEmpty() {
        assertTrue(provider.getSubmodel("http://example.org/submodels/unknown", ctx).isEmpty());
    }

    @Test
    void listsAllSubmodelsSortedById() {
        var page = provider.listSubmodels(SubmodelFilter.none(), PageRequest.unpaged(), ctx);

        assertEquals(List.of(StubDatasource.SUBMODEL_A, StubDatasource.SUBMODEL_B),
                page.items().stream().map(s -> s.getId()).toList());
    }
}
