import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Alert, Button, Card, Empty, Input, Space, Spin, Table, Tag, Timeline } from 'antd';
import type { TableColumnsType } from 'antd';
import { SearchOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { OpsExecution, TraceDetail } from '../../../shared/types';
import { PageHead, StatusTag, TimeText, formatDuration } from '../../../shared/ui';

export default function Traces() {
  const [searchParams, setSearchParams] = useSearchParams();
  const query = searchParams.get('trace_id') || '';
  const [input, setInput] = useState(query);
  const [trace, setTrace] = useState<TraceDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const fetchTrace = useCallback(async (traceId: string) => {
    setLoading(true);
    setError('');
    try {
      const data = await api.get<TraceDetail>(`/agentops/traces/${encodeURIComponent(traceId)}`);
      setTrace(data);
    } catch (reason: any) {
      setTrace(null);
      setError(reason?.message || 'Trace 查询失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setInput(query);
    if (query) {
      fetchTrace(query);
    } else {
      setTrace(null);
      setError('');
    }
  }, [query, fetchTrace]);

  const columns: TableColumnsType<OpsExecution> = [
    {
      title: '执行 ID',
      dataIndex: 'execution_id',
      width: 220,
      render: (value: string) => (
        <Link to={`/executions/${value}`} className="mono">
          {value.slice(0, 12)}
        </Link>
      ),
    },
    { title: '状态', dataIndex: 'status', width: 110, render: (value: string) => <StatusTag value={value} /> },
    {
      title: '引擎',
      dataIndex: 'engine_type',
      width: 120,
      render: (value: string) => (value ? <Tag color={value === 'LANGGRAPH' ? 'purple' : 'blue'}>{value}</Tag> : '-'),
    },
    { title: '耗时', dataIndex: 'duration_ms', width: 110, render: (value: number) => formatDuration(value) },
    { title: 'Agent', dataIndex: 'agent_id', render: (value: string) => <span className="mono">{value.slice(0, 8)}</span> },
    { title: '创建时间', dataIndex: 'created_at', width: 140, render: (value: string) => <TimeText value={value} full /> },
  ];

  return (
    <>
      <PageHead
        title="Trace 查询"
        desc="输入 trace_id 还原一次请求在平台内的完整执行链路：涉及的所有执行任务与事件链。"
      />

      <Card className="trace-input-card">
        <Space.Compact style={{ width: '100%', maxWidth: 640 }}>
          <Input
            size="large"
            placeholder="输入 trace_id，如 trace_xxxxxxxxxxxx"
            value={input}
            onChange={(event) => setInput(event.target.value)}
            onPressEnter={() => setSearchParams(input.trim() ? { trace_id: input.trim() } : {})}
          />
          <Button
            type="primary"
            size="large"
            icon={<SearchOutlined />}
            onClick={() => setSearchParams(input.trim() ? { trace_id: input.trim() } : {})}
          >
            查询
          </Button>
        </Space.Compact>
        <div className="muted" style={{ marginTop: 10 }}>
          提示：在执行列表或执行详情中可以跳转到本页，也可直接粘贴后端返回的 trace_id。
        </div>
      </Card>

      {error && <Alert type="warning" showIcon message={error} style={{ marginTop: 16 }} />}

      {loading && (
        <div className="chart-empty" style={{ paddingTop: 60 }}>
          <Spin tip="查询中..." />
        </div>
      )}

      {!loading && trace && (
        <>
          <Card title="关联执行" style={{ marginTop: 16 }} extra={<span className="mono muted">{trace.trace_id}</span>}>
            <Table<OpsExecution>
              rowKey="execution_id"
              size="small"
              columns={columns}
              dataSource={trace.executions || []}
              pagination={false}
              locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="该 Trace 无执行记录" /> }}
            />
          </Card>

          <Card
            title={`事件链（${(trace.events || []).length}）`}
            style={{ marginTop: 16 }}
            className="event-timeline"
          >
            {(trace.events || []).length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无事件" />
            ) : (
              <Timeline
                items={(trace.events || []).map((event, index) => ({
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
        </>
      )}

      {!loading && !trace && !error && (
        <Card style={{ marginTop: 16 }}>
          <Empty description="输入 trace_id 后开始查询" />
        </Card>
      )}
    </>
  );
}
