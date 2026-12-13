package com.hardwareqa.assistant.dto;

import java.util.Map;

public record ToolExecutionTrace(
        String toolName,
        String command,
        String modeUsed,
        String status,
        String message,
        String rawSnippet,
        Map<String, Object> parsedData
) {}
