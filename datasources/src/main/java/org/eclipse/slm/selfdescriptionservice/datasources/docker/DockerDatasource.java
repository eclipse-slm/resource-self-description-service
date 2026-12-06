package org.eclipse.slm.selfdescriptionservice.datasources.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceRegistry;
import org.eclipse.slm.selfdescriptionservice.datasources.base.AbstractDatasource;
import org.eclipse.slm.selfdescriptionservice.datasources.base.DataSourceValueDefinition;
import org.eclipse.slm.selfdescriptionservice.datasources.base.SubmodelMetaData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "datasources.docker.enabled", havingValue = "true", matchIfMissing = false)
public class DockerDatasource extends AbstractDatasource {

    private final static Logger LOG = LoggerFactory.getLogger(DockerDatasource.class);

    public static final String DATASOURCE_NAME = "Docker";


    private DockerClient dockerClient;

    public DockerDatasource(DatasourceRegistry datasourceRegistry,
                            @Value("${resource.id}") String resourceId,
                            @Value("${datasources.docker.provide-submodels:false}") boolean provideSubmodels,
                            @Value("${datasources.docker.value-by-semantic-id:false}") boolean valueBySemanticId,
                            @Value("${datasources.docker.docker-host}") String dockerHost) {
        super(datasourceRegistry, resourceId, DockerDatasource.DATASOURCE_NAME, provideSubmodels, valueBySemanticId);

        LOG.info("Using DOCKER_HOST '{}'", dockerHost);
        var dockerClientConfig = DefaultDockerClientConfig.createDefaultConfigBuilder()
                .withDockerHost(dockerHost)
                .build();
        var httpClient = new ApacheDockerHttpClient.Builder()
                .dockerHost(dockerClientConfig.getDockerHost())
                .sslConfig(dockerClientConfig.getSSLConfig())
                .build();
        this.dockerClient = DockerClientImpl.getInstance(dockerClientConfig, httpClient);
        try {
            dockerClient.pingCmd().exec();
            LOG.info("Connection to Docker Host successful");
        } catch (Exception e) {
            throw new IllegalStateException("Connection to Docker Host not possible. Fix configuration or disable data source using application property " +
                    "'datasources.docker.enabled'. Error was: {}" + e);
        }
    }

    /**
     * Returns the immutable list of supported DataSourceValues for this Docker datasource.
     */
    @Override
    public List<DataSourceValueDefinition<?>> getValueDefinitions() {
        return List.of(
            new DataSourceValueDefinition<>("docker.version", () -> {
                var version = dockerClient.versionCmd().exec();
                return version.getVersion();
            })
        );
    }

    //region AbstractDatasourceService
    @Override
    public List<Submodel> getSubmodels() {
        if (!provideSubmodels) {
            return List.of();
        }

        var dockerSubmodel = new DockerSubmodel(this.resourceId, this.dockerClient);
        return List.of(dockerSubmodel);
    }

    @Override
    public List<SubmodelMetaData> getMetaDataOfSubmodels() {
        if (!provideSubmodels) {
            return List.of();
        }

        var dockerSubmodelMetaData = DockerSubmodel.getMetaData(this.resourceId);
        return List.of(dockerSubmodelMetaData);
    }

    @Override
    public Optional<Submodel> getSubmodelById(String id) {
        if (!provideSubmodels || !DockerSubmodel.getMetaData(this.resourceId).getId().equals(id)) {
            return Optional.empty();
        }

        var dockerSubmodel = new DockerSubmodel(this.resourceId, this.dockerClient);
        return Optional.of(dockerSubmodel);
    }
    //endregion AbstractDatasourceService
}
