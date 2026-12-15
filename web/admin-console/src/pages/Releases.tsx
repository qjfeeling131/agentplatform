import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Button,
  Card,
  Drawer,
  Empty,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Progress,
  Select,
  Space,
  Switch,
  Table,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import {
  CloudUploadOutlined,
  PlusOutlined,
  ReloadOutlined,
  RollbackOutlined,
} from '@ant-design/icons';
import { api } from '../../../shared/api';
import { useAuth } from '../../../shared/auth';
import type { Paged } from '../../../shared/types';
import type { AgentSummary, ReleaseItem, ReleaseRule } from '../../../shared/types';
import { PageHead, RULE_TYPE_LABELS, StatusTag, TimeText } from '../../../shared/ui';

const RULE_TEMPLATE: Record<string, string> = {
  USER: '{\n  "user_ids": []\n}',
  TENANT: '{\n  "tenant_ids": []\n}',
  PERCENTAGE: '{\n  "percentage": 20\n}',
  VERSION: '{\n  "version": ""\n}',
  DEFAULT: '{}',
};

export default function Releases() {
  const { has } = useAuth();
  const navigate = useNavigate();

  const [releases, setReleases] = useState<ReleaseItem[]>([]);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [filters, setFilters] = useState<{ agent_id?: string; status?: string }>({});
  const [loading, setLoading] = useState(false);

  const [current, setCurrent] = useState<ReleaseItem | null>(null);
  const [rulesOpen, setRulesOpen] = useState(false);
  const [rules, setRules] = useState<ReleaseRule[]>([]);
  const [rulesLoading, setRulesLoading] = useState(false);
  const [ruleModalOpen, setRuleModalOpen] = useState(false);
  const [editingRule, setEditingRule] = useState<ReleaseRule | null>(null);
  const [ruleSubmitting, setRuleSubmitting] = useState(false);
  const [ruleForm] = Form.useForm();

  const [trafficOpen, setTrafficOpen] = useState(false);
  const [trafficForm] = Form.useForm();

  const [rollbackOpen, setRollbackOpen] = useState(false);
  const [rollbackForm] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [releaseRes, agentRes] = await Promise.all([
        api.get<Paged<ReleaseItem>>('/release-manager/releases', {
          page: 1,
          page_size: 100,
          agent_id: filters.agent_id,
          status: filters.status,
        }),
        api.get<Paged<AgentSummary>>('/agent-registry/agents', { page: 1, page_size: 100 }),
      ]);
      setReleases(releaseRes?.items || []);
      setAgents(agentRes?.items || []);
    } catch (error: any) {
      message.error(error?.message || '发布记录加载失败');
    } finally {
      setLoading(false);
    }
  }, [filters]);

  useEffect(() => {
    load();
  }, [load]);

  const agentOptions = useMemo(
    () => agents.map((item) => ({ value: item.id, label: `${item.agent_name}（${item.agent_code}）` })),
    [agents],
  );

  const agentName = useCallback(
    (agentId: string) => agents.find((item) => item.id === agentId)?.agent_name || agentId.slice(0, 8),
    [agents],
  );

  async function openRules(record: ReleaseItem) {
    setCurrent(record);
    setRulesOpen(true);
    await loadRules(record.id);
  }

  async function loadRules(releaseId: string) {
    setRulesLoading(true);
    try {
      const data = await api.get<ReleaseItem>(`/release-manager/releases/${releaseId}`);
      setRules(data?.rules || []);
    } catch (error: any) {
      message.error(error?.message || '规则加载失败');
    } finally {
      setRulesLoading(false);
    }
  }

  function openRuleModal(rule?: ReleaseRule) {
    setEditingRule(rule || null);
    if (rule) {
      ruleForm.setFieldsValue({
        rule_type: rule.rule_type,
        priority: rule.priority,
        enabled: rule.enabled,
        rule_config: JSON.stringify(rule.rule_config || {}, null, 2),
      });
    } else {
      ruleForm.setFieldsValue({
        rule_type: 'PERCENTAGE',
        priority: 100,
        enabled: true,
        rule_config: RULE_TEMPLATE.PERCENTAGE,
      });
    }
    setRuleModalOpen(true);
  }

  async function saveRule() {
    if (!current) return;
    const values = await ruleForm.validateFields();
    let ruleConfig: unknown;
    try {
      ruleConfig = JSON.parse(values.rule_config || '{}');
    } catch {
      message.error('rule_config 不是合法 JSON');
      return;
    }
    setRuleSubmitting(true);
    try {
      if (editingRule) {
        await api.put(`/release-manager/releases/${current.id}/rules/${editingRule.id}`, {
          rule_config: ruleConfig,
          priority: values.priority ?? 100,
          enabled: values.enabled ?? true,
        });
        message.success('规则已更新');
      } else {
        await api.post(`/release-manager/releases/${current.id}/rules`, {
          rule_type: values.rule_type,
          rule_config: ruleConfig,
          priority: values.priority ?? 100,
          enabled: values.enabled ?? true,
        });
        message.success('规则已新增');
      }
      setRuleModalOpen(false);
      await loadRules(current.id);
    } catch (error: any) {
      message.error(error?.message || '规则保存失败');
    } finally {
      setRuleSubmitting(false);
    }
  }

  async function toggleRule(rule: ReleaseRule, enabled: boolean) {
    if (!current) return;
    try {
      await api.put(`/release-manager/releases/${current.id}/rules/${rule.id}`, {
        rule_config: rule.rule_config,
        priority: rule.priority,
        enabled,
      });
      message.success(enabled ? '规则已启用' : '规则已停用');
      await loadRules(current.id);
    } catch (error: any) {
      message.error(error?.message || '规则更新失败');
    }
  }

  async function deleteRule(rule: ReleaseRule) {
    if (!current) return;
    try {
      await api.del(`/release-manager/releases/${current.id}/rules/${rule.id}`);
      message.success('规则已删除');
      await loadRules(current.id);
    } catch (error: any) {
      message.error(error?.message || '规则删除失败');
    }
  }

  function openTraffic(record: ReleaseItem) {
    setCurrent(record);
    trafficForm.setFieldsValue({ traffic_percentage: record.traffic_percentage });
    setTrafficOpen(true);
  }

  async function saveTraffic() {
    if (!current) return;
    const values = await trafficForm.validateFields();
    try {
      await api.put(`/release-manager/releases/${current.id}`, {
        traffic_percentage: values.traffic_percentage,
      });
      message.success('流量已调整');
      setTrafficOpen(false);
      load();
    } catch (error: any) {
      message.error(error?.message || '流量调整失败');
    }
  }

  async function promote(record: ReleaseItem) {
    try {
      await api.post(`/release-manager/releases/${record.id}/promote`);
      message.success('已全量提升（100%）');
      load();
      if (current?.id === record.id) loadRules(record.id);
    } catch (error: any) {
      message.error(error?.message || '提升失败');
    }
  }

  function openRollback(record: ReleaseItem) {
    setCurrent(record);
    rollbackForm.resetFields();
    setRollbackOpen(true);
  }

  async function submitRollback() {
    if (!current) return;
    const values = await rollbackForm.validateFields();
    try {
      await api.post(`/release-manager/releases/${current.id}/rollback`, { reason: values.reason });
      message.success('已回滚');
      setRollbackOpen(false);
      load();
      if (current) loadRules(current.id);
    } catch (error: any) {
      message.error(error?.message || '回滚失败');
    }
  }

  const columns: TableColumnsType<ReleaseItem> = [
    {
      title: 'Agent',
      dataIndex: 'agent_id',
      render: (value: string) => (
        <a onClick={() => navigate(`/agents/${value}`)} style={{ fontWeight: 600 }}>
          {agentName(value)}
        </a>
      ),
    },
    {
      title: '版本',
      dataIndex: 'version',
      width: 100,
      render: (value: string, record) => (
        <span className="mono">{value || record.release_config?.version || '-'}</span>
      ),
    },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 120,
      render: (value: string) => (value ? <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag> : '-'),
    },
    {
      title: '状态',
      dataIndex: 'release_status',
      width: 110,
      render: (value: string) => <StatusTag value={value} />,
    },
    {
      title: '流量',
      dataIndex: 'traffic_percentage',
      width: 150,
      render: (value: number) => (
        <Progress percent={value} size="small" strokeColor={value >= 100 ? '#16a34a' : '#2563eb'} />
      ),
    },
    {
      title: '规则',
      dataIndex: 'rules',
      width: 90,
      render: (value: ReleaseRule[]) => <Tag color="geekblue">{(value || []).length} 条</Tag>,
    },
    { title: '创建时间', dataIndex: 'created_at', width: 130, render: (value: string) => <TimeText value={value} /> },
    {
      title: '操作',
      width: 250,
      render: (_: unknown, record: ReleaseItem) => (
        <Space size={2} wrap>
          <Button type="link" size="small" onClick={() => openRules(record)}>
            规则
          </Button>
          {has('release:write') && (
            <Button type="link" size="small" onClick={() => openTraffic(record)}>
              调整流量
            </Button>
          )}
          {has('release:approve') && (
            <Popconfirm title="提升为全量（100%）？" onConfirm={() => promote(record)}>
              <Button type="link" size="small" icon={<CloudUploadOutlined />}>
                提升
              </Button>
            </Popconfirm>
          )}
          {has('release:rollback') && (
            <Button type="link" size="small" danger icon={<RollbackOutlined />} onClick={() => openRollback(record)}>
              回滚
            </Button>
          )}
        </Space>
      ),
    },
  ];

  const ruleColumns: TableColumnsType<ReleaseRule> = [
    {
      title: '规则类型',
      dataIndex: 'rule_type',
      width: 110,
      render: (value: string) => <Tag color="blue">{RULE_TYPE_LABELS[value] || value}</Tag>,
    },
    { title: '优先级', dataIndex: 'priority', width: 80 },
    {
      title: '规则配置',
      dataIndex: 'rule_config',
      render: (value: Record<string, any>) => <span className="mono">{JSON.stringify(value || {})}</span>,
    },
    {
      title: '启用',
      dataIndex: 'enabled',
      width: 80,
      render: (value: boolean, record) => (
        <Switch size="small" checked={value} disabled={!has('release:write')} onChange={(checked) => toggleRule(record, checked)} />
      ),
    },
    {
      title: '操作',
      width: 130,
      render: (_: unknown, record) => (
        <Space size={2}>
          <Button type="link" size="small" disabled={!has('release:write')} onClick={() => openRuleModal(record)}>
            编辑
          </Button>
          <Popconfirm title="删除该规则？" onConfirm={() => deleteRule(record)}>
            <Button type="link" size="small" danger disabled={!has('release:write')}>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <>
      <PageHead
        title="发布管理"
        desc="按发布记录管理灰度流量与路由规则：支持指定用户、租户、比例、版本与默认规则，命中后按优先级路由到对应引擎版本。"
        extra={
          <Button icon={<ReloadOutlined />} onClick={load}>
            刷新
          </Button>
        }
      />

      <Card>
        <div className="table-toolbar">
          <Select
            allowClear
            showSearch
            optionFilterProp="label"
            placeholder="按 Agent 筛选"
            style={{ width: 280 }}
            value={filters.agent_id}
            onChange={(value) => setFilters((prev) => ({ ...prev, agent_id: value }))}
            options={agentOptions}
          />
          <Select
            allowClear
            placeholder="发布状态"
            style={{ width: 160 }}
            value={filters.status}
            onChange={(value) => setFilters((prev) => ({ ...prev, status: value }))}
            options={[
              { value: 'ACTIVE', label: '生效中' },
              { value: 'PAUSED', label: '已暂停' },
              { value: 'ROLLED_BACK', label: '已回滚' },
            ]}
          />
          <span className="muted">共 {releases.length} 条发布记录</span>
        </div>
        <Table<ReleaseItem>
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={releases}
          pagination={{ pageSize: 10, showTotal: (value) => `共 ${value} 条` }}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无发布记录" /> }}
        />
      </Card>

      <Drawer
        title={`灰度规则 · ${current ? agentName(current.agent_id) : ''}${current?.version ? ` v${current.version}` : ''}`}
        width={720}
        open={rulesOpen}
        onClose={() => setRulesOpen(false)}
        extra={
          has('release:write') ? (
            <Button type="primary" icon={<PlusOutlined />} onClick={() => openRuleModal()}>
              新增规则
            </Button>
          ) : null
        }
      >
        {current && (
          <div className="soft-panel" style={{ marginBottom: 14 }}>
            <Space wrap size={20}>
              <span>
                当前流量：<b>{current.traffic_percentage}%</b>
              </span>
              <span>
                状态：<StatusTag value={current.release_status} />
              </span>
              <span>
                引擎：<Tag color="blue">{current.engine_type || '-'}</Tag>
              </span>
            </Space>
          </div>
        )}
        <Table<ReleaseRule>
          rowKey="id"
          size="small"
          loading={rulesLoading}
          columns={ruleColumns}
          dataSource={rules}
          pagination={false}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无规则" /> }}
        />
        <div className="muted" style={{ marginTop: 12 }}>
          规则按优先级升序匹配，命中即路由；PERCENTAGE 使用租户 + 用户 + Agent 的稳定分桶，保证同一用户结果一致。
        </div>
      </Drawer>

      <Modal
        title={editingRule ? '编辑规则' : '新增规则'}
        open={ruleModalOpen}
        onCancel={() => setRuleModalOpen(false)}
        onOk={saveRule}
        confirmLoading={ruleSubmitting}
        okText="保存"
      >
        <Form form={ruleForm} layout="vertical">
          <Form.Item name="rule_type" label="规则类型" rules={[{ required: true, message: '请选择规则类型' }]}>
            <Select
              disabled={!!editingRule}
              onChange={(value) => {
                if (!editingRule) ruleForm.setFieldsValue({ rule_config: RULE_TEMPLATE[value] || '{}' });
              }}
              options={Object.keys(RULE_TYPE_LABELS).map((key) => ({
                value: key,
                label: `${RULE_TYPE_LABELS[key]}（${key}）`,
              }))}
            />
          </Form.Item>
          <Form.Item name="priority" label="优先级（数字越小越先匹配）">
            <InputNumber min={0} max={9999} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="rule_config" label="规则配置（JSON）" rules={[{ required: true, message: '请填写配置' }]}>
            <Input.TextArea rows={6} className="mono" />
          </Form.Item>
          <Form.Item name="enabled" label="是否启用" valuePropName="checked">
            <Switch />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="调整灰度流量"
        open={trafficOpen}
        onCancel={() => setTrafficOpen(false)}
        onOk={saveTraffic}
        okText="保存"
      >
        <Form form={trafficForm} layout="vertical">
          <Form.Item name="traffic_percentage" label="流量比例（0-100）" rules={[{ required: true, message: '请输入比例' }]}>
            <InputNumber min={0} max={100} style={{ width: 200 }} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="回滚发布"
        open={rollbackOpen}
        onCancel={() => setRollbackOpen(false)}
        onOk={submitRollback}
        okText="确认回滚"
        okButtonProps={{ danger: true }}
      >
        <Form form={rollbackForm} layout="vertical">
          <Form.Item name="reason" label="回滚原因" rules={[{ required: true, message: '请填写回滚原因' }]}>
            <Input.TextArea rows={3} placeholder="说明回滚原因，将写入审计" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
