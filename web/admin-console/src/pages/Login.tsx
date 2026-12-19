import { LoginScreen } from '../../../shared/login';
import { ADMIN_APP_ID } from './product/productShared';

export default function Login() {
  return (
    <LoginScreen
      appId={ADMIN_APP_ID}
      badge="EAP"
      brandName="Agent 管理控制台"
      brandSub="AGENT MANAGEMENT"
      heroTitle="统一管理企业 Agent"
      heroAccent="定义 · 版本 · 发布 · 治理"
      heroDesc="以统一 Agent 定义为唯一事实来源，打通模型、Skill、工具与知识库能力目录；通过双引擎（DSH / LangGraph）适配与灰度发布，把 Agent 安全地交付到业务场景。"
      features={[
        { title: '统一 Agent 定义', desc: '引擎无关的模型/提示词/技能/工具配置，一处维护多引擎运行' },
        { title: '版本与生命周期', desc: '创建版本、校验、提交审批、发布与下线全链路留痕' },
        { title: '能力目录', desc: '模型、Skill、Tool/MCP 插件与知识库统一注册复用' },
        { title: '治理与审计', desc: '用户、租户成员、配额、操作与登录审计可追溯' },
      ]}
      accounts={[
        { username: 'admin', label: '平台管理员' },
        { username: 'pm', label: 'Agent 产品经理' },
        { username: 'dev', label: 'Agent 开发' },
        { username: 'qa', label: 'Agent 测试' },
        { username: 'release', label: '发布管理员' },
        { username: 'user', label: '业务使用者' },
        { username: 'auditor', label: '审计' },
      ]}
    />
  );
}
