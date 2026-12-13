export interface ToolExecutionTrace {
  toolName: string;
  command: string;
  modeUsed: string;
  status: string;
  message: string;
  rawSnippet: string;
  parsedData: Record<string, unknown>;
}

export interface ChatResponse {
  sessionId: string;
  answer: string;
  toolTraces: ToolExecutionTrace[];
  executionModeUsed: string;
  privacyModeUsed: string;
  liveGeminiUsed: boolean;
}

export interface ChatMessage {
  role: 'user' | 'assistant';
  content: string;
  toolTraces: ToolExecutionTrace[];
  timestamp: string;
}

export interface AllowListEntry {
  toolName: string;
  command: string;
  fallback: string;
  description: string;
}

export interface SystemStatus {
  liveGeminiConfigured: boolean;
  chatModel: string;
  ollamaEnabled: boolean;
  hostOs: string;
  isLinuxHost: boolean;
  defaultExecutionMode: string;
  allowList: AllowListEntry[];
}
