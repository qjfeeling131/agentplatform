/**
 * 商品中心（product-service）管理端共享层。
 *
 * 注意：product-service 成功响应为裸 JSON（没有 EAP 的 { code, data } 信封），
 * 错误体使用 bizCode 字段，因此不能复用 shared/api 的 request（它会解包 data 并误判 code）。
 * 这里提供同构的 raw 客户端，并复用其 token / 401 处理 / ApiError。
 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import type { ComponentProps } from 'react';
import { Select, Space, Tag, TreeSelect } from 'antd';
import { ApiError, clearSession, getToken, toQuery } from '../../../../shared/api';
import type { QueryParams } from '../../../../shared/api';

/** 与 product_smoke.py 固定的 EAP 应用一致；登录令牌必须携带该 app_id。 */
export const ADMIN_APP_ID = 'c7b0e833-8206-55db-8c0f-93057db3415c';

export type Row = Record<string, any>;

export interface PageData<T = Row> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

interface PRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  query?: QueryParams;
  headers?: Record<string, string>;
}

async function prequest<T = any>(path: string, options: PRequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json', ...(options.headers || {}) };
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
    throw new ApiError('网络异常，无法连接商品服务', 'NETWORK_ERROR', 0);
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
      data?.bizCode || data?.code || `HTTP_${response.status}`,
      response.status,
      data?.traceId || data?.trace_id,
    );
  }
  return data as T;
}

export const papi = {
  get: <T = any,>(path: string, query?: QueryParams) => prequest<T>(path, { query }),
  post: <T = any,>(path: string, body?: unknown, headers?: Record<string, string>) =>
    prequest<T>(path, { method: 'POST', body: body ?? {}, headers }),
  put: <T = any,>(path: string, body?: unknown) => prequest<T>(path, { method: 'PUT', body: body ?? {} }),
};

// ============================ 常量与字典 ============================

export const PRODUCT_STATUS_META: Record<string, { label: string; color: string }> = {
  DRAFT: { label: '草稿', color: 'default' },
  PENDING_REVIEW: { label: '待审核', color: 'orange' },
  REJECTED: { label: '已驳回', color: 'red' },
  APPROVED: { label: '已审核', color: 'blue' },
  PUBLISHED: { label: '已发布', color: 'green' },
  UNPUBLISHED: { label: '已下架', color: 'warning' },
  ARCHIVED: { label: '已归档', color: 'default' },
};

export const PRODUCT_STATUS_OPTIONS = Object.entries(PRODUCT_STATUS_META).map(([value, meta]) => ({
  value,
  label: meta.label,
}));

export const PRODUCT_TYPE_OPTIONS = [
  { value: 'PHYSICAL', label: '实物商品' },
  { value: 'VIRTUAL', label: '虚拟商品' },
  { value: 'SERVICE', label: '服务 / 权益' },
];

export const CHANNEL_OPTIONS = [
  { value: 'WEB', label: 'WEB · 网上商城' },
  { value: 'APP', label: 'APP · 移动应用' },
  { value: 'MINIAPP', label: 'MINIAPP · 小程序' },
  { value: 'POS', label: 'POS · 门店' },
  { value: 'OPENAPI', label: 'OPENAPI · 开放平台' },
];

export const CURRENCY_OPTIONS = [
  { value: 'CNY', label: 'CNY · 人民币' },
  { value: 'USD', label: 'USD · 美元' },
  { value: 'EUR', label: 'EUR · 欧元' },
];

export const ATTR_VALUE_TYPE_OPTIONS = [
  { value: 'STRING', label: '文本 STRING' },
  { value: 'NUMBER', label: '数字 NUMBER' },
  { value: 'BOOLEAN', label: '布尔 BOOLEAN' },
  { value: 'ENUM', label: '枚举 ENUM' },
  { value: 'DATE', label: '日期 DATE' },
];

export const ATTR_SCOPE_OPTIONS = [
  { value: 'PRODUCT', label: '商品级 PRODUCT' },
  { value: 'SKU', label: 'SKU 级 SKU' },
  { value: 'CATEGORY', label: '类目级 CATEGORY' },
];

export const RULE_TYPE_OPTIONS = [
  { value: 'LADDER', label: '阶梯价 LADDER' },
  { value: 'DISCOUNT', label: '折扣规则 DISCOUNT' },
];

export const CALC_TYPE_OPTIONS = [
  { value: 'FIXED_PRICE', label: '固定单价（分）FIXED_PRICE' },
  { value: 'DISCOUNT_BPS', label: '折扣基点 DISCOUNT_BPS（1000 = 9 折）' },
  { value: 'UNIT_DISCOUNT', label: '单价直减（分）UNIT_DISCOUNT' },
];

export const PERMISSION_OPTIONS = [
  { value: 'SELL', label: '销售 SELL' },
  { value: 'VIEW', label: '仅可见 VIEW' },
];

export const GRANT_STATUS_OPTIONS = [
  { value: 'ACTIVE', label: '生效中 ACTIVE' },
  { value: 'REVOKED', label: '已吊销 REVOKED' },
];

export function channelLabel(code?: string): string {
  return CHANNEL_OPTIONS.find((c) => c.value === code)?.label || code || '-';
}

// ============================ 格式化 ============================

/** 分 -> 元字符串（保留两位）。 */
export function fenToYuan(fen?: number | null): string {
  const n = Number(fen ?? 0);
  if (!Number.isFinite(n)) return '0.00';
  return (n / 100).toFixed(2);
}

/** 元输入 -> 分（整数）。 */
export function yuanToFen(yuan: unknown): number {
  const n = Number(yuan);
  return Number.isFinite(n) ? Math.round(n * 100) : 0;
}

