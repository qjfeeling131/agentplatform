/**
 * 商品详情：基础信息编辑、SKU 管理（含中文规格 Map 编辑）、生命周期操作、属性与媒体只读展示。
 * 所有写操作成功后用响应/重新拉取刷新，确保 version 与后端一致。
 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Empty,
  Form,
  Input,
  InputNumber,
  Modal,
  Space,
  Table,
  Tag,
  Tooltip,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import {
  ArrowLeftOutlined,
  DeleteOutlined,
  EditOutlined,
  PlusOutlined,
  SafetyCertificateOutlined,
} from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { PageHead, TimeText } from '../../../../shared/ui';
import {
  CategoryTreeSelect,
  papi,
  PRODUCT_TYPE_OPTIONS,
  ProductStatusTag,
  useCategories,
  type Row,
} from './productShared';

interface LifecycleAction {
  key: string;
  label: string;
  type?: 'primary' | 'default' | 'dashed' | 'link' | 'text';
  danger?: boolean;
  needComment?: boolean;
  hint?: string;
}

const LIFECYCLE_ACTIONS: Record<string, LifecycleAction[]> = {
  DRAFT: [{ key: 'submit-review', label: '提交审核', type: 'primary' }],
  PENDING_REVIEW: [
    { key: 'approve', label: '审核通过', type: 'primary' },
    { key: 'reject', label: '驳回', danger: true, needComment: true, hint: '驳回时必须填写原因，便于运营修改后重新提交。' },
  ],
  REJECTED: [{ key: 'submit-review', label: '重新提交审核', type: 'primary' }],
  APPROVED: [
    { key: 'publish', label: '发布商品', type: 'primary', hint: '发布前校验：类目存在、至少 1 个启用 SKU、且已配置有效销售价。' },
  ],
  PUBLISHED: [{ key: 'off-shelf', label: '下架', danger: true }],
  UNPUBLISHED: [{ key: 'publish', label: '重新上架', type: 'primary' }],
};

/** 规格 Map 编辑器：本地维护键值行，变更时向 Form 输出对象。Modal destroyOnClose 保证每次打开重新初始化。 */
function SpecMapInput({
  value,
  onChange,
}: {
  value?: Record<string, unknown>;
  onChange?: (next: Record<string, string>) => void;
}) {
  const [pairs, setPairs] = useState<{ k: string; v: string }[]>(() =>
    Object.entries(value || {}).map(([k, v]) => ({
      k,
      v: v == null ? '' : typeof v === 'object' ? JSON.stringify(v) : String(v),
    })),
  );

  const emit = (next: { k: string; v: string }[]) => {
    setPairs(next);
    const map: Record<string, string> = {};
    next.forEach((p) => {
      const key = p.k.trim();
      if (key) map[key] = p.v;
    });
    onChange?.(map);
  };

  return (
    <div>
      <Space direction="vertical" style={{ width: '100%' }} size={8}>
        {pairs.map((pair, index) => (
          <Space.Compact key={index} style={{ width: '100%' }}>
            <Input
              style={{ width: '38%' }}
              placeholder="规格名（如 颜色）"
              value={pair.k}
              onChange={(e) => emit(pairs.map((p, i) => (i === index ? { ...p, k: e.target.value } : p)))}
            />
            <Input
              style={{ width: '52%' }}
              placeholder="规格值（如 曜石黑）"
              value={pair.v}
              onChange={(e) => emit(pairs.map((p, i) => (i === index ? { ...p, v: e.target.value } : p)))}
            />
            <Button
              danger
              icon={<DeleteOutlined />}
              onClick={() => emit(pairs.filter((_, i) => i !== index))}
            />
          </Space.Compact>
        ))}
        <Button
          type="dashed"
          block
          icon={<PlusOutlined />}
          onClick={() => emit([...pairs, { k: '', v: '' }])}
        >
          添加规格
        </Button>
      </Space>
    </div>
  );
}

