package org.eclipse.slm.selfdescriptionservice.app.aas;

import jakarta.annotation.PreDestroy;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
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
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private final AuthRequestInterceptor auth;
    private final Duration retryInterval;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        var thread = new Thread(runnable, "aas-registration");
        thread.setDaemon(true);
        return thread;
    });
    private final CountDownLatch registered = new CountDownLatch(1);
    private final AtomicBoolean started = new AtomicBoolean();

    public AasService(@Value("${resource.aas.id}") String aasId,
                      @Value("${deployment.url}") String deploymentUrl,
                      @Value("${aas.registration.retry-interval:60s}") Duration retryInterval,
                      AasEndpoint selfDescriptionEndpoint,
                      DatasourceService datasourceService,
                      AasRegistryClientFactory aasRegistryClientFactory,
                      SubmodelRegistryClientFactory submodelRegistryClientFactory,
                      Optional<AuthRequestInterceptor> auth) {
        this.datasourceService = datasourceService;
        this.aasId = aasId;
        this.deploymentUrl = URI.create(deploymentUrl);
        this.retryInterval = retryInterval;
        this.endpoint = selfDescriptionEndpoint;
        this.aasRegistryClientFactory = aasRegistryClientFactory;
        this.submodelRegistryClientFactory = submodelRegistryClientFactory;
        this.auth = auth.orElse(null);
    }

    /**
     * Registers the submodels once the application is ready. A failed registration (registry not reachable, no
     * token, AAS of the resource missing, ...) does not stop the service: it is logged and retried every
     * {@code aas.registration.retry-interval} until it succeeded once.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void startRegistration() {
        if (!this.started.compareAndSet(false, true)) {
            return;
        }
        this.scheduler.execute(this::registerOrRetry);
    }

    private void registerOrRetry() {
        if (this.registerOnce()) {
            this.registered.countDown();
            this.scheduler.shutdown();
        } else {
            try {
                this.scheduler.schedule(this::registerOrRetry, this.retryInterval.toMillis(), TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException stopped) {
                // the application is shutting down
            }
        }
    }

    /** One registration attempt; never throws. */
    boolean registerOnce() {
        try {
            this.register();
            return true;
        } catch (Exception e) {
            // the message of the client and token errors carries status and error code, never the token or secret
            LOG.warn("Registration of the submodels of AAS '{}' failed, retrying in {}: {}", this.aasId,
                    this.retryInterval, e.toString());
            LOG.debug("Registration failure", e);
            return false;
        } catch (Error e) {
            // would end the retries silently otherwise
            LOG.error("Registration of the submodels of AAS '{}' failed, no further retries", this.aasId, e);
            throw e;
        }
    }

    /** Waits until the registration succeeded. */
    boolean awaitRegistration(long timeout, TimeUnit unit) throws InterruptedException {
        return this.registered.await(timeout, unit);
    }

    @PreDestroy
    public void stop() {
        this.scheduler.shutdownNow();
    }

    void register() {
        var aasRegistryClient = this.aasRegistryClient();
        var shellDescriptorOptional = aasRegistryClient.findShellDescriptor(this.aasId);
        if (shellDescriptorOptional.isEmpty()) {
            throw new IllegalStateException("AAS with ID '" + this.aasId + "' not found in AAS registry. Self-description service requires existing AAS.");
        }

        LOG.info("AAS with ID '" + this.aasId + "' found in AAS registry, using endpoint '" + shellDescriptorOptional.get().getEndpoints().getFirst().getProtocolInformation().getHref() + "'");
        // the config of the registry client carries the auth interceptor to the AAS client
        var aasServiceClient = AasEndpoints.forDescriptor(shellDescriptorOptional.get(), aasRegistryClient.config());
        this.registerSubmodels();
        this.addSubmodelReferencesToResourceAAS(aasServiceClient);
    }

    // The AAS and submodel registries of the SLM stack (BaSyx 2.0.0-milestone) speak API V3.0
    private AasRegistryClient aasRegistryClient() {
        return this.aasRegistryClientFactory.clientBuilder().apiVersion(ApiVersion.V3_0).auth(this.auth).build();
    }

    private SubmodelRegistryClient submodelRegistryClient() {
        return this.submodelRegistryClientFactory.clientBuilder().apiVersion(ApiVersion.V3_0).auth(this.auth).build();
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
        var aasSubmodels = aasServiceClient.getAssetAdministrationShell().getSubmodels();
        var aasSubmodelIds = (aasSubmodels == null ? List.<Reference>of() : aasSubmodels).stream()
                .map(Reference::getKeys).flatMap(Collection::stream)
                .map(Key::getValue).collect(Collectors.toSet());
        var metaDataOfSubmodels = new HashSet<>(this.datasourceService.getMetaDataOfSubmodels());
        for (var submodelMetaData : metaDataOfSubmodels) {
            if (!aasSubmodelIds.contains(submodelMetaData.getId())) {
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
