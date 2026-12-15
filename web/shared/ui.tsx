/** 共享 UI 小工具：状态标签、指标卡、页头、折线/柱状图、时间与格式化。 */
import { useId } from 'react';
import type { ReactNode } from 'react';
import { Card, Space, Tag, Tooltip, Typography } from 'antd';
import {
  CheckCircleFilled,
  ClockCircleFilled,
  CloseCircleFilled,
  MinusCircleFilled,
  RocketFilled,
  SyncOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';

const { Text } = Typography;

const STATUS_MAP: Record<string, [string, string]> = {
  DRAFT: ['草稿', 'default'],
  PUBLISHED: ['已发布', 'green'],
  OFFLINE: ['已下线', 'default'],
  SUBMITTED: ['待审批', 'orange'],
  APPROVED: ['已审批', 'blue'],
  DEPRECATED: ['已废弃', 'default'],
  ACTIVE: ['生效中', 'green'],
  PAUSED: ['已暂停', 'orange'],
  ROLLED_BACK: ['已回滚', 'purple'],
  PENDING_APPROVAL: ['待审批', 'orange'],
  ENABLED: ['已启用', 'green'],
  DISABLED: ['已停用', 'red'],
  PENDING: ['待执行', 'default'],
  QUEUED: ['排队中', 'blue'],
  RUNNING: ['运行中', 'processing'],
  SUCCEEDED: ['成功', 'success'],
  FAILED: ['失败', 'red'],
  CANCELLED: ['已取消', 'default'],
};

export function statusLabel(value?: string): string {
  if (!value) return '-';
  return STATUS_MAP[value]?.[0] ?? value;
}

export function StatusTag({ value }: { value?: string }) {
  if (!value) return <Text type="secondary">-</Text>;
  const [label, color] = STATUS_MAP[value] ?? [value, 'default'];
  const icon =
    value === 'PUBLISHED' || value === 'ACTIVE' || value === 'SUCCEEDED' || value === 'APPROVED' ? (
      <CheckCircleFilled />
    ) : value === 'FAILED' || value === 'DISABLED' ? (
      <CloseCircleFilled />
    ) : value === 'RUNNING' ? (
      <SyncOutlined spin />
    ) : value === 'SUBMITTED' || value === 'PENDING_APPROVAL' || value === 'QUEUED' ? (
      <ClockCircleFilled />
    ) : value === 'ROLLED_BACK' ? (
      <RocketFilled />
    ) : value === 'CANCELLED' || value === 'OFFLINE' ? (
      <MinusCircleFilled />
    ) : undefined;
  return (
    <Tag color={color} icon={icon} bordered={false} style={{ borderRadius: 999, paddingInline: 10 }}>
      {label}
    </Tag>
  );
}

export function PageHead({
  title,
  desc,
  extra,
}: {
  title: ReactNode;
  desc?: ReactNode;
  extra?: ReactNode;
}) {
  return (
    <div className="page-head">
      <div>
        <h1>{title}</h1>
        {desc && <p>{desc}</p>}
      </div>
      {extra && <Space wrap>{extra}</Space>}
    </div>
  );
}

export function MetricCard({
  label,
  value,
  suffix,
  hint,
  tone = 'blue',
  icon,
}: {
  label: string;
  value: ReactNode;
  suffix?: string;
  hint?: ReactNode;
  tone?: 'blue' | 'green' | 'orange' | 'violet';
  icon?: ReactNode;
}) {
  return (
    <Card className={`metric-card tone-${tone}`}>
      <div className="metric-head">
        <span>{label}</span>
        {icon && <span className="metric-icon">{icon}</span>}
      </div>
      <div className="metric-value">
        {value}
        {suffix && <span className="metric-suffix">{suffix}</span>}
      </div>
      {hint && <div className="metric-hint">{hint}</div>}
    </Card>
  );
}

export interface ChartSeries {
  name: string;
  color: string;
  values: number[];
  dashed?: boolean;
  area?: boolean;
}

export function LineChart({
  labels,
  series,
  height = 220,
  showLegend = true,
}: {
  labels: string[];
  series: ChartSeries[];
  height?: number;
  showLegend?: boolean;
}) {
  const gradientId = useId().replace(/:/g, '');
  const width = 760;
  const padX = 38;
  const padY = 20;
  const innerW = width - padX * 2;
  const innerH = height - padY * 2;
  const max = Math.max(5, ...series.flatMap((item) => item.values.map((value) => Number(value) || 0)));
  const count = Math.max(1, labels.length);
  const stepX = count > 1 ? innerW / (count - 1) : innerW;
  const x = (index: number) => (count > 1 ? padX + index * stepX : padX + innerW / 2);
  const y = (value: number) => padY + innerH - ((Number(value) || 0) / max) * innerH;
  const lineOf = (values: number[]) =>
    values.map((value, index) => `${index === 0 ? 'M' : 'L'}${x(index)},${y(value)}`).join(' ');
  const step = Math.max(1, Math.ceil(count / 7));

  if (!labels.length) return <div className="chart-empty">暂无数据</div>;

  return (
    <div className="trend-wrap">
      <svg viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" style={{ width: '100%', height }}>
        <defs>
          <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor={series[0]?.color || '#2563eb'} stopOpacity="0.26" />
            <stop offset="100%" stopColor={series[0]?.color || '#2563eb'} stopOpacity="0.02" />
          </linearGradient>
        </defs>
        {[0, 0.25, 0.5, 0.75, 1].map((ratio) => (
          <line
            key={ratio}
            x1={padX}
            x2={width - padX}
            y1={padY + innerH * ratio}
            y2={padY + innerH * ratio}
            stroke="#eef2f7"
            strokeWidth="1"
          />
        ))}
        {series.map((item, index) =>
          item.area && item.values.length ? (
            <path
              key={`area-${item.name}`}
              d={`${lineOf(item.values)} L${x(item.values.length - 1)},${padY + innerH} L${x(0)},${padY + innerH} Z`}
              fill={`url(#${gradientId})`}
              opacity={index === 0 ? 1 : 0.4}
            />
          ) : null,
        )}
        {series.map((item) => (
          <path
            key={item.name}
            d={lineOf(item.values)}
            fill="none"
            stroke={item.color}
            strokeWidth="2.2"
            strokeLinecap="round"
            strokeDasharray={item.dashed ? '4 3' : undefined}
          />
        ))}
        {labels.map((label, index) =>
          index % step === 0 ? (
            <text key={`${label}-${index}`} x={x(index)} y={height - 2} textAnchor="middle" fontSize="10" fill="#94a3b8">
              {label.slice(5)}
            </text>
          ) : null,
        )}
      </svg>
      {showLegend && (
        <div className="trend-legend">
          {series.map((item) => (
            <span key={item.name}>
              <i className="dot" style={{ background: item.color }} />
              {item.name}
            </span>
          ))}
        </div>
      )}
    </div>
  );
}

export function BarChart({
  items,
  height = 190,
  color = '#2563eb',
  formatter,
}: {
  items: { label: string; value: number }[];
  height?: number;
  color?: string;
  formatter?: (value: number) => string;
}) {
  if (!items.length) return <div className="chart-empty">暂无数据</div>;
  const max = Math.max(1, ...items.map((item) => Number(item.value) || 0));
  return (
    <div className="bar-chart" style={{ height }}>
      {items.map((item) => {
        const percent = Math.max(2, ((Number(item.value) || 0) / max) * 100);
        return (
          <Tooltip key={item.label} title={`${item.label}：${formatter ? formatter(item.value) : item.value}`}>
            <div className="bar-col">
              <div className="bar-fill" style={{ height: `${percent}%`, background: color }} />
              <div className="bar-label">{item.label.slice(5)}</div>
            </div>
          </Tooltip>
        );
      })}
    </div>
  );
}

export function TimeText({ value, full = false }: { value?: string | null; full?: boolean }) {
  if (!value) return <Text type="secondary">-</Text>;
  const moment = dayjs(value);
  if (!moment.isValid()) return <Text type="secondary">{value}</Text>;
  return (
    <span title={moment.format('YYYY-MM-DD HH:mm:ss')}>
      {moment.format(full ? 'YYYY-MM-DD HH:mm:ss' : 'MM-DD HH:mm')}
    </span>
  );
}

export function KeyValueList({ items }: { items: { key: ReactNode; value: ReactNode }[] }) {
  return (
    <div>
      {items.map((item, index) => (
        <div className="kv-row" key={index}>
          <span className="k">{item.key}</span>
          <span className="v">{item.value}</span>
        </div>
      ))}
    </div>
  );
}

export function JsonBlock({ value, maxHeight = 280 }: { value: unknown; maxHeight?: number }) {
  return (
    <pre className="code-panel" style={{ maxHeight }}>
      {typeof value === 'string' ? value : JSON.stringify(value ?? {}, null, 2)}
    </pre>
  );
}

export function formatNumber(value?: number | null): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '-';
  return Number(value).toLocaleString('zh-CN');
}

