/** 登录页（两个控制台共用，品牌文案由调用方传入）。 */
import { useState } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { Button, Form, Input, message } from 'antd';
import { LockOutlined, UserOutlined } from '@ant-design/icons';
import { useAuth } from './auth';

export interface DemoAccount {
  username: string;
  label: string;
}

export function LoginScreen({
  badge,
  brandName,
  brandSub,
  heroTitle,
  heroAccent,
  heroDesc,
  features,
  accounts,
  appId,
}: {
  badge: string;
  brandName: string;
  brandSub: string;
  heroTitle: string;
  heroAccent: string;
  heroDesc: string;
  features: { title: string; desc: string }[];
  accounts: DemoAccount[];
  /** 登录时写入令牌的应用 ID（商品/交易服务要求令牌含 app_id 上下文）。 */
  appId?: string;
}) {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [form] = Form.useForm();
  const [loading, setLoading] = useState(false);

  const params = new URLSearchParams(location.search);
  const fallback = (location.state as { from?: { pathname?: string } } | null)?.from?.pathname;
  const redirect = params.get('redirect') || fallback || '/';

  async function submit(values: { username: string; password: string }) {
    setLoading(true);
    try {
      await login(values.username.trim(), values.password, appId);
      message.success('登录成功');
      navigate(redirect, { replace: true });
    } catch (error: any) {
      message.error(error?.message || '登录失败');
    } finally {
      setLoading(false);
    }
  }

  function fill(username: string) {
    form.setFieldsValue({ username, password: 'eap123456' });
  }

  return (
    <div className="login-page">
      <div className="login-left">
        <div className="login-brand">
          <span className="brand-badge">{badge}</span>
          <span>
            <span className="brand-name">{brandName}</span>
            <span className="brand-sub">{brandSub}</span>
          </span>
        </div>
        <div className="login-hero">
          <h1>
            {heroTitle}
            <br />
            <span className="accent">{heroAccent}</span>
          </h1>
          <p>{heroDesc}</p>
          <div className="login-features">
            {features.map((item) => (
              <div className="login-feature" key={item.title}>
                <div>
                  <b>{item.title}</b>
                  <span>{item.desc}</span>
                </div>
              </div>
            ))}
          </div>
        </div>
        <div className="login-foot">EAP · 企业级 Agent 管理与构建平台</div>
      </div>
      <div className="login-right">
        <div className="login-card">
          <h2>账号登录</h2>
          <div className="sub">使用平台账号进入控制台，权限按角色自动收敛</div>
          <Form form={form} layout="vertical" onFinish={submit} requiredMark={false}>
            <Form.Item name="username" label="账号" rules={[{ required: true, message: '请输入账号' }]}>
              <Input size="large" prefix={<UserOutlined />} placeholder="如 admin / pm / dev" autoComplete="username" />
            </Form.Item>
            <Form.Item name="password" label="密码" rules={[{ required: true, message: '请输入密码' }]}>
              <Input.Password size="large" prefix={<LockOutlined />} placeholder="演示密码 eap123456" autoComplete="current-password" />
            </Form.Item>
            <Button type="primary" size="large" htmlType="submit" block loading={loading}>
              登录控制台
            </Button>
          </Form>
          <div className="demo-title">演示账号（密码均为 eap123456）</div>
          <div className="demo-accounts">
            {accounts.map((account) => (
              <span className="demo-chip" key={account.username} onClick={() => fill(account.username)}>
                {account.username} · {account.label}
              </span>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
