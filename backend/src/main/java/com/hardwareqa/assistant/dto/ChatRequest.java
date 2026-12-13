package com.hardwareqa.assistant.dto;

import jakarta.validation.constraints.NotBlank;

public record ChatRequest(
        String sessionId,
        @NotBlank String question,
        String executionMode, // AUTO, SNAPSHOT, SNAPSHOT_NON_ROOT, LIVE_LINUX
        String privacyMode    // GEMINI_CLOUD, LOCAL_ONLY
) {}
