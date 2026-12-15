import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Empty,
  Form,
  Input,
  InputNumber,
  Modal,
  Row,
  Select,
  Space,
  Spin,
  Table,
  Tabs,
  Tag,
  Timeline,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  CloudUploadOutlined,
  ExperimentOutlined,
  PlayCircleOutlined,
  RocketOutlined,
  SendOutlined,
  StopOutlined,
} from '@ant-design/icons';
import { api, streamSse } from '../../../shared/api';
import { useAuth } from '../../../shared/auth';
import type {
  AgentDefinition,
  AgentDetail,
  AgentVersion,
  ExecutionEvent,
  ExecutionTask,
  TimelineEvent,
  ValidationResult,
} from '../../../shared/types';
import {
  JsonBlock,
  KeyValueList,
  PageHead,
  StatusTag,
  TimeText,
  formatDuration,
} from '../../../shared/ui';

const ACTION_LABELS: Record<string, string> = {
  submit: '提交审批',
  approve: '审批通过',
  publish: '发布',
  offline: '下线',
};

export default function AgentDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const { has } = useAuth();

  const [agent, setAgent] = useState<AgentDetail | null>(null);
  const [definition, setDefinition] = useState<AgentDefinition | null>(null);
  const [timeline, setTimeline] = useState<TimelineEvent[]>([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState('');

  const [validateVersionId, setValidateVersionId] = useState<string>();
  const [validation, setValidation] = useState<ValidationResult | null>(null);
  const [validating, setValidating] = useState(false);

  const [versionOpen, setVersionOpen] = useState(false);
  const [versionSubmitting, setVersionSubmitting] = useState(false);
  const [versionForm] = Form.useForm();

  const [publishOpen, setPublishOpen] = useState(false);
  const [publishSubmitting, setPublishSubmitting] = useState(false);
  const [publishForm] = Form.useForm();

  const [offlineOpen, setOfflineOpen] = useState(false);
  const [offlineForm] = Form.useForm();

  const [question, setQuestion] = useState('');
  const [chat, setChat] = useState<{ role: 'user' | 'assistant'; content: string }[]>([]);
  const [running, setRunning] = useState(false);
  const [execution, setExecution] = useState<ExecutionTask | null>(null);
  const [events, setEvents] = useState<ExecutionEvent[]>([]);
  const [result, setResult] = useState<any>(null);
  const sessionIdRef = useRef('');
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(async () => {
    if (!id) return;
    setLoading(true);
    const [agentRes, definitionRes, timelineRes] = await Promise.allSettled([
      api.get<AgentDetail>(`/agent-registry/agents/${id}`),
      api.get<AgentDefinition>(`/agent-registry/agents/${id}/definition`),
      api.get<TimelineEvent[]>(`/agent-lifecycle/agents/${id}/timeline`),
    ]);
    if (agentRes.status === 'fulfilled') {
      setAgent(agentRes.value);
      setValidateVersionId((prev) => prev || agentRes.value?.versions?.[0]?.id);
    } else {
      message.error(agentRes.reason?.message || 'Agent 详情加载失败');
    }
    if (definitionRes.status === 'fulfilled') setDefinition(definitionRes.value);
    if (timelineRes.status === 'fulfilled') setTimeline(timelineRes.value || []);
    setLoading(false);
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => () => abortRef.current?.abort(), []);

  const versions = agent?.versions || [];
  const versionOptions = versions.map((item) => ({
    value: item.id,
    label: `${item.version} · ${item.engine_type} · ${item.publish_status}`,
  }));

  const latestVersion = versions[0];

  async function runLifecycle(action: 'submit' | 'approve', done: string) {
    setActionLoading(action);
    try {
      await api.post(`/agent-lifecycle/agents/${id}/${action}`);
      message.success(done);
      await load();
    } catch (error: any) {
      message.error(error?.message || '操作失败');
    } finally {
      setActionLoading('');
    }
  }

  async function handleValidate() {
    setValidating(true);
    try {
      const data = await api.post<ValidationResult>(`/agent-registry/agents/${id}/validate`, {
        version_id: validateVersionId,
      });
      setValidation(data);
      if (data?.valid) message.success('校验通过');
      else message.warning('校验未通过，请查看检查项');
    } catch (error: any) {
      message.error(error?.message || '校验失败');
    } finally {
      setValidating(false);
    }
  }

  function openVersionModal() {
    const base = latestVersion;
    versionForm.setFieldsValue({
      engine_type: base?.engine_type || 'DSH',
      engine_version: base?.engine_version || '1.0',
      agent_config: base ? JSON.stringify(base.agent_config || {}, null, 2) : '',
      engine_config: base ? JSON.stringify(base.engine_config || {}, null, 2) : '',
    });
    setVersionOpen(true);
  }

  async function handleCreateVersion() {
    const values = await versionForm.validateFields();
    let agentConfig: unknown;
    let engineConfig: unknown;
    try {
      agentConfig = values.agent_config ? JSON.parse(values.agent_config) : undefined;
    } catch {
      message.error('agent_config 不是合法 JSON');
      return;
    }
    try {
      engineConfig = values.engine_config ? JSON.parse(values.engine_config) : undefined;
    } catch {
      message.error('engine_config 不是合法 JSON');
      return;
    }
    setVersionSubmitting(true);
    try {
      const data = await api.post<{ version: string }>(`/agent-registry/agents/${id}/versions`, {
        version: values.version || undefined,
        engine_type: values.engine_type,
        agent_config: agentConfig,
        engine_config: engineConfig,
      });
      message.success(`版本 ${data?.version} 已创建`);
      setVersionOpen(false);
      versionForm.resetFields();
      await load();
    } catch (error: any) {
      message.error(error?.message || '创建版本失败');
    } finally {
      setVersionSubmitting(false);
    }
  }

  function openPublishModal() {
    const draft = versions.find((item) => item.publish_status !== 'PUBLISHED') || latestVersion;
    publishForm.setFieldsValue({ version_id: draft?.id, traffic_percentage: 100 });
    setPublishOpen(true);
  }

  async function handlePublish() {
    const values = await publishForm.validateFields();
    setPublishSubmitting(true);
    try {
      await api.post(`/agent-lifecycle/agents/${id}/publish`, {
        version_id: values.version_id,
        traffic_percentage: values.traffic_percentage ?? 100,
      });
      message.success('发布成功');
      setPublishOpen(false);
      await load();
    } catch (error: any) {
      message.error(error?.message || '发布失败');
    } finally {
      setPublishSubmitting(false);
    }
  }

  async function handleOffline() {
    const values = await offlineForm.validateFields();
    setActionLoading('offline');
    try {
      await api.post(`/agent-lifecycle/agents/${id}/offline`, { reason: values.reason });
      message.success('Agent 已下线');
      setOfflineOpen(false);
      offlineForm.resetFields();
      await load();
    } catch (error: any) {
      message.error(error?.message || '下线失败');
    } finally {
      setActionLoading('');
    }
  }

  function extractAnswer(payload: any): string {
    if (!payload) return '（无返回结果）';
    if (typeof payload === 'string') return payload;
    if (typeof payload.message === 'string') return payload.message;
    if (typeof payload.output === 'string') return payload.output;
    if (typeof payload.text === 'string') return payload.text;
    if (payload.result !== undefined) return extractAnswer(payload.result);
    return JSON.stringify(payload, null, 2);
  }

  async function handleRun() {
    const text = question.trim();
    if (!text) {
      message.warning('请输入试运行内容');
      return;
    }
    setQuestion('');
    setChat((prev) => [...prev, { role: 'user', content: text }]);
    setEvents([]);
    setResult(null);
    setRunning(true);
    try {
      const task = await api.post<ExecutionTask>('/agent-execution/executions', {
        agent_id: id,
        input: { message: text },
        session_id: sessionIdRef.current || undefined,
      });
      sessionIdRef.current = task.session_id || sessionIdRef.current;
      setExecution(task);

      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      await streamSse(
        `/agent-execution/executions/${task.execution_id}/stream`,
        (event) => {
          if (event.event === 'STREAM_CLOSED') return;
          const payload = event.data || {};
          setEvents((prev) => [
            ...prev,
            {
              seq: payload.seq,
              event_type: payload.event_type || event.event,
              payload: payload.payload,
              created_at: payload.timestamp,
            },
          ]);
        },
        controller.signal,
      );

      const finalResult = await api.get<any>(`/agent-execution/executions/${task.execution_id}/result`);
      setResult(finalResult);
      const answer = finalResult?.error
        ? `执行失败：${finalResult.error}`
        : extractAnswer(finalResult?.result);
      setChat((prev) => [...prev, { role: 'assistant', content: answer }]);
    } catch (error: any) {
      if (error?.name === 'AbortError') return;
      message.error(error?.message || '试运行失败');
      setChat((prev) => [...prev, { role: 'assistant', content: `执行异常：${error?.message || '未知错误'}` }]);
    } finally {
      setRunning(false);
    }
  }

  const versionColumns: TableColumnsType<AgentVersion> = [
    { title: '版本', dataIndex: 'version', width: 100, render: (value: string) => <span className="mono">{value}</span> },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 130,
      render: (value: string, record) => (
        <span>
          <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag>
          <span className="muted">{record.engine_version}</span>
        </span>
      ),
    },
    { title: '状态', dataIndex: 'publish_status', width: 100, render: (value: string) => <StatusTag value={value} /> },
    { title: '创建时间', dataIndex: 'created_at', width: 130, render: (value: string) => <TimeText value={value} /> },
  ];

  const definitionItems = useMemo(() => {
    if (!definition) return [];
    return [
      { key: 'name', label: 'Agent 名称', children: definition.name },
      { key: 'version', label: '当前版本', children: <span className="mono">{definition.agent_version}</span> },
      { key: 'engine', label: '运行引擎', children: `${definition.engine?.type || '-'} v${definition.engine?.version || '-'}` },
      {
        key: 'model',
        label: '模型',
        children: `${definition.model_config?.provider || '-'} / ${definition.model_config?.model || '-'}`,
      },
      {
        key: 'exec',
        label: '执行策略',
        children: `超时 ${definition.execution_config?.timeout ?? '-'}s · 重试 ${definition.execution_config?.max_retries ?? '-'} 次`,
      },
      { key: 'desc', label: '描述', children: definition.description || '-' },
    ];
  }, [definition]);

  if (loading) {
    return (
      <div className="chart-empty" style={{ paddingTop: 120 }}>
        <Spin size="large" tip="加载 Agent 详情..." />
      </div>
    );
  }

  return (
    <>
      <PageHead
        title={
          <Space size={10}>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/agents')} />
            {agent?.agent_name || 'Agent 详情'}
            <StatusTag value={agent?.status} />
          </Space>
        }
        desc={`编码 ${agent?.agent_code || '-'} · 当前版本 ${agent?.current_version || '未发布'} · 引擎 ${agent?.engine_type || '-'}`}
        extra={
          <div className="agent-actions">
            {has('agent:test') && (
              <Button icon={<ExperimentOutlined />} loading={validating} onClick={handleValidate}>
                校验
              </Button>
            )}
            {has('agent:write') && (
              <Button
                icon={<CloudUploadOutlined />}
                loading={actionLoading === 'submit'}
                onClick={() => runLifecycle('submit', '已提交审批')}
              >
                提交审批
              </Button>
            )}
            {has('release:approve') && (
              <Button
                icon={<CheckCircleOutlined />}
                loading={actionLoading === 'approve'}
                onClick={() => runLifecycle('approve', '审批通过')}
              >
                审批
              </Button>
            )}
            {has('release:write') && (
              <>
                <Button type="primary" icon={<RocketOutlined />} onClick={openPublishModal}>
                  发布
                </Button>
                <Button danger icon={<StopOutlined />} onClick={() => setOfflineOpen(true)}>
                  下线
                </Button>
              </>
            )}
          </div>
        }
      />

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={16}>
          <Card title="统一 Agent 定义（Definition）" extra={<Tag color="blue">引擎无关</Tag>}>
            {!definition ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无定义" />
            ) : (
              <>
                <Descriptions column={2} size="small" items={definitionItems} />
                <Tabs
                  size="small"
                  items={[
                    {
                      key: 'prompt',
                      label: 'System Prompt',
                      children: <div className="code-panel">{definition.prompt?.system || '（未配置）'}</div>,
                    },
                    {
                      key: 'refs',
                      label: `技能/工具/知识库（${(definition.skills || []).length}/${(definition.tools || []).length}/${(definition.knowledge_bases || []).length}）`,
                      children: (
                        <Space direction="vertical" size={10} style={{ width: '100%' }}>
                          <div>
                            <div className="muted" style={{ marginBottom: 6 }}>技能 skills</div>
                            {(definition.skills || []).length ? (
                              <Space wrap>
                                {definition.skills.map((item) => (
                                  <Tag key={item} color="cyan">{item}</Tag>
                                ))}
                              </Space>
                            ) : (
                              <span className="muted">未引用技能</span>
                            )}
                          </div>
                          <div>
                            <div className="muted" style={{ marginBottom: 6 }}>工具 tools</div>
                            {(definition.tools || []).length ? (
                              <Space wrap>
                                {definition.tools.map((item) => (
                                  <Tag key={item} color="geekblue">{item}</Tag>
                                ))}
                              </Space>
                            ) : (
                              <span className="muted">未引用工具</span>
                            )}
                          </div>
                          <div>
                            <div className="muted" style={{ marginBottom: 6 }}>知识库 knowledge_bases</div>
                            {(definition.knowledge_bases || []).length ? (
                              <Space wrap>
                                {definition.knowledge_bases.map((item) => (
                                  <Tag key={item} color="gold">{item}</Tag>
                                ))}
                              </Space>
                            ) : (
                              <span className="muted">未引用知识库</span>
                            )}
                          </div>
                        </Space>
                      ),
                    },
                    {
                      key: 'model',
                      label: '模型配置',
                      children: <JsonBlock value={definition.model_config} />,
                    },
                    {
                      key: 'engine',
                      label: '引擎配置',
                      children: <JsonBlock value={definition.engine_config} />,
                    },
                  ]}
                />
              </>
            )}
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <Card title="生命周期时间线" className="timeline-card">
            {timeline.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无生命周记录" />
            ) : (
              <Timeline
                items={timeline.map((item) => ({
                  color:
                    item.action === 'offline'
                      ? 'gray'
                      : item.action === 'publish'
                        ? 'green'
                        : item.action === 'approve'
                          ? 'blue'
                          : 'blue',
                  children: (
                    <div>
                      <div>
                        <b>{ACTION_LABELS[item.action] || item.action}</b>
                        <span className="muted" style={{ marginLeft: 8 }}>
                          <TimeText value={item.created_at} full />
                        </span>
                      </div>
                      <div className="muted">
                        {item.from_status || '-'} → {item.to_status || '-'}
                        {item.detail?.version ? ` · v${item.detail.version}` : ''}
                      </div>
                    </div>
                  ),
                }))}
              />
            )}
          </Card>
          <Card
            title="校验结果"
            style={{ marginTop: 16 }}
            extra={
              <Space size={6}>
                <Select
                  size="small"
                  style={{ width: 190 }}
                  placeholder="选择版本"
                  value={validateVersionId}
                  onChange={setValidateVersionId}
                  options={versionOptions}
                />
                <Button size="small" loading={validating} onClick={handleValidate} disabled={!has('agent:test')}>
                  校验
                </Button>
              </Space>
            }
          >
            {!validation ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="尚未执行校验" />
            ) : (
              <>
                <Alert
                  type={validation.valid ? 'success' : 'warning'}
                  showIcon
                  message={validation.valid ? '全部检查项通过' : '存在未通过的检查项'}
                  style={{ marginBottom: 10 }}
                />
                {validation.checks.map((check) => (
                  <div className="check-row" key={check.name}>
                    <span>
                      <b style={{ fontSize: 12.5 }}>{check.name}</b>
                      <div className="muted">{check.message}</div>
                    </span>
                    <Tag color={check.status === 'PASS' ? 'green' : 'red'}>{check.status}</Tag>
                  </div>
                ))}
              </>
            )}
          </Card>
        </Col>
      </Row>

      <Card
        title="版本列表"
        style={{ marginTop: 16 }}
        extra={
          has('agent:write') ? (
            <Button type="primary" size="small" onClick={openVersionModal}>
              创建版本
            </Button>
          ) : null
        }
      >
        <Table<AgentVersion>
          rowKey="id"
          size="small"
          columns={versionColumns}
          dataSource={versions}
          pagination={false}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无版本" /> }}
        />
      </Card>

      <Card
        title="试运行（AEP 统一执行入口）"
        style={{ marginTop: 16 }}
        extra={<Tag color={execution ? 'green' : 'default'}>{execution ? `执行 ${execution.execution_id.slice(0, 8)}` : '未执行'}</Tag>}
      >
        <Row gutter={[16, 16]}>
          <Col xs={24} xl={13}>
            <div className="chat-scroll">
              {chat.length === 0 && (
                <div className="muted">发送一条消息，查看路由引擎、灰度规则与执行结果。</div>
              )}
              {chat.map((item, index) => (
                <div className={`chat-msg ${item.role}`} key={index}>
                  <span className="chat-avatar">{item.role === 'user' ? '我' : 'A'}</span>
                  <div className="bubble">{item.content}</div>
                </div>
              ))}
            </div>
            <Input.TextArea
              rows={2}
              value={question}
              onChange={(event) => setQuestion(event.target.value)}
              placeholder="例如：帮我查一下订单 A1001 的物流进度"
              disabled={!has('execution:invoke')}
            />
            <div style={{ marginTop: 10, display: 'flex', gap: 8 }}>
              <Button
                type="primary"
                icon={<PlayCircleOutlined />}
                loading={running}
                onClick={handleRun}
                disabled={!has('execution:invoke')}
              >
                运行
              </Button>
              <Button
                icon={<SendOutlined />}
                disabled={!running}
                onClick={() => abortRef.current?.abort()}
              >
                停止接收
              </Button>
              {!has('execution:invoke') && <span className="muted">当前角色无 execution:invoke 权限</span>}
            </div>
          </Col>
          <Col xs={24} xl={11}>
            <div className="soft-panel" style={{ marginBottom: 12 }}>
              <div className="section-title" style={{ fontSize: 13 }}>路由决策</div>
              {execution?.routing ? (
                <div className="routing-panel">
                  <span className="label">匹配规则</span>
                  <span className="value">{execution.routing.matched_rule || '-'}</span>
                  <span className="label">引擎</span>
                  <span className="value">{execution.routing.engine_type || execution.engine_type || '-'}</span>
                  <span className="label">版本</span>
                  <span className="value">{execution.routing.version || '-'}</span>
                  <span className="label">灰度分桶</span>
                  <span className="value">{execution.routing.bucket ?? '-'}</span>
                  <span className="label">执行状态</span>
                  <span className="value">
                    <StatusTag value={execution.status} /> {formatDuration(execution.duration_ms)}
                  </span>
                </div>
              ) : (
                <span className="muted">尚未发起执行</span>
              )}
            </div>
            <div className="section-title" style={{ fontSize: 13 }}>
              实时事件（SSE，共 {events.length} 条）
            </div>
            <div className="event-list">
              {events.length === 0 && <span className="muted">等待引擎事件推送...</span>}
              {events.map((event, index) => (
                <div className="event-row" key={`${event.seq}-${index}`}>
                  <span className="event-seq">{event.seq ?? index + 1}</span>
                  <span className="event-type">{event.event_type}</span>
                  <span className="event-payload">{JSON.stringify(event.payload ?? {})}</span>
                </div>
              ))}
            </div>
            {result && (
              <div style={{ marginTop: 12 }}>
                <div className="section-title" style={{ fontSize: 13 }}>执行结果</div>
                <KeyValueList
                  items={[
                    { key: 'Trace', value: <span className="mono">{result.execution_id}</span> },
                    { key: '状态', value: <StatusTag value={result.status} /> },
                  ]}
                />
                <JsonBlock value={result.result} maxHeight={200} />
              </div>
            )}
          </Col>
        </Row>
      </Card>

      <Modal
        title="创建版本"
        open={versionOpen}
        onCancel={() => setVersionOpen(false)}
        onOk={handleCreateVersion}
        confirmLoading={versionSubmitting}
        okText="创建"
        width={640}
      >
        <Form form={versionForm} layout="vertical">
          <Space size={16} style={{ display: 'flex' }}>
            <Form.Item name="version" label="版本号（留空自动递增）">
              <Input placeholder="如 1.2.0" style={{ width: 220 }} />
            </Form.Item>
            <Form.Item name="engine_type" label="引擎" rules={[{ required: true, message: '请选择引擎' }]}>
              <Select
                style={{ width: 200 }}
                options={[
                  { value: 'DSH', label: 'DSH' },
                  { value: 'LANGGRAPH', label: 'LangGraph' },
                ]}
              />
            </Form.Item>
            <Form.Item name="engine_version" label="引擎版本">
              <Input style={{ width: 140 }} />
            </Form.Item>
          </Space>
          <Form.Item name="agent_config" label="agent_config（JSON）">
            <Input.TextArea rows={8} className="mono" />
          </Form.Item>
          <Form.Item name="engine_config" label="engine_config（JSON）">
            <Input.TextArea rows={5} className="mono" />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="发布 Agent"
        open={publishOpen}
        onCancel={() => setPublishOpen(false)}
        onOk={handlePublish}
        confirmLoading={publishSubmitting}
        okText="发布"
      >
        <Form form={publishForm} layout="vertical">
          <Form.Item name="version_id" label="发布版本" rules={[{ required: true, message: '请选择版本' }]}>
            <Select options={versionOptions} placeholder="选择要发布的版本" />
          </Form.Item>
          <Form.Item name="traffic_percentage" label="初始流量比例（%）">
            <InputNumber min={0} max={100} style={{ width: 200 }} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="下线 Agent"
        open={offlineOpen}
        onCancel={() => setOfflineOpen(false)}
        onOk={handleOffline}
        confirmLoading={actionLoading === 'offline'}
        okText="确认下线"
        okButtonProps={{ danger: true }}
      >
        <Form form={offlineForm} layout="vertical">
          <Form.Item name="reason" label="下线原因" rules={[{ required: true, message: '请填写下线原因' }]}>
            <Input.TextArea rows={3} placeholder="说明下线原因，便于审计追溯" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
