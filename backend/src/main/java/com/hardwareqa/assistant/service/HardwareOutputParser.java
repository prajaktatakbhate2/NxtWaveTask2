package com.hardwareqa.assistant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardwareqa.assistant.model.ToolId;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class HardwareOutputParser {

    private final ObjectMapper objectMapper;

    public HardwareOutputParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> parse(ToolId toolId, String rawOutput) {
        if (rawOutput == null || rawOutput.isBlank()) {
            return Map.of();
        }
        return switch (toolId) {
            case INSPECT_CPU -> parseCpu(rawOutput);
            case INSPECT_MEMORY -> parseMemory(rawOutput);
            case INSPECT_MEMORY_SLOTS -> parseMemorySlots(rawOutput);
            case INSPECT_STORAGE -> parseStorage(rawOutput);
            case INSPECT_PCI_GPU -> parsePci(rawOutput);
            case INSPECT_SYSTEM_INFO -> parseSystemInfo(rawOutput);
        };
    }

    private Map<String, Object> parseCpu(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        // Handle both lscpu key:value and /proc/cpuinfo
        for (String line : raw.lines().toList()) {
            int idx = line.indexOf(':');
            if (idx <= 0) continue;
            String k = line.substring(0, idx).trim();
            String v = line.substring(idx + 1).trim();
            switch (k) {
                case "Architecture" -> out.put("architecture", v);
                case "Model name", "model name" -> out.putIfAbsent("modelName", v);
                case "Vendor ID", "vendor_id" -> out.putIfAbsent("vendor", v);
                case "CPU(s)" -> out.put("logicalThreads", parseIntSafe(v));
                case "Core(s) per socket" -> out.put("coresPerSocket", parseIntSafe(v));
                case "Socket(s)" -> out.put("sockets", parseIntSafe(v));
                case "CPU max MHz" -> out.put("maxMhz", parseDoubleSafe(v));
                case "Virtualization" -> out.put("virtualization", v);
                default -> {}
            }
        }
        if (out.containsKey("coresPerSocket") && out.containsKey("sockets")) {
            int c = (int) out.get("coresPerSocket");
            int s = (int) out.get("sockets");
            out.put("physicalCores", c * s);
        }
        return out;
    }

    private Map<String, Object> parseMemory(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String line : raw.lines().toList()) {
            String trimmed = line.trim();
            if (trimmed.startsWith("Mem:")) {
                String[] parts = trimmed.split("\\s+");
                if (parts.length >= 4) {
                    long totalBytes = parseLongSafe(parts[1]);
                    long usedBytes = parseLongSafe(parts[2]);
                    long availBytes = parts.length >= 7 ? parseLongSafe(parts[6]) : parseLongSafe(parts[3]);
                    out.put("totalGb", round2(totalBytes / (1024.0 * 1024 * 1024)));
                    out.put("usedGb", round2(usedBytes / (1024.0 * 1024 * 1024)));
                    out.put("availableGb", round2(availBytes / (1024.0 * 1024 * 1024)));
                }
            } else if (trimmed.startsWith("Swap:")) {
                String[] parts = trimmed.split("\\s+");
                if (parts.length >= 2) {
                    long swapBytes = parseLongSafe(parts[1]);
                    out.put("swapTotalGb", round2(swapBytes / (1024.0 * 1024 * 1024)));
                }
            } else if (trimmed.startsWith("MemTotal:")) {
                long kb = extractFirstLong(trimmed);
                out.putIfAbsent("totalGb", round2(kb / (1024.0 * 1024)));
            } else if (trimmed.startsWith("MemAvailable:")) {
                long kb = extractFirstLong(trimmed);
                out.putIfAbsent("availableGb", round2(kb / (1024.0 * 1024)));
            }
        }
        return out;
    }

    private Map<String, Object> parseMemorySlots(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        Matcher maxCapMatcher = Pattern.compile("Maximum Capacity:\\s*(\\d+)\\s*(GB|MB|TB)", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (maxCapMatcher.find()) {
            double val = Double.parseDouble(maxCapMatcher.group(1));
            String unit = maxCapMatcher.group(2).toUpperCase();
            double maxGb = switch (unit) {
                case "TB" -> val * 1024.0;
                case "MB" -> val / 1024.0;
                default -> val;
            };
            out.put("maxBoardCapacityGb", maxGb);
        }

        Matcher numDevMatcher = Pattern.compile("Number Of Devices:\\s*(\\d+)").matcher(raw);
        if (numDevMatcher.find()) {
            out.put("totalSlots", Integer.parseInt(numDevMatcher.group(1)));
        }

        List<Map<String, Object>> slots = new ArrayList<>();
        String[] blocks = raw.split("Memory Device");
        int usedSlots = 0;
        double installedGb = 0.0;

        for (int i = 1; i < blocks.length; i++) {
            String block = blocks[i];
            Map<String, Object> slot = new LinkedHashMap<>();
            String sizeStr = extractDmiField(block, "Size");
            String locator = extractDmiField(block, "Locator");
            String type = extractDmiField(block, "Type");
            String speed = extractDmiField(block, "Speed");
            String formFactor = extractDmiField(block, "Form Factor");
            String manufacturer = extractDmiField(block, "Manufacturer");

            slot.put("locator", locator);
            slot.put("formFactor", formFactor);
            boolean populated = sizeStr != null && !sizeStr.equalsIgnoreCase("No Module Installed") && !sizeStr.isBlank();
            slot.put("populated", populated);
            slot.put("size", sizeStr != null ? sizeStr : "Unknown");
            if (populated) {
                usedSlots++;
                double gb = parseSizeToGb(sizeStr);
                installedGb += gb;
                slot.put("sizeGb", gb);
                slot.put("type", type);
                slot.put("speed", speed);
                if (manufacturer != null) slot.put("manufacturer", manufacturer);
            }
            slots.add(slot);
        }

        int totalSlots = out.containsKey("totalSlots") ? (int) out.get("totalSlots") : slots.size();
        out.put("totalSlots", totalSlots);
        out.put("usedSlots", usedSlots);
        out.put("freeSlots", Math.max(0, totalSlots - usedSlots));
        out.put("installedGb", installedGb);
        out.put("slots", slots);

        if (out.containsKey("maxBoardCapacityGb") && totalSlots > 0) {
            double maxBoard = (double) out.get("maxBoardCapacityGb");
            double maxPerSlot = maxBoard / totalSlots;
            double remainingHeadroom = Math.max(0.0, maxBoard - installedGb);
            out.put("maxPerSlotGb", maxPerSlot);
            out.put("maxAdditionalTotalGb", remainingHeadroom);
            if (totalSlots - usedSlots > 0) {
                out.put("recommendedMaxSingleStickGb", Math.min(maxPerSlot, remainingHeadroom));
            } else {
                out.put("recommendedMaxSingleStickGb", 0.0);
            }
        }
        return out;
    }

    private Map<String, Object> parseStorage(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> disks = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode devs = root.path("blockdevices");
            if (devs.isArray()) {
                for (JsonNode d : devs) {
                    if (!"disk".equalsIgnoreCase(d.path("type").asText())) continue;
                    Map<String, Object> disk = new LinkedHashMap<>();
                    String name = d.path("name").asText("");
                    String tran = d.path("tran").asText("");
                    JsonNode rotaNode = d.path("rota");
                    boolean rota = rotaNode.asBoolean(false)
                            || "1".equals(rotaNode.asText())
                            || rotaNode.asInt(0) == 1;
                    boolean isNvme = "nvme".equalsIgnoreCase(tran) || name.startsWith("nvme");

                    disk.put("name", name);
                    disk.put("model", d.path("model").asText("Unknown").trim());
                    disk.put("size", d.path("size").asText("Unknown"));
                    disk.put("transport", tran.isBlank() ? (isNvme ? "nvme" : "unknown") : tran);
                    disk.put("isNvme", isNvme);
                    disk.put("mediaType", rota ? "HDD" : "SSD");

                    List<String> mounts = new ArrayList<>();
                    for (JsonNode ch : d.path("children")) {
                        String mp = ch.path("mountpoint").asText("");
                        if (!mp.isBlank() && !"null".equals(mp)) {
                            mounts.add(mp + " (" + ch.path("size").asText("") + ")");
                        }
                    }
                    disk.put("mountpoints", mounts);
                    disks.add(disk);
                }
            }
        } catch (Exception e) {
            out.put("parseWarning", "Could not parse lsblk JSON: " + e.getMessage());
        }
        out.put("disks", disks);
        out.put("hasNvme", disks.stream().anyMatch(d -> Boolean.TRUE.equals(d.get("isNvme"))));
        return out;
    }

    private Map<String, Object> parsePci(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> gpus = new ArrayList<>();
        List<String> storageControllers = new ArrayList<>();
        List<String> networkAdapters = new ArrayList<>();

        for (String line : raw.lines().toList()) {
            String lower = line.toLowerCase();
            if (lower.contains("vga") || lower.contains("3d controller") || lower.contains("display controller")) {
                gpus.add(line.trim());
            } else if (lower.contains("nvme") || lower.contains("non-volatile memory") || lower.contains("sata")) {
                storageControllers.add(line.trim());
            } else if (lower.contains("network") || lower.contains("ethernet") || lower.contains("wifi")) {
                networkAdapters.add(line.trim());
            }
        }
        out.put("gpus", gpus);
        out.put("storageControllers", storageControllers);
        out.put("networkAdapters", networkAdapters);
        return out;
    }

    private Map<String, Object> parseSystemInfo(String raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String line : raw.lines().toList()) {
            int idx = line.indexOf(':');
            if (idx > 0) {
                out.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        }
        return out;
    }

    private String extractDmiField(String block, String field) {
        Matcher m = Pattern.compile("(?m)^\\s*" + Pattern.quote(field) + ":\\s*(.+)$").matcher(block);
        return m.find() ? m.group(1).trim() : null;
    }

    private double parseSizeToGb(String sizeStr) {
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(GB|MB|TB)", Pattern.CASE_INSENSITIVE).matcher(sizeStr);
        if (!m.find()) return 0.0;
        double val = Double.parseDouble(m.group(1));
        return switch (m.group(2).toUpperCase()) {
            case "TB" -> val * 1024.0;
            case "MB" -> round2(val / 1024.0);
            default -> val;
        };
    }

    private int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private long parseLongSafe(String s) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0L; }
    }

    private double parseDoubleSafe(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return 0.0; }
    }

    private long extractFirstLong(String s) {
        Matcher m = Pattern.compile("(\\d+)").matcher(s);
        return m.find() ? Long.parseLong(m.group(1)) : 0L;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
