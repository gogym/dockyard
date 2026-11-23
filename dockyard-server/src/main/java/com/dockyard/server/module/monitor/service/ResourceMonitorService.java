package com.dockyard.server.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.module.monitor.repository.DeployMetricRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployMetric;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.req.MonitorHistoryReq;
import com.dockyard.server.domain.dto.resp.MonitorMetricResp;
import com.sun.management.OperatingSystemMXBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Server resource monitoring service
 * <p>
 * Remote targets run collection commands over SSH (Linux: /proc/stat, free, df, /proc/loadavg;
 * Windows: PowerShell/CIM), the platform host collects directly via Java APIs without SSH
 * (works on both Windows/Linux hosts), parsing CPU/memory/disk/load metrics; realtime results are
 * also persisted as one history snapshot for curve data.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceMonitorService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int DEFAULT_HISTORY_LIMIT = 500;
    private static final int MAX_HISTORY_LIMIT = 5000;

    /** Output section markers */
    private static final String M_CPU2 = "@@CPU2@@";
    private static final String M_MEM = "@@MEM@@";
    private static final String M_DISK = "@@DISK@@";
    private static final String M_LOAD = "@@LOAD@@";
    private static final String M_CORE = "@@CORE@@";
    private static final String M_CPUINFO = "@@CPUINFO@@";
    private static final String M_OS = "@@OS@@";

    /**
     * Collection command: two /proc/stat samples compute CPU usage, plus memory/disk/load/core count/
     * CPU model & clock/system type
     */
    private static final String COLLECT_CMD =
            "grep '^cpu ' /proc/stat; echo '" + M_CPU2 + "'; sleep 1; grep '^cpu ' /proc/stat; "
                    + "echo '" + M_MEM + "'; grep -E '^(MemTotal|MemFree|MemAvailable|Buffers|Cached):' /proc/meminfo; "
                    + "echo '" + M_DISK + "'; df -P -B1 / | tail -1; "
                    + "echo '" + M_LOAD + "'; cat /proc/loadavg; "
                    + "echo '" + M_CORE + "'; nproc 2>/dev/null || grep -c '^processor' /proc/cpuinfo; "
                    + "echo '" + M_CPUINFO + "'; grep -m1 '^model name' /proc/cpuinfo; grep -m1 '^cpu MHz' /proc/cpuinfo; "
                    + "echo '" + M_OS + "'; uname -s";

    /**
     * Windows collection script (PowerShell/CIM): outputs the same marker protocol as the Linux
     * command, reusing the same parser.
     * CPU synthesizes the cpu line from two Win32_Processor.LoadPercentage samples (parseCpu percentage
     * semantics aligned: totalDelta=100, idleDelta=100-load, directly yielding load%); memory/disk
     * units align with meminfo (kB) and df -B1 (bytes) respectively
     */
    private static final String WINDOWS_COLLECT_SCRIPT =
            "$l1=(Get-CimInstance Win32_Processor|Measure-Object LoadPercentage -Average).Average;"
                    + "'cpu 0 0 0 10000 0 0 0';"
                    + "Start-Sleep -Seconds 1;"
                    + "$l2=(Get-CimInstance Win32_Processor|Measure-Object LoadPercentage -Average).Average;if(-not $l2){$l2=0};$l2=[int]$l2;"
                    + "'cpu '+$l2+' 0 0 '+(10100-$l2)+' 0 0 0';"
                    + "'" + M_MEM + "';"
                    + "$o=Get-CimInstance Win32_OperatingSystem;"
                    + "'MemTotal: '+$o.TotalVisibleMemorySize+' kB';"
                    + "'MemFree: '+$o.FreePhysicalMemory+' kB';"
                    + "'MemAvailable: '+$o.FreePhysicalMemory+' kB';"
                    + "'Buffers: 0 kB';'Cached: 0 kB';"
                    + "'" + M_DISK + "';"
                    + "$d=Get-CimInstance Win32_LogicalDisk|Where-Object {$_.DeviceID -eq $env:SystemDrive};"
                    + "''+$d.DeviceID+' '+$d.Size+' '+($d.Size-$d.FreeSpace)+' '+$d.FreeSpace+' 0 '+$d.DeviceID;"
                    + "'" + M_LOAD + "';'0.00 0.00 0.00';"
                    + "'" + M_CORE + "';[string](Get-CimInstance Win32_Processor|Measure-Object NumberOfLogicalProcessors -Sum).Sum;"
                    + "'" + M_CPUINFO + "';"
                    + "$p=Get-CimInstance Win32_Processor|Select-Object -First 1;"
                    + "'model name : '+$p.Name;'cpu MHz : '+$p.CurrentClockSpeed;"
                    + "'" + M_OS + "';'Windows'";

    /**
     * Windows collection command: the script is UTF-16LE base64 encoded and passed via -EncodedCommand,
     * bypassing quote and variable-expansion differences between the two OpenSSH-on-Windows default
     * shells (cmd/powershell) (requires OpenSSH Server on the target)
     */
    private static final String WINDOWS_COLLECT_CMD = "powershell -NoProfile -EncodedCommand "
            + Base64.getEncoder().encodeToString(WINDOWS_COLLECT_SCRIPT.getBytes(StandardCharsets.UTF_16LE));

    private final DeployServerManager serverManager;
    private final SshExecutor sshExecutor;
    private final DeployMetricRepository metricRepository;
    private final AlertRuleService alertRuleService;

    /**
     * Collects realtime resource metrics of a server and persists one history snapshot
     */
    public MonitorMetricResp realtime(Long serverId) {
        boolean local = serverManager.isLocal(serverId);
        DeployServer server = local ? serverManager.loadServer(serverId)
                : serverManager.loadWithCredential(serverId).server();
        LocalDateTime now = LocalDateTime.now();
        try {
            List<String> lines = new ArrayList<>();
            if (local) {
                // Target is the platform host: no SSH, collected directly via Java APIs (works on both
                // Windows/Linux hosts)
                collectLocal(lines);
            } else {
                collectRemote(server, serverManager.loadWithCredential(serverId).plainCredential(), lines);
            }
            MonitorMetricResp resp = parse(server, lines, now);
            if (resp.isSuccess()) {
                saveMetric(resp, now);
            }
            return resp;
        } catch (Exception e) {
            log.warn("Resource collection failed: server={} host={}", server.getName(), server.getHost(), e);
            return fail(server, now, "Collection failed: " + e.getMessage());
        }
    }

    /**
     * Collects and persists (reused by scheduled jobs; failures only log)
     */
    public void collectAndSave(DeployServer server) {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<String> lines = new ArrayList<>();
            if (serverManager.isLocal(server.getId())) {
                // Platform host: no SSH, collected directly via Java APIs
                collectLocal(lines);
            } else {
                DeployServerManager.ServerWithCredential swc = serverManager.loadWithCredential(server.getId());
                collectRemote(server, swc.plainCredential(), lines);
            }
            MonitorMetricResp resp = parse(server, lines, now);
            if (resp.isSuccess()) {
                saveMetric(resp, now);
            } else {
                log.debug("Resource collection skipped: server={} reason={}", server.getName(), resp.getMessage());
            }
        } catch (Exception e) {
            log.warn("Scheduled resource collection failed: server={} host={}", server.getName(), server.getHost());
        }
    }

    /**
     * History metrics (collected-time ascending)
     */
    public List<MonitorMetricResp> history(MonitorHistoryReq req) {
        LambdaQueryWrapper<DeployMetric> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployMetric::getServerId, req.getServerId());
        if (req.getBeginTime() != null) {
            wrapper.ge(DeployMetric::getCollectedAt, toTime(req.getBeginTime()));
        }
        if (req.getEndTime() != null) {
            wrapper.le(DeployMetric::getCollectedAt, toTime(req.getEndTime()));
        }
        wrapper.orderByDesc(DeployMetric::getCollectedAt);
        int limit = req.getLimit() == null ? DEFAULT_HISTORY_LIMIT
                : Math.min(Math.max(req.getLimit(), 1), MAX_HISTORY_LIMIT);
        Page<DeployMetric> page = new Page<>(1, limit);
        page.setSearchCount(false);
        List<DeployMetric> records = metricRepository.selectPage(page, wrapper).getRecords();
        // Ascending order so the front end draws the timeline easily
        List<MonitorMetricResp> list = new ArrayList<>(records.size());
        for (int i = records.size() - 1; i >= 0; i--) {
            list.add(toResp(records.get(i)));
        }
        return list;
    }

    /**
     * Purges history metrics before the given time (called by the retention policy)
     */
    public int purgeBefore(LocalDateTime time) {
        LambdaQueryWrapper<DeployMetric> wrapper = new LambdaQueryWrapper<>();
        wrapper.lt(DeployMetric::getCollectedAt, time);
        return metricRepository.delete(wrapper);
    }

    // ---------------- Collection ----------------

    /**
     * Platform-host collection: Java APIs read directly (no shell, works on both Windows/Linux
     * hosts), constructing the same marker protocol lines as the SSH collection command, reusing
     * the same parser
     */
    private void collectLocal(List<String> lines) {
        OperatingSystemMXBean osBean = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        // CPU: getCpuLoad is system-wide usage (0~1) and the first call may return negative (sampling
        // window not ready); synthesize two sample lines so parseCpu yields load% directly
        // (totalDelta=100, idleDelta=100-load)
        double load = osBean.getCpuLoad();
        if (load < 0 || Double.isNaN(load)) {
            try {
                Thread.sleep(200);
                load = osBean.getCpuLoad();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        long loadPct = load < 0 || Double.isNaN(load) ? 0 : Math.round(load * 100);
        lines.add("cpu 0 0 0 10000 0 0 0");
        lines.add(M_CPU2);
        lines.add("cpu " + loadPct + " 0 0 " + (10100 - loadPct) + " 0 0 0");
        // Memory (KB, aligned with /proc/meminfo)
        long totalMemKb = osBean.getTotalMemorySize() / 1024;
        long freeMemKb = osBean.getFreeMemorySize() / 1024;
        lines.add(M_MEM);
        lines.add("MemTotal: " + totalMemKb + " kB");
        lines.add("MemFree: " + freeMemKb + " kB");
        lines.add("MemAvailable: " + freeMemKb + " kB");
        lines.add("Buffers: 0 kB");
        lines.add("Cached: 0 kB");
        // Disk: partition hosting the platform working dir (bytes, aligned with df -B1)
        File workDir = new File("").getAbsoluteFile();
        long diskTotal = workDir.getTotalSpace();
        long diskFree = workDir.getFreeSpace();
        lines.add(M_DISK);
        lines.add(workDir.getPath() + " " + diskTotal + " " + (diskTotal - diskFree) + " " + diskFree + " 0 " + workDir.getPath());
        // Load (no loadavg on Windows; 0 when getSystemLoadAverage returns negative)
        double sysLoad = osBean.getSystemLoadAverage();
        lines.add(M_LOAD);
        lines.add((sysLoad < 0 ? 0.0 : sysLoad) + " 0.00 0.00");
        // Core count
        lines.add(M_CORE);
        lines.add(String.valueOf(Runtime.getRuntime().availableProcessors()));
        // CPU model and clock (queried once and cached; failure leaves them empty without affecting metrics)
        lines.add(M_CPUINFO);
        String[] cpuInfo = localCpuInfo();
        if (!cpuInfo[0].isBlank()) {
            lines.add("model name : " + cpuInfo[0]);
        }
        if (!cpuInfo[1].isBlank()) {
            lines.add("cpu MHz : " + cpuInfo[1]);
        }
        lines.add(M_OS);
        lines.add(System.getProperty("os.name", "Unknown"));
    }

    /**
     * Remote collection: run the Linux command first; when the @@OS@@ section does not start with Linux
     * (Linux commands unavailable on Windows targets), re-collect with the Windows PowerShell command
     * (zero extra overhead on Linux targets)
     */
    private void collectRemote(DeployServer server, String plainCredential, List<String> lines) throws Exception {
        sshExecutor.executeOnce(server, plainCredential, COLLECT_CMD, lines::add);
        String os = section(lines, M_OS).stream().findFirst().orElse("").trim();
        if (os.startsWith("Linux")) {
            return;
        }
        lines.clear();
        sshExecutor.executeOnce(server, plainCredential, WINDOWS_COLLECT_CMD, lines::add);
    }

    /** Local CPU model/clock cache (empty strings cached on query failure to avoid repeated attempts) */
    private static volatile String[] cachedLocalCpuInfo = null;

    /**
     * Local CPU model and clock (for hover details): Linux reads /proc/cpuinfo directly;
     * Windows invokes PowerShell with a ProcessBuilder argument array (no shell, no escaping issues);
     * queried once and cached
     */
    private String[] localCpuInfo() {
        String[] cached = cachedLocalCpuInfo;
        if (cached != null) {
            return cached;
        }
        String[] info = {"", ""};
        try {
            if (LocalShell.isWindows()) {
                // PowerShell outputs "model|clock" on one line; Chinese Windows consoles write GBK
                Process p = new ProcessBuilder("powershell", "-NoProfile", "-Command",
                        "(Get-CimInstance Win32_Processor|Select-Object -First 1|"
                                + "ForEach-Object {$_.Name.Trim()+'|'+$_.CurrentClockSpeed})").start();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), "GBK"))) {
                    String line = reader.readLine();
                    if (line != null && line.contains("|")) {
                        String[] parts = line.split("\\|", -1);
                        info[0] = parts[0].trim();
                        info[1] = parts.length > 1 ? parts[1].trim() : "";
                    }
                }
                p.waitFor();
            } else {
                for (String line : Files.readAllLines(Path.of("/proc/cpuinfo"))) {
                    if (line.startsWith("model name") && info[0].isEmpty()) {
                        info[0] = line.substring(line.indexOf(':') + 1).trim();
                    } else if (line.startsWith("cpu MHz") && info[1].isEmpty()) {
                        info[1] = line.substring(line.indexOf(':') + 1).trim();
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Local CPU model query failed (metric collection unaffected): {}", e.getMessage());
        }
        cachedLocalCpuInfo = info;
        return info;
    }

    // ---------------- Parsing ----------------

    MonitorMetricResp parse(DeployServer server, List<String> lines, LocalDateTime now) {
        String os = section(lines, M_OS).stream().findFirst().orElse("").trim();
        if (!os.startsWith("Linux") && !os.startsWith("Windows")) {
            String reason = os.isEmpty()
                    ? "Cannot identify the target OS (the collection command returned nothing)"
                    : "Resource collection not supported for this system type (only Linux/Windows, current: " + os + ")";
            MonitorMetricResp resp = fail(server, now, reason);
            resp.setOs(os);
            return resp;
        }

        MonitorMetricResp.MonitorMetricRespBuilder b = MonitorMetricResp.builder()
                .serverId(server.getId())
                .serverName(server.getName())
                .success(true)
                .os(os)
                .collectedAt(now.format(FORMATTER));

        // CPU: two /proc/stat samples (Windows/local collection synthesizes semantically identical lines)
        List<String> cpu1 = linesBefore(lines, M_CPU2);
        List<String> cpu2 = section(lines, M_CPU2, M_MEM);
        Double cpu = parseCpu(firstCpuLine(cpu1), firstCpuLine(cpu2));
        b.cpuPercent(cpu);

        // Memory: read /proc/meminfo (kB) to avoid depending on the free command; available memory
        // prefers MemAvailable, falling back to MemFree + Buffers + Cached when missing,
        // used = total - available
        Long memTotalKb = null;
        Long memFreeKb = null;
        Long memAvailKb = null;
        Long buffersKb = null;
        Long cachedKb = null;
        for (String memLine : section(lines, M_MEM, M_DISK)) {
            int colon = memLine.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = memLine.substring(0, colon).trim();
            String[] valParts = memLine.substring(colon + 1).trim().split("\\s+");
            Long val = valParts.length >= 1 ? parseLong(valParts[0]) : null;
            if (val == null) {
                continue;
            }
            switch (key) {
                case "MemTotal" -> memTotalKb = val;
                case "MemFree" -> memFreeKb = val;
                case "MemAvailable" -> memAvailKb = val;
                case "Buffers" -> buffersKb = val;
                case "Cached" -> cachedKb = val;
                default -> {
                }
            }
        }
        if (memTotalKb != null && memTotalKb > 0) {
            if (memAvailKb == null && memFreeKb != null) {
                memAvailKb = memFreeKb + (buffersKb == null ? 0 : buffersKb) + (cachedKb == null ? 0 : cachedKb);
            }
            long totalBytes = memTotalKb * 1024;
            long usedBytes = memAvailKb == null ? 0 : Math.max(0, totalBytes - memAvailKb * 1024);
            b.memTotal(totalBytes).memUsed(usedBytes).memPercent(round(usedBytes * 100.0 / totalBytes));
        }

        // Disk (root partition)
        String diskLine = section(lines, M_DISK, M_LOAD).stream().findFirst().orElse("");
        String[] disk = diskLine.trim().split("\\s+");
        if (disk.length >= 5) {
            Long total = parseLong(disk[1]);
            Long used = parseLong(disk[2]);
            if (total != null && used != null && total > 0) {
                b.diskTotal(total).diskUsed(used).diskPercent(round(used * 100.0 / total));
            }
        }

        // Load
        String loadLine = section(lines, M_LOAD, M_CORE).stream().findFirst().orElse("");
        String[] load = loadLine.trim().split("\\s+");
        if (load.length >= 1) {
            b.loadAvg(parseDouble(load[0]));
        }

        // CPU cores (for load-saturation conversion)
        String coreLine = section(lines, M_CORE, M_CPUINFO).stream().findFirst().orElse("");
        Long cores = parseLong(coreLine);
        if (cores != null && cores > 0) {
            b.cpuCores(cores.intValue());
        }

        // CPU model and current clock (for hover details)
        for (String infoLine : section(lines, M_CPUINFO, M_OS)) {
            int colon = infoLine.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = infoLine.substring(0, colon).trim();
            String val = infoLine.substring(colon + 1).trim();
            if ("model name".equalsIgnoreCase(key)) {
                if (!val.isEmpty()) {
                    b.cpuModel(val.length() > 255 ? val.substring(0, 255) : val);
                }
            } else if ("cpu MHz".equalsIgnoreCase(key)) {
                Double mhz = parseDouble(val);
                if (mhz != null && mhz > 0) {
                    b.cpuMhz(round(mhz));
                }
            }
        }

        MonitorMetricResp resp = b.build();
        if (resp.getCpuPercent() == null && resp.getMemTotal() == null && resp.getDiskTotal() == null) {
            return fail(server, now, "Collected output cannot be parsed");
        }
        return resp;
    }

    private Double parseCpu(String line1, String line2) {
        long[] a = cpuFields(line1);
        long[] b = cpuFields(line2);
        if (a == null || b == null) {
            return null;
        }
        long totalDelta = b[0] - a[0];
        long idleDelta = b[1] - a[1];
        if (totalDelta <= 0) {
            return null;
        }
        double usage = (1 - (double) idleDelta / totalDelta) * 100;
        return round(Math.max(0, Math.min(100, usage)));
    }

    /**
     * Parses a /proc/stat cpu line: returns [total, idle] (idle includes iowait)
     */
    private long[] cpuFields(String line) {
        if (line == null) {
            return null;
        }
        String[] parts = line.trim().split("\\s+");
        // parts[0] == "cpu"
        long total = 0;
        long idle = 0;
        for (int i = 1; i < parts.length; i++) {
            Long v = parseLong(parts[i]);
            if (v == null) {
                break;
            }
            total += v;
            // The 4th/5th value columns (index 4=idle, 5=iowait) count as idle
            if (i == 4 || i == 5) {
                idle += v;
            }
        }
        return total == 0 ? null : new long[]{total, idle};
    }

    private String firstCpuLine(List<String> lines) {
        return lines.stream().filter(l -> l != null && l.startsWith("cpu ")).findFirst().orElse(null);
    }

    // ---------------- Persist / convert ----------------

    private void saveMetric(MonitorMetricResp resp, LocalDateTime now) {
        DeployMetric metric = new DeployMetric();
        metric.setServerId(resp.getServerId());
        metric.setCpuPercent(resp.getCpuPercent());
        metric.setMemTotal(resp.getMemTotal());
        metric.setMemUsed(resp.getMemUsed());
        metric.setMemPercent(resp.getMemPercent());
        metric.setDiskTotal(resp.getDiskTotal());
        metric.setDiskUsed(resp.getDiskUsed());
        metric.setDiskPercent(resp.getDiskPercent());
        metric.setLoadAvg(resp.getLoadAvg());
        metric.setCpuCores(resp.getCpuCores());
        metric.setCpuModel(resp.getCpuModel());
        metric.setCpuMhz(resp.getCpuMhz());
        metric.setOs(resp.getOs());
        metric.setCollectedAt(now);
        metric.setCreatedAt(now);
        metricRepository.insert(metric);
        // After a sample is persisted, evaluate threshold alerts (exceptions swallowed internally,
        // collection chain unaffected)
        alertRuleService.evaluate(metric);
    }

    private MonitorMetricResp toResp(DeployMetric m) {
        return MonitorMetricResp.builder()
                .serverId(m.getServerId())
                .success(true)
                .os(m.getOs())
                .cpuPercent(m.getCpuPercent())
                .memTotal(m.getMemTotal())
                .memUsed(m.getMemUsed())
                .memPercent(m.getMemPercent())
                .diskTotal(m.getDiskTotal())
                .diskUsed(m.getDiskUsed())
                .diskPercent(m.getDiskPercent())
                .loadAvg(m.getLoadAvg())
                .cpuCores(m.getCpuCores())
                .cpuModel(m.getCpuModel())
                .cpuMhz(m.getCpuMhz())
                .collectedAt(m.getCollectedAt() == null ? null : m.getCollectedAt().format(FORMATTER))
                .build();
    }

    private MonitorMetricResp fail(DeployServer server, LocalDateTime now, String message) {
        return MonitorMetricResp.builder()
                .serverId(server.getId())
                .serverName(server.getName())
                .success(false)
                .message(message)
                .collectedAt(now.format(FORMATTER))
                .build();
    }

    // ---------------- Helpers ----------------

    /** All lines after a marker to the end of the list */
    private List<String> section(List<String> lines, String startMarker) {
        int idx = lines.indexOf(startMarker);
        if (idx < 0) {
            return List.of();
        }
        return lines.subList(idx + 1, lines.size());
    }

    /** Lines between the start and end markers */
    private List<String> section(List<String> lines, String startMarker, String endMarker) {
        int start = lines.indexOf(startMarker);
        int end = lines.indexOf(endMarker);
        if (start < 0) {
            return List.of();
        }
        int to = end > start ? end : lines.size();
        return lines.subList(start + 1, to);
    }

    /** All lines before a marker */
    private List<String> linesBefore(List<String> lines, String marker) {
        int idx = lines.indexOf(marker);
        return idx < 0 ? lines : lines.subList(0, idx);
    }

    private LocalDateTime toTime(Long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    private Long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Double parseDouble(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
