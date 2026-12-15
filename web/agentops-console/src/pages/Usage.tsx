import { useCallback, useEffect, useMemo, useState } from 'react';
import { Button, Card, Col, Empty, Row, Select, Space, Table, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { OpsDailyMetric, UsageByModel, UsageReport } from '../../../shared/types';
import {
  BarChart,
  MetricCard,
  PageHead,
  formatCost,
  formatNumber,
} from '../../../shared/ui';

export default function Usage() {
  const [days, setDays] = useState(30);
  const [report, setReport] = useState<UsageReport | null>(null);
  const [metrics, setMetrics] = useState<OpsDailyMetric[]>([]);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    const [usageRes, metricsRes] = await Promise.allSettled([
      api.get<UsageReport>('/agentops/usage', { days }),
      api.get<OpsDailyMetric[]>('/agentops/metrics', { days: 14 }),
    ]);
    if (usageRes.status === 'fulfilled') setReport(usageRes.value);
    else message.error(usageRes.reason?.message || '用量加载失败');
    if (metricsRes.status === 'fulfilled') setMetrics(metricsRes.value || []);
    setLoading(false);
  }, [days]);

  useEffect(() => {
    load();
  }, [load]);

  const totals = useMemo(() => {
    const rows = report?.by_model || [];
    return {
      calls: rows.reduce((sum, item) => sum + (item.calls || 0), 0),
      models: rows.length,
      prompt: rows.reduce((sum, item) => sum + (item.prompt_tokens || 0), 0),
      completion: rows.reduce((sum, item) => sum + (item.completion_tokens || 0), 0),
    };
  }, [report]);

  const currency = report?.currency || 'USD';

  const columns: TableColumnsType<UsageByModel> = [
    { title: '供应商', dataIndex: 'provider', width: 150, render: (value: string) => <Tag color="blue">{value}</Tag> },
    { title: '模型', dataIndex: 'model', width: 190, render: (value: string) => <span className="mono">{value}</span> },
    { title: '调用次数', dataIndex: 'calls', width: 110, render: (value: number) => formatNumber(value) },
    { title: 'Prompt Tokens', dataIndex: 'prompt_tokens', width: 140, render: (value: number) => formatNumber(value) },
    {
      title: 'Completion Tokens',
      dataIndex: 'completion_tokens',
      width: 160,
      render: (value: number) => formatNumber(value),
    },
    {
      title: 'Total Tokens',
      dataIndex: 'total_tokens',
      width: 140,
      render: (value: number) => <b>{formatNumber(value)}</b>,
    },
    {
      title: '预估成本',
      dataIndex: 'cost',
      width: 130,
      render: (value: number) => <b style={{ color: '#7c3aed' }}>{formatCost(value, currency)}</b>,
    },
  ];

  const dailyCost = metrics.slice(-14).map((item) => ({ label: item.day, value: item.cost }));

  return (
    <>
      <PageHead
        title="Token 与成本"
        desc={`按模型拆解 Prompt / Completion 用量与预估成本，帮助判断模型性价比与预算消耗。`}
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
        <Col xs={24} sm={12} xl={6}>
          <MetricCard label="总 Token" value={formatNumber(report?.total_tokens)} hint={`近 ${days} 天累计`} tone="violet" />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="预估成本"
            value={formatCost(report?.total_cost, currency)}
            hint="按模型单价估算"
            tone="orange"
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="模型调用"
            value={formatNumber(totals.calls)}
            hint={`${totals.models} 个模型参与`}
            tone="blue"
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="Prompt / Completion"
            value={`${formatNumber(totals.prompt)} / ${formatNumber(totals.completion)}`}
            hint="输入与输出 Token 占比"
            tone="green"
          />
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} xl={16}>
          <Card title="按模型用量与成本">
            <Table<UsageByModel>
              rowKey={(record) => `${record.provider}-${record.model}`}
              size="middle"
              loading={loading}
              columns={columns}
              dataSource={report?.by_model || []}
              pagination={false}
              locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无用量数据" /> }}
            />
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <Card title="近 14 天日成本" style={{ height: '100%' }}>
            {dailyCost.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无成本数据" />
            ) : (
              <>
                <BarChart
                  items={dailyCost}
                  height={220}
                  color="#7c3aed"
                  formatter={(value) => formatCost(value, currency)}
                />
                <div className="muted" style={{ marginTop: 10 }}>
                  最高日成本 {formatCost(Math.max(...dailyCost.map((item) => item.value)), currency)}
                </div>
              </>
            )}
          </Card>
        </Col>
      </Row>
    </>
  );
}
