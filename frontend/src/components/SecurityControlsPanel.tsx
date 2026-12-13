import React, { useState } from 'react';
import { Alert, Badge, Button, Card, Form, ListGroup } from 'react-bootstrap';
import { testAllowListedTool } from '../api';
import type { SystemStatus } from '../types';

interface Props {
  status: SystemStatus | null;
  executionMode: string;
  onChangeExecutionMode: (mode: string) => void;
  privacyMode: string;
  onChangePrivacyMode: (mode: string) => void;
}

export const SecurityControlsPanel: React.FC<Props> = ({
  status,
  executionMode,
  onChangeExecutionMode,
  privacyMode,
  onChangePrivacyMode,
}) => {
  const [blockTestResult, setBlockTestResult] = useState<string | null>(null);

  const handleTestBlockedCommand = async () => {
    try {
      await testAllowListedTool('rm -rf /', executionMode);
    } catch (err: unknown) {
      const msg =
        (err as { response?: { data?: { error?: string } } })?.response?.data?.error ||
        'Blocked by allow-list';
      setBlockTestResult(`403 Forbidden: ${msg}`);
    }
  };

  return (
    <div className="d-flex flex-column gap-3">
      <Card className="shadow-sm border-0">
        <Card.Header className="bg-white py-3">
          <h6 className="mb-0 fw-bold">
            <i className="bi bi-shield-lock me-2 text-primary"></i>Runtime & Privacy
          </h6>
          {status && (
            <small className="text-muted">
              Host: {status.hostOs} ({status.isLinuxHost ? 'Linux native' : 'Snapshot fallback'})
            </small>
          )}
        </Card.Header>
        <Card.Body className="d-flex flex-column gap-3">
          <Form.Group>
            <Form.Label className="small fw-semibold mb-1">Execution Mode</Form.Label>
            <Form.Select
              size="sm"
              value={executionMode}
              onChange={(e) => onChangeExecutionMode(e.target.value)}
            >
              <option value="AUTO">AUTO (Linux live / Windows snapshot)</option>
              <option value="SNAPSHOT">Linux Laptop Snapshot (Root/dmidecode OK)</option>
              <option value="SNAPSHOT_NON_ROOT">Non-Root Linux (dmidecode Permission Denied)</option>
              <option value="LIVE_LINUX">LIVE_LINUX Only (Strict Linux host)</option>
            </Form.Select>
            <Form.Text className="text-muted" style={{ fontSize: '0.74rem' }}>
              Switch to <strong>Non-Root Linux</strong> to test graceful "I don't know" behavior when <code>dmidecode</code> lacks sudo.
            </Form.Text>
          </Form.Group>

          <Form.Group>
            <Form.Label className="small fw-semibold mb-1">Privacy Mode</Form.Label>
            <Form.Select
              size="sm"
              value={privacyMode}
              onChange={(e) => onChangePrivacyMode(e.target.value)}
            >
              <option value="GEMINI_CLOUD">Gemini Tool-Calling (Cloud LLM)</option>
              <option value="LOCAL_ONLY">Local-Only (Zero data leaves machine)</option>
            </Form.Select>
          </Form.Group>

          <div>
            <Button
              variant="outline-danger"
              size="sm"
              className="w-100"
              onClick={handleTestBlockedCommand}
            >
              <i className="bi bi-shield-exclamation me-1"></i>Test Safety Block (<code>rm -rf /</code>)
            </Button>
            {blockTestResult && (
              <Alert variant="success" className="mt-2 mb-0 py-2 small">
                <i className="bi bi-check-circle me-1"></i>
                {blockTestResult}
              </Alert>
            )}
          </div>
        </Card.Body>
      </Card>

      <Card className="shadow-sm border-0">
        <Card.Header className="bg-white py-2">
          <h6 className="mb-0 fw-bold small">
            <i className="bi bi-list-check me-2 text-success"></i>Allow-Listed Read-Only Tools
          </h6>
        </Card.Header>
        <ListGroup variant="flush">
          {status?.allowList.map((tool) => (
            <ListGroup.Item key={tool.toolName} className="py-2">
              <div className="d-flex justify-content-between align-items-center">
                <code className="small fw-bold">{tool.toolName}</code>
                <Badge bg="light" text="dark" className="border" style={{ fontSize: '0.68rem' }}>
                  READ-ONLY
                </Badge>
              </div>
              <div className="text-muted" style={{ fontSize: '0.73rem' }}>
                <code>{tool.command}</code>
              </div>
            </ListGroup.Item>
          ))}
        </ListGroup>
      </Card>
    </div>
  );
};
