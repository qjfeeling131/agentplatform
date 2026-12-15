import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Button, Card, Input, Select, Space, Table, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { Paged } from '../../../shared/types';
import type { AgentSummary, OpsExecution } from '../../../shared/types';
import { PageHead, StatusTag, TimeText, formatDuration } from '../../../shared/ui';

export default function Executions() {
  const navigate = useNavigate();
  const [items, setItems] = useState<OpsExecution[]>([]);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);
  const [loading, setLoading] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [filters, setFilters] = useState<{ status?: string; engine?: string; agent_id?: string }>({});

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [execRes, agentRes] = await Promise.all([
        api.get<Paged<OpsExecution>>('/agentops/executions', {
          page,
          page_size: pageSize,
          status: filters.status,
          engine: filters.engine,
          agent_id: filters.agent_id,
        }),
        api.get<Paged<AgentSummary>>('/agent-registry/agents', { page: 1, page_size: 100 }),
      ]);
      setItems(execRes?.items || []);
      setTotal(execRes?.total || 0);
      setAgents(agentRes?.items || []);
    } catch (error: any) {
      message.error(error?.message || '执行列表加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, pageSize, filters]);

  useEffect(() => {
    load();
  }, [load]);

  const agentName = useMemo(() => {
    const map: Record<string, string> = {};
    agents.forEach((item) => {
      map[item.id] = item.agent_name;
    });
    return (id: string) => map[id] || id.slice(0, 8);
  }, [agents]);

  const rows = keyword
    ? items.filter(
        (item) =>
          item.execution_id.includes(keyword) ||
          (item.trace_id || '').includes(keyword) ||
          agentName(item.agent_id).includes(keyword),
      )
    : items;

  const columns: TableColumnsType<OpsExecution> = [
    {
      title: '执行 ID',
      dataIndex: 'execution_id',
      width: 150,
      render: (value: string) => (
        <Link to={`/executions/${value}`} className="mono">
          {value.slice(0, 8)}
        </Link>
      ),
    },
    {
      title: 'Agent',
      dataIndex: 'agent_id',
      render: (value: string) => agentName(value),
    },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 120,
      render: (value: string) =>
        value ? <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag> : '-',
    },
    { title: '状态', dataIndex: 'status', width: 110, render: (value: string) => <StatusTag value={value} /> },
    { title: '耗时', dataIndex: 'duration_ms', width: 110, render: (value: number) => formatDuration(value) },
    {
      title: 'Trace',
      dataIndex: 'trace_id',
      width: 160,
      render: (value: string) =>
        value ? (
          <Link to={`/traces?trace_id=${encodeURIComponent(value)}`} className="mono">
            {value.slice(0, 14)}
          </Link>
        ) : (
          '-'
        ),
    },
    { title: '创建时间', dataIndex: 'created_at', width: 140, render: (value: string) => <TimeText value={value} /> },
    {
      title: '操作',
      width: 90,
      render: (_: unknown, record) => (
        <Button type="link" size="small" onClick={() => navigate(`/executions/${record.execution_id}`)}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <>
      <PageHead
        title="执行追踪"
        desc="查看平台内每一次 Agent 执行的状态、耗时、引擎与 Trace，点击进入事件链与用量明细。"
        extra={
          <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>
            刷新
          </Button>
        }
      />

      <Card>
        <div className="table-toolbar">
          <Input
            allowClear
            placeholder="按执行 ID / Trace / Agent 过滤当前页"
            style={{ width: 280 }}
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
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
              { value: 'SUCCEEDED', label: '成功' },
              { value: 'FAILED', label: '失败' },
              { value: 'RUNNING', label: '运行中' },
              { value: 'PENDING', label: '待执行' },
              { value: 'CANCELLED', label: '已取消' },
            ]}
          />
          <Select
            allowClear
            placeholder="引擎"
            style={{ width: 140 }}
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
          <Select
            allowClear
            showSearch
            optionFilterProp="label"
            placeholder="Agent"
            style={{ width: 240 }}
            value={filters.agent_id}
            onChange={(value) => {
              setPage(1);
              setFilters((prev) => ({ ...prev, agent_id: value }));
            }}
            options={agents.map((item) => ({ value: item.id, label: `${item.agent_name}（${item.agent_code}）` }))}
          />
          <span className="muted">共 {total} 条执行记录</span>
        </div>

        <Table<OpsExecution>
          rowKey="execution_id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={rows}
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
    </>
  );
}
