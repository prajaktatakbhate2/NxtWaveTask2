package com.hardwareqa.assistant.dto;

import java.util.List;

public record ChatMessageDto(
        String role,
        String content,
        List<ToolExecutionTrace> toolTraces,
        String timestamp
) {}
