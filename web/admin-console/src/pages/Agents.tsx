import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Button,
  Card,
  Drawer,
  Form,
  Input,
  InputNumber,
  Popconfirm,
  Select,
  Space,
  Table,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { DeleteOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import { useAuth } from '../../../shared/auth';
import type { Paged } from '../../../shared/types';
import type {
  AgentSummary,
  KnowledgeBaseItem,
  ModelItem,
  PluginItem,
  SkillItem,
} from '../../../shared/types';
import { PageHead, StatusTag, TimeText } from '../../../shared/ui';

interface Filters {
  keyword: string;
  status?: string;
  engine?: string;
}

export default function Agents() {
  const { has } = useAuth();
  const canWrite = has('agent:write');
  const navigate = useNavigate();

  const [items, setItems] = useState<AgentSummary[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);
  const [loading, setLoading] = useState(false);
  const [filters, setFilters] = useState<Filters>({ keyword: '' });

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [models, setModels] = useState<ModelItem[]>([]);
  const [skills, setSkills] = useState<SkillItem[]>([]);
  const [plugins, setPlugins] = useState<PluginItem[]>([]);
  const [kbs, setKbs] = useState<KnowledgeBaseItem[]>([]);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const data = await api.get<Paged<AgentSummary>>('/agent-registry/agents', {
        page,
        page_size: pageSize,
        keyword: filters.keyword,
        status: filters.status,
        engine: filters.engine,
      });
      setItems(data?.items || []);
      setTotal(data?.total || 0);
    } catch (error: any) {
      message.error(error?.message || 'Agent 列表加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, pageSize, filters]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => {
    async function loadCatalog() {
      const [modelRes, skillRes, pluginRes, kbRes] = await Promise.allSettled([
        api.get<ModelItem[]>('/agent-registry/models'),
        api.get<SkillItem[]>('/agent-registry/skills'),
        api.get<PluginItem[]>('/agent-registry/plugins'),
        api.get<KnowledgeBaseItem[]>('/agent-registry/knowledge-bases'),
      ]);
      if (modelRes.status === 'fulfilled') setModels(modelRes.value || []);
      if (skillRes.status === 'fulfilled') setSkills(skillRes.value || []);
      if (pluginRes.status === 'fulfilled') setPlugins(pluginRes.value || []);
      if (kbRes.status === 'fulfilled') setKbs(kbRes.value || []);
    }
    loadCatalog();
  }, []);

  const modelOptions = useMemo(
    () =>
      models.map((item) => ({
        value: `${item.provider}::${item.model_name}`,
        label: `${item.provider} / ${item.model_name}`,
      })),
    [models],
  );

  async function handleCreate() {
    const values = await form.validateFields();
    const [provider, model] = String(values.model || '').split('::');
    setSubmitting(true);
    try {
      await api.post('/agent-registry/agents', {
        agent_code: values.agent_code,
        agent_name: values.agent_name,
        description: values.description,
        engine_type: values.engine_type,
        model_config: { provider, model },
        prompt: values.prompt ? { system: values.prompt } : undefined,
        skills: values.skills || [],
        tools: values.tools || [],
        knowledge_bases: values.knowledge_bases || [],
        execution_config: {
          timeout: values.timeout ?? 120,
          max_retries: values.max_retries ?? 2,
        },
      });
      message.success('Agent 创建成功');
      setDrawerOpen(false);
      form.resetFields();
      setPage(1);
      load();
    } catch (error: any) {
      message.error(error?.message || '创建失败');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleDelete(id: string) {
    try {
      await api.del(`/agent-registry/agents/${id}`);
      message.success('Agent 已删除');
      load();
    } catch (error: any) {
      message.error(error?.message || '删除失败');
    }
  }

  const columns: TableColumnsType<AgentSummary> = [
    {
      title: 'Agent',
      dataIndex: 'agent_name',
      render: (_: unknown, record: AgentSummary) => (
        <span>
          <a onClick={() => navigate(`/agents/${record.id}`)} style={{ fontWeight: 600 }}>
            {record.agent_name}
          </a>
          <div className="mono muted">{record.agent_code}</div>
        </span>
      ),
    },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 120,
      render: (value: string) =>
        value ? <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag> : <span className="muted">-</span>,
    },
    {
      title: '当前版本',
      dataIndex: 'current_version',
      width: 110,
      render: (value: string) => (value ? <span className="mono">{value}</span> : <span className="muted">-</span>),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      render: (value: string) => <StatusTag value={value} />,
    },
    {
      title: '版本状态',
      dataIndex: 'publish_status',
      width: 110,
      render: (value: string) => <StatusTag value={value} />,
    },
    {
      title: '更新时间',
      dataIndex: 'updated_at',
      width: 130,
      render: (value: string) => <TimeText value={value} />,
    },
    {
      title: '操作',
      width: 140,
      render: (_: unknown, record: AgentSummary) => (
        <Space size={4}>
          <Button type="link" size="small" onClick={() => navigate(`/agents/${record.id}`)}>
            详情
          </Button>
          {canWrite && (
            <Popconfirm title="确认删除该 Agent？" onConfirm={() => handleDelete(record.id)}>
              <Button type="link" size="small" danger icon={<DeleteOutlined />}>
                删除
              </Button>
            </Popconfirm>
          )}
        </Space>
      ),
    },
  ];

  return (
    <>
      <PageHead
        title="Agent 管理"
        desc="统一 Agent 定义的注册与检索：同一份定义可在 DSH / LangGraph 双引擎上运行。"
        extra={
          canWrite ? (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setDrawerOpen(true)}>
              新建 Agent
            </Button>
          ) : (
            <Tag color="orange">当前角色无 agent:write 权限</Tag>
          )
        }
      />

      <Card>
        <div className="table-toolbar">
          <Input.Search
            allowClear
            placeholder="搜索 Agent 名称或编码"
            style={{ width: 240 }}
            onSearch={(value) => {
              setPage(1);
              setFilters((prev) => ({ ...prev, keyword: value }));
            }}
          />
          <Select
            allowClear
            placeholder="状态"
            style={{ width: 140 }}
            value={filters.status}
            onChange={(value) => {
              setPage(1);
              setFilters((prev) => ({ ...prev, status: value }));
            }}
            options={[
              { value: 'DRAFT', label: '草稿' },
              { value: 'PUBLISHED', label: '已发布' },
              { value: 'OFFLINE', label: '已下线' },
            ]}
          />
          <Select
            allowClear
            placeholder="引擎"
            style={{ width: 150 }}
            value={filters.engine}
            onChange={(value) => {
              setPage(1);
              setFilters((prev) => ({ ...prev, engine: value }));
            }}
            options={[
              { value: 'DSH', label: 'DSH' },
              { value: 'LANGGRAPH', label: 'LangGraph' },
            ]}
          />
          <Button icon={<ReloadOutlined />} onClick={load}>
            刷新
          </Button>
          <span className="muted">共 {total} 个 Agent</span>
        </div>

        <Table<AgentSummary>
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={items}
          pagination={{
            current: page,
            pageSize,
            total,
            showSizeChanger: true,
            showTotal: (value) => `共 ${value} 条`,
            onChange: (nextPage, nextSize) => {
              setPage(nextPage);
              setPageSize(nextSize);
            },
          }}
        />
      </Card>

      <Drawer
        title="新建 Agent"
        width={580}
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        destroyOnClose
        extra={
          <Space>
            <Button onClick={() => setDrawerOpen(false)}>取消</Button>
            <Button type="primary" loading={submitting} onClick={handleCreate}>
              创建
            </Button>
          </Space>
        }
      >
        <Form form={form} layout="vertical" initialValues={{ engine_type: 'DSH', timeout: 120, max_retries: 2 }}>
          <Form.Item name="agent_code" label="Agent 编码" rules={[{ required: true, message: '请输入编码' }]}>
            <Input placeholder="如 customer_service" />
          </Form.Item>
          <Form.Item name="agent_name" label="Agent 名称" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="如 智能客服 Agent" />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={2} placeholder="面向什么场景、解决什么问题" />
          </Form.Item>
          <Form.Item name="engine_type" label="运行引擎" rules={[{ required: true, message: '请选择引擎' }]}>
            <Select
              options={[
                { value: 'DSH', label: 'DSH（平台原生编排）' },
                { value: 'LANGGRAPH', label: 'LangGraph（图编排）' },
              ]}
            />
          </Form.Item>
          <Form.Item name="model" label="模型" rules={[{ required: true, message: '请选择模型' }]}>
            <Select placeholder="从能力目录中选择模型" options={modelOptions} showSearch optionFilterProp="label" />
          </Form.Item>
          <Form.Item name="prompt" label="System Prompt">
            <Input.TextArea rows={3} placeholder="你是……，请按……回答" />
          </Form.Item>
          <Form.Item name="skills" label="技能（skills）">
            <Select
              mode="multiple"
              allowClear
              placeholder="选择已注册技能"
              options={skills.map((item) => ({ value: item.skill_code, label: `${item.skill_name}（${item.skill_code}）` }))}
            />
          </Form.Item>
          <Form.Item name="tools" label="工具 / MCP 插件（tools）">
            <Select
              mode="multiple"
              allowClear
              placeholder="选择已注册插件"
              options={plugins.map((item) => ({
                value: item.plugin_code,
                label: `${item.plugin_name}（${item.plugin_type}）`,
              }))}
            />
          </Form.Item>
          <Form.Item name="knowledge_bases" label="知识库（knowledge_bases）">
            <Select
              mode="multiple"
              allowClear
              placeholder="选择知识库"
              options={kbs.map((item) => ({ value: item.kb_code, label: `${item.kb_name}（${item.kb_code}）` }))}
            />
          </Form.Item>
          <Space size={16} style={{ display: 'flex' }}>
            <Form.Item name="timeout" label="执行超时（秒）">
              <InputNumber min={1} max={3600} style={{ width: 160 }} />
            </Form.Item>
            <Form.Item name="max_retries" label="最大重试次数">
              <InputNumber min={0} max={5} style={{ width: 160 }} />
            </Form.Item>
          </Space>
        </Form>
      </Drawer>
    </>
  );
}
