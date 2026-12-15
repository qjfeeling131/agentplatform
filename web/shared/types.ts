/** 两个控制台共用的后端契约类型（字段与后端 service 返回保持一致）。 */

export interface Paged<T> {
  items: T[];
  total: number;
  page: number;
  page_size: number;
}

export interface AgentSummary {
  id: string;
  tenant_id?: string;
  agent_code: string;
  agent_name: string;
  description?: string;
  status: string;
  engine_type?: string;
  engine_version?: string;
  current_version?: string;
  publish_status?: string;
  current_version_id?: string | null;
  created_at?: string;
  updated_at?: string;
}

export interface AgentVersion {
  id: string;
  agent_id: string;
  version: string;
  engine_type: string;
  engine_version: string;
  agent_config: Record<string, any>;
  engine_config: Record<string, any>;
  publish_status: string;
  created_by?: string;
  created_at?: string;
}

export interface AgentDetail extends AgentSummary {
  versions: AgentVersion[];
}

export interface AgentDefinition {
  agent_id: string;
  tenant_id?: string;
  name: string;
  description?: string;
  engine: { type: string; version: string };
  agent_version: string;
  model_config: { provider?: string; model?: string } & Record<string, any>;
  prompt: { system?: string } & Record<string, any>;
  skills: string[];
  tools: string[];
  knowledge_bases: string[];
  execution_config: { timeout?: number; max_retries?: number } & Record<string, any>;
  engine_config: Record<string, any>;
}

export interface ModelItem {
  id: string;
  provider: string;
  model_name: string;
  api_base?: string;
  status?: string;
}

export interface SkillItem {
  id: string;
  skill_code: string;
  skill_name: string;
  description?: string;
  version?: string;
  status?: string;
}

export interface PluginItem {
  id: string;
  plugin_code: string;
  plugin_name: string;
  plugin_type: string;
  endpoint?: string;
  status?: string;
}

export interface KnowledgeBaseItem {
  id: string;
  kb_code: string;
  kb_name: string;
  description?: string;
  document_count?: number;
  status?: string;
}

export interface CatalogSummary {
  agents: number;
  models: number;
  skills: number;
  plugins: number;
  knowledge_bases: number;
}

export interface TenantQuota {
  resource_type: string;
  quota: number;
  used: number;
}

export interface TenantInfo {
  id: string;
  tenant_code: string;
  tenant_name: string;
  isolation_mode: string;
  status: string;
  policy?: { isolation_level?: string; rls_enabled?: boolean; description?: string };
  quotas?: TenantQuota[];
  member_count?: number;
  created_at?: string;
}

export interface TenantMember {
  id: string;
  tenant_id: string;
  user_id: string;
  member_role: string;
  status: string;
  joined_at?: string;
}

export interface ValidationCheck {
  name: string;
  status: string;
  message: string;
}

export interface ValidationResult {
  valid: boolean;
  checks: ValidationCheck[];
  version?: string;
  engine_type?: string;
}

export interface TimelineEvent {
  id: string;
  agent_id: string;
  from_status?: string;
  to_status?: string;
  action: string;
  detail?: Record<string, any>;
  operator_id?: string;
  created_at?: string;
}

export interface PublishedAgent {
  agent_id: string;
  version_id: string;
  version: string;
  engine_type: string;
  publish_status: string;
  published_at?: string;
}

export interface ReleaseRule {
  id: string;
  release_id: string;
  rule_type: string;
  rule_config: Record<string, any>;
  priority: number;
  enabled: boolean;
}

export interface ReleaseItem {
  id: string;
  agent_id: string;
  agent_version_id?: string;
  version?: string;
  engine_type?: string;
  release_status: string;
  traffic_percentage: number;
  release_config?: Record<string, any>;
  rules?: ReleaseRule[];
  created_at?: string;
}

export interface ExecutionEvent {
  event_id?: string;
  execution_id?: string;
  seq?: number;
  event_type: string;
  payload?: any;
  trace_id?: string;
  created_at?: string;
}

