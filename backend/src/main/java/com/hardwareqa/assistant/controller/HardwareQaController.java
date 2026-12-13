package com.hardwareqa.assistant.controller;

import com.hardwareqa.assistant.dto.ChatMessageDto;
import com.hardwareqa.assistant.dto.ChatRequest;
import com.hardwareqa.assistant.dto.ChatResponse;
import com.hardwareqa.assistant.dto.ToolExecutionTrace;
import com.hardwareqa.assistant.service.HardwareQaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class HardwareQaController {

    private final HardwareQaService hardwareQaService;

    public HardwareQaController(HardwareQaService hardwareQaService) {
        this.hardwareQaService = hardwareQaService;
    }

    @GetMapping("/system/status")
    public Map<String, Object> getStatus() {
        return hardwareQaService.getSystemStatus();
    }

    @PostMapping("/chat")
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        return hardwareQaService.ask(request);
    }

    @GetMapping("/chat/{sessionId}/history")
    public List<ChatMessageDto> history(@PathVariable String sessionId) {
        return hardwareQaService.getHistory(sessionId);
    }

    @DeleteMapping("/chat/{sessionId}")
    public ResponseEntity<Void> clear(@PathVariable String sessionId) {
        hardwareQaService.clearSession(sessionId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/tools/execute")
    public ToolExecutionTrace executeAllowListedTool(@RequestBody Map<String, String> body) {
        String toolName = body.get("toolName");
        String mode = body.getOrDefault("executionMode", "AUTO");
        return hardwareQaService.runSingleAllowListedTool(toolName, mode);
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, String>> handleSecurityBlock(SecurityException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", ex.getMessage()));
    }
}
