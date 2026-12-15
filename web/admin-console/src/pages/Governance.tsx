import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Button,
  Card,
  Descriptions,
  Empty,
  Form,
  Input,
  Modal,
  Progress,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { api } from '../../../shared/api';
import { NoPermission, useAuth } from '../../../shared/auth';
import type { Paged } from '../../../shared/types';
import type {
  AuditEvent,
  LoginAuditEvent,
  TenantInfo,
  TenantMember,
  UserItem,
} from '../../../shared/types';
import { PageHead, ROLE_LABELS, StatusTag, TimeText, formatNumber } from '../../../shared/ui';

export default function Governance() {
  const { has } = useAuth();
  const canReadUser = has('user:read');
  const canWriteUser = has('user:write');
  const canReadTenant = has('tenant:read');
  const canAudit = has('audit:read');

  const [users, setUsers] = useState<UserItem[]>([]);
  const [userTotal, setUserTotal] = useState(0);
  const [userPage, setUserPage] = useState(1);
  const [userKeyword, setUserKeyword] = useState('');
  const [usersLoading, setUsersLoading] = useState(false);
  const [userModalOpen, setUserModalOpen] = useState(false);
  const [editingUser, setEditingUser] = useState<UserItem | null>(null);
  const [userSubmitting, setUserSubmitting] = useState(false);
  const [userForm] = Form.useForm();

  const [tenant, setTenant] = useState<TenantInfo | null>(null);
  const [members, setMembers] = useState<TenantMember[]>([]);
  const [tenantLoading, setTenantLoading] = useState(false);

  const [audits, setAudits] = useState<AuditEvent[]>([]);
  const [auditTotal, setAuditTotal] = useState(0);
  const [auditPage, setAuditPage] = useState(1);
  const [auditLoading, setAuditLoading] = useState(false);
  const [auditFilters, setAuditFilters] = useState<{ action?: string; result?: string; keyword?: string }>({});

  const [logins, setLogins] = useState<LoginAuditEvent[]>([]);
  const [loginTotal, setLoginTotal] = useState(0);
  const [loginPage, setLoginPage] = useState(1);
  const [loginLoading, setLoginLoading] = useState(false);
  const [loginResult, setLoginResult] = useState<string | undefined>();

  const loadUsers = useCallback(async () => {
    if (!canReadUser) return;
    setUsersLoading(true);
    try {
      const data = await api.get<Paged<UserItem>>('/users', {
        page: userPage,
        page_size: 10,
        keyword: userKeyword,
      });
      setUsers(data?.items || []);
      setUserTotal(data?.total || 0);
    } catch (error: any) {
      message.error(error?.message || '用户列表加载失败');
    } finally {
      setUsersLoading(false);
    }
  }, [canReadUser, userPage, userKeyword]);

  const loadTenant = useCallback(async () => {
    if (!canReadTenant) return;
    setTenantLoading(true);
    try {
      const info = await api.get<TenantInfo>('/tenants/current');
      setTenant(info);
      const memberList = await api.get<TenantMember[]>(`/tenants/${info.id}/members`);
      setMembers(memberList || []);
    } catch (error: any) {
      message.error(error?.message || '租户信息加载失败');
    } finally {
      setTenantLoading(false);
    }
  }, [canReadTenant]);

  const loadAudits = useCallback(async () => {
    if (!canAudit) return;
    setAuditLoading(true);
    try {
      const data = await api.get<Paged<AuditEvent>>('/audits/events', {
        page: auditPage,
        page_size: 10,
        action: auditFilters.action,
        result: auditFilters.result,
        keyword: auditFilters.keyword,
      });
      setAudits(data?.items || []);
      setAuditTotal(data?.total || 0);
    } catch (error: any) {
      message.error(error?.message || '审计事件加载失败');
    } finally {
      setAuditLoading(false);
    }
  }, [canAudit, auditPage, auditFilters]);

  const loadLogins = useCallback(async () => {
    if (!canAudit) return;
    setLoginLoading(true);
    try {
      const data = await api.get<Paged<LoginAuditEvent>>('/audits/login-events', {
        page: loginPage,
        page_size: 10,
        result: loginResult,
      });
      setLogins(data?.items || []);
      setLoginTotal(data?.total || 0);
    } catch (error: any) {
      message.error(error?.message || '登录审计加载失败');
    } finally {
      setLoginLoading(false);
    }
  }, [canAudit, loginPage, loginResult]);

  useEffect(() => {
    loadUsers();
  }, [loadUsers]);

  useEffect(() => {
    loadTenant();
  }, [loadTenant]);

  useEffect(() => {
    loadAudits();
  }, [loadAudits]);

  useEffect(() => {
    loadLogins();
  }, [loadLogins]);

  const userNameMap = useMemo(() => {
    const map: Record<string, string> = {};
    users.forEach((item) => {
      map[item.id] = `${item.display_name}（${item.username}）`;
    });
    return map;
  }, [users]);

  function openUserModal(record?: UserItem) {
    setEditingUser(record || null);
    userForm.resetFields();
    if (record) {
      userForm.setFieldsValue({
        display_name: record.display_name,
        email: record.email,
        phone: record.phone,
      });
    }
    setUserModalOpen(true);
  }

  async function saveUser() {
    const values = await userForm.validateFields();
    setUserSubmitting(true);
    try {
      if (editingUser) {
        await api.put(`/users/${editingUser.id}`, {
          display_name: values.display_name,
          email: values.email,
          phone: values.phone,
        });
        message.success('用户信息已更新');
      } else {
        await api.post('/users', {
          username: values.username,
          display_name: values.display_name,
          email: values.email,
        });
        message.success('用户已创建');
      }
      setUserModalOpen(false);
      loadUsers();
    } catch (error: any) {
      message.error(error?.message || '保存失败');
    } finally {
      setUserSubmitting(false);
    }
  }

  async function toggleUserStatus(record: UserItem) {
    const next = record.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE';
    try {
      await api.post(`/users/${record.id}/status`, { status: next });
      message.success(next === 'ACTIVE' ? '已启用' : '已停用');
      loadUsers();
    } catch (error: any) {
      message.error(error?.message || '状态更新失败');
    }
  }

  const userColumns: TableColumnsType<UserItem> = [
    {
      title: '用户',
      dataIndex: 'display_name',
      render: (value: string, record) => (
        <span>
          <b style={{ fontSize: 13 }}>{value}</b>
          <div className="mono muted">{record.username}</div>
        </span>
      ),
    },
    { title: '邮箱', dataIndex: 'email', render: (value: string) => <span className="muted">{value || '-'}</span> },
    { title: '手机', dataIndex: 'phone', width: 140, render: (value: string) => value || '-' },
    { title: '状态', dataIndex: 'status', width: 100, render: (value: string) => <StatusTag value={value} /> },
    { title: '创建时间', dataIndex: 'created_at', width: 130, render: (value: string) => <TimeText value={value} /> },
    {
      title: '操作',
      width: 160,
      render: (_: unknown, record) => (
        <Space size={2}>
          <Button type="link" size="small" disabled={!canWriteUser} onClick={() => openUserModal(record)}>
            编辑
          </Button>
          <Button type="link" size="small" disabled={!canWriteUser} onClick={() => toggleUserStatus(record)}>
            {record.status === 'ACTIVE' ? '停用' : '启用'}
          </Button>
        </Space>
      ),
    },
  ];

  const memberColumns: TableColumnsType<TenantMember> = [
    {
      title: '成员',
      dataIndex: 'user_id',
      render: (value: string) => userNameMap[value] || <span className="mono">{value.slice(0, 8)}</span>,
    },
    {
      title: '租户角色',
      dataIndex: 'member_role',
      width: 160,
      render: (value: string) => <Tag color="geekblue">{ROLE_LABELS[value] || value}</Tag>,
    },
    { title: '状态', dataIndex: 'status', width: 100, render: (value: string) => <StatusTag value={value} /> },
    { title: '加入时间', dataIndex: 'joined_at', width: 140, render: (value: string) => <TimeText value={value} full /> },
  ];

  const auditColumns: TableColumnsType<AuditEvent> = [
    { title: '时间', dataIndex: 'created_at', width: 150, render: (value: string) => <TimeText value={value} full /> },
    { title: '操作人', dataIndex: 'username', width: 130, render: (value: string) => value || '-' },
    { title: '动作', dataIndex: 'action', width: 180, render: (value: string) => <span className="mono">{value}</span> },
    {
      title: '资源',
      dataIndex: 'resource_type',
      width: 160,
      render: (value: string, record) => (
        <span>
          <div>{value || '-'}</div>
          <div className="mono muted">{(record.resource_id || '').slice(0, 8)}</div>
        </span>
      ),
    },
    { title: '结果', dataIndex: 'result', width: 90, render: (value: string) => <Tag color={value === 'SUCCESS' ? 'green' : 'red'}>{value}</Tag> },
    { title: 'Trace', dataIndex: 'trace_id', render: (value: string) => <span className="mono muted">{value || '-'}</span> },
  ];

  const loginColumns: TableColumnsType<LoginAuditEvent> = [
    { title: '时间', dataIndex: 'created_at', width: 150, render: (value: string) => <TimeText value={value} full /> },
    { title: '账号', dataIndex: 'username', width: 140, render: (value: string) => value || '-' },
    { title: '结果', dataIndex: 'result', width: 90, render: (value: string) => <Tag color={value === 'SUCCESS' ? 'green' : 'red'}>{value}</Tag> },
    { title: '原因', dataIndex: 'reason', render: (value: string) => value || '-' },
    { title: '来源 IP', dataIndex: 'source_ip', width: 140, render: (value: string) => value || '-' },
  ];

  return (
    <>
      <PageHead
        title="治理与审计"
        desc="用户档案、租户成员与配额，以及平台操作与登录审计，满足可追溯与合规要求。"
      />

      <Tabs
        defaultActiveKey="users"
        items={[
          {
            key: 'users',
            label: '用户管理',
            children: canReadUser ? (
              <Card>
                <div className="table-toolbar">
                  <Input.Search
                    allowClear
                    placeholder="搜索用户名 / 姓名 / 邮箱"
                    style={{ width: 260 }}
                    onSearch={(value) => {
                      setUserPage(1);
                      setUserKeyword(value);
                    }}
                  />
                  <Button icon={<ReloadOutlined />} onClick={loadUsers}>
                    刷新
                  </Button>
                  <span style={{ flex: 1 }} />
                  {canWriteUser ? (
                    <Button type="primary" icon={<PlusOutlined />} onClick={() => openUserModal()}>
                      新建用户
                    </Button>
                  ) : (
                    <Tag color="orange">当前角色无 user:write 权限</Tag>
                  )}
                </div>
                <Table<UserItem>
                  rowKey="id"
                  size="middle"
                  loading={usersLoading}
                  columns={userColumns}
                  dataSource={users}
                  pagination={{
                    current: userPage,
                    pageSize: 10,
                    total: userTotal,
                    showTotal: (value) => `共 ${value} 人`,
                    onChange: setUserPage,
                  }}
                />
              </Card>
            ) : (
              <NoPermission permission="user:read" />
            ),
          },
          {
            key: 'tenant',
            label: '租户成员与配额',
            children: canReadTenant ? (
              <Space direction="vertical" size={16} style={{ width: '100%' }}>
                <Card title="租户信息" loading={tenantLoading}>
                  <Descriptions
                    column={3}
                    size="small"
                    items={[
                      { key: 'name', label: '租户名称', children: tenant?.tenant_name || '-' },
                      { key: 'code', label: '租户编码', children: tenant?.tenant_code || '-' },
                      { key: 'status', label: '状态', children: <StatusTag value={tenant?.status} /> },
                      { key: 'iso', label: '隔离模式', children: tenant?.isolation_mode || '-' },
                      { key: 'level', label: '隔离等级', children: tenant?.policy?.isolation_level || '-' },
                      {
                        key: 'rls',
                        label: 'RLS',
                        children: tenant?.policy?.rls_enabled ? <Tag color="green">已开启</Tag> : <Tag>未开启</Tag>,
                      },
                      { key: 'members', label: '活跃成员', children: formatNumber(tenant?.member_count) },
                    ]}
                  />
                </Card>
                <Card title="资源配额">
                  {(tenant?.quotas || []).length === 0 && (
                    <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无配额" />
                  )}
                  {(tenant?.quotas || []).map((quota) => {
                    const percent = quota.quota ? Math.min(100, Math.round((quota.used / quota.quota) * 100)) : 0;
                    return (
                      <div key={quota.resource_type} style={{ marginBottom: 12 }}>
                        <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12.5, marginBottom: 4 }}>
                          <span style={{ color: '#64748b' }}>{quota.resource_type}</span>
                          <span>
                            {formatNumber(quota.used)} / {formatNumber(quota.quota)}
                          </span>
                        </div>
                        <Progress percent={percent} showInfo={false} strokeColor="#2563eb" />
                      </div>
                    );
                  })}
                </Card>
                <Card title={`租户成员（${members.length}）`}>
                  <Table<TenantMember>
                    rowKey="id"
                    size="small"
                    loading={tenantLoading}
                    columns={memberColumns}
                    dataSource={members}
                    pagination={false}
                  />
                </Card>
              </Space>
            ) : (
              <NoPermission permission="tenant:read" />
            ),
          },
          {
            key: 'audits',
            label: '审计事件',
            children: canAudit ? (
              <Card>
                <div className="table-toolbar">
                  <Input.Search
                    allowClear
                    placeholder="搜索操作人 / 动作 / 资源 ID"
                    style={{ width: 260 }}
                    onSearch={(value) => {
                      setAuditPage(1);
                      setAuditFilters((prev) => ({ ...prev, keyword: value }));
                    }}
                  />
                  <Select
                    allowClear
                    placeholder="结果"
                    style={{ width: 120 }}
                    value={auditFilters.result}
                    onChange={(value) => {
                      setAuditPage(1);
                      setAuditFilters((prev) => ({ ...prev, result: value }));
                    }}
                    options={[
                      { value: 'SUCCESS', label: 'SUCCESS' },
                      { value: 'FAILED', label: 'FAILED' },
                    ]}
                  />
                  <Button icon={<ReloadOutlined />} onClick={loadAudits}>
                    刷新
                  </Button>
                  <span className="muted">共 {auditTotal} 条</span>
                </div>
                <Table<AuditEvent>
                  rowKey="id"
                  size="middle"
                  loading={auditLoading}
                  columns={auditColumns}
                  dataSource={audits}
                  pagination={{
                    current: auditPage,
                    pageSize: 10,
                    total: auditTotal,
                    showTotal: (value) => `共 ${value} 条`,
                    onChange: setAuditPage,
                  }}
                />
              </Card>
            ) : (
              <NoPermission permission="audit:read" />
            ),
          },
          {
            key: 'logins',
            label: '登录审计',
            children: canAudit ? (
              <Card>
                <div className="table-toolbar">
                  <Select
                    allowClear
                    placeholder="登录结果"
                    style={{ width: 140 }}
                    value={loginResult}
                    onChange={(value) => {
                      setLoginPage(1);
                      setLoginResult(value);
                    }}
                    options={[
                      { value: 'SUCCESS', label: 'SUCCESS' },
                      { value: 'FAILED', label: 'FAILED' },
                    ]}
                  />
                  <Button icon={<ReloadOutlined />} onClick={loadLogins}>
                    刷新
                  </Button>
                  <span className="muted">共 {loginTotal} 条</span>
                </div>
                <Table<LoginAuditEvent>
                  rowKey="id"
                  size="middle"
                  loading={loginLoading}
                  columns={loginColumns}
                  dataSource={logins}
                  pagination={{
                    current: loginPage,
                    pageSize: 10,
                    total: loginTotal,
                    showTotal: (value) => `共 ${value} 条`,
                    onChange: setLoginPage,
                  }}
                />
              </Card>
            ) : (
              <NoPermission permission="audit:read" />
            ),
          },
        ]}
      />

      <Modal
        title={editingUser ? '编辑用户' : '新建用户'}
        open={userModalOpen}
        onCancel={() => setUserModalOpen(false)}
        onOk={saveUser}
        confirmLoading={userSubmitting}
        okText="保存"
        destroyOnClose
      >
        <Form form={userForm} layout="vertical" preserve={false}>
          {!editingUser && (
            <Form.Item name="username" label="登录账号" rules={[{ required: true, message: '请输入账号' }]}>
              <Input placeholder="如 zhangsan" />
            </Form.Item>
          )}
          <Form.Item name="display_name" label="姓名" rules={[{ required: true, message: '请输入姓名' }]}>
            <Input placeholder="如 张三" />
          </Form.Item>
          <Form.Item name="email" label="邮箱">
            <Input placeholder="name@company.com" />
          </Form.Item>
          {editingUser && (
            <Form.Item name="phone" label="手机">
              <Input placeholder="13800000000" />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </>
  );
}
