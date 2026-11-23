package com.dockyard.server.module.monitor.service;

import com.dockyard.server.module.monitor.repository.DeployMetricRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.resp.MonitorMetricResp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Resource-monitor collection parsing tests: Linux/Windows dual-protocol sample parsing + a
 * real-collection smoke test for the platform host
 */
@ExtendWith(MockitoExtension.class)
class ResourceMonitorServiceTest {

    @Mock
    private DeployServerManager serverManager;

    @Mock
    private SshExecutor sshExecutor;

    @Mock
    private DeployMetricRepository metricRepository;

    @Mock
    private AlertRuleService alertRuleService;

    @InjectMocks
    private ResourceMonitorService service;

    private final LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0, 0);

    private DeployServer server() {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("test-server");
        server.setHost("127.0.0.1");
        return server;
    }

    /** Linux collection-command output sample (/proc format, two samples 1s apart: user+10000, idle+10000 -> 50%) */
    private List<String> linuxSample() {
        return List.of(
                "cpu  7352984 123 2550342 54808034 168953 0 95251 0 0 0",
                "@@CPU2@@",
                "cpu  7362984 123 2550342 54818034 168953 0 95251 0 0 0",
                "@@MEM@@",
                "MemTotal: 16777216 kB",
                "MemFree: 8388608 kB",
                "MemAvailable: 10485760 kB",
                "Buffers: 524288 kB",
                "Cached: 2097152 kB",
                "@@DISK@@",
                "/dev/sda1 105267195264 41234567890 61234567890 41% /",
                "@@LOAD@@",
                "0.52 0.48 0.45",
                "@@CORE@@",
                "8",
                "@@CPUINFO@@",
                "model name : Intel(R) Core(TM) i7-9700 CPU @ 3.00GHz",
                "cpu MHz : 3000.000",
                "@@OS@@",
                "Linux");
    }

    /** Windows collection-command output sample (synthesized cpu lines, LoadPercentage=7%) */
    private List<String> windowsSample(String os) {
        return List.of(
                "cpu 0 0 0 10000 0 0 0",
                "@@CPU2@@",
                "cpu 7 0 0 10093 0 0 0",
                "@@MEM@@",
                "MemTotal: 33554432 kB",
                "MemFree: 25165824 kB",
                "MemAvailable: 25165824 kB",
                "Buffers: 0 kB",
                "Cached: 0 kB",
                "@@DISK@@",
                "C: 512110190592 256055095296 256055095296 0 C:",
                "@@LOAD@@",
                "0.00 0.00 0.00",
                "@@CORE@@",
                "16",
                "@@CPUINFO@@",
                "model name : Intel(R) Core(TM) i9-9900K CPU @ 3.60GHz",
                "cpu MHz : 3600",
                "@@OS@@",
                os);
    }

    @Test
    void parseShouldHandleLinuxProtocol() {
        MonitorMetricResp resp = service.parse(server(), linuxSample(), now);

        assertTrue(resp.isSuccess());
        assertEquals("Linux", resp.getOs());
        // totalDelta=20000 (user+10000, idle+10000), idleDelta=10000 -> 50%
        assertEquals(50.0, resp.getCpuPercent());
        assertEquals(16777216L * 1024, resp.getMemTotal());
        assertEquals((16777216L - 10485760L) * 1024, resp.getMemUsed());
        assertEquals(37.5, resp.getMemPercent());
        assertEquals(105267195264L, resp.getDiskTotal());
        assertEquals(41234567890L, resp.getDiskUsed());
        assertEquals(0.52, resp.getLoadAvg());
        assertEquals(8, resp.getCpuCores());
        assertEquals("Intel(R) Core(TM) i7-9700 CPU @ 3.00GHz", resp.getCpuModel());
        assertEquals(3000.0, resp.getCpuMhz());
    }

    @Test
    void parseShouldHandleWindowsProtocol() {
        MonitorMetricResp resp = service.parse(server(), windowsSample("Windows"), now);

        assertTrue(resp.isSuccess());
        assertEquals("Windows", resp.getOs());
        // Synthesized-line protocol: total1=10000/idle1=10000, total2=10100/idle2=10100-load (load=7)
        // -> totalDelta=100, idleDelta=93, usage=(1-93/100)*100=7%
        assertEquals(7.0, resp.getCpuPercent());
        assertEquals(33554432L * 1024, resp.getMemTotal());
        assertEquals(25.0, resp.getMemPercent());
        assertEquals(512110190592L, resp.getDiskTotal());
        assertEquals(16, resp.getCpuCores());
        assertEquals("Intel(R) Core(TM) i9-9900K CPU @ 3.60GHz", resp.getCpuModel());
        assertEquals(3600.0, resp.getCpuMhz());
    }

    @Test
    void parseShouldHandleWindowsLowLoad() {
        // LoadPercentage=3%: user=3, idle=10100-3=10097 -> totalDelta=100, idleDelta=97, usage=3%
        List<String> lines = List.of(
                "cpu 0 0 0 10000 0 0 0",
                "@@CPU2@@",
                "cpu 3 0 0 10097 0 0 0",
                "@@MEM@@",
                "MemTotal: 33554432 kB",
                "@@DISK@@",
                "C: 512110190592 256055095296 256055095296 0 C:",
                "@@LOAD@@",
                "0.00 0.00 0.00",
                "@@CORE@@",
                "16",
                "@@CPUINFO@@",
                "model name : Intel(R) Core(TM) i9-9900K CPU @ 3.60GHz",
                "@@OS@@",
                "Windows");
        MonitorMetricResp resp = service.parse(server(), lines, now);

        assertTrue(resp.isSuccess());
        assertEquals("Windows", resp.getOs());
        assertEquals(3.0, resp.getCpuPercent());
    }

    @Test
    void parseShouldAcceptLocalWindowsOsName() {
        // The platform host's OS line is os.name (e.g. "Windows 11"), the prefix check should allow it
        MonitorMetricResp resp = service.parse(server(), windowsSample("Windows 11"), now);

        assertTrue(resp.isSuccess());
        assertEquals("Windows 11", resp.getOs());
    }

    @Test
    void parseShouldRejectUnsupportedOs() {
        MonitorMetricResp resp = service.parse(server(), windowsSample("Darwin"), now);

        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("not supported"));
    }

    @Test
    void realtimeLocalShouldCollectViaJavaApi() {
        // Platform-host branch: no SSH, collectLocal really runs on the test host (Windows)
        DeployServer local = server();
        when(serverManager.isLocal(1L)).thenReturn(true);
        when(serverManager.loadServer(1L)).thenReturn(local);

        MonitorMetricResp resp = service.realtime(1L);

        assertTrue(resp.isSuccess(), "local collection should succeed: " + resp.getMessage());
        assertNotNull(resp.getOs());
        assertTrue(resp.getOs().startsWith("Windows") || resp.getOs().startsWith("Linux"));
        assertNotNull(resp.getCpuPercent());
        assertNotNull(resp.getMemTotal());
        assertTrue(resp.getMemTotal() > 0);
        assertNotNull(resp.getDiskTotal());
        assertTrue(resp.getDiskTotal() > 0);
        assertNotNull(resp.getCpuCores());
        assertTrue(resp.getCpuCores() > 0);
    }
}
