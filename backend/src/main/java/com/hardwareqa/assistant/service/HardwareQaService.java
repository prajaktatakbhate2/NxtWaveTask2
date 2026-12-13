package com.hardwareqa.assistant.service;

import com.hardwareqa.assistant.dto.ChatMessageDto;
import com.hardwareqa.assistant.dto.ChatRequest;
import com.hardwareqa.assistant.dto.ChatResponse;
import com.hardwareqa.assistant.dto.ToolExecutionTrace;
import com.hardwareqa.assistant.model.ToolId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class HardwareQaService {

    private final Map<String, List<ChatMessageDto>> sessions = new ConcurrentHashMap<>();
    private final GeminiToolClient geminiToolClient;
    private final SafeCommandExecutor commandExecutor;
    private final String defaultExecutionMode;

    public HardwareQaService(
            GeminiToolClient geminiToolClient,
            SafeCommandExecutor commandExecutor,
            @Value("${hardware.default-execution-mode:AUTO}") String defaultExecutionMode) {
        this.geminiToolClient = geminiToolClient;
        this.commandExecutor = commandExecutor;
        this.defaultExecutionMode = defaultExecutionMode;
    }

    public ChatResponse ask(ChatRequest req) {
        String sessionId = (req.sessionId() == null || req.sessionId().isBlank())
                ? UUID.randomUUID().toString()
                : req.sessionId().trim();
        String execMode = (req.executionMode() == null || req.executionMode().isBlank())
                ? defaultExecutionMode
                : req.executionMode().trim().toUpperCase();
        String privacyMode = (req.privacyMode() == null || req.privacyMode().isBlank())
                ? (geminiToolClient.isLiveGeminiConfigured() ? "GEMINI_CLOUD" : "LOCAL_ONLY")
                : req.privacyMode().trim().toUpperCase();

        List<ChatMessageDto> history = sessions.computeIfAbsent(sessionId, k -> Collections.synchronizedList(new ArrayList<>()));
        List<ChatMessageDto> historySnapshot;
        synchronized (history) {
            historySnapshot = new ArrayList<>(history);
        }

        GeminiToolClient.AssistantTurnResult result = geminiToolClient.answerQuestion(
                req.question().trim(),
                historySnapshot,
                execMode,
                privacyMode
        );

        String now = Instant.now().toString();
        synchronized (history) {
            history.add(new ChatMessageDto("user", req.question().trim(), List.of(), now));
            history.add(new ChatMessageDto("assistant", result.answer(), result.traces(), Instant.now().toString()));
        }

        return new ChatResponse(
                sessionId,
                result.answer(),
                result.traces(),
                commandExecutor.resolveEffectiveMode(execMode),
                privacyMode,
                result.liveGeminiUsed()
        );
    }

    public List<ChatMessageDto> getHistory(String sessionId) {
        return sessions.getOrDefault(sessionId, List.of());
    }

    public void clearSession(String sessionId) {
        sessions.remove(sessionId);
    }

    public ToolExecutionTrace runSingleAllowListedTool(String toolName, String executionMode) {
        ToolId toolId = ToolId.fromToolName(toolName);
        return commandExecutor.execute(toolId, executionMode != null ? executionMode : defaultExecutionMode);
    }

    public Map<String, Object> getSystemStatus() {
        return Map.of(
                "liveGeminiConfigured", geminiToolClient.isLiveGeminiConfigured(),
                "chatModel", geminiToolClient.getChatModel(),
                "ollamaEnabled", geminiToolClient.isOllamaEnabled(),
                "hostOs", System.getProperty("os.name"),
                "isLinuxHost", commandExecutor.isLinuxHost(),
                "defaultExecutionMode", defaultExecutionMode,
                "allowList", commandExecutor.getAllowListCatalog()
        );
    }
}
