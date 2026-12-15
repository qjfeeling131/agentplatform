/** 控制台通用外壳：侧边导航 + 顶栏 + 用户菜单（两个控制台共用）。 */
import { useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { Avatar, Dropdown, Layout, Menu, Typography } from 'antd';
import {
  ExperimentFilled,
  LogoutOutlined,
  MenuFoldOutlined,
  MenuUnfoldOutlined,
} from '@ant-design/icons';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from './auth';

const { Header, Sider, Content } = Layout;
const { Text } = Typography;

export interface ShellMenu {
  key: string;
  label: string;
  icon?: ReactNode;
}

export function ConsoleShell({
  brandName,
  brandSub,
  badge,
  envLabel,
  menus,
}: {
  brandName: string;
  brandSub: string;
  badge: string;
  envLabel: string;
  menus: ShellMenu[];
}) {
  const [collapsed, setCollapsed] = useState(false);
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  const selected = useMemo(() => {
    const matched = menus
      .filter((item) => location.pathname === item.key || location.pathname.startsWith(`${item.key}/`))
      .sort((a, b) => b.key.length - a.key.length);
    return matched[0]?.key ?? menus[0]?.key;
  }, [location.pathname, menus]);

  const title = menus.find((item) => item.key === selected)?.label || brandName;

  async function handleLogout() {
    await logout();
    navigate('/login', { replace: true });
  }

  return (
    <Layout className="eap-layout">
      <Sider
        className="eap-sider"
        width={236}
        collapsedWidth={80}
        collapsed={collapsed}
        trigger={null}
      >
        <Link to="/" className="brand">
          <span className="brand-badge">{badge}</span>
          {!collapsed && (
            <span>
              <span className="brand-name">{brandName}</span>
              <span className="brand-sub">{brandSub}</span>
            </span>
          )}
        </Link>
        {!collapsed && (
          <div className="sider-env">
            <span className="pulse-dot" />
            {envLabel}
          </div>
        )}
        <Menu
          mode="inline"
          theme="dark"
          selectedKeys={selected ? [selected] : []}
          items={menus.map((item) => ({
            key: item.key,
            icon: item.icon,
            label: <Link to={item.key}>{item.label}</Link>,
          }))}
        />
      </Sider>
      <Layout className={`eap-main ${collapsed ? 'collapsed' : ''}`}>
        <Header className="eap-header">
          <div className="header-left">
            <span className="collapse-btn" onClick={() => setCollapsed((value) => !value)}>
              {collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
            </span>
            <span className="header-title">{title}</span>
          </div>
          <div className="header-right">
            <span className="tenant-chip">{user?.tenant_name || '未知租户'}</span>
            <Dropdown
              placement="bottomRight"
              menu={{
                items: [
                  {
                    key: 'role',
                    disabled: true,
                    label: `${user?.display_name || user?.username || '-'}（${user?.role_name || '-'}）`,
                  },
                  { type: 'divider' as const },
                  { key: 'logout', icon: <LogoutOutlined />, label: '退出登录', onClick: handleLogout },
                ],
              }}
            >
              <span className="header-user">
                <Avatar className="avatar" icon={<ExperimentFilled />} />
                <span>
                  <div className="user-name">{user?.display_name || user?.username}</div>
                  <Text type="secondary" style={{ fontSize: 11 }}>
                    {user?.role_name}
                  </Text>
                </span>
              </span>
            </Dropdown>
          </div>
        </Header>
        <Content className="eap-content">
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
