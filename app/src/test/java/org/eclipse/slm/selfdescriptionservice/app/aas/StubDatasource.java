package org.eclipse.slm.selfdescriptionservice.app.aas;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceRegistry;
import org.eclipse.slm.selfdescriptionservice.datasources.base.AbstractDatasource;
import org.eclipse.slm.selfdescriptionservice.datasources.base.DataSourceValueDefinition;
import org.eclipse.slm.selfdescriptionservice.datasources.base.SubmodelMetaData;

import java.util.List;
import java.util.Optional;

/** A datasource with fixed submodels, one property each. */
class StubDatasource extends AbstractDatasource {

    static final String SUBMODEL_A = "http://example.org/submodels/stub-a";
    static final String SUBMODEL_B = "http://example.org/submodels/stub-b";

    StubDatasource() {
        super(new DatasourceRegistry(), "resource-id", "Stub", true, false);
    }

    static Submodel submodel(String id, String idShort, String value) {
        return new DefaultSubmodel.Builder()
                .id(id)
                .idShort(idShort)
                .submodelElements(new DefaultProperty.Builder().idShort("Name").value(value).build())
                .build();
    }

    /**
     * A submodel class with getters of its own, like {@code DockerSubmodel}: they are not part of the AAS model and
     * must not reach the JSON.
     */
    static class ExtendedSubmodel extends DefaultSubmodel {
        ExtendedSubmodel(Submodel submodel) {
            setId(submodel.getId());
            setIdShort(submodel.getIdShort());
            setSubmodelElements(submodel.getSubmodelElements());
        }

        public Optional<?> getExtra() {
            return Optional.of("not AAS");
        }
    }

    @Override
    public List<Submodel> getSubmodels() {
        return List.of(new ExtendedSubmodel(submodel(SUBMODEL_B, "StubB", "b")), submodel(SUBMODEL_A, "StubA", "a"));
    }

    @Override
    public List<SubmodelMetaData> getMetaDataOfSubmodels() {
        return getSubmodels().stream()
                .map(s -> new SubmodelMetaData(s.getId(), s.getIdShort(), s.getSemanticId()))
                .toList();
    }

    @Override
    public Optional<Submodel> getSubmodelById(String id) {
        return getSubmodels().stream().filter(s -> s.getId().equals(id)).findFirst();
    }

    @Override
    public List<? extends DataSourceValueDefinition<?>> getValueDefinitions() {
        return List.of();
    }

    @Override
    public boolean isValueBySemanticIdEnabled() {
        return false;
    }
}