export function formatCost(value?: number | null, currency = 'USD'): string {
  if (value === null || value === undefined) return '-';
  const symbol = currency === 'CNY' ? '¥' : '$';
  return `${symbol}${Number(value).toFixed(4)}`;
}

export function formatPercent(value?: number | null, digits = 1): string {
  if (value === null || value === undefined) return '-';
  return `${(Number(value) * 100).toFixed(digits)}%`;
}

export function formatDuration(value?: number | null): string {
  if (value === null || value === undefined) return '-';
  const ms = Number(value);
  if (ms < 1000) return `${Math.round(ms)} ms`;
  return `${(ms / 1000).toFixed(2)} s`;
}

export const ROLE_LABELS: Record<string, string> = {
  platform_admin: '平台管理员',
  tenant_admin: '租户管理员',
  agent_pm: 'Agent 产品经理',
  agent_dev: 'Agent 开发工程师',
  agent_qa: 'Agent 测试人员',
  release_manager: 'Agent 发布管理员',
  business_user: '业务使用者',
  auditor: '审计人员',
};

export const RULE_TYPE_LABELS: Record<string, string> = {
  USER: '指定用户',
  TENANT: '指定租户',
  PERCENTAGE: '灰度比例',
  VERSION: '指定版本',
  DEFAULT: '默认规则',
};

export const LEVEL_COLORS: Record<string, string> = {
  HIGH: 'red',
  MEDIUM: 'orange',
  INFO: 'blue',
};