export interface RoutingInfo {
  matched_rule?: string;
  engine_type?: string;
  version?: string;
  bucket?: number;
  release_id?: string | null;
  agent_version_id?: string;
}

export interface ExecutionTask {
  execution_id: string;
  agent_id: string;
  agent_version_id?: string;
  engine_type?: string;
  user_id?: string | null;
  session_id?: string | null;
  trace_id?: string;
  status: string;
  input?: Record<string, any>;
  result?: any;
  error_code?: string | null;
  error_message?: string | null;
  started_at?: string | null;
  finished_at?: string | null;
  duration_ms?: number | null;
  created_at?: string;
  events?: ExecutionEvent[];
  routing?: RoutingInfo;
}

export interface EngineInfo {
  engine: string;
  adapter: string;
  available: boolean;
  info?: any;
}

export interface OpsEngineMetric {
  engine: string;
  total: number;
  succeeded: number;
  success_rate: number;
  avg_duration_ms: number;
}

export interface OpsOverview {
  period_days: number;
  executions: number;
  succeeded: number;
  failed: number;
  success_rate: number;
  active_agents: number;
  active_users: number;
  avg_duration_ms: number;
  p50_duration_ms: number;
  p95_duration_ms: number;
  p99_duration_ms: number;
  prompt_tokens: number;
  completion_tokens: number;
  total_tokens: number;
  estimated_cost: number;
  currency: string;
  engines: OpsEngineMetric[];
}

export interface OpsDailyMetric {
  day: string;
  total: number;
  succeeded: number;
  failed: number;
  avg_duration_ms: number;
  tokens: number;
  cost: number;
}

export interface OpsExecution {
  execution_id: string;
  agent_id: string;
  agent_version_id?: string;
  engine_type?: string;
  user_id?: string | null;
  session_id?: string | null;
  trace_id?: string;
  status: string;
  started_at?: string | null;
  finished_at?: string | null;
  duration_ms?: number | null;
  error_code?: string | null;
  created_at?: string;
}

export interface UsageRecord {
  model_provider?: string;
  model_name: string;
  prompt_tokens: number;
  completion_tokens: number;
  total_tokens: number;
  estimated_cost: number;
}

export interface OpsExecutionDetail extends OpsExecution {
  usage: UsageRecord[];
  events: ExecutionEvent[];
}

export interface UsageByModel {
  provider: string;
  model: string;
  calls: number;
  prompt_tokens: number;
  completion_tokens: number;
  total_tokens: number;
  cost: number;
}

export interface UsageReport {
  days: number;
  total_tokens: number;
  total_cost: number;
  currency: string;
  by_model: UsageByModel[];
}

export interface OpsAgentMetric {
  agent_id: string;
  engine_type?: string;
  total: number;
  succeeded: number;
  success_rate: number;
  avg_duration_ms: number;
  total_tokens: number;
  estimated_cost: number;
}

export interface OpsAlert {
  level: string;
  name: string;
  detail: string;
  value: number;
}

export interface TraceDetail {
  trace_id: string;
  executions: OpsExecution[];
  events: { event_type: string; payload?: any; execution_id?: string; created_at?: string }[];
}

export interface UserItem {
  id: string;
  username: string;
  display_name: string;
  email?: string;
  phone?: string;
  status: string;
  created_at?: string;
  updated_at?: string;
}

export interface AuditEvent {
  id: string;
  tenant_id?: string | null;
  user_id?: string | null;
  username?: string;
  action: string;
  resource_type?: string;
  resource_id?: string;
  result: string;
  source_ip?: string;
  trace_id?: string;
  before_data?: any;
  after_data?: any;
  created_at?: string;
}

export interface LoginAuditEvent {
  id: string;
  user_id?: string | null;
  username?: string;
  result: string;
  reason?: string;
  source_ip?: string;
  trace_id?: string;
  created_at?: string;
}
