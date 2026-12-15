import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Button, Card, Col, Empty, Row, Select, Space, Table, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { Paged } from '../../../shared/types';
import type { AgentSummary, OpsAgentMetric } from '../../../shared/types';
import { PageHead, formatCost, formatDuration, formatNumber, formatPercent } from '../../../shared/ui';

export default function Agents() {
  const [days, setDays] = useState(30);
  const [items, setItems] = useState<OpsAgentMetric[]>([]);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    const [metricRes, agentRes] = await Promise.allSettled([
      api.get<OpsAgentMetric[]>('/agentops/agents', { days }),
      api.get<Paged<AgentSummary>>('/agent-registry/agents', { page: 1, page_size: 100 }),
    ]);
    if (metricRes.status === 'fulfilled') setItems(metricRes.value || []);
    else message.error(metricRes.reason?.message || 'Agent 指标加载失败');
    if (agentRes.status === 'fulfilled') setAgents(agentRes.value?.items || []);
    setLoading(false);
  }, [days]);

  useEffect(() => {
    load();
  }, [load]);

  const nameMap = useMemo(() => {
    const map: Record<string, string> = {};
    agents.forEach((item) => {
      map[item.id] = item.agent_name;
    });
    return map;
  }, [agents]);

  const nameOf = (id: string) => nameMap[id] || id.slice(0, 8);

  const bySuccess = useMemo(
    () => [...items].sort((a, b) => b.success_rate - a.success_rate).slice(0, 8),
    [items],
  );
  const byCost = useMemo(
    () => [...items].sort((a, b) => b.estimated_cost - a.estimated_cost).slice(0, 8),
    [items],
  );
  const maxCost = Math.max(1, ...byCost.map((item) => item.estimated_cost || 0));

  const columns: TableColumnsType<OpsAgentMetric> = [
    {
      title: 'Agent',
      dataIndex: 'agent_id',
      render: (value: string) => (
        <Link to={`/executions?agent_id=${value}`} style={{ fontWeight: 600 }}>
          {nameOf(value)}
        </Link>
      ),
    },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 120,
      render: (value: string) =>
        value ? <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag> : '-',
    },
    { title: '执行次数', dataIndex: 'total', width: 110, render: (value: number) => formatNumber(value) },
    {
      title: '成功率',
      dataIndex: 'success_rate',
      width: 120,
      render: (value: number) => (
        <span style={{ color: value >= 0.9 ? '#16a34a' : value >= 0.7 ? '#d97706' : '#dc2626', fontWeight: 600 }}>
          {formatPercent(value)}
        </span>
      ),
    },
    { title: '平均耗时', dataIndex: 'avg_duration_ms', width: 120, render: (value: number) => formatDuration(value) },
    { title: 'Token', dataIndex: 'total_tokens', width: 130, render: (value: number) => formatNumber(value) },
    {
      title: '成本',
      dataIndex: 'estimated_cost',
      width: 120,
      render: (value: number) => <b>{formatCost(value)}</b>,
    },
  ];

  return (
    <>
      <PageHead
        title="Agent 表现"
        desc={`近 ${days} 天各 Agent 的执行量、成功率、耗时与成本，用于评估质量与资源投入。`}
        extra={
          <Space>
            <Select
              value={days}
              style={{ width: 130 }}
              onChange={setDays}
              options={[
                { value: 7, label: '近 7 天' },
                { value: 14, label: '近 14 天' },
                { value: 30, label: '近 30 天' },
              ]}
            />
            <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>
              刷新
            </Button>
          </Space>
        }
      />

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={12}>
          <Card title="成功率排行">
            {bySuccess.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无数据" />}
            {bySuccess.map((item, index) => (
              <div className="rank-row" key={`${item.agent_id}-${item.engine_type}`}>
                <span className="rank-idx">{index + 1}</span>
                <div className="rank-body">
                  <div className="rank-title">
                    {nameOf(item.agent_id)}
                    <span className="muted" style={{ marginLeft: 6 }}>
                      {item.total} 次
                    </span>
                  </div>
                  <div className="rank-bar">
                    <i
                      style={{
                        width: `${Math.min(100, item.success_rate * 100)}%`,
                        background: item.success_rate >= 0.9 ? '#16a34a' : '#d97706',
                      }}
                    />
                  </div>
                </div>
                <span className="rank-value">{formatPercent(item.success_rate)}</span>
              </div>
            ))}
          </Card>
        </Col>
        <Col xs={24} xl={12}>
          <Card title="成本排行">
            {byCost.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无数据" />}
            {byCost.map((item, index) => (
              <div className="rank-row" key={`${item.agent_id}-${item.engine_type}-cost`}>
                <span className="rank-idx">{index + 1}</span>
                <div className="rank-body">
                  <div className="rank-title">
                    {nameOf(item.agent_id)}
                    <span className="muted" style={{ marginLeft: 6 }}>
                      {formatNumber(item.total_tokens)} tokens
                    </span>
                  </div>
                  <div className="rank-bar">
                    <i
                      style={{
                        width: `${Math.max(2, (item.estimated_cost / maxCost) * 100)}%`,
                        background: '#7c3aed',
                      }}
                    />
                  </div>
                </div>
                <span className="rank-value">{formatCost(item.estimated_cost)}</span>
              </div>
            ))}
          </Card>
        </Col>
      </Row>

      <Card title="全部指标" style={{ marginTop: 16 }}>
        <Table<OpsAgentMetric>
          rowKey={(record) => `${record.agent_id}-${record.engine_type}`}
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={items}
          pagination={false}
        />
      </Card>
    </>
  );
}
