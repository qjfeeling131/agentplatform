/** 类目与属性：类目树表格 + 类目新增/编辑（含父类目选择）+ 商品属性定义管理。 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Modal,
  Select,
  Space,
  Switch,
  Table,
  Tabs,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { PageHead, TimeText } from '../../../../shared/ui';
import {
  ATTR_SCOPE_OPTIONS,
  ATTR_VALUE_TYPE_OPTIONS,
  CategoryTreeSelect,
  papi,
  type Row,
} from './productShared';

/** 扁平类目 -> antd 树形表格数据（children 为空时删除，避免叶子出现展开箭头）。 */
function toCategoryTree(list: Row[]): Row[] {
  const map = new Map<string, Row>();
  list.forEach((c) => map.set(c.categoryId, { ...c, children: [] }));
  const roots: Row[] = [];
  list.forEach((c) => {
    const node = map.get(c.categoryId)!;
    if (c.parentId && map.has(c.parentId)) map.get(c.parentId)!.children.push(node);
    else roots.push(node);
  });
  const prune = (nodes: Row[]) =>
    nodes.forEach((n) => {
      if (Array.isArray(n.children) && n.children.length === 0) delete n.children;
      else if (n.children) prune(n.children);
    });
  prune(roots);
  return roots;
}

/** 编辑类目时，从父类目候选树中剔除自身及其子树，前端先拦一层环。 */
function excludeSubtree(treeData: any[], excludeId?: string): any[] {
  if (!excludeId) return treeData;
  const walk = (nodes: any[]): any[] =>
    nodes
      .filter((n) => n.value !== excludeId)
      .map((n) => ({ ...n, children: n.children ? walk(n.children) : undefined }));
  return walk(treeData);
}

function CategoriesTab() {
  const [categories, setCategories] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState<Row | null>(null);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/categories');
      setCategories(Array.isArray(data) ? data : []);
    } catch (e: any) {
      message.error(e?.message || '类目加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const treeData = useMemo(
    () =>
      categories.map((c) => ({
        value: c.categoryId,
        title: `${c.categoryName}（${c.categoryCode}）`,
      })),
    [categories],
  );
  const tableTreeData = useMemo(() => toCategoryTree(categories), [categories]);

  function openCreate(parent?: Row) {
    setEditing(null);
    form.resetFields();
    form.setFieldsValue({ sortOrder: 1, parentId: parent?.categoryId });
    setModalOpen(true);
  }

  function openEdit(record: Row) {
    setEditing(record);
    form.setFieldsValue({
      parentId: record.parentId || undefined,
      categoryCode: record.categoryCode,
      categoryName: record.categoryName,
      sortOrder: record.sortOrder ?? 1,
    });
    setModalOpen(true);
  }

  async function handleSave() {
    const values = await form.validateFields();
    setSaving(true);
    try {
      if (editing) {
        await papi.put(`/categories/${editing.categoryId}`, {
          parentId: values.parentId || null,
          categoryName: values.categoryName,
          sortOrder: values.sortOrder,
          version: editing.version,
        });
        message.success('类目已更新');
      } else {
        await papi.post('/categories', {
          parentId: values.parentId || null,
          categoryCode: values.categoryCode,
          categoryName: values.categoryName,
          sortOrder: values.sortOrder,
        });
        message.success('类目已创建');
      }
      setModalOpen(false);
      await load();
    } catch (e: any) {
      message.error(e?.message || '类目保存失败');
    } finally {
      setSaving(false);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '类目名称',
      dataIndex: 'categoryName',
      width: 260,
      render: (v: string, r) => (
        <Space direction="vertical" size={0}>
          <strong>{v}</strong>
          <span className="mono muted" style={{ fontSize: 12 }}>{r.categoryCode}</span>
        </Space>
      ),
    },
    { title: '类目路径', dataIndex: 'categoryPath', render: (v: string) => <span className="mono">{v || '-'}</span> },
    { title: '排序', dataIndex: 'sortOrder', width: 80 },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (v: string) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v || '-'}</Tag>,
    },
    { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
    { title: '更新时间', dataIndex: 'updatedAt', width: 150, render: (v: string) => <TimeText value={v} /> },
    {
      title: '操作',
      key: 'op',
      width: 170,
      fixed: 'right',
      render: (_, record) => (
        <Space size={0}>
          <Button type="link" size="small" onClick={() => openEdit(record)}>编辑</Button>
          <Button type="link" size="small" onClick={() => openCreate(record)}>加子类目</Button>
        </Space>
      ),
    },
  ];

  return (
    <>
      <Card
        title={`类目树（${categories.length}）`}
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load}>刷新</Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => openCreate()}>新建类目</Button>
          </Space>
        }
      >
        <Table
          rowKey="categoryId"
          columns={columns}
          dataSource={tableTreeData}
          loading={loading}
          pagination={false}
          scroll={{ x: 1000 }}
          defaultExpandAllRows
        />
      </Card>

      <Modal
        title={editing ? `编辑类目：${editing.categoryName}` : '新建类目'}
        open={modalOpen}
        width={520}
        confirmLoading={saving}
        okText="保存"
        cancelText="取消"
        onOk={handleSave}
        onCancel={() => setModalOpen(false)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="parentId" label="父类目（不选则为一级类目）">
            <CategoryTreeSelect treeData={excludeSubtree(treeData, editing?.categoryId)} />
          </Form.Item>
          <Form.Item
            name="categoryCode"
            label="类目编码"
            rules={[{ required: true, message: '请输入类目编码' }, { pattern: /^[A-Za-z0-9_-]+$/, message: '仅支持字母、数字、中划线与下划线' }]}
          >
            <Input placeholder="例如：DIGITAL-AUDIO" maxLength={64} disabled={!!editing} />
          </Form.Item>
          <Form.Item name="categoryName" label="类目名称" rules={[{ required: true, message: '请输入类目名称' }]}>
            <Input placeholder="例如：数码影音" maxLength={64} />
          </Form.Item>
          <Form.Item name="sortOrder" label="排序值（越小越靠前）">
            <InputNumber min={0} max={9999} precision={0} style={{ width: '100%' }} />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}

