package org.eclipse.slm.selfdescriptionservice.app.aas;

import jakarta.annotation.PostConstruct;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClientFactory;
import org.eclipse.slm.aas.clients.shellservice.AasEndpoints;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClientFactory;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class AasService {

    private static final Logger LOG = LoggerFactory.getLogger(AasService.class);

    private final DatasourceService datasourceService;
    private final String aasId;
    private final URI deploymentUrl;
    private final AasEndpoint endpoint;

    private final AasRegistryClientFactory aasRegistryClientFactory;
    private final SubmodelRegistryClientFactory submodelRegistryClientFactory;

    public AasService(@Value("${resource.aas.id}") String aasId,
                      @Value("${deployment.url}") String deploymentUrl,
                      AasEndpoint selfDescriptionEndpoint,
                      DatasourceService datasourceService,
                      AasRegistryClientFactory aasRegistryClientFactory,
                      SubmodelRegistryClientFactory submodelRegistryClientFactory) {
        this.datasourceService = datasourceService;
        this.aasId = aasId;
        this.deploymentUrl = URI.create(deploymentUrl);
        this.endpoint = selfDescriptionEndpoint;
        this.aasRegistryClientFactory = aasRegistryClientFactory;
        this.submodelRegistryClientFactory = submodelRegistryClientFactory;
    }

    @PostConstruct
    public void init() throws Exception {
        var aasRegistryClient = this.aasRegistryClient();
        var shellDescriptorOptional = aasRegistryClient.findShellDescriptor(this.aasId);
        if (shellDescriptorOptional.isEmpty()) {
            throw new IllegalStateException("AAS with ID '" + this.aasId + "' not found in AAS registry. Self-description service requires existing AAS.");
        }

        LOG.info("AAS with ID '" + this.aasId + "' found in AAS registry, using endpoint '" + shellDescriptorOptional.get().getEndpoints().getFirst().getProtocolInformation().getHref() + "'");
        var aasServiceClient = AasEndpoints.forDescriptor(shellDescriptorOptional.get(), aasRegistryClient.config());
        this.registerSubmodels();
        this.addSubmodelReferencesToResourceAAS(aasServiceClient);
    }

    // The AAS and submodel registries of the SLM stack (BaSyx 2.0.0-milestone) speak API V3.0
    private AasRegistryClient aasRegistryClient() {
        return this.aasRegistryClientFactory.clientBuilder().apiVersion(ApiVersion.V3_0).build();
    }

    private SubmodelRegistryClient submodelRegistryClient() {
        return this.submodelRegistryClientFactory.clientBuilder().apiVersion(ApiVersion.V3_0).build();
    }

    private void registerSubmodels() {
        var submodelRegistryClient = this.submodelRegistryClient();
        var metaDataOfSubmodels = new HashSet<>(this.datasourceService.getMetaDataOfSubmodels());
        for (var submodelMetaData : metaDataOfSubmodels) {
                var url = this.endpoint.submodelUrl(this.deploymentUrl, Map.of(), submodelMetaData.getId());
                submodelRegistryClient.upsertSubmodelDescriptor(new DefaultSubmodelDescriptor.Builder()
                        .id(submodelMetaData.getId())
                        .idShort(submodelMetaData.getId())
                        .semanticId(submodelMetaData.getSemanticId())
                        .endpoints(new DefaultEndpoint.Builder()
                                ._interface("SUBMODEL-" + this.endpoint.apiVersion().major() + "." + this.endpoint.apiVersion().minor())
                                .protocolInformation(new DefaultProtocolInformation.Builder()
                                        .endpointProtocol("http")
                                        .href(url)
                                        .build())
                                .build())
                        .build());
                LOG.info("Registered submodel with ID '{}' to submodel registry at URL '{}'", submodelMetaData.getId(), url);
            }
    }

    private void addSubmodelReferencesToResourceAAS(AasServiceClient aasServiceClient) {
        var aasSubmodelIds = aasServiceClient.getAssetAdministrationShell()
                .getSubmodels().stream().map(Reference::getKeys).flatMap(Collection::stream)
                .map(Key::getValue).collect(Collectors.toSet());
        var metaDataOfSubmodels = new HashSet<>(this.datasourceService.getMetaDataOfSubmodels());
        for (var submodelMetaData : metaDataOfSubmodels) {
            if (!aasSubmodelIds.contains(submodelMetaData)) {
                var submodelReference = new DefaultReference.Builder()
                        .type(ReferenceTypes.MODEL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelMetaData.getId()).build())
                        .build();
                try {
                    aasServiceClient.postSubmodelReference(submodelReference);
                    LOG.info("Added submodel reference with ID '{}' to AAS with ID '{}'", submodelMetaData.getId(), this.aasId);
                } catch (ConflictException alreadyReferenced) {
                    // the old client ignored duplicates silently
                    LOG.debug("Submodel reference with ID '{}' already exists in AAS with ID '{}'", submodelMetaData.getId(), this.aasId);
                }
            }
        }
    }
}
