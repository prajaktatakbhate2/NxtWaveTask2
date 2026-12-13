import axios from 'axios';
import type { ChatResponse, SystemStatus, ToolExecutionTrace } from './types';

export const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8086/api/v1';

const client = axios.create({
  baseURL: API_BASE_URL,
});

export async function fetchSystemStatus(): Promise<SystemStatus> {
  const { data } = await client.get<SystemStatus>('/system/status');
  return data;
}

export async function sendChatQuestion(
  sessionId: string,
  question: string,
  executionMode: string,
  privacyMode: string
): Promise<ChatResponse> {
  const { data } = await client.post<ChatResponse>('/chat', {
    sessionId,
    question,
    executionMode,
    privacyMode,
  });
  return data;
}

export async function clearChatSession(sessionId: string): Promise<void> {
  await client.delete(`/chat/${sessionId}`);
}

export async function testAllowListedTool(
  toolName: string,
  executionMode: string
): Promise<ToolExecutionTrace> {
  const { data } = await client.post<ToolExecutionTrace>('/tools/execute', {
    toolName,
    executionMode,
  });
  return data;
}
