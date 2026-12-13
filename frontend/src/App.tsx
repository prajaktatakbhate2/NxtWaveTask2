import { useCallback, useEffect, useState } from 'react';
import { Alert, Badge, Col, Container, Navbar, Row } from 'react-bootstrap';
import { API_BASE_URL, clearChatSession, fetchSystemStatus, sendChatQuestion } from './api';
import { ChatPanel } from './components/ChatPanel';
import { SecurityControlsPanel } from './components/SecurityControlsPanel';
import { ToolInspectorPanel } from './components/ToolInspectorPanel';
import type { ChatMessage, SystemStatus, ToolExecutionTrace } from './types';

function App() {
  const [sessionId, setSessionId] = useState<string>(() => crypto.randomUUID());
  const [status, setStatus] = useState<SystemStatus | null>(null);
  const [executionMode, setExecutionMode] = useState<string>('AUTO');
  const [privacyMode, setPrivacyMode] = useState<string>('GEMINI_CLOUD');
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [inspectedTraces, setInspectedTraces] = useState<ToolExecutionTrace[]>([]);
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const loadStatus = useCallback(async () => {
    try {
      const s = await fetchSystemStatus();
      setStatus(s);
      if (!s.liveGeminiConfigured) {
        setPrivacyMode('LOCAL_ONLY');
      }
      setError(null);
    } catch {
      setError(`Cannot reach Spring Boot backend at ${API_BASE_URL}. Start the backend or wait a moment if it is waking up.`);
    }
  }, []);

  useEffect(() => {
    loadStatus();
  }, [loadStatus]);

  const handleSend = async (question: string) => {
    setLoading(true);
    setError(null);
    const userMsg: ChatMessage = {
      role: 'user',
      content: question,
      toolTraces: [],
      timestamp: new Date().toISOString(),
    };
    setMessages((prev) => [...prev, userMsg]);

    try {
      const resp = await sendChatQuestion(sessionId, question, executionMode, privacyMode);
      const botMsg: ChatMessage = {
        role: 'assistant',
        content: resp.answer,
        toolTraces: resp.toolTraces,
        timestamp: new Date().toISOString(),
      };
      setMessages((prev) => [...prev, botMsg]);
      setInspectedTraces(resp.toolTraces);
    } catch {
      setError('Failed to query hardware assistant backend.');
    } finally {
      setLoading(false);
    }
  };

  const handleReset = async () => {
    try {
      await clearChatSession(sessionId);
    } catch {
      // ignore if backend not started
    }
    setMessages([]);
    setInspectedTraces([]);
    setSessionId(crypto.randomUUID());
  };

  return (
    <div className="min-vh-100 pb-5">
      <Navbar bg="dark" variant="dark" className="shadow-sm mb-4">
        <Container fluid="xl">
          <Navbar.Brand className="fw-bold d-flex align-items-center gap-2">
            <i className="bi bi-pc-display text-info"></i>
            LinuxSpec AI
            <span className="fs-6 fw-normal text-secondary">Linux Hardware Q&A Assistant</span>
          </Navbar.Brand>
          <div className="d-flex align-items-center gap-2">
            <Badge bg={privacyMode === 'LOCAL_ONLY' ? 'info' : 'success'} text={privacyMode === 'LOCAL_ONLY' ? 'dark' : 'white'}>
              <i className="bi bi-shield-check me-1"></i>
              {privacyMode === 'LOCAL_ONLY'
                ? 'Local-Only Privacy Mode'
                : status?.liveGeminiConfigured
                ? `Gemini Tool-Calling (${status.chatModel})`
                : 'Local Grounded Fallback'}
            </Badge>
          </div>
        </Container>
      </Navbar>

      <Container fluid="xl">
        {error && (
          <Alert variant="warning" dismissible onClose={() => setError(null)} className="mb-3">
            <i className="bi bi-exclamation-triangle me-2"></i>
            {error}
          </Alert>
        )}

        <Row className="g-4">
          <Col lg={3}>
            <SecurityControlsPanel
              status={status}
              executionMode={executionMode}
              onChangeExecutionMode={setExecutionMode}
              privacyMode={privacyMode}
              onChangePrivacyMode={setPrivacyMode}
            />
          </Col>

          <Col lg={5}>
            <ChatPanel
              messages={messages}
              loading={loading}
              onSend={handleSend}
              onReset={handleReset}
              onSelectTraces={(msg) => setInspectedTraces(msg.toolTraces)}
            />
          </Col>

          <Col lg={4}>
            <ToolInspectorPanel traces={inspectedTraces} />
          </Col>
        </Row>
      </Container>
    </div>
  );
}

export default App;
