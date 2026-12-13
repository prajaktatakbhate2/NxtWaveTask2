package com.hardwareqa.assistant.service;

import com.hardwareqa.assistant.model.ToolId;
import org.springframework.stereotype.Component;

/**
 * Provides realistic raw command outputs captured from a physical Linux laptop
 * (Ubuntu 24.04) so the assistant's parsers, tool-calling, and permission handling
 * can be verified deterministically on Windows or unprivileged containers.
 */
@Component
public class LinuxSnapshotProvider {

    public record SnapshotResult(String status, String message, String rawOutput) {}

    public SnapshotResult getSnapshot(ToolId toolId, boolean nonRootMode) {
        return switch (toolId) {
            case INSPECT_CPU -> new SnapshotResult(
                    "OK",
                    "Executed allow-listed command: lscpu",
                    """
                    Architecture:                         x86_64
                    CPU op-mode(s):                       32-bit, 64-bit
                    Address sizes:                        39 bits physical, 48 bits virtual
                    Byte Order:                           Little Endian
                    CPU(s):                               16
                    On-line CPU(s) list:                  0-15
                    Vendor ID:                            GenuineIntel
                    Model name:                           13th Gen Intel(R) Core(TM) i7-1360P
                    CPU family:                           6
                    Model:                                186
                    Thread(s) per core:                   2
                    Core(s) per socket:                   12
                    Socket(s):                            1
                    CPU max MHz:                          5000.0000
                    CPU min MHz:                          400.0000
                    Virtualization:                       VT-x
                    L1d cache:                            448 KiB (12 instances)
                    L2 cache:                             9 MiB (6 instances)
                    L3 cache:                             18 MiB (1 instance)
                    """
            );
            case INSPECT_MEMORY -> new SnapshotResult(
                    "OK",
                    "Executed allow-listed command: free -b",
                    """
                                   total        used        free      shared  buff/cache   available
                    Mem:     17179869184  6871947673  4123168604   412316860  6184752907  9895604736
                    Swap:     4294967296           0  4294967296
                    """
            );
            case INSPECT_MEMORY_SLOTS -> {
                if (nonRootMode) {
                    yield new SnapshotResult(
                            "PERMISSION_DENIED",
                            "dmidecode requires root privileges (/dev/mem: Permission denied). Run with sudo or read non-root memory total from free/meminfo.",
                            "/dev/mem: Permission denied"
                    );
                }
                yield new SnapshotResult(
                        "OK",
                        "Executed allow-listed privileged command: dmidecode -t memory",
                        """
                        # dmidecode 3.5
                        Getting SMBIOS data from sysfs.
                        SMBIOS 3.5.0 present.

                        Handle 0x0010, DMI type 16, 23 bytes
                        Physical Memory Array
                            Location: System Board Or Motherboard
                            Use: System Memory
                            Error Correction Type: None
                            Maximum Capacity: 64 GB
                            Number Of Devices: 2

                        Handle 0x0011, DMI type 17, 92 bytes
                        Memory Device
                            Array Handle: 0x0010
                            Total Width: 64 bits
                            Data Width: 64 bits
                            Size: 16 GB
                            Form Factor: SODIMM
                            Locator: Controller0-ChannelA-DIMM0
                            Bank Locator: BANK 0
                            Type: DDR5
                            Speed: 4800 MT/s
                            Manufacturer: SK Hynix
                            Configured Memory Speed: 4800 MT/s

                        Handle 0x0012, DMI type 17, 92 bytes
                        Memory Device
                            Array Handle: 0x0010
                            Total Width: Unknown
                            Data Width: Unknown
                            Size: No Module Installed
                            Form Factor: SODIMM
                            Locator: Controller1-ChannelB-DIMM0
                            Bank Locator: BANK 1
                            Type: Unknown
                            Speed: Unknown
                        """
                );
            }
            case INSPECT_STORAGE -> new SnapshotResult(
                    "OK",
                    "Executed allow-listed command: lsblk -J -o NAME,MODEL,TRAN,SIZE,TYPE,MOUNTPOINT,ROTA",
                    """
                    {
                       "blockdevices": [
                          {
                             "name": "nvme0n1",
                             "model": "Samsung SSD 980 PRO 1TB",
                             "tran": "nvme",
                             "size": "953.9G",
                             "type": "disk",
                             "mountpoint": null,
                             "rota": false,
                             "children": [
                                {"name": "nvme0n1p1", "model": null, "tran": null, "size": "512M", "type": "part", "mountpoint": "/boot/efi", "rota": false},
                                {"name": "nvme0n1p2", "model": null, "tran": null, "size": "953.4G", "type": "part", "mountpoint": "/", "rota": false}
                             ]
                          }
                       ]
                    }
                    """
            );
            case INSPECT_PCI_GPU -> new SnapshotResult(
                    "OK",
                    "Executed allow-listed command: lspci -nn",
                    """
                    00:00.0 Host bridge [0600]: Intel Corporation Raptor Lake-P Host Bridge [8086:a706] (rev 01)
                    00:02.0 VGA compatible controller [0300]: Intel Corporation Iris Xe Graphics [8086:a7a0] (rev 04)
                    01:00.0 3D controller [0302]: NVIDIA Corporation GA107M [GeForce RTX 3050 Mobile] [10de:25a2] (rev a1)
                    00:14.3 Network controller [0280]: Intel Corporation Raptor Lake PCH CNVi WiFi [8086:51f1] (rev 01)
                    02:00.0 Non-Volatile memory controller [0108]: Samsung Electronics Co Ltd NVMe SSD Controller PM9A1/PM9A3/980PRO [144d:a80a]
                    """
            );
            case INSPECT_SYSTEM_INFO -> new SnapshotResult(
                    "OK",
                    "Read allow-listed /proc and /sys files",
                    """
                    sys_vendor: LENOVO
                    product_name: ThinkPad T14 Gen 4
                    kernel: Linux 6.8.0-45-generic x86_64
                    cpu_temp_celsius: 47.0
                    """
            );
        };
    }
}
