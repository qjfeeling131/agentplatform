import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import {
  AppstoreOutlined,
  AuditOutlined,
  DashboardOutlined,
  DeploymentUnitOutlined,
  DollarOutlined,
  ProfileOutlined,
  RocketOutlined,
  RollbackOutlined,
  SafetyCertificateOutlined,
  ShoppingOutlined,
  TagsOutlined,
  ThunderboltOutlined,
  TransactionOutlined,
  WarningOutlined,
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
import ProductHomePage from './pages/product/ProductHomePage';
import ProductListPage from './pages/product/ProductListPage';
import ProductDetailPage from './pages/product/ProductDetailPage';
import CatalogPage from './pages/product/CatalogPage';
import PricePage from './pages/product/PricePage';
import RulePage from './pages/product/RulePage';
import QuotePage from './pages/product/QuotePage';
import GrantsPage from './pages/product/GrantsPage';
import OrderListPage from './pages/trade/OrderListPage';
import PaymentListPage from './pages/trade/PaymentListPage';
import RefundListPage from './pages/trade/RefundListPage';
import ReconciliationPage from './pages/trade/ReconciliationPage';
import DeadLetterPage from './pages/trade/DeadLetterPage';

const MENUS: ShellMenu[] = [
  { key: '/', label: '仪表盘', icon: <DashboardOutlined /> },
  { key: '/agents', label: 'Agent 管理', icon: <DeploymentUnitOutlined /> },
  { key: '/catalog', label: '能力目录', icon: <AppstoreOutlined /> },
  {
    key: '/product',
    label: '商品中心',
    icon: <ShoppingOutlined />,
    children: [
      { key: '/product', label: '商品总览', icon: <AppstoreOutlined /> },
      { key: '/product/list', label: '商品管理', icon: <ShoppingOutlined /> },
      { key: '/product/catalog', label: '类目与属性', icon: <ProfileOutlined /> },
      { key: '/product/prices', label: '价格管理', icon: <DollarOutlined /> },
      { key: '/product/rules', label: '定价规则', icon: <ThunderboltOutlined /> },
      { key: '/product/quote', label: '报价试算', icon: <TagsOutlined /> },
      { key: '/product/grants', label: '渠道授权', icon: <SafetyCertificateOutlined /> },
    ],
  },
  {
    key: '/trade',
    label: '交易中心',
    icon: <TransactionOutlined />,
    children: [
      { key: '/trade/orders', label: '订单管理', icon: <ProfileOutlined /> },
      { key: '/trade/payments', label: '支付单', icon: <DollarOutlined /> },
      { key: '/trade/refunds', label: '退款单', icon: <RollbackOutlined /> },
      { key: '/trade/reconciliation', label: '对账批次', icon: <AuditOutlined /> },
      { key: '/trade/dead-letters', label: '死信事件', icon: <WarningOutlined /> },
    ],
  },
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
            <Route path="/product" element={<ProductHomePage />} />
            <Route path="/product/list" element={<ProductListPage />} />
            <Route path="/product/list/:productId" element={<ProductDetailPage />} />
            <Route path="/product/catalog" element={<CatalogPage />} />
            <Route path="/product/prices" element={<PricePage />} />
            <Route path="/product/rules" element={<RulePage />} />
            <Route path="/product/quote" element={<QuotePage />} />
            <Route path="/product/grants" element={<GrantsPage />} />
            <Route path="/trade" element={<Navigate to="/trade/orders" replace />} />
            <Route path="/trade/orders" element={<OrderListPage />} />
            <Route path="/trade/payments" element={<PaymentListPage />} />
            <Route path="/trade/refunds" element={<RefundListPage />} />
            <Route path="/trade/reconciliation" element={<ReconciliationPage />} />
            <Route path="/trade/dead-letters" element={<DeadLetterPage />} />
            <Route path="/releases" element={<Releases />} />
            <Route path="/governance" element={<Governance />} />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Route>
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
