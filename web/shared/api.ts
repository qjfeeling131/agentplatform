/**
 * EAP 平台统一 API 客户端（admin-console / agentops-console 共用）。
 *
 * 后端统一响应：{ code: "SUCCESS", message, data, trace_id }
 * 非 SUCCESS 或 HTTP >= 400 时抛出 ApiError；401 时清理会话并跳转 /login。
 */

export interface ApiEnvelope<T> {
  code: string;
  message: string;
  data: T;
  trace_id?: string;
}

export interface SessionUser {
  user_id: string;
  tenant_id: string;
  tenant_name: string;
  username: string;
  display_name: string;
  roles: string[];
  role_code: string;
  role_name: string;
  permissions: string[];
  app_id?: string;
}

export class ApiError extends Error {
  code: string;
  status: number;
  traceId: string;

  constructor(message: string, code = 'SYSTEM_001', status = 0, traceId = '') {
    super(message);
    this.name = 'ApiError';
    this.code = code;
    this.status = status;
    this.traceId = traceId;
  }
}

const TOKEN_KEY = 'eap_token';
const USER_KEY = 'eap_user';
const REFRESH_KEY = 'eap_refresh_token';

export function getToken(): string {
  try {
    return localStorage.getItem(TOKEN_KEY) || '';
  } catch {
    return '';
  }
}

export function getRefreshToken(): string {
  try {
    return localStorage.getItem(REFRESH_KEY) || '';
  } catch {
    return '';
  }
}

export function getStoredUser(): SessionUser | null {
  try {
    const raw = localStorage.getItem(USER_KEY);
    return raw ? (JSON.parse(raw) as SessionUser) : null;
  } catch {
    return null;
  }
}

export function saveSession(accessToken: string, user: SessionUser, refreshToken?: string) {
  localStorage.setItem(TOKEN_KEY, accessToken);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
  if (refreshToken) localStorage.setItem(REFRESH_KEY, refreshToken);
}

export function saveToken(accessToken: string) {
  localStorage.setItem(TOKEN_KEY, accessToken);
}

export function saveUser(user: SessionUser) {
  localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
  localStorage.removeItem(REFRESH_KEY);
}

export type ParamValue = string | number | boolean | undefined | null;
export type QueryParams = Record<string, ParamValue>;

export function toQuery(query?: QueryParams): string {
  if (!query) return '';
  const search = new URLSearchParams();
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') search.set(key, String(value));
  });
  const text = search.toString();
  return text ? `?${text}` : '';
}

export function hasPermission(permissions: string[] | undefined, permission: string): boolean {
  for (const item of permissions || []) {
    if (item === '*' || item === permission) return true;
    if (item.endsWith(':*') && permission.startsWith(item.slice(0, -1))) return true;
  }
  return false;
}

function handleUnauthorized() {
  clearSession();
  const current = window.location.pathname + window.location.search;
  if (window.location.pathname.startsWith('/login')) return;
  const redirect = encodeURIComponent(current);
  window.location.replace(`/login?redirect=${redirect}`);
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  query?: QueryParams;
  skipAuthRedirect?: boolean;
}

export async function request<T = any>(path: string, options: RequestOptions = {}): Promise<T> {
  const token = getToken();
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;

  let response: Response;
  try {
    response = await fetch(`/api/v1${path}${toQuery(options.query)}`, {
      method: options.method || 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    });
  } catch (error) {
    throw new ApiError('网络异常，无法连接平台服务', 'NETWORK_ERROR', 0);
  }

  const raw = await response.text();
  let payload: ApiEnvelope<T> | null = null;
  if (raw) {
    try {
      payload = JSON.parse(raw) as ApiEnvelope<T>;
    } catch {
      payload = null;
    }
  }
  const code = payload?.code;

  if (response.status === 401 || code === 'AUTH_001' || code === 'AUTH_002') {
    if (!options.skipAuthRedirect) handleUnauthorized();
    throw new ApiError(payload?.message || '登录已过期，请重新登录', code || 'AUTH_001', response.status || 401, payload?.trace_id);
  }
  if (response.status >= 400 || (payload && code !== 'SUCCESS')) {
    throw new ApiError(
      payload?.message || `请求失败（HTTP ${response.status}）`,
      code || `HTTP_${response.status}`,
      response.status,
      payload?.trace_id,
    );
  }
  return (payload ? payload.data : null) as T;
}

