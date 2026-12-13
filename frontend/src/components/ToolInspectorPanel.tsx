import React from 'react';
import { Accordion, Badge, Card } from 'react-bootstrap';
import type { ToolExecutionTrace } from '../types';

interface Props {
  traces: ToolExecutionTrace[];
}

export const ToolInspectorPanel: React.FC<Props> = ({ traces }) => {
  return (
    <Card className="shadow-sm border-0">
      <Card.Header className="bg-white py-3">
        <h6 className="mb-0 fw-bold">
          <i className="bi bi-cpu me-2 text-primary"></i>Tool-Calling & Parser Inspector
        </h6>
        <small className="text-muted">
          Exact read-only commands, normalized JSON, and raw outputs
        </small>
      </Card.Header>
      <Card.Body className="d-flex flex-column gap-3">
        {traces.length === 0 ? (
          <div className="text-center text-muted py-5 small">
            <i className="bi bi-tools fs-2 d-block mb-2"></i>
            Ask a question to inspect which allow-listed tools the assistant called and how raw outputs were parsed.
          </div>
        ) : (
          traces.map((trace, idx) => (
            <Card key={idx} className="border">
              <Card.Body className="p-2">
                <div className="d-flex justify-content-between align-items-center mb-1">
                  <code className="fw-bold small">{trace.toolName}</code>
                  <Badge
                    bg={
                      trace.status === 'OK'
                        ? 'success'
                        : trace.status === 'PERMISSION_DENIED'
                        ? 'warning'
                        : 'danger'
                    }
                    text={trace.status === 'PERMISSION_DENIED' ? 'dark' : 'white'}
                  >
                    {trace.status}
                  </Badge>
                </div>

                <div className="small text-muted mb-1">
                  Command: <code>{trace.command}</code>
                </div>
                <div className="small text-muted mb-2" style={{ fontSize: '0.75rem' }}>
                  Mode: <strong>{trace.modeUsed}</strong> — {trace.message}
                </div>

                <Accordion flush>
                  <Accordion.Item eventKey="0">
                    <Accordion.Header>
                      <span className="small fw-semibold">Normalized Parsed JSON</span>
                    </Accordion.Header>
                    <Accordion.Body className="p-2">
                      <pre className="raw-pre">
                        {JSON.stringify(trace.parsedData, null, 2)}
                      </pre>
                    </Accordion.Body>
                  </Accordion.Item>
                  <Accordion.Item eventKey="1">
                    <Accordion.Header>
                      <span className="small fw-semibold">Raw Tool Output</span>
                    </Accordion.Header>
                    <Accordion.Body className="p-2">
                      <pre className="raw-pre">{trace.rawSnippet || '(empty)'}</pre>
                    </Accordion.Body>
                  </Accordion.Item>
                </Accordion>
              </Card.Body>
            </Card>
          ))
        )}
      </Card.Body>
    </Card>
  );
};
