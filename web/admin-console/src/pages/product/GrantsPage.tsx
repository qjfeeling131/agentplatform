/**
 * 渠道授权：
 * Tab1 授权管理 —— 多条件查询 / 新建 SELL·VIEW 授权 / 吊销（ACTIVE -> REVOKED）；
 * Tab2 渠道商品目录 —— 按必填渠道 + 可选 appId 查询渠道可见 / 可售商品。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button,
  Card,
  DatePicker,
  Form,
  Input,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { PlusOutlined, ReloadOutlined, SafetyOutlined, SearchOutlined, StopOutlined } from '@ant-design/icons';
import { PageHead, TimeText } from '../../../../shared/ui';
import {
  ADMIN_APP_ID,
  CHANNEL_OPTIONS,
  GRANT_STATUS_OPTIONS,
  PERMISSION_OPTIONS,
  ProductStatusTag,
  ChannelTag,
  papi,
  useCategories,
  useProducts,
  type Row,
} from './productShared';

const { RangePicker } = DatePicker;

interface GrantFilters {
  channelCode?: string;
  appId?: string;
  productId?: string;
  status?: string;
}

function GrantCreateModal({
  open,
  onClose,
  onSaved,
}: {
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);
  const { options: productOptions } = useProducts();

  useEffect(() => {
    if (open) {
      form.resetFields();
      form.setFieldsValue({
        channelCode: 'WEB',
        appId: ADMIN_APP_ID,
        permissionType: 'SELL',
      });
    }
  }, [open, form]);

  async function handleOk() {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await papi.post('/product-grants', {
        productId: values.productId,
        channelCode: values.channelCode,
        appId: values.appId.trim(),
        targetTenantId: values.targetTenantId?.trim() || null,
        permissionType: values.permissionType,
        validFrom: values.validRange?.[0] ? values.validRange[0].toISOString() : null,
        validTo: values.validRange?.[1] ? values.validRange[1].toISOString() : null,
      });
      message.success('渠道授权已创建');
      onSaved();
      onClose();
    } catch (e: any) {
      if (e?.errorFields) return;
      message.error(e?.message || '授权创建失败');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal title="新建渠道授权" open={open} width={580} confirmLoading={saving} okText="创建授权" cancelText="取消" onOk={handleOk} onCancel={onClose} destroyOnClose>
      <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
        <Form.Item name="productId" label="授权商品" rules={[{ required: true, message: '请选择商品' }]}>
          <Select showSearch optionFilterProp="label" placeholder="选择需要授权的商品" options={productOptions} />
        </Form.Item>
        <Space style={{ display: 'flex' }} size={16}>
          <Form.Item name="channelCode" label="渠道" style={{ flex: 1 }} rules={[{ required: true, message: '请选择渠道' }]}>
            <Select showSearch optionFilterProp="label" options={CHANNEL_OPTIONS} />
          </Form.Item>
          <Form.Item name="permissionType" label="权限类型" style={{ flex: 1 }} rules={[{ required: true }]}>
            <Select options={PERMISSION_OPTIONS} />
          </Form.Item>
        </Space>
        <Form.Item name="appId" label="授权目标应用 appId" rules={[{ required: true, message: '请输入目标应用 appId' }]}>
          <Input placeholder="被授权渠道侧应用的 UUID" maxLength={64} />
        </Form.Item>
        <Form.Item name="targetTenantId" label="目标租户 tenantId（选填）">
          <Input placeholder="跨租户授权时填写，留空为同租户" maxLength={64} />
        </Form.Item>
        <Form.Item name="validRange" label="授权有效期（选填，不填表示长期有效）">
          <RangePicker showTime style={{ width: '100%' }} />
        </Form.Item>
      </Form>
    </Modal>
  );
}

function GrantsTab() {
  const { options: productOptions, nameMap } = useProducts();
  const [filters, setFilters] = useState<GrantFilters>({ appId: ADMIN_APP_ID });
  const [grants, setGrants] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [revokingId, setRevokingId] = useState<string | null>(null);

  const load = useCallback(async (f: GrantFilters) => {
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/product-grants', {
        channelCode: f.channelCode || undefined,
        appId: f.appId?.trim() || undefined,
        productId: f.productId || undefined,
        status: f.status || undefined,
      });
      setGrants(Array.isArray(data) ? data : []);
    } catch (e: any) {
      message.error(e?.message || '授权列表加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load({ appId: ADMIN_APP_ID });
  }, [load]);

  async function handleRevoke(record: Row) {
    setRevokingId(record.grantId);
    try {
      await papi.post(`/product-grants/${record.grantId}/revoke`);
      message.success('授权已吊销');
      await load(filters);
    } catch (e: any) {
      message.error(e?.message || '吊销失败');
    } finally {
      setRevokingId(null);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '商品',
      dataIndex: 'productId',
      width: 240,
      render: (v: string) => (
        <Space direction="vertical" size={0}>
          <strong>{nameMap[v] || '未知商品'}</strong>
          <span className="mono muted" style={{ fontSize: 11 }}>{v}</span>
        </Space>
      ),
    },
    { title: '渠道', dataIndex: 'channelCode', width: 170, render: (v: string) => <ChannelTag code={v} /> },
    {
      title: '目标应用',
      dataIndex: 'targetAppId',
      width: 230,
      ellipsis: true,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
    {
      title: '权限',
      dataIndex: 'permissionType',
      width: 100,
      render: (v: string) => <Tag color={v === 'SELL' ? 'purple' : 'blue'}>{v === 'SELL' ? '销售' : '可见'}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (v: string) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v === 'ACTIVE' ? '生效中' : '已吊销'}</Tag>,
    },
    {
      title: '有效期',
      width: 280,
      render: (_, r) => (
        <span className="muted" style={{ fontSize: 12 }}>
          {r.validFrom ? <TimeText value={r.validFrom} full /> : '即刻'} ~ {r.validTo ? <TimeText value={r.validTo} full /> : '长期'}
        </span>
      ),
    },
    { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
    {
      title: '操作',
      key: 'op',
      width: 100,
      fixed: 'right',
      render: (_, r) =>
        r.status === 'ACTIVE' ? (
          <Popconfirm
            title="吊销该授权？"
            description="吊销后该渠道将不能继续访问 / 销售此商品。"
            okText="确认吊销"
            cancelText="取消"
            okButtonProps={{ danger: true, loading: revokingId === r.grantId }}
            onConfirm={() => handleRevoke(r)}
          >
            <Button type="link" size="small" danger icon={<StopOutlined />}>吊销</Button>
          </Popconfirm>
        ) : (
          <span className="muted">-</span>
        ),
    },
  ];

  return (
    <>
      <Card style={{ marginBottom: 16 }}>
        <Space wrap size={10}>
          <Select
            allowClear
            placeholder="渠道"
            style={{ width: 180 }}
            showSearch
            optionFilterProp="label"
            options={CHANNEL_OPTIONS}
            value={filters.channelCode}
            onChange={(v) => setFilters((f) => ({ ...f, channelCode: v }))}
          />
          <Input
            allowClear
            placeholder="应用 appId"
            style={{ width: 300 }}
            value={filters.appId}
            onChange={(e) => setFilters((f) => ({ ...f, appId: e.target.value }))}
          />
          <Select
            allowClear
            showSearch
            optionFilterProp="label"
            placeholder="商品"
            style={{ width: 260 }}
            options={productOptions}
            value={filters.productId}
            onChange={(v) => setFilters((f) => ({ ...f, productId: v }))}
          />
          <Select
            allowClear
            placeholder="状态"
            style={{ width: 150 }}
            options={GRANT_STATUS_OPTIONS}
            value={filters.status}
            onChange={(v) => setFilters((f) => ({ ...f, status: v }))}
          />
          <Button type="primary" icon={<SearchOutlined />} onClick={() => load(filters)}>查询</Button>
          <Button
            onClick={() => {
              const reset: GrantFilters = {};
              setFilters(reset);
              load(reset);
            }}
          >
            重置
          </Button>
          <Button type="primary" ghost icon={<PlusOutlined />} onClick={() => setCreateOpen(true)}>新建授权</Button>
        </Space>
      </Card>

      <Card title={`授权记录（${grants.length}）`}>
        <Table
          rowKey="grantId"
          columns={columns}
          dataSource={grants}
          loading={loading}
          pagination={{ pageSize: 10, showSizeChanger: false }}
          scroll={{ x: 1280 }}
        />
      </Card>

      <GrantCreateModal open={createOpen} onClose={() => setCreateOpen(false)} onSaved={() => load(filters)} />
    </>
  );
}

function ChannelProductsTab() {
  const { nameMap: categoryNameMap } = useCategories();
  const [channelCode, setChannelCode] = useState('WEB');
  const [appId, setAppId] = useState(ADMIN_APP_ID);
  const [items, setItems] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);
  const [queried, setQueried] = useState(false);

  const load = useCallback(async (channel: string, app: string) => {
    if (!channel) {
      message.warning('渠道编码必填');
      return;
    }
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/channel/products', {
        channelCode: channel,
        appId: app.trim() || undefined,
      });
      setItems(Array.isArray(data) ? data : []);
      setQueried(true);
    } catch (e: any) {
      message.error(e?.message || '渠道商品目录加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load('WEB', ADMIN_APP_ID);
  }, [load]);

  const columns: TableColumnsType<Row> = [
    {
      title: '商品',
      dataIndex: 'name',
      width: 260,
      render: (v: string, r) => (
        <Space direction="vertical" size={0}>
          <strong>{v}</strong>
          <span className="mono muted" style={{ fontSize: 11 }}>{r.productNo} · {r.productId}</span>
        </Space>
      ),
    },
    {
      title: '类目',
      dataIndex: 'categoryId',
      width: 180,
      render: (v: string) => categoryNameMap[v] || <span className="muted">{v || '-'}</span>,
    },
    { title: '商品状态', dataIndex: 'status', width: 110, render: (v: string) => <ProductStatusTag status={v} /> },
    { title: '渠道', dataIndex: 'channelCode', width: 170, render: (v: string) => <ChannelTag code={v} /> },
    {
      title: '可见方式',
      dataIndex: 'granted',
      width: 140,
      render: (v: boolean) => (v ? <Tag color="geekblue">授权商品</Tag> : <Tag color="green">自有已发布</Tag>),
    },
  ];

  return (
    <>
      <Card style={{ marginBottom: 16 }}>
        <Space wrap size={10}>
          <Select
            style={{ width: 220 }}
            showSearch
            optionFilterProp="label"
            options={CHANNEL_OPTIONS}
            value={channelCode}
            onChange={setChannelCode}
          />
          <Input
            placeholder="应用 appId（选填，默认当前管理端应用）"
            style={{ width: 360 }}
            value={appId}
            onChange={(e) => setAppId(e.target.value)}
          />
          <Button type="primary" icon={<SearchOutlined />} loading={loading} onClick={() => load(channelCode, appId)}>
            查询渠道商品
          </Button>
          <Button icon={<ReloadOutlined />} onClick={() => load(channelCode, appId)}>刷新</Button>
        </Space>
      </Card>
      <Card title={`渠道商品目录（${items.length}）`}>
        <Table
          rowKey="productId"
          columns={columns}
          dataSource={items}
          loading={loading}
          pagination={{ pageSize: 10, showSizeChanger: false }}
          scroll={{ x: 900 }}
          locale={{ emptyText: queried ? '该渠道暂无可展示商品' : '请先查询' }}
        />
      </Card>
    </>
  );
}

export default function GrantsPage() {
  return (
    <div>
      <PageHead
        title="渠道授权"
        desc="管理商品对 WEB / APP / 小程序 / POS / 开放平台的销售与可见授权，并核对各渠道实际可访问的商品目录"
      />
      <Tabs
        defaultActiveKey="grants"
        items={[
          { key: 'grants', label: <span><SafetyOutlined /> 授权管理</span>, children: <GrantsTab /> },
          { key: 'channel', label: <span><SearchOutlined /> 渠道商品目录</span>, children: <ChannelProductsTab /> },
        ]}
      />
    </div>
  );
}
