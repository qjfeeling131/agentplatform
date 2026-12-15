import { useCallback, useEffect, useState } from 'react';
import { Button, Card, Form, Input, Modal, Select, Space, Table, Tabs, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import { useAuth } from '../../../shared/auth';
import type {
  CatalogSummary,
  KnowledgeBaseItem,
  ModelItem,
  PluginItem,
  SkillItem,
} from '../../../shared/types';
import { PageHead } from '../../../shared/ui';

type CatalogKind = 'models' | 'skills' | 'plugins' | 'knowledge-bases';

const ENDPOINT: Record<CatalogKind, string> = {
  models: '/agent-registry/models',
  skills: '/agent-registry/skills',
  plugins: '/agent-registry/plugins',
  'knowledge-bases': '/agent-registry/knowledge-bases',
};

export default function Catalog() {
  const { has } = useAuth();
  const canWrite = has('catalog:write');

  const [models, setModels] = useState<ModelItem[]>([]);
  const [skills, setSkills] = useState<SkillItem[]>([]);
  const [plugins, setPlugins] = useState<PluginItem[]>([]);
  const [kbs, setKbs] = useState<KnowledgeBaseItem[]>([]);
  const [summary, setSummary] = useState<CatalogSummary | null>(null);
  const [loading, setLoading] = useState(false);

  const [activeKey, setActiveKey] = useState<CatalogKind>('models');
  const [modalOpen, setModalOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    const [modelRes, skillRes, pluginRes, kbRes, summaryRes] = await Promise.allSettled([
      api.get<ModelItem[]>('/agent-registry/models'),
      api.get<SkillItem[]>('/agent-registry/skills'),
      api.get<PluginItem[]>('/agent-registry/plugins'),
      api.get<KnowledgeBaseItem[]>('/agent-registry/knowledge-bases'),
      api.get<CatalogSummary>('/agent-registry/catalog'),
    ]);
    if (modelRes.status === 'fulfilled') setModels(modelRes.value || []);
    if (skillRes.status === 'fulfilled') setSkills(skillRes.value || []);
    if (pluginRes.status === 'fulfilled') setPlugins(pluginRes.value || []);
    if (kbRes.status === 'fulfilled') setKbs(kbRes.value || []);
    if (summaryRes.status === 'fulfilled') setSummary(summaryRes.value);
    setLoading(false);
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  function openModal() {
    form.resetFields();
    form.setFieldsValue({ plugin_type: 'TOOL' });
    setModalOpen(true);
  }

  async function handleCreate() {
    const values = await form.validateFields();
    setSubmitting(true);
    try {
      if (activeKey === 'models') {
        await api.post(ENDPOINT.models, {
          provider: values.provider,
          model_name: values.model_name,
          api_base: values.api_base,
        });
      } else if (activeKey === 'skills') {
        await api.post(ENDPOINT.skills, {
          skill_code: values.skill_code,
          skill_name: values.skill_name,
          description: values.description,
        });
      } else if (activeKey === 'plugins') {
        await api.post(ENDPOINT.plugins, {
          plugin_code: values.plugin_code,
          plugin_name: values.plugin_name,
          plugin_type: values.plugin_type,
          endpoint: values.endpoint,
        });
      } else {
        await api.post(ENDPOINT['knowledge-bases'], {
          kb_code: values.kb_code,
          kb_name: values.kb_name,
          description: values.description,
        });
      }
      message.success('新增成功');
      setModalOpen(false);
      form.resetFields();
      load();
    } catch (error: any) {
      message.error(error?.message || '新增失败');
    } finally {
      setSubmitting(false);
    }
  }

  const modelColumns: TableColumnsType<ModelItem> = [
    { title: '供应商', dataIndex: 'provider', width: 160, render: (value: string) => <Tag color="blue">{value}</Tag> },
    { title: '模型', dataIndex: 'model_name', render: (value: string) => <span className="mono">{value}</span> },
    { title: 'API Base', dataIndex: 'api_base', render: (value: string) => <span className="muted">{value || '-'}</span> },
    { title: '状态', dataIndex: 'status', width: 110, render: (value: string) => <Tag color="green">{value || 'ACTIVE'}</Tag> },
  ];

  const skillColumns: TableColumnsType<SkillItem> = [
    { title: 'Skill 编码', dataIndex: 'skill_code', width: 200, render: (value: string) => <span className="mono">{value}</span> },
    { title: '名称', dataIndex: 'skill_name', width: 180 },
    { title: '描述', dataIndex: 'description' },
    { title: '版本', dataIndex: 'version', width: 90, render: (value: string) => <Tag>{value || '-'}</Tag> },
  ];

  const pluginColumns: TableColumnsType<PluginItem> = [
    { title: '插件编码', dataIndex: 'plugin_code', width: 180, render: (value: string) => <span className="mono">{value}</span> },
    { title: '名称', dataIndex: 'plugin_name', width: 180 },
    {
      title: '类型',
      dataIndex: 'plugin_type',
      width: 100,
      render: (value: string) => <Tag color={value === 'MCP' ? 'purple' : 'geekblue'}>{value}</Tag>,
    },
    { title: 'Endpoint', dataIndex: 'endpoint', render: (value: string) => <span className="muted">{value || '-'}</span> },
  ];

  const kbColumns: TableColumnsType<KnowledgeBaseItem> = [
    { title: '知识库编码', dataIndex: 'kb_code', width: 200, render: (value: string) => <span className="mono">{value}</span> },
    { title: '名称', dataIndex: 'kb_name', width: 180 },
    { title: '描述', dataIndex: 'description' },
    {
      title: '文档数',
      dataIndex: 'document_count',
      width: 100,
      render: (value: number) => <Tag color="gold">{value ?? 0}</Tag>,
    },
  ];

  const modalTitle = {
    models: '新增模型',
    skills: '新增 Skill',
    plugins: '新增 Tool / MCP 插件',
    'knowledge-bases': '新增知识库',
  }[activeKey];

  return (
    <>
      <PageHead
        title="能力目录"
        desc={`统一注册可复用的模型、Skill、工具插件与知识库，供 Agent 定义引用。当前：模型 ${summary?.models ?? 0} · Skill ${summary?.skills ?? 0} · 插件 ${summary?.plugins ?? 0} · 知识库 ${summary?.knowledge_bases ?? 0}`}
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load}>
              刷新
            </Button>
            {canWrite ? (
              <Button type="primary" icon={<PlusOutlined />} onClick={openModal}>
                {modalTitle}
              </Button>
            ) : (
              <Tag color="orange">当前角色无 catalog:write 权限</Tag>
            )}
          </Space>
        }
      />

      <Card>
        <Tabs
          activeKey={activeKey}
          onChange={(key) => setActiveKey(key as CatalogKind)}
          items={[
            {
              key: 'models',
              label: `模型（${models.length}）`,
              children: (
                <Table<ModelItem> rowKey="id" size="middle" loading={loading} columns={modelColumns} dataSource={models} pagination={false} />
              ),
            },
            {
              key: 'skills',
              label: `Skill（${skills.length}）`,
              children: (
                <Table<SkillItem> rowKey="id" size="middle" loading={loading} columns={skillColumns} dataSource={skills} pagination={false} />
              ),
            },
            {
              key: 'plugins',
              label: `Tool / MCP 插件（${plugins.length}）`,
              children: (
                <Table<PluginItem> rowKey="id" size="middle" loading={loading} columns={pluginColumns} dataSource={plugins} pagination={false} />
              ),
            },
            {
              key: 'knowledge-bases',
              label: `知识库（${kbs.length}）`,
              children: (
                <Table<KnowledgeBaseItem> rowKey="id" size="middle" loading={loading} columns={kbColumns} dataSource={kbs} pagination={false} />
              ),
            },
          ]}
        />
      </Card>

      <Modal
        title={modalTitle}
        open={modalOpen}
        onCancel={() => setModalOpen(false)}
        onOk={handleCreate}
        confirmLoading={submitting}
        okText="新增"
        destroyOnClose
      >
        <Form form={form} layout="vertical" preserve={false}>
          {activeKey === 'models' && (
            <>
              <Form.Item name="provider" label="供应商" rules={[{ required: true, message: '请输入供应商' }]}>
                <Input placeholder="如 deepseek / dashscope / openai" />
              </Form.Item>
              <Form.Item name="model_name" label="模型名称" rules={[{ required: true, message: '请输入模型名称' }]}>
                <Input placeholder="如 deepseek-chat" />
              </Form.Item>
              <Form.Item name="api_base" label="API Base">
                <Input placeholder="https://api.deepseek.com" />
              </Form.Item>
            </>
          )}
          {activeKey === 'skills' && (
            <>
              <Form.Item name="skill_code" label="Skill 编码" rules={[{ required: true, message: '请输入编码' }]}>
                <Input placeholder="如 order_query" />
              </Form.Item>
              <Form.Item name="skill_name" label="Skill 名称" rules={[{ required: true, message: '请输入名称' }]}>
                <Input placeholder="如 订单查询" />
              </Form.Item>
              <Form.Item name="description" label="描述">
                <Input.TextArea rows={2} placeholder="技能做什么、输入输出是什么" />
              </Form.Item>
            </>
          )}
          {activeKey === 'plugins' && (
            <>
              <Form.Item name="plugin_code" label="插件编码" rules={[{ required: true, message: '请输入编码' }]}>
                <Input placeholder="如 order_api" />
              </Form.Item>
              <Form.Item name="plugin_name" label="插件名称" rules={[{ required: true, message: '请输入名称' }]}>
                <Input placeholder="如 订单系统 API" />
              </Form.Item>
              <Form.Item name="plugin_type" label="插件类型" rules={[{ required: true, message: '请选择类型' }]}>
                <Select
                  options={[
                    { value: 'TOOL', label: 'TOOL（工具接口）' },
                    { value: 'MCP', label: 'MCP（模型上下文协议）' },
                  ]}
                />
              </Form.Item>
              <Form.Item name="endpoint" label="Endpoint">
                <Input placeholder="https://mcp.example.com/crm" />
              </Form.Item>
            </>
          )}
          {activeKey === 'knowledge-bases' && (
            <>
              <Form.Item name="kb_code" label="知识库编码" rules={[{ required: true, message: '请输入编码' }]}>
                <Input placeholder="如 product_manual" />
              </Form.Item>
              <Form.Item name="kb_name" label="知识库名称" rules={[{ required: true, message: '请输入名称' }]}>
                <Input placeholder="如 产品手册" />
              </Form.Item>
              <Form.Item name="description" label="描述">
                <Input.TextArea rows={2} placeholder="知识库覆盖的内容范围" />
              </Form.Item>
            </>
          )}
        </Form>
      </Modal>
    </>
  );
}
