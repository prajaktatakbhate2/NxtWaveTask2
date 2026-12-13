package com.hardwareqa.assistant.service;

import com.hardwareqa.assistant.dto.ToolExecutionTrace;
import com.hardwareqa.assistant.model.ToolId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public class SafeCommandExecutor {

    private static final int MAX_RAW_CHARS = 3500;
    private static final Set<String> ALLOWED_READ_ROOTS = Set.of("/proc/", "/sys/");

    private final LinuxSnapshotProvider snapshotProvider;
    private final HardwareOutputParser parser;
    private final long timeoutSeconds;

    public SafeCommandExecutor(
            LinuxSnapshotProvider snapshotProvider,
            HardwareOutputParser parser,
            @Value("${hardware.command-timeout-seconds:5}") long timeoutSeconds) {
        this.snapshotProvider = snapshotProvider;
        this.parser = parser;
        this.timeoutSeconds = timeoutSeconds;
    }

    public boolean isLinuxHost() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return os.contains("linux");
    }

    public String resolveEffectiveMode(String requestedMode) {
        String mode = (requestedMode == null || requestedMode.isBlank()) ? "AUTO" : requestedMode.trim().toUpperCase();
        if ("AUTO".equals(mode)) {
            return isLinuxHost() ? "LIVE_LINUX" : "SNAPSHOT";
        }
        return mode;
    }

    public ToolExecutionTrace execute(ToolId toolId, String requestedMode) {
        String mode = resolveEffectiveMode(requestedMode);
        String cmdDisplay = String.join(" ", toolId.getCommandArgs());

        if ("SNAPSHOT".equals(mode) || "SNAPSHOT_NON_ROOT".equals(mode)) {
            boolean nonRoot = "SNAPSHOT_NON_ROOT".equals(mode);
            LinuxSnapshotProvider.SnapshotResult snap = snapshotProvider.getSnapshot(toolId, nonRoot);
            Map<String, Object> parsed = "OK".equals(snap.status())
                    ? parser.parse(toolId, snap.rawOutput())
                    : Map.of("error", snap.message());
            return new ToolExecutionTrace(
                    toolId.getToolName(),
                    cmdDisplay,
                    mode + (isLinuxHost() ? "" : " (Windows auto-fallback)"),
                    snap.status(),
                    snap.message(),
                    truncate(snap.rawOutput()),
                    parsed
            );
        }

        // LIVE_LINUX mode: strictly execute allow-listed read-only ProcessBuilder command
        if (!isLinuxHost()) {
            return new ToolExecutionTrace(
                    toolId.getToolName(),
                    cmdDisplay,
                    "LIVE_LINUX",
                    "UNSUPPORTED_OS",
                    "Live Linux execution requested on non-Linux OS (" + System.getProperty("os.name") + "). Switch Execution Mode to AUTO or SNAPSHOT.",
                    "",
                    Map.of("error", "Not running on Linux")
            );
        }

        return executeLiveLinuxTool(toolId, cmdDisplay);
    }

    private ToolExecutionTrace executeLiveLinuxTool(ToolId toolId, String cmdDisplay) {
        if (toolId == ToolId.INSPECT_SYSTEM_INFO) {
            return readAllowListedProcSys();
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(toolId.getCommandArgs());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null && sb.length() < MAX_RAW_CHARS * 2) {
                    sb.append(line).append('\n');
                }
            }
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new ToolExecutionTrace(toolId.getToolName(), cmdDisplay, "LIVE_LINUX",
                        "TIMEOUT", "Command exceeded " + timeoutSeconds + "s timeout", "", Map.of());
            }
            int exit = process.exitValue();
            String raw = sb.toString();
            String lower = raw.toLowerCase();

            if (exit != 0) {
                if (lower.contains("permission denied") || lower.contains("/dev/mem")) {
                    return new ToolExecutionTrace(toolId.getToolName(), cmdDisplay, "LIVE_LINUX",
                            "PERMISSION_DENIED",
                            "Command requires elevated (root/sudo) permissions: " + cmdDisplay,
                            truncate(raw),
                            Map.of("requiresRoot", true));
                }
                return fallbackToProcSysIfAvailable(toolId, cmdDisplay, "Command exited with code " + exit + ": " + truncate(raw));
            }

            if (toolId == ToolId.INSPECT_MEMORY_SLOTS && lower.contains("no smbios nor dmi entry point found")) {
                return new ToolExecutionTrace(toolId.getToolName(), cmdDisplay, "LIVE_LINUX",
                        "UNSUPPORTED_VM",
                        "Virtual machine / container does not expose physical SMBIOS/DMI memory slot tables.",
                        truncate(raw),
                        Map.of("virtualized", true));
            }

            Map<String, Object> parsed = parser.parse(toolId, raw);
            return new ToolExecutionTrace(toolId.getToolName(), cmdDisplay, "LIVE_LINUX",
                    "OK", "Executed allow-listed command", truncate(raw), parsed);
        } catch (Exception e) {
            return fallbackToProcSysIfAvailable(toolId, cmdDisplay, "Tool missing or failed (" + e.getMessage() + ")");
        }
    }

    private ToolExecutionTrace fallbackToProcSysIfAvailable(ToolId toolId, String cmdDisplay, String reason) {
        String fallbackPath = toolId.getProcSysFallback();
        if (fallbackPath != null && (fallbackPath.startsWith("/proc/") || fallbackPath.startsWith("/sys/"))) {
            try {
                Path path = Path.of(fallbackPath).normalize();
                if (Files.isRegularFile(path) && Files.isReadable(path)) {
                    String raw = Files.readString(path);
                    return new ToolExecutionTrace(toolId.getToolName(), fallbackPath, "LIVE_LINUX_FALLBACK",
                            "OK", "Primary CLI unavailable (" + reason + "); fell back to " + fallbackPath,
                            truncate(raw), parser.parse(toolId, raw));
                }
            } catch (Exception ignored) {}
        }
        return new ToolExecutionTrace(toolId.getToolName(), cmdDisplay, "LIVE_LINUX",
                "TOOL_MISSING", reason, "", Map.of("error", reason));
    }

    private ToolExecutionTrace readAllowListedProcSys() {
        StringBuilder raw = new StringBuilder();
        safeReadAllowListed("/sys/class/dmi/id/sys_vendor", "sys_vendor", raw);
        safeReadAllowListed("/sys/class/dmi/id/product_name", "product_name", raw);
        safeReadAllowListed("/proc/version", "kernel", raw);
        String rawStr = raw.toString();
        return new ToolExecutionTrace(
                ToolId.INSPECT_SYSTEM_INFO.getToolName(),
                "/sys/class/dmi/id/* & /proc/version",
                "LIVE_LINUX",
                "OK",
                "Read allow-listed /proc and /sys files",
                truncate(rawStr),
                parser.parse(ToolId.INSPECT_SYSTEM_INFO, rawStr)
        );
    }

    private void safeReadAllowListed(String filePath, String label, StringBuilder out) {
        boolean allowed = ALLOWED_READ_ROOTS.stream().anyMatch(filePath::startsWith);
        if (!allowed) {
            throw new SecurityException("Blocked read outside /proc or /sys: " + filePath);
        }
        try {
            Path p = Path.of(filePath).toRealPath();
            String norm = p.toString().replace('\\', '/');
            if (ALLOWED_READ_ROOTS.stream().noneMatch(norm::startsWith)) {
                throw new SecurityException("Symlink escape blocked: " + norm);
            }
            if (Files.isReadable(p)) {
                out.append(label).append(": ").append(Files.readString(p).trim()).append('\n');
            }
        } catch (Exception ignored) {}
    }

    public List<Map<String, String>> getAllowListCatalog() {
        return Arrays.stream(ToolId.values())
                .map(t -> Map.of(
                        "toolName", t.getToolName(),
                        "command", String.join(" ", t.getCommandArgs()),
                        "fallback", t.getProcSysFallback() != null ? t.getProcSysFallback() : "None (privileged)",
                        "description", t.getDescription()
                ))
                .toList();
    }

    private String truncate(String s) {
        if (s == null) return "";
        return s.length() > MAX_RAW_CHARS ? s.substring(0, MAX_RAW_CHARS) + "\n...[truncated]" : s;
    }
}
