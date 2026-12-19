/** 商品列表：服务端分页/筛选 + 新建商品（强制幂等键）。 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Button, Card, Form, Input, Modal, Select, Space, Table, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { PageHead, TimeText } from '../../../../shared/ui';
import {
  CategoryTreeSelect,
  genIdemKey,
  papi,
  PRODUCT_STATUS_OPTIONS,
  PRODUCT_TYPE_OPTIONS,
  ProductStatusTag,
  useCategories,
  type PageData,
  type Row,
} from './productShared';

interface Filters {
  keyword?: string;
  status?: string;
  categoryId?: string;
}

export default function ProductListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { treeData, nameMap, reload: reloadCategories } = useCategories();

  const [data, setData] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(10);
  const [filters, setFilters] = useState<Filters>({});
  const [loading, setLoading] = useState(false);

  const [createOpen, setCreateOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await papi.get<PageData>('/products', {
        page,
        size,
        keyword: filters.keyword,
        status: filters.status,
        categoryId: filters.categoryId,
      });
      setData(res?.items || []);
      setTotal(res?.total || 0);
    } catch (e: any) {
      message.error(e?.message || '商品列表加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, filters]);

  useEffect(() => {
    load();
  }, [load]);

  // /product/list?create=1 时自动打开新建弹窗（总览页快捷入口）。
  useEffect(() => {
    if (searchParams.get('create') === '1') {
      openCreate();
      searchParams.delete('create');
      setSearchParams(searchParams, { replace: true });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function openCreate() {
    form.resetFields();
    form.setFieldsValue({ productType: 'PHYSICAL' });
    setCreateOpen(true);
  }

  async function handleCreate() {
    const values = await form.validateFields();
    setSubmitting(true);
    try {
      const detail = await papi.post<Row>(
        '/products',
        {
          name: values.name,
          description: values.description,
          productType: values.productType,
          categoryId: values.categoryId,
          brandName: values.brandName,
        },
        { 'Idempotency-Key': genIdemKey() },
      );
      message.success(`商品已创建：${detail.productNo}`);
      setCreateOpen(false);
      form.resetFields();
      reloadCategories();
      navigate(`/product/list/${detail.productId}`);
    } catch (e: any) {
      message.error(e?.message || '创建失败');
    } finally {
      setSubmitting(false);
    }
  }

  const columns: TableColumnsType<Row> = useMemo(
    () => [
      {
        title: '商品名称',
        dataIndex: 'name',
        render: (v: string, r) => (
          <a onClick={(e) => { e.stopPropagation(); navigate(`/product/list/${r.productId}`); }}>{v}</a>
        ),
      },
      { title: '商品编号', dataIndex: 'productNo', width: 200, render: (v: string) => <span className="mono">{v}</span> },
      {
        title: '类目',
        dataIndex: 'categoryId',
        width: 140,
        render: (v: string) => (v ? nameMap[v] || <span className="mono">{v.slice(-8)}</span> : '-'),
      },
      { title: '品牌', dataIndex: 'brandName', width: 120, render: (v: string) => v || '-' },
      {
        title: '类型',
        dataIndex: 'productType',
        width: 100,
        render: (v: string) => PRODUCT_TYPE_OPTIONS.find((t) => t.value === v)?.label || v || '-',
      },
      { title: '状态', dataIndex: 'status', width: 100, render: (v: string) => <ProductStatusTag status={v} /> },
      { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
      { title: '更新时间', dataIndex: 'updatedAt', width: 140, render: (v: string) => <TimeText value={v} /> },
    ],
    [nameMap, navigate],
  );

  return (
    <div>
      <PageHead
        title="商品管理"
        desc="维护商品 SPU 基础信息与 SKU，执行提交审核、审批、发布、下架等生命周期操作"
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load}>
              刷新
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
              新建商品
            </Button>
          </Space>
        }
      />

      <Card style={{ marginBottom: 16 }}>
        <Space wrap size="middle">
          <Input.Search
            allowClear
            placeholder="搜索商品名称 / 编号"
            style={{ width: 240 }}
            defaultValue={filters.keyword}
            onSearch={(keyword) => {
              setPage(0);
              setFilters((f) => ({ ...f, keyword: keyword || undefined }));
            }}
          />
          <Select
            allowClear
            placeholder="商品状态"
            style={{ width: 150 }}
            options={PRODUCT_STATUS_OPTIONS}
            value={filters.status}
            onChange={(status) => {
              setPage(0);
              setFilters((f) => ({ ...f, status }));
            }}
          />
          <div style={{ width: 240 }}>
            <CategoryTreeSelect
              treeData={treeData}
              value={filters.categoryId}
              onChange={(categoryId) => {
                setPage(0);
                setFilters((f) => ({ ...f, categoryId: (categoryId as string) || undefined }));
              }}
            />
          </div>
          <Button
            onClick={() => {
              setPage(0);
              setFilters({});
            }}
          >
            重置
          </Button>
        </Space>
      </Card>

      <Card>
        <Table
          rowKey="productId"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1100 }}
          onRow={(r) => ({ onClick: () => navigate(`/product/list/${r.productId}`), style: { cursor: 'pointer' } })}
          pagination={{
            current: page + 1,
            pageSize: size,
            total,
            showSizeChanger: true,
            showTotal: (t) => `共 ${t} 条`,
            onChange: (nextPage, nextSize) => {
              setPage(nextPage - 1);
              setSize(nextSize);
            },
          }}
        />
      </Card>

      <Modal
        title="新建商品"
        open={createOpen}
        width={560}
        confirmLoading={submitting}
        okText="创建并维护 SKU"
        cancelText="取消"
        onOk={handleCreate}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="name" label="商品名称" rules={[{ required: true, message: '请输入商品名称' }, { max: 128 }]}>
            <Input placeholder="例如：无线降噪耳机 Pro" maxLength={128} showCount />
          </Form.Item>
          <Form.Item name="categoryId" label="商品类目" rules={[{ required: true, message: '请选择类目（发布前置校验需要）' }]}>
            <CategoryTreeSelect treeData={treeData} />
          </Form.Item>
          <Space style={{ display: 'flex' }} size={16}>
            <Form.Item name="productType" label="商品类型" style={{ flex: 1 }} rules={[{ required: true }]}>
              <Select options={PRODUCT_TYPE_OPTIONS} />
            </Form.Item>
            <Form.Item name="brandName" label="品牌" style={{ flex: 1 }}>
              <Input placeholder="例如：Acme" maxLength={64} />
            </Form.Item>
          </Space>
          <Form.Item name="description" label="商品描述">
            <Input.TextArea rows={3} maxLength={1024} showCount placeholder="选填，商品卖点、规格概述等" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
