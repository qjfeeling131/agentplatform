import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Button, Card, Col, Descriptions, Empty, Progress, Row, Space, Spin, Table, Tag } from 'antd';
import type { TableColumnsType } from 'antd';
import {
  ApiOutlined,
  AppstoreOutlined,
  ClusterOutlined,
  DeploymentUnitOutlined,
  RocketOutlined,
  SafetyCertificateOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { Paged } from '../../../shared/types';
import type { AgentSummary, CatalogSummary, EngineInfo, PublishedAgent, TenantInfo } from '../../../shared/types';
import { MetricCard, PageHead, StatusTag, TimeText, formatNumber } from '../../../shared/ui';

export default function Dashboard() {
  const navigate = useNavigate();
  const [tenant, setTenant] = useState<TenantInfo | null>(null);
  const [catalog, setCatalog] = useState<CatalogSummary | null>(null);
  const [published, setPublished] = useState<PublishedAgent[]>([]);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [engines, setEngines] = useState<EngineInfo[]>([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let alive = true;
    async function load() {
      setLoading(true);
      const [tenantRes, catalogRes, publishedRes, agentsRes, enginesRes] = await Promise.allSettled([
        api.get<TenantInfo>('/tenants/current'),
        api.get<CatalogSummary>('/agent-registry/catalog'),
        api.get<PublishedAgent[]>('/agent-lifecycle/published'),
        api.get<Paged<AgentSummary>>('/agent-registry/agents', { page: 1, page_size: 100 }),
        api.get<EngineInfo[]>('/agent-execution/engines'),
      ]);
      if (!alive) return;
      if (tenantRes.status === 'fulfilled') setTenant(tenantRes.value);
      else setError(tenantRes.reason?.message || '租户信息加载失败');
      if (catalogRes.status === 'fulfilled') setCatalog(catalogRes.value);
      if (publishedRes.status === 'fulfilled') setPublished(publishedRes.value || []);
      if (agentsRes.status === 'fulfilled') setAgents(agentsRes.value?.items || []);
      if (enginesRes.status === 'fulfilled') setEngines(enginesRes.value || []);
      setLoading(false);
    }
    load();
    return () => {
      alive = false;
    };
  }, []);

  const agentNameMap = useMemo(() => {
    const map: Record<string, string> = {};
    agents.forEach((item) => {
      map[item.id] = item.agent_name;
    });
    return map;
  }, [agents]);

  const columns: TableColumnsType<PublishedAgent> = [
    {
      title: 'Agent',
      dataIndex: 'agent_id',
      render: (value: string) => agentNameMap[value] || <span className="mono">{value.slice(0, 8)}</span>,
    },
    {
      title: '版本',
      dataIndex: 'version',
      width: 90,
      render: (value: string) => <Tag className="version-tag">{value}</Tag>,
    },
    { title: '引擎', dataIndex: 'engine_type', width: 110, render: (value: string) => <Tag color="blue">{value}</Tag> },
    { title: '状态', dataIndex: 'publish_status', width: 100, render: (value: string) => <StatusTag value={value} /> },
    { title: '发布时间', dataIndex: 'published_at', width: 130, render: (value: string) => <TimeText value={value} /> },
    {
      title: '操作',
      width: 90,
      render: (_: unknown, record: PublishedAgent) => (
        <Button type="link" size="small" onClick={() => navigate(`/agents/${record.agent_id}`)}>
          查看
        </Button>
      ),
    },
  ];

  if (loading) {
    return (
      <div className="chart-empty" style={{ paddingTop: 120 }}>
        <Spin size="large" tip="加载概览数据..." />
      </div>
    );
  }

  return (
    <>
      <PageHead
        title="平台仪表盘"
        desc="租户空间、能力资产与近期发布的整体视图，快速进入日常管理动作。"
        extra={
          <Space>
            <Button icon={<DeploymentUnitOutlined />} onClick={() => navigate('/agents')}>
              管理 Agent
            </Button>
            <Button type="primary" icon={<RocketOutlined />} onClick={() => navigate('/releases')}>
              发布管理
            </Button>
          </Space>
        }
      />

      {error && <Alert type="warning" showIcon message={error} style={{ marginBottom: 16 }} />}

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="Agent 总数"
            value={formatNumber(catalog?.agents)}
            hint="统一 Agent 定义注册量"
            tone="blue"
            icon={<DeploymentUnitOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="模型接入"
            value={formatNumber(catalog?.models)}
            hint="已注册模型供应商与模型"
            tone="violet"
            icon={<ApiOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="Skill / 插件"
            value={`${formatNumber(catalog?.skills)} / ${formatNumber(catalog?.plugins)}`}
            hint="可复用技能与 Tool/MCP 插件"
            tone="green"
            icon={<ThunderboltOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="知识库"
            value={formatNumber(catalog?.knowledge_bases)}
            hint={`租户成员 ${formatNumber(tenant?.member_count)} 人`}
            tone="orange"
            icon={<AppstoreOutlined />}
          />
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} xl={15}>
          <Card
            title="租户空间"
            extra={<Tag color="blue">{tenant?.isolation_mode || '-'}</Tag>}
            style={{ height: '100%' }}
          >
            <Descriptions column={2} size="small" items={[
              { key: 'name', label: '租户名称', children: tenant?.tenant_name || '-' },
              { key: 'code', label: '租户编码', children: tenant?.tenant_code || '-' },
              { key: 'status', label: '状态', children: <StatusTag value={tenant?.status} /> },
              { key: 'mode', label: '隔离模式', children: tenant?.isolation_mode || '-' },
              { key: 'level', label: '隔离等级', children: tenant?.policy?.isolation_level || '-' },
              {
                key: 'rls',
                label: 'RLS 行级隔离',
                children: tenant?.policy?.rls_enabled ? <Tag color="green">已开启</Tag> : <Tag>未开启</Tag>,
              },
              { key: 'members', label: '活跃成员', children: formatNumber(tenant?.member_count) },
              { key: 'desc', label: '策略说明', children: tenant?.policy?.description || '-' },
            ]} />
          </Card>
        </Col>
        <Col xs={24} xl={9}>
          <Card title="租户配额" style={{ height: '100%' }}>
            {(tenant?.quotas || []).length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无配额配置" />}
            {(tenant?.quotas || []).map((quota) => {
              const percent = quota.quota ? Math.min(100, Math.round((quota.used / quota.quota) * 100)) : 0;
              return (
                <div key={quota.resource_type} style={{ marginBottom: 12 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12.5, marginBottom: 4 }}>
                    <span style={{ color: '#64748b' }}>{quota.resource_type}</span>
                    <span style={{ color: '#0f172a' }}>
                      {formatNumber(quota.used)} / {formatNumber(quota.quota)}
                    </span>
                  </div>
                  <Progress percent={percent} showInfo={false} strokeColor="#2563eb" />
                </div>
              );
            })}
          </Card>
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} xl={15}>
          <Card title="近期发布" extra={<Button type="link" onClick={() => navigate('/releases')}>全部发布</Button>}>
            <Table<PublishedAgent>
              rowKey="agent_id"
              size="small"
              columns={columns}
              dataSource={published}
              pagination={false}
              locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="还没有发布记录" /> }}
            />
          </Card>
        </Col>
        <Col xs={24} xl={9}>
          <Card title="引擎适配状态" extra={<ClusterOutlined style={{ color: '#94a3b8' }} />} style={{ marginBottom: 16 }}>
            {engines.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="未获取到引擎信息" />}
            {engines.map((engine) => (
              <div className="check-row" key={engine.engine}>
                <span>
                  <Tag color={engine.engine === 'LANGGRAPH' ? 'purple' : 'blue'}>{engine.engine}</Tag>
                  <span className="muted">{engine.adapter}</span>
                </span>
                {engine.available ? <Tag color="green">可用</Tag> : <Tag color="red">不可用</Tag>}
              </div>
            ))}
          </Card>
          <Card title="快捷入口">
            <div className="quick-grid">
              <div className="quick-action" onClick={() => navigate('/agents')}>
                <span className="quick-icon" style={{ background: '#eff6ff', color: '#1d4ed8' }}>
                  <DeploymentUnitOutlined />
                </span>
                <span>
                  <b style={{ fontSize: 13 }}>新建 Agent</b>
                  <div className="muted">定义模型、技能与工具</div>
                </span>
              </div>
              <div className="quick-action" onClick={() => navigate('/catalog')}>
                <span className="quick-icon" style={{ background: '#f5f3ff', color: '#7c3aed' }}>
                  <AppstoreOutlined />
                </span>
                <span>
                  <b style={{ fontSize: 13 }}>维护能力目录</b>
                  <div className="muted">模型 / Skill / 插件 / 知识库</div>
                </span>
              </div>
              <div className="quick-action" onClick={() => navigate('/releases')}>
                <span className="quick-icon" style={{ background: '#ecfdf5', color: '#15803d' }}>
                  <RocketOutlined />
                </span>
                <span>
                  <b style={{ fontSize: 13 }}>灰度与回滚</b>
                  <div className="muted">流量规则、提升与回滚</div>
                </span>
              </div>
              <div className="quick-action" onClick={() => navigate('/governance')}>
                <span className="quick-icon" style={{ background: '#fffbeb', color: '#b45309' }}>
                  <SafetyCertificateOutlined />
                </span>
                <span>
                  <b style={{ fontSize: 13 }}>治理与审计</b>
                  <div className="muted">用户、配额与操作留痕</div>
                </span>
              </div>
            </div>
          </Card>
        </Col>
      </Row>
    </>
  );
}
