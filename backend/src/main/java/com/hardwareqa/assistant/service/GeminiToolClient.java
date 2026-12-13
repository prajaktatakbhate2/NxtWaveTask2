package com.hardwareqa.assistant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardwareqa.assistant.dto.ChatMessageDto;
import com.hardwareqa.assistant.dto.ToolExecutionTrace;
import com.hardwareqa.assistant.model.ToolId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.*;

@Service
public class GeminiToolClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiToolClient.class);

    public record AssistantTurnResult(String answer, List<ToolExecutionTrace> traces, boolean liveGeminiUsed) {}

    private static final String SYSTEM_INSTRUCTION = """
            You are a strictly grounded Linux Hardware Q&A Assistant.
            Rules you MUST follow:
            1. NEVER guess or invent hardware specifications. Always call the provided inspection tools first to gather evidence.
            2. You may call multiple tools if needed (for example, inspect_memory AND inspect_memory_slots when asked about RAM capacity or upgrades).
            3. Base every number, model name, slot count, and capacity strictly on tool results.
            4. If a tool returns status PERMISSION_DENIED, TOOL_MISSING, or UNSUPPORTED_OS, explicitly say you don't know / cannot verify that specific detail and mention why (e.g., dmidecode requires root privileges), while still sharing any confirmed facts from other tools.
            5. For RAM upgrade questions, state installed RAM, used vs total slots, max board capacity, and maximum addable stick size clearly.
            6. Keep answers concise, accurate, and plain-language.
            """;

    private final RestClient restClient;
    private final RestClient ollamaClient;
    private final ObjectMapper objectMapper;
    private final SafeCommandExecutor commandExecutor;
    private final String apiKey;
    private final String chatModel;
    private final boolean mockFallback;
    private final boolean ollamaEnabled;
    private final String ollamaModel;

    public GeminiToolClient(
            ObjectMapper objectMapper,
            SafeCommandExecutor commandExecutor,
            @Value("${gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl,
            @Value("${gemini.api-key:}") String apiKey,
            @Value("${gemini.chat-model:gemini-3.5-flash-lite}") String chatModel,
            @Value("${gemini.mock-fallback:true}") boolean mockFallback,
            @Value("${ollama.enabled:false}") boolean ollamaEnabled,
            @Value("${ollama.base-url:http://localhost:11434}") String ollamaBaseUrl,
            @Value("${ollama.model:llama3.2}") String ollamaModel) {
        this.objectMapper = objectMapper;
        this.commandExecutor = commandExecutor;
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.ollamaClient = RestClient.builder().baseUrl(ollamaBaseUrl).build();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.chatModel = chatModel;
        this.mockFallback = mockFallback;
        this.ollamaEnabled = ollamaEnabled;
        this.ollamaModel = ollamaModel;
    }

    public boolean isLiveGeminiConfigured() {
        return !apiKey.isBlank();
    }

    public String getChatModel() {
        return chatModel;
    }

    public boolean isOllamaEnabled() {
        return ollamaEnabled;
    }

    public AssistantTurnResult answerQuestion(
            String question,
            List<ChatMessageDto> history,
            String executionMode,
            String privacyMode) {

        boolean localOnly = "LOCAL_ONLY".equalsIgnoreCase(privacyMode);
        if (localOnly || !isLiveGeminiConfigured()) {
            return runLocalGroundedFlow(question, history, executionMode);
        }

        try {
            return runGeminiToolCallingLoop(question, history, executionMode);
        } catch (Exception e) {
            log.warn("Gemini tool-calling failed, falling back to local grounded responder: {}", e.getMessage());
            if (!mockFallback) {
                throw new IllegalStateException("Gemini tool-calling failed", e);
            }
            return runLocalGroundedFlow(question, history, executionMode);
        }
    }

    private AssistantTurnResult runGeminiToolCallingLoop(
            String question,
            List<ChatMessageDto> history,
            String executionMode) throws Exception {

        List<Map<String, Object>> contents = new ArrayList<>();
        // Include recent conversation turns for follow-ups ("and what about the GPU?")
        int start = Math.max(0, history.size() - 8);
        for (int i = start; i < history.size(); i++) {
            ChatMessageDto msg = history.get(i);
            String role = "assistant".equals(msg.role()) ? "model" : "user";
            contents.add(Map.of(
                    "role", role,
                    "parts", List.of(Map.of("text", msg.content()))
            ));
        }
        contents.add(Map.of(
                "role", "user",
                "parts", List.of(Map.of("text", question))
        ));

        List<Map<String, Object>> functionDeclarations = buildFunctionDeclarations();
        List<ToolExecutionTrace> collectedTraces = new ArrayList<>();

        for (int step = 0; step < 4; step++) {
            Map<String, Object> body = Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", SYSTEM_INSTRUCTION))),
                    "contents", contents,
                    "tools", List.of(Map.of("functionDeclarations", functionDeclarations)),
                    "generationConfig", Map.of("temperature", 0.1)
            );

            String rawResponse = restClient.post()
                    .uri(uriBuilder -> uriBuilder
                            .path("/models/" + chatModel + ":generateContent")
                            .queryParam("key", apiKey)
                            .build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(rawResponse);
            JsonNode candidateContent = root.path("candidates").path(0).path("content");
            JsonNode parts = candidateContent.path("parts");

            List<JsonNode> functionCalls = new ArrayList<>();
            StringBuilder textOut = new StringBuilder();

            if (parts.isArray()) {
                for (JsonNode p : parts) {
                    if (p.has("functionCall")) {
                        functionCalls.add(p.get("functionCall"));
                    } else if (p.has("text")) {
                        textOut.append(p.get("text").asText());
                    }
                }
            }

            if (functionCalls.isEmpty()) {
                String finalAnswer = textOut.toString().trim();
                if (finalAnswer.isBlank()) {
                    finalAnswer = formatDeterministicAnswer(question, collectedTraces);
                }
                return new AssistantTurnResult(finalAnswer, collectedTraces, true);
            }

            // Append model turn containing the functionCall(s)
            @SuppressWarnings("unchecked")
            Map<String, Object> modelTurn = objectMapper.convertValue(candidateContent, Map.class);
            contents.add(modelTurn);

            // Execute each allow-listed tool and send functionResponse back to Gemini
            List<Map<String, Object>> responseParts = new ArrayList<>();
            for (JsonNode call : functionCalls) {
                String toolName = call.path("name").asText();
                ToolId toolId = ToolId.fromToolName(toolName);
                ToolExecutionTrace trace = commandExecutor.execute(toolId, executionMode);
                collectedTraces.add(trace);

                Map<String, Object> toolResultPayload = new LinkedHashMap<>();
                toolResultPayload.put("status", trace.status());
                toolResultPayload.put("message", trace.message());
                toolResultPayload.put("parsedData", trace.parsedData());
                if (!"OK".equals(trace.status())) {
                    toolResultPayload.put("rawError", trace.rawSnippet());
                }

                responseParts.add(Map.of(
                        "functionResponse", Map.of(
                                "name", toolName,
                                "response", toolResultPayload
                        )
                ));
            }
            contents.add(Map.of("role", "user", "parts", responseParts));
        }

        return new AssistantTurnResult(formatDeterministicAnswer(question, collectedTraces), collectedTraces, true);
    }

    private List<Map<String, Object>> buildFunctionDeclarations() {
        List<Map<String, Object>> decls = new ArrayList<>();
        for (ToolId t : ToolId.values()) {
            decls.add(Map.of(
                    "name", t.getToolName(),
                    "description", t.getDescription(),
                    "parameters", Map.of(
                            "type", "OBJECT",
                            "properties", Map.of()
                    )
            ));
        }
        return decls;
    }

    private AssistantTurnResult runLocalGroundedFlow(
            String question,
            List<ChatMessageDto> history,
            String executionMode) {

        List<ToolId> toolsToRun = selectToolsForQuestion(question, history);
        List<ToolExecutionTrace> traces = new ArrayList<>();
        for (ToolId toolId : toolsToRun) {
            traces.add(commandExecutor.execute(toolId, executionMode));
        }

        if (ollamaEnabled) {
            try {
                String ollamaAnswer = callLocalOllama(question, traces);
                if (!ollamaAnswer.isBlank()) {
                    return new AssistantTurnResult(ollamaAnswer, traces, false);
                }
            } catch (Exception e) {
                log.warn("Local Ollama call failed, using deterministic formatter: {}", e.getMessage());
            }
        }

        String answer = formatDeterministicAnswer(question, traces);
        return new AssistantTurnResult(answer, traces, false);
    }

    private List<ToolId> selectToolsForQuestion(String question, List<ChatMessageDto> history) {
        String q = question.toLowerCase();
        Set<ToolId> selected = new LinkedHashSet<>();

        if (containsAny(q, "ram", "memory", "slot", "slots", "dimm", "ddr", "add more", "upgrade", "capacity", "speed", "stick")) {
            selected.add(ToolId.INSPECT_MEMORY);
            selected.add(ToolId.INSPECT_MEMORY_SLOTS);
        }
        if (containsAny(q, "ssd", "nvme", "disk", "storage", "drive", "hdd", "partition", "space", "mount")) {
            selected.add(ToolId.INSPECT_STORAGE);
        }
        if (containsAny(q, "cpu", "processor", "core", "cores", "thread", "threads", "intel", "amd", "ghz", "mhz")) {
            selected.add(ToolId.INSPECT_CPU);
        }
        if (containsAny(q, "gpu", "graphics", "video", "nvidia", "display", "pci", "wifi", "wi-fi", "network")) {
            selected.add(ToolId.INSPECT_PCI_GPU);
        }
        if (containsAny(q, "model", "laptop", "vendor", "kernel", "os", "temp", "temperature", "thinkpad", "overview", "spec", "specs")) {
            selected.add(ToolId.INSPECT_SYSTEM_INFO);
            if (containsAny(q, "spec", "specs", "overview")) {
                selected.add(ToolId.INSPECT_CPU);
                selected.add(ToolId.INSPECT_MEMORY);
                selected.add(ToolId.INSPECT_STORAGE);
                selected.add(ToolId.INSPECT_PCI_GPU);
            }
        }

        // Handle short follow-ups like "what speed is it?" or "can I upgrade it?"
        if (selected.isEmpty() && !history.isEmpty()) {
            String prevContext = history.stream()
                    .map(ChatMessageDto::content)
                    .reduce("", (a, b) -> a + " " + b)
                    .toLowerCase();
            if (containsAny(q, "speed", "mhz", "mt/s", "type", "ddr", "brand", "manufacturer") && prevContext.contains("ram")) {
                selected.add(ToolId.INSPECT_MEMORY_SLOTS);
            }
        }

        if (selected.isEmpty()) {
            selected.add(ToolId.INSPECT_SYSTEM_INFO);
            selected.add(ToolId.INSPECT_CPU);
            selected.add(ToolId.INSPECT_MEMORY);
        }
        return new ArrayList<>(selected);
    }

    @SuppressWarnings("unchecked")
    private String formatDeterministicAnswer(String question, List<ToolExecutionTrace> traces) {
        String q = question.toLowerCase();
        Map<String, ToolExecutionTrace> byName = new HashMap<>();
        for (ToolExecutionTrace t : traces) {
            byName.put(t.toolName(), t);
        }

        StringBuilder sb = new StringBuilder();
        ToolExecutionTrace mem = byName.get(ToolId.INSPECT_MEMORY.getToolName());
        ToolExecutionTrace slots = byName.get(ToolId.INSPECT_MEMORY_SLOTS.getToolName());
        ToolExecutionTrace storage = byName.get(ToolId.INSPECT_STORAGE.getToolName());
        ToolExecutionTrace cpu = byName.get(ToolId.INSPECT_CPU.getToolName());
        ToolExecutionTrace pci = byName.get(ToolId.INSPECT_PCI_GPU.getToolName());
        ToolExecutionTrace sys = byName.get(ToolId.INSPECT_SYSTEM_INFO.getToolName());

        if (slots != null) {
            if (!"OK".equals(slots.status())) {
                String totalStr = (mem != null && "OK".equals(mem.status()) && mem.parsedData().containsKey("totalGb"))
                        ? "I can confirm from `free` that you have **" + mem.parsedData().get("totalGb") + " GB** of total RAM. "
                        : "";
                sb.append(totalStr)
                  .append("However, **I don't know** the slot count, free slots, or maximum board capacity because `dmidecode` returned `")
                  .append(slots.status()).append("` (").append(slots.message()).append("). ");
            } else {
                Map<String, Object> d = slots.parsedData();
                int used = ((Number) d.getOrDefault("usedSlots", 0)).intValue();
                int total = ((Number) d.getOrDefault("totalSlots", 0)).intValue();
                double installed = ((Number) d.getOrDefault("installedGb", 0.0)).doubleValue();
                double maxBoard = ((Number) d.getOrDefault("maxBoardCapacityGb", 0.0)).doubleValue();
                double recStick = ((Number) d.getOrDefault("recommendedMaxSingleStickGb", 0.0)).doubleValue();

                sb.append(String.format("You have **%.0f GB** in **%d of %d slots**. ", installed, used, total));
                if (maxBoard > 0) {
                    sb.append(String.format("The motherboard supports up to **%.0f GB**, ", maxBoard));
                    if (total - used > 0 && recStick > 0) {
                        sb.append(String.format("so you can add a stick of up to **%.0f GB**.", recStick));
                    } else {
                        sb.append("and all RAM slots are currently occupied.");
                    }
                }
                List<Map<String, Object>> slotList = (List<Map<String, Object>>) d.get("slots");
                if (slotList != null) {
                    for (Map<String, Object> s : slotList) {
                        if (Boolean.TRUE.equals(s.get("populated"))) {
                            sb.append(String.format(" (Installed module: %s %s %s in %s.)",
                                    s.getOrDefault("size", ""),
                                    s.getOrDefault("type", ""),
                                    s.getOrDefault("speed", ""),
                                    s.getOrDefault("locator", "")));
                        }
                    }
                }
                sb.append("\n\n");
            }
        } else if (mem != null && "OK".equals(mem.status())) {
            sb.append(String.format("You have **%s GB** of total RAM (%s GB used, %s GB available, %s GB swap).\n\n",
                    mem.parsedData().get("totalGb"),
                    mem.parsedData().get("usedGb"),
                    mem.parsedData().get("availableGb"),
                    mem.parsedData().getOrDefault("swapTotalGb", 0)));
        }

        if (storage != null && "OK".equals(storage.status())) {
            List<Map<String, Object>> disks = (List<Map<String, Object>>) storage.parsedData().get("disks");
            if (disks != null && !disks.isEmpty()) {
                for (Map<String, Object> disk : disks) {
                    boolean nvme = Boolean.TRUE.equals(disk.get("isNvme"));
                    sb.append(String.format("%s `%s` (**%s**, %s) uses **%s** (%s).\n\n",
                            nvme ? "Yes, your drive" : "Your drive",
                            disk.get("name"),
                            disk.get("model"),
                            disk.get("size"),
                            nvme ? "NVMe" : disk.get("transport"),
                            disk.get("mediaType")));
                }
            }
        }

        if (cpu != null && "OK".equals(cpu.status())) {
            Map<String, Object> d = cpu.parsedData();
            sb.append(String.format("CPU: **%s** (%s, %s physical cores / %s threads, max %.0f MHz).\n\n",
                    d.getOrDefault("modelName", "Unknown"),
                    d.getOrDefault("architecture", ""),
                    d.getOrDefault("physicalCores", "?"),
                    d.getOrDefault("logicalThreads", "?"),
                    ((Number) d.getOrDefault("maxMhz", 0.0)).doubleValue()));
        }

        if (pci != null && "OK".equals(pci.status())) {
            List<String> gpus = (List<String>) pci.parsedData().get("gpus");
            if (gpus != null && !gpus.isEmpty()) {
                sb.append("Detected GPU(s):\n");
                for (String g : gpus) {
                    sb.append("- ").append(g).append("\n");
                }
                sb.append("\n");
            }
            if (q.contains("wifi") || q.contains("wi-fi") || q.contains("network")) {
                List<String> nets = (List<String>) pci.parsedData().get("networkAdapters");
                if (nets != null && !nets.isEmpty()) {
                    sb.append("Network Adapter(s): ").append(String.join("; ", nets)).append("\n\n");
                }
            }
        }

        if (sys != null && "OK".equals(sys.status()) && !sys.parsedData().isEmpty()) {
            Map<String, Object> d = sys.parsedData();
            sb.append(String.format("Machine: **%s %s** (Kernel: `%s`, CPU Temp: %s°C).\n",
                    d.getOrDefault("sys_vendor", ""),
                    d.getOrDefault("product_name", ""),
                    d.getOrDefault("kernel", ""),
                    d.getOrDefault("cpu_temp_celsius", "N/A")));
        }

        String res = sb.toString().trim();
        return res.isBlank()
                ? "I couldn't inspect that hardware detail with the available allow-listed tools."
                : res;
    }

    private String callLocalOllama(String question, List<ToolExecutionTrace> traces) throws Exception {
        String prompt = SYSTEM_INSTRUCTION + "\n\nUser Question: " + question
                + "\n\nVerified Tool Outputs:\n" + objectMapper.writeValueAsString(traces);
        Map<String, Object> body = Map.of(
                "model", ollamaModel,
                "prompt", prompt,
                "stream", false
        );
        String resp = ollamaClient.post()
                .uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        JsonNode node = objectMapper.readTree(resp);
        return node.path("response").asText("").trim();
    }

    private boolean containsAny(String text, String... terms) {
        for (String t : terms) {
            if (text.contains(t)) return true;
        }
        return false;
    }
}
