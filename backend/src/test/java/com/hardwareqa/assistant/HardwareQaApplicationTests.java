package com.hardwareqa.assistant;

import com.hardwareqa.assistant.dto.ChatRequest;
import com.hardwareqa.assistant.dto.ChatResponse;
import com.hardwareqa.assistant.dto.ToolExecutionTrace;
import com.hardwareqa.assistant.model.ToolId;
import com.hardwareqa.assistant.service.HardwareQaService;
import com.hardwareqa.assistant.service.SafeCommandExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class HardwareQaApplicationTests {

    @Autowired
    private SafeCommandExecutor commandExecutor;

    @Autowired
    private HardwareQaService hardwareQaService;

    @Test
    void blocksArbitraryCommandsOutsideAllowList() {
        assertThatThrownBy(() -> ToolId.fromToolName("rm -rf /"))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> ToolId.fromToolName("bash -c cat /etc/shadow"))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void parsesMemorySlotsAndNvmeStorageAccurately() {
        ToolExecutionTrace ramSlots = commandExecutor.execute(ToolId.INSPECT_MEMORY_SLOTS, "SNAPSHOT");
        assertThat(ramSlots.status()).isEqualTo("OK");
        assertThat(ramSlots.parsedData().get("installedGb")).isEqualTo(16.0);
        assertThat(ramSlots.parsedData().get("usedSlots")).isEqualTo(1);
        assertThat(ramSlots.parsedData().get("totalSlots")).isEqualTo(2);
        assertThat(ramSlots.parsedData().get("maxBoardCapacityGb")).isEqualTo(64.0);
        assertThat(ramSlots.parsedData().get("recommendedMaxSingleStickGb")).isEqualTo(32.0);

        ToolExecutionTrace storage = commandExecutor.execute(ToolId.INSPECT_STORAGE, "SNAPSHOT");
        assertThat(storage.status()).isEqualTo("OK");
        assertThat(storage.parsedData().get("hasNvme")).isEqualTo(true);
    }

    @Test
    void handlesNonRootPermissionDeniedGracefullyWithoutHallucinating() {
        ChatResponse response = hardwareQaService.ask(new ChatRequest(
                "test-session",
                "Can I add more RAM, and how much?",
                "SNAPSHOT_NON_ROOT",
                "LOCAL_ONLY"
        ));
        assertThat(response.answer()).contains("don't know");
        assertThat(response.answer()).contains("16.0 GB");
    }
}
