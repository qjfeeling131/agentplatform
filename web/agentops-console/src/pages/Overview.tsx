import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Button, Card, Col, Empty, Row, Select, Space, Spin, Tag } from 'antd';
import {
  AlertOutlined,
  ApiOutlined,
  ClockCircleOutlined,
  DollarOutlined,
  ReloadOutlined,
  RocketOutlined,
  TeamOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { api } from '../../../shared/api';
import type { OpsAlert, OpsDailyMetric, OpsOverview } from '../../../shared/types';
import {
  LEVEL_COLORS,
  LineChart,
  MetricCard,
  PageHead,
  formatCost,
  formatDuration,
  formatNumber,
  formatPercent,
} from '../../../shared/ui';

export default function Overview() {
  const navigate = useNavigate();
  const [days, setDays] = useState(30);
  const [overview, setOverview] = useState<OpsOverview | null>(null);
  const [metrics, setMetrics] = useState<OpsDailyMetric[]>([]);
  const [alerts, setAlerts] = useState<OpsAlert[]>([]);
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    setLoading(true);
    const [overviewRes, metricsRes, alertsRes] = await Promise.allSettled([
      api.get<OpsOverview>('/agentops/overview', { days }),
      api.get<OpsDailyMetric[]>('/agentops/metrics', { days }),
      api.get<OpsAlert[]>('/agentops/alerts'),
    ]);
    if (overviewRes.status === 'fulfilled') setOverview(overviewRes.value);
    if (metricsRes.status === 'fulfilled') setMetrics(metricsRes.value || []);
    if (alertsRes.status === 'fulfilled') setAlerts(alertsRes.value || []);
    setLoading(false);
  }, [days]);

  useEffect(() => {
    load();
  }, [load]);

  if (loading && !overview) {
    return (
      <div className="chart-empty" style={{ paddingTop: 120 }}>
        <Spin size="large" tip="加载运营指标..." />
      </div>
    );
  }

  const currency = overview?.currency || 'USD';

  return (
    <>
      <PageHead
        title="运营总览"
        desc={`近 ${days} 天的执行质量、性能与成本概览，数据来自 AEP 统一执行与 AgentOps 归档。`}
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

      <div className="ops-hero" style={{ marginBottom: 16 }}>
        <h3>执行健康度</h3>
        <p>
          共执行 {formatNumber(overview?.executions)} 次，成功 {formatNumber(overview?.succeeded)} 次，失败{' '}
          {formatNumber(overview?.failed)} 次；P95 时延 {formatDuration(overview?.p95_duration_ms)}，Token 消耗{' '}
          {formatNumber(overview?.total_tokens)}，预估成本 {formatCost(overview?.estimated_cost, currency)}。
        </p>
        <div className="ops-hero-stats">
          <div className="ops-hero-stat">
            <div className="k">成功率</div>
            <div className="v">{formatPercent(overview?.success_rate)}</div>
          </div>
          <div className="ops-hero-stat">
            <div className="k">活跃 Agent</div>
            <div className="v">{formatNumber(overview?.active_agents)}</div>
          </div>
          <div className="ops-hero-stat">
            <div className="k">活跃用户</div>
            <div className="v">{formatNumber(overview?.active_users)}</div>
          </div>
          <div className="ops-hero-stat">
            <div className="k">平均耗时</div>
            <div className="v">{formatDuration(overview?.avg_duration_ms)}</div>
          </div>
        </div>
      </div>

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="执行总量"
            value={formatNumber(overview?.executions)}
            hint={`成功 ${formatNumber(overview?.succeeded)} · 失败 ${formatNumber(overview?.failed)}`}
            tone="blue"
            icon={<ThunderboltOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="成功率"
            value={formatPercent(overview?.success_rate)}
            hint={`近 ${overview?.period_days ?? days} 天`}
            tone="green"
            icon={<RocketOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="平均耗时"
            value={formatDuration(overview?.avg_duration_ms)}
            hint={`P50 ${formatDuration(overview?.p50_duration_ms)} · P95 ${formatDuration(overview?.p95_duration_ms)} · P99 ${formatDuration(overview?.p99_duration_ms)}`}
            tone="violet"
            icon={<ClockCircleOutlined />}
          />
        </Col>
        <Col xs={24} sm={12} xl={6}>
          <MetricCard
            label="预估成本"
            value={formatCost(overview?.estimated_cost, currency)}
            hint={`Token ${formatNumber(overview?.total_tokens)}（P ${formatNumber(overview?.prompt_tokens)} / C ${formatNumber(overview?.completion_tokens)}）`}
            tone="orange"
            icon={<DollarOutlined />}
          />
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} xl={16}>
          <Card
            title="执行趋势"
            extra={<span className="muted">{metrics.length} 天</span>}
          >
            {metrics.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无趋势数据" />
            ) : (
              <LineChart
                labels={metrics.map((item) => item.day)}
                height={260}
                series={[
                  { name: '总执行', color: '#7c3aed', values: metrics.map((item) => item.total), area: true },
                  { name: '成功', color: '#16a34a', values: metrics.map((item) => item.succeeded), dashed: true },
                  { name: '失败', color: '#dc2626', values: metrics.map((item) => item.failed), dashed: true },
                ]}
              />
            )}
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <Card title="引擎对比" extra={<ApiOutlined style={{ color: '#94a3b8' }} />} style={{ height: '100%' }}>
            {(overview?.engines || []).length === 0 && (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无引擎数据" />
            )}
            {(overview?.engines || []).map((engine) => (
              <div className="engine-card" key={engine.engine}>
                <div className="engine-head">
                  <span>
                    <Tag color={engine.engine === 'LANGGRAPH' ? 'purple' : 'blue'}>{engine.engine}</Tag>
                  </span>
                  <span className="muted">{formatNumber(engine.total)} 次</span>
                </div>
                <div className="engine-metrics">
                  <div>
                    成功率
                    <b>{formatPercent(engine.success_rate)}</b>
                  </div>
                  <div>
                    平均耗时
                    <b>{formatDuration(engine.avg_duration_ms)}</b>
                  </div>
                  <div>
                    成功数
                    <b>{formatNumber(engine.succeeded)}</b>
                  </div>
                </div>
              </div>
            ))}
            <Button block style={{ marginTop: 12 }} onClick={() => navigate('/agents')}>
              查看 Agent 表现
            </Button>
          </Card>
        </Col>
      </Row>

      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} xl={12}>
          <Card title="告警" extra={<AlertOutlined style={{ color: '#94a3b8' }} />}>
            {alerts.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无告警" />}
            {alerts.map((alert) => (
              <div className="alert-row" key={`${alert.level}-${alert.name}`}>
                <Tag color={LEVEL_COLORS[alert.level] || 'default'} style={{ marginTop: 2 }}>
                  {alert.level}
                </Tag>
                <div>
                  <div className="title">{alert.name}</div>
                  <div className="detail">{alert.detail}</div>
                </div>
              </div>
            ))}
          </Card>
        </Col>
        <Col xs={24} xl={12}>
          <Card title="日 Token 与成本" extra={<TeamOutlined style={{ color: '#94a3b8' }} />}>
            {metrics.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无用量数据" />
            ) : (
              <div>
                {metrics
                  .slice(-7)
                  .reverse()
                  .map((item) => (
                    <div className="check-row" key={item.day}>
                      <span className="mono">{item.day}</span>
                      <span>
                        <span className="muted" style={{ marginRight: 12 }}>
                          {formatNumber(item.tokens)} tokens
                        </span>
                        <b>{formatCost(item.cost, currency)}</b>
                      </span>
                    </div>
                  ))}
                <Button block style={{ marginTop: 12 }} onClick={() => navigate('/usage')}>
                  查看用量明细
                </Button>
              </div>
            )}
          </Card>
        </Col>
      </Row>
    </>
  );
}
