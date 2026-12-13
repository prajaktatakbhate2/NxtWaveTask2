package com.hardwareqa.assistant.model;

import java.util.List;

/**
 * Strictly allow-listed, read-only system inspection tools.
 * No arbitrary shell or user-supplied commands can ever be executed.
 */
public enum ToolId {
    INSPECT_CPU(
            "inspect_cpu",
            "Inspects CPU model, architecture, physical cores, logical threads, and clock speeds.",
            List.of("lscpu"),
            "/proc/cpuinfo"
    ),
    INSPECT_MEMORY(
            "inspect_memory",
            "Inspects installed RAM, used/available memory, and swap using free / /proc/meminfo.",
            List.of("free", "-b"),
            "/proc/meminfo"
    ),
    INSPECT_MEMORY_SLOTS(
            "inspect_memory_slots",
            "Inspects physical DIMM slots, used vs free slots, DDR type, speed, and max motherboard RAM capacity via dmidecode (requires root on Linux).",
            List.of("dmidecode", "-t", "memory"),
            null
    ),
    INSPECT_STORAGE(
            "inspect_storage",
            "Inspects disks, NVMe vs SATA transport, SSD vs HDD rotational flags, models, sizes, and mountpoints.",
            List.of("lsblk", "-J", "-o", "NAME,MODEL,TRAN,SIZE,TYPE,MOUNTPOINT,ROTA"),
            "/sys/block"
    ),
    INSPECT_PCI_GPU(
            "inspect_pci_gpu",
            "Inspects GPU / VGA / 3D controllers, NVMe controllers, and Wi-Fi / network adapters via lspci.",
            List.of("lspci", "-nn"),
            null
    ),
    INSPECT_SYSTEM_INFO(
            "inspect_system_info",
            "Reads allow-listed /proc and /sys files for laptop vendor, product name, Linux kernel version, and CPU temperature.",
            List.of("uname", "-srm"),
            "/sys/class/dmi/id"
    );

    private final String toolName;
    private final String description;
    private final List<String> commandArgs;
    private final String procSysFallback;

    ToolId(String toolName, String description, List<String> commandArgs, String procSysFallback) {
        this.toolName = toolName;
        this.description = description;
        this.commandArgs = commandArgs;
        this.procSysFallback = procSysFallback;
    }

    public String getToolName() { return toolName; }
    public String getDescription() { return description; }
    public List<String> getCommandArgs() { return commandArgs; }
    public String getProcSysFallback() { return procSysFallback; }

    public static ToolId fromToolName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("Tool name cannot be null");
        }
        for (ToolId id : values()) {
            if (id.toolName.equalsIgnoreCase(name.trim())) {
                return id;
            }
        }
        throw new SecurityException("Blocked non-allow-listed tool request: " + name);
    }
}