function AttributesTab() {
  const [attributes, setAttributes] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const data = await papi.get<Row[]>('/attributes');
      setAttributes(Array.isArray(data) ? data : []);
    } catch (e: any) {
      message.error(e?.message || '属性定义加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  async function handleCreate() {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await papi.post('/attributes', {
        attributeCode: values.attributeCode,
        attributeName: values.attributeName,
        valueType: values.valueType,
        scope: values.scope,
        required: !!values.required,
        options: values.valueType === 'ENUM' ? values.options || [] : null,
      });
      message.success('属性定义已创建');
      setModalOpen(false);
      form.resetFields();
      await load();
    } catch (e: any) {
      message.error(e?.message || '属性创建失败');
    } finally {
      setSaving(false);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '属性',
      dataIndex: 'attributeName',
      width: 220,
      render: (v: string, r) => (
        <Space direction="vertical" size={0}>
          <strong>{v}</strong>
          <span className="mono muted" style={{ fontSize: 12 }}>{r.attributeCode}</span>
        </Space>
      ),
    },
    { title: '值类型', dataIndex: 'valueType', width: 110, render: (v: string) => <Tag color="geekblue">{v}</Tag> },
    { title: '作用域', dataIndex: 'scope', width: 130, render: (v: string) => <Tag>{v}</Tag> },
    {
      title: '是否必填',
      dataIndex: 'required',
      width: 90,
      render: (v: boolean) => (v ? <Tag color="red">必填</Tag> : <Tag>可选</Tag>),
    },
    {
      title: '枚举选项',
      dataIndex: 'optionsJson',
      render: (json?: string) => {
        if (!json) return <span className="muted">-</span>;
        try {
          const opts = JSON.parse(json);
          return Array.isArray(opts) ? opts.map((o) => <Tag key={String(o)}>{String(o)}</Tag>) : <span className="mono">{json}</span>;
        } catch {
          return <span className="mono">{json}</span>;
        }
      },
    },
    { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
  ];

  return (
    <>
      <Card
        title={`属性定义（${attributes.length}）`}
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load}>刷新</Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => { form.resetFields(); form.setFieldsValue({ valueType: 'STRING', scope: 'PRODUCT', required: false }); setModalOpen(true); }}>
              新建属性
            </Button>
          </Space>
        }
      >
        <Table rowKey="attributeId" columns={columns} dataSource={attributes} loading={loading} pagination={false} scroll={{ x: 900 }} />
      </Card>

      <Modal
        title="新建属性定义"
        open={modalOpen}
        width={520}
        confirmLoading={saving}
        okText="创建"
        cancelText="取消"
        onOk={handleCreate}
        onCancel={() => setModalOpen(false)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="attributeCode" label="属性编码" rules={[{ required: true, message: '请输入属性编码' }, { pattern: /^[A-Za-z0-9_-]+$/, message: '仅支持字母、数字、中划线与下划线' }]}>
            <Input placeholder="例如：COLOR / WEIGHT" maxLength={64} />
          </Form.Item>
          <Form.Item name="attributeName" label="属性名称" rules={[{ required: true, message: '请输入属性名称' }]}>
            <Input placeholder="例如：颜色" maxLength={64} />
          </Form.Item>
          <Space style={{ display: 'flex' }} size={16}>
            <Form.Item name="valueType" label="值类型" style={{ flex: 1 }} rules={[{ required: true }]}>
              <Select options={ATTR_VALUE_TYPE_OPTIONS} />
            </Form.Item>
            <Form.Item name="scope" label="作用域" style={{ flex: 1 }} rules={[{ required: true }]}>
              <Select options={ATTR_SCOPE_OPTIONS} />
            </Form.Item>
          </Space>
          <Form.Item noStyle shouldUpdate={(prev, cur) => prev.valueType !== cur.valueType}>
            {({ getFieldValue }) =>
              getFieldValue('valueType') === 'ENUM' ? (
                <Form.Item name="options" label="枚举可选值" rules={[{ required: true, message: 'ENUM 类型至少需要一个选项' }]}>
                  <Select mode="tags" placeholder="输入选项后回车，例如：曜石黑 / 云朵白" tokenSeparators={[',']} />
                </Form.Item>
              ) : null
            }
          </Form.Item>
          <Form.Item name="required" label="是否必填" valuePropName="checked">
            <Switch checkedChildren="必填" unCheckedChildren="可选" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}

export default function CatalogPage() {
  return (
    <div>
      <PageHead title="类目与属性" desc="维护商品类目树与可复用的商品 / SKU 属性定义，类目是商品发布前置校验项" />
      <Tabs
        defaultActiveKey="categories"
        items={[
          { key: 'categories', label: '类目管理', children: <CategoriesTab /> },
          { key: 'attributes', label: '属性定义', children: <AttributesTab /> },
        ]}
      />
    </div>
  );
}
