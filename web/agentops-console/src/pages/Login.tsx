import { LoginScreen } from '../../../shared/login';

export default function Login() {
  return (
    <LoginScreen
      badge="OPS"
      brandName="AgentOps 运营控制台"
      brandSub="AGENT OPERATIONS"
      heroTitle="看清每一次 Agent 执行"
      heroAccent="质量 · 性能 · 成本 · 轨迹"
      heroDesc="基于统一执行入口的事件与用量数据，观测成功率、P95 时延、Token 消耗与模型成本；按引擎、Agent、Trace 维度定位问题，让线上运营有据可依。"
      features={[
        { title: '核心指标', desc: '执行量、成功率、P50/P95/P99 时延与活跃 Agent 一屏掌握' },
        { title: '双引擎对比', desc: 'DSH 与 LangGraph 的调用量、成功率与耗时横向对比' },
        { title: 'Token 成本', desc: '按模型拆解 prompt / completion 用量与预估成本' },
        { title: 'Trace 追溯', desc: '按 trace_id 还原执行链路与事件链，快速定位异常' },
      ]}
      accounts={[
        { username: 'admin', label: '平台管理员' },
        { username: 'release', label: '发布管理员' },
        { username: 'pm', label: 'Agent 产品经理' },
        { username: 'qa', label: 'Agent 测试' },
        { username: 'auditor', label: '审计' },
        { username: 'dev', label: 'Agent 开发' },
        { username: 'user', label: '业务使用者' },
      ]}
    />
  );
}
