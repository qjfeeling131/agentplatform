import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import {
  AppstoreOutlined,
  DashboardOutlined,
  DeploymentUnitOutlined,
  RocketOutlined,
  SafetyCertificateOutlined,
} from '@ant-design/icons';
import { AuthProvider, RequireAuth } from '../../shared/auth';
import { ConsoleShell } from '../../shared/shell';
import type { ShellMenu } from '../../shared/shell';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import Agents from './pages/Agents';
import AgentDetail from './pages/AgentDetail';
import Catalog from './pages/Catalog';
import Releases from './pages/Releases';
import Governance from './pages/Governance';

const MENUS: ShellMenu[] = [
  { key: '/', label: '仪表盘', icon: <DashboardOutlined /> },
  { key: '/agents', label: 'Agent 管理', icon: <DeploymentUnitOutlined /> },
  { key: '/catalog', label: '能力目录', icon: <AppstoreOutlined /> },
  { key: '/releases', label: '发布管理', icon: <RocketOutlined /> },
  { key: '/governance', label: '治理与审计', icon: <SafetyCertificateOutlined /> },
];

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<Login />} />
          <Route
            element={
              <RequireAuth>
                <ConsoleShell
                  brandName="Agent 管理控制台"
                  brandSub="AGENT MANAGEMENT"
                  badge="EAP"
                  envLabel="企业空间 · 生产环境"
                  menus={MENUS}
                />
              </RequireAuth>
            }
          >
            <Route path="/" element={<Dashboard />} />
            <Route path="/agents" element={<Agents />} />
            <Route path="/agents/:id" element={<AgentDetail />} />
            <Route path="/catalog" element={<Catalog />} />
            <Route path="/releases" element={<Releases />} />
            <Route path="/governance" element={<Governance />} />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Route>
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
