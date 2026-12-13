package com.hardwareqa.assistant.dto;

import java.util.List;

public record ChatResponse(
        String sessionId,
        String answer,
        List<ToolExecutionTrace> toolTraces,
        String executionModeUsed,
        String privacyModeUsed,
        boolean liveGeminiUsed
) {}
