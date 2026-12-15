import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  Button,
  Card,
  Col,
  Descriptions,
  Empty,
  Row,
  Space,
  Spin,
  Table,
  Tag,
  Timeline,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { ArrowLeftOutlined, ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { OpsExecutionDetail, UsageRecord } from '../../../shared/types';
import {
  JsonBlock,
  PageHead,
  StatusTag,
  TimeText,
  formatCost,
  formatDuration,
  formatNumber,
} from '../../../shared/ui';

export default function ExecutionDetail() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const [detail, setDetail] = useState<OpsExecutionDetail | null>(null);
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    if (!id) return;
    setLoading(true);
    try {
      const data = await api.get<OpsExecutionDetail>(`/agentops/executions/${id}`);
      setDetail(data);
    } catch (error: any) {
      message.error(error?.message || '执行详情加载失败');
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  const usageTotals = useMemo(() => {
    const list = detail?.usage || [];
    return list.reduce(
      (acc, item) => ({
        prompt: acc.prompt + (item.prompt_tokens || 0),
        completion: acc.completion + (item.completion_tokens || 0),
        total: acc.total + (item.total_tokens || 0),
        cost: acc.cost + (item.estimated_cost || 0),
      }),
      { prompt: 0, completion: 0, total: 0, cost: 0 },
    );
  }, [detail]);

  const usageColumns: TableColumnsType<UsageRecord> = [
    {
      title: '模型',
      dataIndex: 'model_name',
      render: (value: string, record) => (
        <span>
          <b style={{ fontSize: 13 }}>{value}</b>
          <div className="muted">{record.model_provider || '-'}</div>
        </span>
      ),
    },
    { title: 'Prompt', dataIndex: 'prompt_tokens', width: 110, render: (value: number) => formatNumber(value) },
    { title: 'Completion', dataIndex: 'completion_tokens', width: 120, render: (value: number) => formatNumber(value) },
    { title: 'Total', dataIndex: 'total_tokens', width: 110, render: (value: number) => formatNumber(value) },
    {
      title: '预估成本',
      dataIndex: 'estimated_cost',
      width: 120,
      render: (value: number) => <b>{formatCost(value)}</b>,
    },
  ];

  if (loading) {
    return (
      <div className="chart-empty" style={{ paddingTop: 120 }}>
        <Spin size="large" tip="加载执行详情..." />
      </div>
    );
  }

  if (!detail) {
    return <Empty description="执行记录不存在" style={{ paddingTop: 80 }} />;
  }

  return (
    <>
      <PageHead
        title={
          <Space>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/executions')} />
            执行详情
            <StatusTag value={detail.status} />
          </Space>
        }
        desc={<span className="mono">{detail.execution_id}</span>}
        extra={
          <Space>
            {detail.trace_id && (
              <Link to={`/traces?trace_id=${encodeURIComponent(detail.trace_id)}`}>
                <Button>查看 Trace</Button>
              </Link>
            )}
            <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>
              刷新
            </Button>
          </Space>
        }
      />

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={14}>
          <Card title="基础信息">
            <Descriptions
              column={2}
              size="small"
              items={[
                { key: 'status', label: '执行状态', children: <StatusTag value={detail.status} /> },
                {
                  key: 'engine',
                  label: '引擎',
                  children: detail.engine_type ? (
                    <Tag color={detail.engine_type === 'LANGGRAPH' ? 'purple' : 'blue'}>{detail.engine_type}</Tag>
                  ) : (
                    '-'
                  ),
                },
                { key: 'agent', label: 'Agent ID', children: <span className="mono">{detail.agent_id}</span> },
                {
                  key: 'version',
                  label: '版本 ID',
                  children: <span className="mono">{detail.agent_version_id || '-'}</span>,
                },
                { key: 'trace', label: 'Trace ID', children: <span className="mono">{detail.trace_id || '-'}</span> },
                { key: 'user', label: '调用用户', children: <span className="mono">{detail.user_id || '-'}</span> },
                { key: 'session', label: '会话 ID', children: <span className="mono">{detail.session_id || '-'}</span> },
                { key: 'duration', label: '耗时', children: formatDuration(detail.duration_ms) },
                { key: 'started', label: '开始时间', children: <TimeText value={detail.started_at} full /> },
                { key: 'finished', label: '结束时间', children: <TimeText value={detail.finished_at} full /> },
                { key: 'created', label: '创建时间', children: <TimeText value={detail.created_at} full /> },
                {
                  key: 'error',
                  label: '错误码',
                  children: detail.error_code ? <Tag color="red">{detail.error_code}</Tag> : '-',
                },
              ]}
            />
          </Card>
        </Col>
        <Col xs={24} xl={10}>
          <Card title="Token 与成本">
            <div className="ops-hero" style={{ background: 'linear-gradient(135deg,#f5f3ff,#eef2ff)', color: '#0f172a' }}>
              <div className="ops-hero-stats" style={{ marginTop: 0 }}>
                <div className="ops-hero-stat">
                  <div className="k" style={{ color: '#7c3aed' }}>Total Tokens</div>
                  <div className="v" style={{ color: '#0f172a' }}>{formatNumber(usageTotals.total)}</div>
                </div>
                <div className="ops-hero-stat">
                  <div className="k" style={{ color: '#7c3aed' }}>Prompt / Completion</div>
                  <div className="v" style={{ color: '#0f172a', fontSize: 16 }}>
                    {formatNumber(usageTotals.prompt)} / {formatNumber(usageTotals.completion)}
                  </div>
                </div>
                <div className="ops-hero-stat">
                  <div className="k" style={{ color: '#7c3aed' }}>预估成本</div>
                  <div className="v" style={{ color: '#0f172a' }}>{formatCost(usageTotals.cost)}</div>
                </div>
              </div>
            </div>
            <Table<UsageRecord>
              style={{ marginTop: 12 }}
              rowKey={(record) => `${record.model_provider}-${record.model_name}`}
              size="small"
              columns={usageColumns}
              dataSource={detail.usage || []}
              pagination={false}
              locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="无用量记录" /> }}
            />
          </Card>
        </Col>
      </Row>

      <Card title={`事件时间线（${(detail.events || []).length}）`} style={{ marginTop: 16 }} className="event-timeline">
        {(detail.events || []).length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无事件" />
        ) : (
          <Timeline
            items={(detail.events || []).map((event, index) => ({
              color: event.event_type.includes('FAILED')
                ? 'red'
                : event.event_type.includes('COMPLETED') || event.event_type.includes('SUCCEEDED')
                  ? 'green'
                  : 'blue',
              children: (
                <div>
                  <div>
                    <b>{event.event_type}</b>
                    <span className="muted" style={{ marginLeft: 8 }}>
                      <TimeText value={event.created_at} full />
                    </span>
                  </div>
                  <div className="event-payload" style={{ marginTop: 4 }}>
                    {JSON.stringify(event.payload ?? {}, null, 0)}
                  </div>
                </div>
              ),
            }))}
          />
        )}
      </Card>

      <Card title="原始事件 JSON" style={{ marginTop: 16 }}>
        <JsonBlock value={detail.events || []} maxHeight={320} />
      </Card>
    </>
  );
}