export function formatFen(fen?: number | null, currency = 'CNY'): string {
  const symbol = currency === 'CNY' ? '¥' : currency === 'USD' ? '$' : currency === 'EUR' ? '€' : '';
  return `${symbol}${fenToYuan(fen)}`;
}

export function genIdemKey(): string {
  return `ui-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

// ============================ 通用展示组件 ============================

export function ProductStatusTag({ status }: { status?: string }) {
  if (!status) return <Tag>-</Tag>;
  const meta = PRODUCT_STATUS_META[status] || { label: status, color: 'default' };
  return (
    <Tag color={meta.color} bordered={false} style={{ borderRadius: 999, paddingInline: 10, marginInlineEnd: 0 }}>
      {meta.label}
    </Tag>
  );
}

export function ChannelTag({ code }: { code?: string }) {
  if (!code) return <Tag>-</Tag>;
  return <Tag color="geekblue">{channelLabel(code)}</Tag>;
}

export function MoneyText({ value, currency }: { value?: number | null; currency?: string }) {
  return <span style={{ fontVariantNumeric: 'tabular-nums' }}>{formatFen(value, currency)}</span>;
}

// ============================ 数据 Hooks ============================

export function useCategories() {
  const [categories, setCategories] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);

  const reload = useCallback(async () => {
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/categories');
      setCategories(Array.isArray(data) ? data : []);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  const treeData = useMemo(() => buildCategoryTree(categories), [categories]);
  const nameMap = useMemo(() => {
    const map: Record<string, string> = {};
    categories.forEach((c) => {
      map[c.categoryId] = c.categoryName;
    });
    return map;
  }, [categories]);

  return { categories, treeData, nameMap, loading, reload };
}

export function useProducts(size = 200) {
  const [products, setProducts] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);

  const reload = useCallback(async () => {
    setLoading(true);
    try {
      const page = await papi.get<PageData>('/products', { page: 0, size });
      setProducts(page?.items || []);
    } finally {
      setLoading(false);
    }
  }, [size]);

  useEffect(() => {
    reload();
  }, [reload]);

  const options = useMemo(
    () =>
      products.map((p) => ({
        value: p.productId,
        label: `${p.name}（${p.productNo}）`,
      })),
    [products],
  );
  const nameMap = useMemo(() => {
    const map: Record<string, string> = {};
    products.forEach((p) => {
      map[p.productId] = p.name;
    });
    return map;
  }, [products]);

  return { products, options, nameMap, loading, reload };
}

export function usePriceLists() {
  const [priceLists, setPriceLists] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);

  const reload = useCallback(async () => {
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/price-lists');
      setPriceLists(Array.isArray(data) ? data : []);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  const options = useMemo(
    () =>
      priceLists.map((l) => ({
        value: l.priceListId,
        label: `${l.name}（${l.code}）`,
        code: l.code,
      })),
    [priceLists],
  );

  return { priceLists, options, loading, reload };
}

// ============================ 业务选择器 ============================

export function buildCategoryTree(list: Row[]) {
  const map = new Map<string, any>();
  list.forEach((c) => {
    map.set(c.categoryId, {
      value: c.categoryId,
      title: `${c.categoryName}（${c.categoryCode}）`,
      children: [],
    });
  });
  const roots: any[] = [];
  list.forEach((c) => {
    const node = map.get(c.categoryId)!;
    if (c.parentId && map.has(c.parentId)) {
      map.get(c.parentId)!.children.push(node);
    } else {
      roots.push(node);
    }
  });
  const prune = (nodes: any[]) => {
    nodes.forEach((n) => {
      if (n.children.length === 0) delete n.children;
      else prune(n.children);
    });
  };
  prune(roots);
  return roots;
}

export function CategoryTreeSelect(props: ComponentProps<typeof TreeSelect>) {
  const { treeData, ...rest } = props;
  return (
    <TreeSelect
      treeData={treeData}
      allowClear
      showSearch
      treeDefaultExpandAll
      treeNodeFilterProp="title"
      placeholder="选择商品类目"
      style={{ width: '100%' }}
      {...rest}
    />
  );
}

/**
 * SKU 级联选择：先选商品（拉详情取 skus），再选 SKU。
 * 作为 Form.Item name="skuId" 的受控子组件（接收 value/onChange）。
 */
export function SkuCascade({
  value,
  onChange,
  disabled,
}: {
  value?: string;
  onChange?: (skuId: string | undefined) => void;
  disabled?: boolean;
}) {
  const { options: productOptions } = useProducts();
  const [productId, setProductId] = useState<string | undefined>(undefined);
  const [skus, setSkus] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!productId) {
      setSkus([]);
      return;
    }
    let alive = true;
    setLoading(true);
    papi
      .get<{ skus?: Row[] }>(`/products/${productId}`)
      .then((detail) => {
        if (alive) setSkus(detail?.skus || []);
      })
      .catch(() => {
        if (alive) setSkus([]);
      })
      .finally(() => {
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
  }, [productId]);

  return (
    <Space.Compact style={{ width: '100%' }}>
      <Select
        style={{ width: '46%' }}
        placeholder="① 选择商品"
        showSearch
        optionFilterProp="label"
        disabled={disabled}
        value={productId}
        options={productOptions}
        onChange={(v) => {
          setProductId(v);
          onChange?.(undefined);
        }}
      />
      <Select
        style={{ width: '54%' }}
        placeholder="② 选择 SKU"
        showSearch
        optionFilterProp="label"
        disabled={disabled || !productId}
        loading={loading}
        value={value}
        options={skus.map((s) => ({
          value: s.skuId,
          label: `${s.skuName || s.skuCode}（${s.skuCode}）`,
        }))}
        onChange={(v) => onChange?.(v)}
      />
    </Space.Compact>
  );
}
