import React, { useEffect, useRef, useState } from 'react';
import { Badge, Button, Card, Form, InputGroup, Spinner } from 'react-bootstrap';
import type { ChatMessage } from '../types';

interface Props {
  messages: ChatMessage[];
  loading: boolean;
  onSend: (question: string) => Promise<void>;
  onReset: () => void;
  onSelectTraces: (msg: ChatMessage) => void;
}

const SAMPLE_PROMPTS = [
  'How much RAM do I have?',
  'Can I add more RAM, and how much?',
  'Is my SSD NVMe?',
  'and what about the GPU?',
  'What CPU and laptop model is this?',
];

export const ChatPanel: React.FC<Props> = ({
  messages,
  loading,
  onSend,
  onReset,
  onSelectTraces,
}) => {
  const [input, setInput] = useState('');
  const bottomRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, loading]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!input.trim() || loading) return;
    const q = input.trim();
    setInput('');
    await onSend(q);
  };

  return (
    <Card className="shadow-sm border-0">
      <Card.Header className="bg-white d-flex justify-content-between align-items-center py-3">
        <div>
          <h6 className="mb-0 fw-bold">
            <i className="bi bi-terminal me-2 text-primary"></i>Hardware Q&A Chat
          </h6>
          <small className="text-muted">Supports multi-turn follow-up questions</small>
        </div>
        <Button size="sm" variant="outline-secondary" onClick={onReset}>
          <i className="bi bi-trash me-1"></i>Clear Chat
        </Button>
      </Card.Header>

      <Card.Body className="d-flex flex-column gap-2">
        <div className="d-flex flex-wrap gap-1 mb-1">
          {SAMPLE_PROMPTS.map((prompt) => (
            <Button
              key={prompt}
              size="sm"
              variant="outline-primary"
              style={{ fontSize: '0.73rem' }}
              disabled={loading}
              onClick={() => onSend(prompt)}
            >
              {prompt}
            </Button>
          ))}
        </div>

        <div className="border rounded bg-light p-3 chat-scroll d-flex flex-column gap-3">
          {messages.length === 0 && (
            <div className="text-center text-muted my-auto">
              <i className="bi bi-laptop fs-1 d-block mb-2"></i>
              <p className="small mb-0">
                Ask about your Linux laptop&apos;s RAM, upgrade slots, SSD/NVMe, CPU, or GPU.
              </p>
            </div>
          )}

          {messages.map((msg, idx) => (
            <div
              key={idx}
              className={`d-flex flex-column ${
                msg.role === 'user' ? 'align-items-end' : 'align-items-start'
              }`}
            >
              <div
                className={`p-2 px-3 rounded-3 shadow-sm ${
                  msg.role === 'user' ? 'bg-primary text-white' : 'bg-white text-dark border'
                }`}
                style={{ maxWidth: '88%', whiteSpace: 'pre-wrap', fontSize: '0.9rem' }}
              >
                {msg.content}
              </div>

              {msg.role === 'assistant' && msg.toolTraces.length > 0 && (
                <div className="mt-1 d-flex align-items-center gap-1 flex-wrap">
                  {msg.toolTraces.map((t, i) => (
                    <Badge
                      key={i}
                      bg={t.status === 'OK' ? 'success-subtle' : 'warning-subtle'}
                      text={t.status === 'OK' ? 'success' : 'dark'}
                      className="border"
                      style={{ cursor: 'pointer', fontSize: '0.7rem' }}
                      onClick={() => onSelectTraces(msg)}
                    >
                      <i className="bi bi-wrench-adjustable me-1"></i>
                      {t.toolName} ({t.status})
                    </Badge>
                  ))}
                  <Button
                    variant="link"
                    size="sm"
                    className="p-0 ms-1 text-decoration-none"
                    style={{ fontSize: '0.72rem' }}
                    onClick={() => onSelectTraces(msg)}
                  >
                    Inspect tools →
                  </Button>
                </div>
              )}
            </div>
          ))}

          {loading && (
            <div className="d-flex align-items-center gap-2 text-muted small">
              <Spinner animation="border" size="sm" />
              Running allow-listed inspection tools...
            </div>
          )}
          <div ref={bottomRef} />
        </div>

        <Form onSubmit={handleSubmit} className="mt-1">
          <InputGroup>
            <Form.Control
              placeholder="Ask a hardware question or follow-up (e.g. 'and what about the GPU?')"
              value={input}
              onChange={(e) => setInput(e.target.value)}
              disabled={loading}
            />
            <Button type="submit" variant="primary" disabled={loading || !input.trim()}>
              <i className="bi bi-send me-1"></i>Ask
            </Button>
          </InputGroup>
        </Form>
      </Card.Body>
    </Card>
  );
};
