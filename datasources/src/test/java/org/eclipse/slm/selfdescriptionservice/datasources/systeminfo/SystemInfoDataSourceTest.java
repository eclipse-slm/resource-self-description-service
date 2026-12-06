package org.eclipse.slm.selfdescriptionservice.datasources.systeminfo;

import org.eclipse.slm.selfdescriptionservice.datasources.DatasourceRegistry;
import org.eclipse.slm.selfdescriptionservice.datasources.systeminfo.cpu.CpuInfoProvider;
import org.eclipse.slm.selfdescriptionservice.datasources.systeminfo.memory.MemoryInfoProvider;
import org.eclipse.slm.selfdescriptionservice.datasources.systeminfo.os.OsInfoProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class SystemInfoDataSourceTest {

    private final CpuInfoProvider cpu = mock(CpuInfoProvider.class);
    private final MemoryInfoProvider memory = mock(MemoryInfoProvider.class);
    private final OsInfoProvider os = mock(OsInfoProvider.class);
    private final SystemInfoDataSource datasource =
            new SystemInfoDataSource(new DatasourceRegistry(), "resource-1", true, false, cpu, memory, os);

    @Test
    void providesNoSubmodelForAnotherId() {
        assertTrue(datasource.getSubmodelById("DockerInfo-resource-1").isEmpty());
        assertTrue(datasource.getSubmodelById("SystemInfo-resource-2").isEmpty());
        verifyNoInteractions(cpu, memory, os);
    }
}
