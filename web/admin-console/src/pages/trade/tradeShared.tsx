/**
 * 交易运营后台（order-service / payment-service）管理端共享层。
 *
 * 交易服务成功响应为裸 JSON（无 { code, data } 信封），错误体沿用各服务
 * GlobalExceptionHandler 的 { code, message } 结构，因此这里复制 productShared 的
 * 裸客户端实现为 tapi；token / 401 处理 / ApiError / toQuery 仍复用 shared/api。
 */
import { Tag } from 'antd';
import { ApiError, clearSession, getToken, toQuery } from '../../../../shared/api';
import type { QueryParams } from '../../../../shared/api';

export type Row = Record<string, any>;

export interface PageData<T = Row> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

interface TRequestOptions {
  method?: 'GET' | 'POST';
  body?: unknown;
  query?: QueryParams;
}

async function trequest<T = any>(path: string, options: TRequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  const token = getToken();
  if (token) headers.Authorization = `Bearer ${token}`;
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';

  let response: Response;
  try {
    response = await fetch(`/api/v1${path}${toQuery(options.query)}`, {
      method: options.method || 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    });
  } catch {
    throw new ApiError('网络异常，无法连接交易服务', 'NETWORK_ERROR', 0);
  }

  const raw = await response.text();
  let data: any = null;
  if (raw) {
    try {
      data = JSON.parse(raw);
    } catch {
      data = raw;
    }
  }

  if (response.status === 401) {
    clearSession();
    if (!window.location.pathname.startsWith('/login')) {
      window.location.replace(`/login?redirect=${encodeURIComponent(window.location.pathname + window.location.search)}`);
    }
    throw new ApiError(data?.message || '登录已过期，请重新登录', data?.code || 'AUTH_001', 401, data?.traceId);
  }

  if (!response.ok) {
    throw new ApiError(
      data?.message || `请求失败（HTTP ${response.status}）`,
      data?.code || `HTTP_${response.status}`,
      response.status,
      data?.traceId,
    );
  }
  return data as T;
}

export const tapi = {
  get: <T = any,>(path: string, query?: QueryParams) => trequest<T>(path, { query }),
  post: <T = any,>(path: string, body?: unknown) => trequest<T>(path, { method: 'POST', body: body ?? {} }),
};

// ============================ 渠道字典 ============================

/** 渠道编码以 payment-service 渠道适配器常量为准：MOCK / ALIPAY / WECHAT_PAY。 */
export const CHANNEL_OPTIONS = [
  { value: 'MOCK', label: '模拟渠道' },
  { value: 'ALIPAY', label: '支付宝' },
  { value: 'WECHAT_PAY', label: '微信支付' },
];

export function channelLabel(code?: string | null): string {
  return CHANNEL_OPTIONS.find((c) => c.value === code)?.label || code || '-';
}

export function ChannelTag({ code }: { code?: string | null }) {
  if (!code) return <Tag>-</Tag>;
  const known = CHANNEL_OPTIONS.some((c) => c.value === code);
  return <Tag color={known ? 'geekblue' : 'default'}>{channelLabel(code)}</Tag>;
}

// ============================ 状态字典（枚举全量值） ============================

export interface StatusMeta {
  label: string;
  color: string;
}

/** order-service OrderStatus 全量：CREATED/PAYING/PAID/PARTIALLY_REFUNDED/REFUNDING/REFUNDED/CANCELLED/CLOSED。 */
export const ORDER_STATUS_META: Record<string, StatusMeta> = {
  CREATED: { label: '待支付', color: 'orange' },
  PAYING: { label: '支付中', color: 'processing' },
  PAID: { label: '已支付', color: 'green' },
  PARTIALLY_REFUNDED: { label: '部分退款', color: 'gold' },
  REFUNDING: { label: '退款中', color: 'cyan' },
  REFUNDED: { label: '已退款', color: 'purple' },
  CANCELLED: { label: '已取消', color: 'default' },
  CLOSED: { label: '已关闭', color: 'default' },
};

/** payment-service PaymentStatus 全量：CREATED/PAYING/SUCCEEDED/FAILED/UNKNOWN/CLOSED。 */
export const PAYMENT_STATUS_META: Record<string, StatusMeta> = {
  CREATED: { label: '待支付', color: 'orange' },
  PAYING: { label: '支付中', color: 'processing' },
  SUCCEEDED: { label: '成功', color: 'green' },
  FAILED: { label: '失败', color: 'red' },
  UNKNOWN: { label: '待确认', color: 'warning' },
  CLOSED: { label: '已关闭', color: 'default' },
};

/** payment-service RefundStatus 全量：CREATED/PROCESSING/SUCCEEDED/FAILED/CLOSED。 */
export const REFUND_STATUS_META: Record<string, StatusMeta> = {
  CREATED: { label: '待退款', color: 'orange' },
  PROCESSING: { label: '退款处理中', color: 'processing' },
  SUCCEEDED: { label: '退款成功', color: 'green' },
  FAILED: { label: '退款失败', color: 'red' },
  CLOSED: { label: '已关闭', color: 'default' },
};

export function statusOptions(meta: Record<string, StatusMeta>) {
  return Object.entries(meta).map(([value, item]) => ({ value, label: item.label }));
}

export const ORDER_STATUS_OPTIONS = statusOptions(ORDER_STATUS_META);
export const PAYMENT_STATUS_OPTIONS = statusOptions(PAYMENT_STATUS_META);
export const REFUND_STATUS_OPTIONS = statusOptions(REFUND_STATUS_META);

/** 通用状态 Tag：字典未命中时降级显示原始值，避免展示不全。 */
export function TradeStatusTag({ status, meta }: { status?: string | null; meta: Record<string, StatusMeta> }) {
  if (!status) return <Tag>-</Tag>;
  const item = meta[status] || { label: status, color: 'default' };
  return (
    <Tag color={item.color} bordered={false} style={{ borderRadius: 999, paddingInline: 10, marginInlineEnd: 0 }}>
      {item.label}
    </Tag>
  );
}

export function OrderStatusTag({ status }: { status?: string | null }) {
  return <TradeStatusTag status={status} meta={ORDER_STATUS_META} />;
}

export function PaymentStatusTag({ status }: { status?: string | null }) {
  return <TradeStatusTag status={status} meta={PAYMENT_STATUS_META} />;
}

export function RefundStatusTag({ status }: { status?: string | null }) {
  return <TradeStatusTag status={status} meta={REFUND_STATUS_META} />;
}

/** 对账差异类型展示（payment_reconciliation_detail.diff_type）。 */
export const DIFF_TYPE_META: Record<string, StatusMeta> = {
  MATCHED: { label: '已匹配', color: 'green' },
  UNRESOLVED: { label: '未解决', color: 'red' },
  AMOUNT_MISMATCH: { label: '金额不一致', color: 'orange' },
  CHANNEL_ONLY: { label: '渠道多账', color: 'gold' },
  LOCAL_ONLY: { label: '本地多账', color: 'geekblue' },
};

export function DiffTypeTag({ value }: { value?: string | null }) {
  if (!value) return <Tag>-</Tag>;
  const item = DIFF_TYPE_META[value] || { label: value, color: 'default' };
  return <Tag color={item.color}>{item.label}</Tag>;
}
