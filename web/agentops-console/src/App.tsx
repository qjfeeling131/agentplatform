import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import {
  DashboardOutlined,
  DollarOutlined,
  LineChartOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { AuthProvider, RequireAuth, RequirePermission } from '../../shared/auth';
import { ConsoleShell } from '../../shared/shell';
import type { ShellMenu } from '../../shared/shell';
import Login from './pages/Login';
import Overview from './pages/Overview';
import Executions from './pages/Executions';
import ExecutionDetail from './pages/ExecutionDetail';
import Usage from './pages/Usage';
import Agents from './pages/Agents';
import Traces from './pages/Traces';

const MENUS: ShellMenu[] = [
  { key: '/', label: '运营总览', icon: <DashboardOutlined /> },
  { key: '/executions', label: '执行追踪', icon: <ThunderboltOutlined /> },
  { key: '/usage', label: 'Token 与成本', icon: <DollarOutlined /> },
  { key: '/agents', label: 'Agent 表现', icon: <LineChartOutlined /> },
  { key: '/traces', label: 'Trace 查询', icon: <SearchOutlined /> },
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
                <RequirePermission permission="metric:read">
                  <ConsoleShell
                    brandName="AgentOps 运营控制台"
                    brandSub="AGENT OPERATIONS"
                    badge="OPS"
                    envLabel="全链路观测 · 生产环境"
                    menus={MENUS}
                  />
                </RequirePermission>
              </RequireAuth>
            }
          >
            <Route path="/" element={<Overview />} />
            <Route path="/executions" element={<Executions />} />
            <Route path="/executions/:id" element={<ExecutionDetail />} />
            <Route path="/usage" element={<Usage />} />
            <Route path="/agents" element={<Agents />} />
            <Route path="/traces" element={<Traces />} />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Route>
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