export default function ProductDetailPage() {
  const { productId } = useParams<{ productId: string }>();
  const navigate = useNavigate();
  const { treeData, nameMap } = useCategories();

  const [detail, setDetail] = useState<Row | null>(null);
  const [loading, setLoading] = useState(true);

  const [editOpen, setEditOpen] = useState(false);
  const [editSaving, setEditSaving] = useState(false);
  const [editForm] = Form.useForm();

  const [skuOpen, setSkuOpen] = useState(false);
  const [skuEditing, setSkuEditing] = useState<Row | null>(null);
  const [skuSaving, setSkuSaving] = useState(false);
  const [skuForm] = Form.useForm();

  const [action, setAction] = useState<LifecycleAction | null>(null);
  const [actionLoading, setActionLoading] = useState(false);
  const [actionForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!productId) return;
    setLoading(true);
    try {
      const data = await papi.get<Row>(`/products/${productId}`);
      setDetail(data);
    } catch (e: any) {
      message.error(e?.message || '商品详情加载失败');
    } finally {
      setLoading(false);
    }
  }, [productId]);

  useEffect(() => {
    load();
  }, [load]);

  const lifecycleActions = useMemo(
    () => (detail?.status ? LIFECYCLE_ACTIONS[detail.status] || [] : []),
    [detail?.status],
  );

  function openEdit() {
    if (!detail) return;
    editForm.setFieldsValue({
      name: detail.name,
      description: detail.description,
      categoryId: detail.categoryId,
      brandName: detail.brandName,
    });
    setEditOpen(true);
  }

  async function handleEditSave() {
    const values = await editForm.validateFields();
    setEditSaving(true);
    try {
      const updated = await papi.put<Row>(`/products/${productId}`, { ...values, version: detail?.version });
      setDetail(updated);
      message.success('商品信息已更新');
      setEditOpen(false);
    } catch (e: any) {
      message.error(e?.message || '保存失败');
    } finally {
      setEditSaving(false);
    }
  }

  function openSkuCreate() {
    setSkuEditing(null);
    skuForm.resetFields();
    setSkuOpen(true);
  }

  function openSkuEdit(sku: Row) {
    setSkuEditing(sku);
    skuForm.setFieldsValue({
      skuCode: sku.skuCode,
      skuName: sku.skuName,
      barcode: sku.barcode,
      weightGram: sku.weightGram,
      specs: sku.specs || {},
    });
    setSkuOpen(true);
  }

  async function handleSkuSave() {
    const values = await skuForm.validateFields();
    setSkuSaving(true);
    try {
      if (skuEditing) {
        const updated = await papi.put<Row>(`/skus/${skuEditing.skuId}`, {
          skuName: values.skuName,
          barcode: values.barcode,
          specs: values.specs || {},
          weightGram: values.weightGram ?? null,
          version: skuEditing.version,
        });
        message.success(`SKU 已更新（v${updated.version}）`);
      } else {
        const created = await papi.post<Row>(`/products/${productId}/skus`, {
          skuCode: values.skuCode,
          skuName: values.skuName,
          barcode: values.barcode,
          specs: values.specs || {},
          weightGram: values.weightGram ?? null,
        });
        message.success(`SKU 已创建：${created.skuCode}`);
      }
      setSkuOpen(false);
      await load();
    } catch (e: any) {
      message.error(e?.message || 'SKU 保存失败');
    } finally {
      setSkuSaving(false);
    }
  }

  function openAction(act: LifecycleAction) {
    actionForm.resetFields();
    setAction(act);
  }

  async function handleActionConfirm() {
    if (!action) return;
    let values: any = {};
    try {
      values = await actionForm.validateFields();
    } catch {
      return;
    }
    setActionLoading(true);
    try {
      const updated = await papi.post<Row>(`/products/${productId}/${action.key}`, {
        reason: values.reason,
        comment: values.comment,
      });
      setDetail(updated);
      message.success(`操作成功，当前状态：${updated.status}`);
      setAction(null);
    } catch (e: any) {
      message.error(e?.message || '操作失败');
    } finally {
      setActionLoading(false);
    }
  }

  const skuColumns: TableColumnsType<Row> = [
    { title: 'SKU 编码', dataIndex: 'skuCode', width: 190, render: (v: string) => <span className="mono">{v}</span> },
    { title: 'SKU 名称', dataIndex: 'skuName', width: 180, render: (v: string) => v || '-' },
    { title: '条码', dataIndex: 'barcode', width: 140, render: (v: string) => (v ? <span className="mono">{v}</span> : '-') },
    {
      title: '规格',
      dataIndex: 'specs',
      render: (specs: Record<string, unknown>) => {
        const entries = Object.entries(specs || {});
        if (!entries.length) return <Tag>-</Tag>;
        return (
          <Space size={[4, 4]} wrap>
            {entries.map(([k, v]) => (
              <Tag key={k} style={{ marginInlineEnd: 0 }}>
                {k}: {String(v)}
              </Tag>
            ))}
          </Space>
        );
      },
    },
    { title: '重量(g)', dataIndex: 'weightGram', width: 90, render: (v?: number) => v ?? '-' },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (v: string) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v || '-'}</Tag>,
    },
    { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
    {
      title: '操作',
      key: 'op',
      width: 90,
      fixed: 'right',
      render: (_, sku) => (
        <Button type="link" size="small" icon={<EditOutlined />} onClick={() => openSkuEdit(sku)}>
          编辑
        </Button>
      ),
    },
  ];

  const attributes: Row[] = detail?.attributes || [];
  const media: Row[] = detail?.media || [];

  return (
    <div>
      <PageHead
        title={
          <Space>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/product/list')} />
            <span>{detail?.name || '商品详情'}</span>
            {detail && <ProductStatusTag status={detail.status} />}
          </Space>
        }
        desc={detail ? `${detail.productNo} · 版本 v${detail.version} · 更新于 ${detail.updatedAt || '-'}` : '加载中…'}
        extra={
          <Space wrap>
            <Button icon={<EditOutlined />} onClick={openEdit} disabled={!detail}>
              编辑基础信息
            </Button>
            {lifecycleActions.map((act) => (
              <Button key={act.key} type={act.type || 'default'} danger={act.danger} onClick={() => openAction(act)}>
                {act.label}
              </Button>
            ))}
          </Space>
        }
      />

      {detail?.status === 'APPROVED' && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          message="发布前置条件"
          description="类目存在、至少 1 个 ACTIVE SKU、且价格表中已配置该商品 SKU 的有效销售价；任一不满足时发布会被拒绝（PRICE_NOT_CONFIGURED）。"
        />
      )}

      <Card loading={loading} style={{ marginBottom: 16 }}>
        <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small" bordered>
          <Descriptions.Item label="商品 ID">
            <span className="mono">{detail?.productId}</span>
          </Descriptions.Item>
          <Descriptions.Item label="商品编号">
            <span className="mono">{detail?.productNo}</span>
          </Descriptions.Item>
          <Descriptions.Item label="当前状态">
            <ProductStatusTag status={detail?.status} />
          </Descriptions.Item>
          <Descriptions.Item label="商品类目">
            {detail?.categoryId ? nameMap[detail.categoryId] || <span className="mono">{detail.categoryId}</span> : '-'}
          </Descriptions.Item>
          <Descriptions.Item label="商品类型">
            {PRODUCT_TYPE_OPTIONS.find((t) => t.value === detail?.productType)?.label || detail?.productType || '-'}
          </Descriptions.Item>
          <Descriptions.Item label="品牌">{detail?.brandName || '-'}</Descriptions.Item>
          <Descriptions.Item label="创建人">{detail?.createdBy || '-'}</Descriptions.Item>
          <Descriptions.Item label="更新人">{detail?.updatedBy || '-'}</Descriptions.Item>
          <Descriptions.Item label="更新时间">
            <TimeText value={detail?.updatedAt} full />
          </Descriptions.Item>
          <Descriptions.Item label="商品描述" span={3}>
            {detail?.description || <span className="muted">暂无描述</span>}
          </Descriptions.Item>
        </Descriptions>
      </Card>

      <Card
        title={
          <Space>
            <SafetyCertificateOutlined />
            <span>SKU 规格</span>
            <Tag>{detail?.skus?.length || 0}</Tag>
          </Space>
        }
        extra={
          <Button type="primary" ghost icon={<PlusOutlined />} onClick={openSkuCreate}>
            新增 SKU
          </Button>
        }
        style={{ marginBottom: 16 }}
      >
        <Table
          rowKey="skuId"
          size="middle"
          columns={skuColumns}
          dataSource={detail?.skus || []}
          loading={loading}
          pagination={false}
          scroll={{ x: 1000 }}
          locale={{ emptyText: <Empty description="暂无 SKU，发布前至少需要 1 个启用 SKU" /> }}
        />
      </Card>

      <Space direction="vertical" size={16} style={{ width: '100%' }}>
        <Card title={`商品属性（${attributes.length}）`}>
          {attributes.length ? (
            <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small">
              {attributes.map((attr) => (
                <Descriptions.Item key={attr.attributeId || attr.attributeCode} label={attr.attributeName || attr.attributeCode}>
                  {typeof attr.value === 'object' ? JSON.stringify(attr.value) : String(attr.value ?? '-')}
                </Descriptions.Item>
              ))}
            </Descriptions>
          ) : (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="创建商品时未携带属性值" />
          )}
        </Card>

        <Card title={`媒体资源（${media.length}）`}>
          {media.length ? (
            <Space wrap>
              {media.map((m) => (
                <Tooltip key={m.mediaId} title={`${m.mediaType} · ${m.storageKey}`}>
                  <Tag icon={<SafetyCertificateOutlined />} color="blue">
                    {m.fileName || m.storageKey}
                    {m.primary ? '（主图）' : ''}
                  </Tag>
                </Tooltip>
              ))}
            </Space>
          ) : (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无媒体资源" />
          )}
        </Card>
      </Space>

      {/* 编辑基础信息 */}
      <Modal
        title="编辑商品基础信息"
        open={editOpen}
        width={560}
        confirmLoading={editSaving}
        okText="保存"
        cancelText="取消"
        onOk={handleEditSave}
        onCancel={() => setEditOpen(false)}
        destroyOnClose
      >
        <Form form={editForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="name" label="商品名称" rules={[{ required: true, message: '请输入商品名称' }, { max: 128 }]}>
            <Input maxLength={128} showCount />
          </Form.Item>
          <Form.Item name="categoryId" label="商品类目" rules={[{ required: true, message: '请选择类目' }]}>
            <CategoryTreeSelect treeData={treeData} />
          </Form.Item>
          <Form.Item name="brandName" label="品牌">
            <Input maxLength={64} />
          </Form.Item>
          <Form.Item name="description" label="商品描述">
            <Input.TextArea rows={3} maxLength={1024} showCount />
          </Form.Item>
        </Form>
      </Modal>

      {/* 新增 / 编辑 SKU */}
      <Modal
        title={skuEditing ? `编辑 SKU：${skuEditing.skuCode}` : '新增 SKU'}
        open={skuOpen}
        width={600}
        confirmLoading={skuSaving}
        okText={skuEditing ? '保存修改' : '创建 SKU'}
        cancelText="取消"
        onOk={handleSkuSave}
        onCancel={() => setSkuOpen(false)}
        destroyOnClose
      >
        <Form form={skuForm} layout="vertical" style={{ marginTop: 16 }}>
          <Space style={{ display: 'flex' }} size={16}>
            <Form.Item
              name="skuCode"
              label="SKU 编码"
              style={{ flex: 1 }}
              rules={[{ required: true, message: '请输入 SKU 编码' }]}
            >
              <Input placeholder="例如：SKU-BLACK-256" maxLength={64} disabled={!!skuEditing} />
            </Form.Item>
            <Form.Item name="skuName" label="SKU 名称" style={{ flex: 1 }} rules={[{ required: true, message: '请输入 SKU 名称' }]}>
              <Input placeholder="例如：曜石黑 256G" maxLength={128} />
            </Form.Item>
          </Space>
          <Space style={{ display: 'flex' }} size={16}>
            <Form.Item name="barcode" label="条码" style={{ flex: 1 }}>
              <Input placeholder="选填" maxLength={64} />
            </Form.Item>
            <Form.Item name="weightGram" label="重量（克）" style={{ flex: 1 }}>
              <InputNumber min={0} precision={0} style={{ width: '100%' }} placeholder="选填，整数克" />
            </Form.Item>
          </Space>
          <Form.Item name="specs" label="规格（中文键值，原样存储与展示）">
            <SpecMapInput />
          </Form.Item>
        </Form>
      </Modal>

      {/* 生命周期确认 */}
      <Modal
        title={action?.label}
        open={!!action}
        confirmLoading={actionLoading}
        okText="确认执行"
        cancelText="取消"
        okButtonProps={{ danger: action?.danger }}
        onOk={handleActionConfirm}
        onCancel={() => setAction(null)}
        destroyOnClose
      >
        {action?.hint && <Alert type="warning" showIcon style={{ marginBottom: 12 }} message={action.hint} />}
        <Form form={actionForm} layout="vertical">
          <Form.Item name="reason" label="原因分类（选填）">
            <Input placeholder="例如：信息完善 / 合规整改 / 季节性下架" maxLength={64} />
          </Form.Item>
          <Form.Item
            name="comment"
            label="操作备注"
            rules={action?.needComment ? [{ required: true, message: '该操作必须填写备注/原因' }] : undefined}
          >
            <Input.TextArea rows={3} maxLength={512} showCount placeholder="记录本次审核/上下架的说明，将写入审计与发布记录" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
