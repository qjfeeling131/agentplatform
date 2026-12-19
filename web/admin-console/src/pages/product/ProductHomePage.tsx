/** 商品中心总览：核心指标、快捷入口、最近商品。 */
import { useCallback, useEffect, useState } from 'react';
import { Button, Card, Col, Row as AntRow, Space, Table } from 'antd';
import type { TableColumnsType } from 'antd';
import {
  AppstoreOutlined,
  ArrowRightOutlined,
  DollarOutlined,
  PlusOutlined,
  SafetyOutlined,
  ShoppingOutlined,
  TagsOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { MetricCard, PageHead, TimeText } from '../../../../shared/ui';
import { papi, ProductStatusTag, type PageData, type Row } from './productShared';

export default function ProductHomePage() {
  const navigate = useNavigate();
  const [loading, setLoading] = useState(false);
  const [total, setTotal] = useState(0);
  const [published, setPublished] = useState(0);
  const [categoryCount, setCategoryCount] = useState(0);
  const [priceListCount, setPriceListCount] = useState(0);
  const [activeGrants, setActiveGrants] = useState(0);
  const [recent, setRecent] = useState<Row[]>([]);

  const load = useCallback(async () => {
    setLoading(true);
    const results = await Promise.allSettled([
      papi.get<PageData>('/products', { page: 0, size: 8 }),
      papi.get<PageData>('/products', { page: 0, size: 1, status: 'PUBLISHED' }),
      papi.get<Row[]>('/categories'),
      papi.get<Row[]>('/price-lists'),
      papi.get<Row[]>('/product-grants', { status: 'ACTIVE' }),
    ]);
    const [allRes, pubRes, catRes, listRes, grantRes] = results;
    if (allRes.status === 'fulfilled') {
      setTotal(allRes.value?.total || 0);
      setRecent(allRes.value?.items || []);
    }
    if (pubRes.status === 'fulfilled') setPublished(pubRes.value?.total || 0);
    if (catRes.status === 'fulfilled') setCategoryCount(catRes.value?.length || 0);
    if (listRes.status === 'fulfilled') setPriceListCount(listRes.value?.length || 0);
    if (grantRes.status === 'fulfilled') setActiveGrants(grantRes.value?.length || 0);
    setLoading(false);
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const entries = [
    { key: '/product/list', title: '商品管理', desc: 'SPU/SKU、审核发布下架全生命周期', icon: <ShoppingOutlined />, tone: '#2563eb' },
    { key: '/product/catalog', title: '类目与属性', desc: '类目树、商品属性定义', icon: <AppstoreOutlined />, tone: '#7c3aed' },
    { key: '/product/prices', title: '价格管理', desc: '价格表与 SKU 销售价格', icon: <DollarOutlined />, tone: '#0891b2' },
    { key: '/product/rules', title: '定价规则', desc: '阶梯/折扣规则校验发布与版本', icon: <ThunderboltOutlined />, tone: '#d97706' },
    { key: '/product/quote', title: '报价试算', desc: '按渠道、价表与数量试算成交价', icon: <TagsOutlined />, tone: '#059669' },
    { key: '/product/grants', title: '渠道授权', desc: '渠道授权、吊销与渠道商品目录', icon: <SafetyOutlined />, tone: '#dc2626' },
  ];

  const columns: TableColumnsType<Row> = [
    { title: '商品', dataIndex: 'name', render: (v: string, r) => (
      <a onClick={() => navigate(`/product/list/${r.productId}`)}>{v}</a>
    ) },
    { title: '商品编号', dataIndex: 'productNo', width: 210, render: (v: string) => <span className="mono">{v}</span> },
    { title: '状态', dataIndex: 'status', width: 110, render: (v: string) => <ProductStatusTag status={v} /> },
    { title: '更新时间', dataIndex: 'updatedAt', width: 150, render: (v: string) => <TimeText value={v} /> },
  ];

  return (
    <div>
      <PageHead
        title="商品中心"
        desc="商品、类目属性、价格与规则、报价试算、渠道授权的一体化运营工作台"
        extra={
          <Space>
            <Button icon={<ArrowRightOutlined />} onClick={() => navigate('/product/quote')}>
              报价试算
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/product/list?create=1')}>
              新建商品
            </Button>
          </Space>
        }
      />

      <AntRow gutter={[16, 16]}>
        <Col xs={12} md={8} xl={4}>
          <MetricCard label="商品总数" value={total} suffix="个" tone="blue" icon={<ShoppingOutlined />} />
        </Col>
        <Col xs={12} md={8} xl={4}>
          <MetricCard label="已发布" value={published} suffix="个" tone="green" icon={<AppstoreOutlined />} />
        </Col>
        <Col xs={12} md={8} xl={4}>
          <MetricCard label="类目" value={categoryCount} suffix="个" tone="violet" icon={<AppstoreOutlined />} />
        </Col>
        <Col xs={12} md={8} xl={4}>
          <MetricCard label="价格表" value={priceListCount} suffix="张" tone="blue" icon={<DollarOutlined />} />
        </Col>
        <Col xs={12} md={8} xl={4}>
          <MetricCard label="生效授权" value={activeGrants} suffix="条" tone="orange" icon={<SafetyOutlined />} />
        </Col>
        <Col xs={24} md={8} xl={4}>
          <MetricCard label="运营入口" value={6} suffix="个模块" tone="green" icon={<TagsOutlined />} />
        </Col>
      </AntRow>

      <AntRow gutter={[16, 16]} style={{ marginTop: 16 }}>
        {entries.map((entry) => (
          <Col xs={24} sm={12} xl={8} key={entry.key}>
            <Card hoverable className="product-entry-card" onClick={() => navigate(entry.key)}>
              <div className="product-entry">
                <span className="product-entry-icon" style={{ background: `${entry.tone}14`, color: entry.tone }}>
                  {entry.icon}
                </span>
                <div className="product-entry-body">
                  <div className="product-entry-title">{entry.title}</div>
                  <div className="product-entry-desc">{entry.desc}</div>
                </div>
                <ArrowRightOutlined className="product-entry-arrow" />
              </div>
            </Card>
          </Col>
        ))}
      </AntRow>

      <Card title="最近商品" style={{ marginTop: 16 }} extra={<a onClick={() => navigate('/product/list')}>全部商品</a>}>
        <Table
          rowKey="productId"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={recent}
          pagination={false}
          onRow={(r) => ({ onClick: () => navigate(`/product/list/${r.productId}`), style: { cursor: 'pointer' } })}
        />
      </Card>
    </div>
  );
}