export const api = {
  get: <T = any,>(path: string, query?: QueryParams) => request<T>(path, { query }),
  post: <T = any,>(path: string, body?: unknown, query?: QueryParams) =>
    request<T>(path, { method: 'POST', body: body ?? {}, query }),
  put: <T = any,>(path: string, body?: unknown) => request<T>(path, { method: 'PUT', body: body ?? {} }),
  del: <T = any,>(path: string) => request<T>(path, { method: 'DELETE' }),
};

export interface LoginResult {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
  user: SessionUser;
}

export function loginRequest(username: string, password: string, appId?: string) {
  return request<LoginResult>('/iam/token', {
    method: 'POST',
    // 商品/交易等公共服务依赖网关注入的 X-App-Id，令牌必须携带 app_id 声明。
    body: { username, password, ...(appId ? { app_id: appId } : {}) },
    skipAuthRedirect: true,
  });
}

export function fetchMe() {
  return request<SessionUser>('/iam/me', { skipAuthRedirect: true });
}

/** 简单刷新封装：用 refresh_token 换取新的 access_token（不自动调度）。 */
export async function refreshSession(): Promise<LoginResult> {
  const refreshToken = getRefreshToken();
  if (!refreshToken) throw new ApiError('缺少 refresh_token', 'AUTH_002', 401);
  const result = await request<Omit<LoginResult, 'user'>>('/iam/token/refresh', {
    method: 'POST',
    body: { refresh_token: refreshToken },
    skipAuthRedirect: true,
  });
  saveToken(result.access_token);
  if (result.refresh_token) localStorage.setItem(REFRESH_KEY, result.refresh_token);
  return result as LoginResult;
}

export interface SseEvent {
  event: string;
  data: any;
  id?: string;
}

function parseSseChunk(chunk: string): SseEvent | null {
  const lines = chunk.split('\n');
  let event = 'message';
  let id: string | undefined;
  const dataLines: string[] = [];
  for (const line of lines) {
    const text = line.replace(/\r$/, '');
    if (!text || text.startsWith(':')) continue;
    if (text.startsWith('event:')) event = text.slice(6).trim();
    else if (text.startsWith('data:')) dataLines.push(text.slice(5).trim());
    else if (text.startsWith('id:')) id = text.slice(3).trim();
  }
  if (!dataLines.length) return null;
  const raw = dataLines.join('\n');
  let data: any = raw;
  try {
    data = JSON.parse(raw);
  } catch {
    data = raw;
  }
  return { event, data, id };
}

/**
 * SSE 读取（EventSource 不支持自定义请求头，改用 fetch + ReadableStream）。
 * 服务端在任务结束时发送 STREAM_CLOSED 事件。
 */
export async function streamSse(
  path: string,
  onEvent: (event: SseEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const token = getToken();
  const response = await fetch(`/api/v1${path}`, {
    headers: {
      Accept: 'text/event-stream',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    signal,
  });
  if (!response.ok || !response.body) {
    throw new ApiError(`事件流连接失败（HTTP ${response.status}）`, `HTTP_${response.status}`, response.status);
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let boundary = buffer.indexOf('\n\n');
      while (boundary >= 0) {
        const chunk = buffer.slice(0, boundary);
        buffer = buffer.slice(boundary + 2);
        const parsed = parseSseChunk(chunk);
        if (parsed) onEvent(parsed);
        boundary = buffer.indexOf('\n\n');
      }
    }
  } finally {
    try {
      await reader.cancel();
    } catch {
      /* 忽略取消异常 */
    }
  }
}
