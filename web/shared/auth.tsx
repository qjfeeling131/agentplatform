/** 平台鉴权上下文：登录、会话恢复、权限判断与路由守卫（两个控制台共用）。 */
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { Button, Result, Spin } from 'antd';
import {
  api,
  clearSession,
  fetchMe,
  getStoredUser,
  getToken,
  hasPermission,
  loginRequest,
  saveSession,
  saveUser,
} from './api';
import type { SessionUser } from './api';

interface AuthContextValue {
  user: SessionUser | null;
  ready: boolean;
  login: (username: string, password: string, appId?: string) => Promise<SessionUser>;
  logout: () => Promise<void>;
  has: (permission: string) => boolean;
}

const AuthContext = createContext<AuthContextValue>({
  user: null,
  ready: false,
  login: async () => {
    throw new Error('AuthProvider 未初始化');
  },
  logout: async () => undefined,
  has: () => false,
});

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<SessionUser | null>(() => (getToken() ? getStoredUser() : null));
  const [ready, setReady] = useState(false);

  useEffect(() => {
    let alive = true;
    async function bootstrap() {
      if (!getToken()) {
        setReady(true);
        return;
      }
      try {
        const me = await fetchMe();
        if (alive) {
          setUser(me);
          saveUser(me);
        }
      } catch {
        if (alive) {
          clearSession();
          setUser(null);
        }
      } finally {
        if (alive) setReady(true);
      }
    }
    bootstrap();
    return () => {
      alive = false;
    };
  }, []);

  const login = useCallback(async (username: string, password: string, appId?: string) => {
    const result = await loginRequest(username, password, appId);
    saveSession(result.access_token, result.user, result.refresh_token);
    setUser(result.user);
    return result.user;
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.post('/iam/logout');
    } catch {
      /* 注销失败不阻塞本地清理 */
    }
    clearSession();
    setUser(null);
  }, []);

  const has = useCallback(
    (permission: string) => hasPermission(user?.permissions, permission),
    [user],
  );

  const value = useMemo<AuthContextValue>(
    () => ({ user, ready, login, logout, has }),
    [user, ready, login, logout, has],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  return useContext(AuthContext);
}

export function RequireAuth({ children }: { children: ReactNode }) {
  const { user, ready } = useAuth();
  const location = useLocation();
  if (!ready) {
    return (
      <div className="app-loading">
        <Spin size="large" tip="正在校验登录状态..." />
      </div>
    );
  }
  if (!user) return <Navigate to="/login" replace state={{ from: location }} />;
  return <>{children}</>;
}

/** 权限不足时的占位视图。 */
export function NoPermission({
  permission,
  goBack,
}: {
  permission: string;
  goBack?: () => void;
}) {
  return (
    <Result
      status="403"
      title="无访问权限"
      subTitle={`当前账号缺少 ${permission} 权限，请切换具备该权限的演示账号。`}
      extra={
        goBack ? (
          <Button onClick={goBack}>返回上一页</Button>
        ) : null
      }
    />
  );
}

/** 需要指定权限才渲染内容（页面级守卫）。 */
export function RequirePermission({
  permission,
  children,
}: {
  permission: string;
  children: ReactNode;
}) {
  const { has } = useAuth();
  if (!has(permission)) return <NoPermission permission={permission} />;
  return <>{children}</>;
}
