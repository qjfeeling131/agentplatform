/**
 * 交易中心 - 订单管理：服务端分页 / 条件筛选，抽屉展示订单详情（含商品行与关联退款）。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button,
  Card,
  DatePicker,
  Descriptions,
  Drawer,
  Form,
  Input,
  Select,
  Space,
  Table,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { EyeOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons';
import { PageHead, TimeText } from '../../../../shared/ui';
import { formatFen } from '../product/productShared';
import {
  ORDER_STATUS_OPTIONS,
  OrderStatusTag,
  RefundStatusTag,
  tapi,
  type PageData,
  type Row,
} from './tradeShared';

const { RangePicker } = DatePicker;

interface OrderFilters {
  orderNo?: string;
  bizOrderNo?: string;
  status?: string;
  externalUserId?: string;
  from?: string;
  to?: string;
}

export default function OrderListPage() {
  const [form] = Form.useForm();
  const [data, setData] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [filters, setFilters] = useState<OrderFilters>({});
  const [loading, setLoading] = useState(false);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detail, setDetail] = useState<Row | null>(null);
  const [refunds, setRefunds] = useState<Row[]>([]);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await tapi.get<PageData<Row>>('/orders', { page, size, ...filters });
      setData(res?.items || []);
      setTotal(res?.total || 0);
    } catch (e: any) {
      message.error(e?.message || '订单列表加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, filters]);

  useEffect(() => {
    load();
  }, [load]);

  function handleSearch() {
    const v = form.getFieldsValue();
    const range = v.createdRange as [any, any] | undefined;
    setPage(0);
    setFilters({
      orderNo: v.orderNo?.trim() || undefined,
      bizOrderNo: v.bizOrderNo?.trim() || undefined,
      status: v.status || undefined,
      externalUserId: v.externalUserId?.trim() || undefined,
      from: range?.[0] ? range[0].startOf('day').toISOString() : undefined,
      to: range?.[1] ? range[1].endOf('day').toISOString() : undefined,
    });
  }

  function handleReset() {
    form.resetFields();
    setPage(0);
    setFilters({});
  }

  async function openDetail(row: Row) {
    setDrawerOpen(true);
    setDetailLoading(true);
    setDetail(null);
    setRefunds([]);
    try {
      const [order, refundList] = await Promise.all([
        tapi.get<Row>(`/orders/${row.orderNo}`),
        tapi.get<Row[]>(`/orders/${row.orderNo}/refunds`),
      ]);
      setDetail(order);
      setRefunds(Array.isArray(refundList) ? refundList : []);
    } catch (e: any) {
      message.error(e?.message || '订单详情加载失败');
    } finally {
      setDetailLoading(false);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '订单号',
      dataIndex: 'orderNo',
      width: 210,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    {
      title: '业务单号',
      dataIndex: 'bizOrderNo',
      width: 180,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      render: (v: string) => <OrderStatusTag status={v} />,
    },
    { title: '外部用户', dataIndex: 'externalUserId', width: 140, render: (v: string) => v || '-' },
    {
      title: '应付金额',
      dataIndex: 'payableAmount',
      width: 110,
      align: 'right',
      render: (v: number, r) => formatFen(v, r.currency),
    },
    {
      title: '已付金额',
      dataIndex: 'paidAmount',
      width: 110,
      align: 'right',
      render: (v: number, r) => formatFen(v, r.currency),
    },
    {
      title: '已退金额',
      dataIndex: 'refundedAmount',
      width: 110,
      align: 'right',
      render: (v: number, r) => (
        <span style={{ color: Number(v) > 0 ? '#cf1322' : undefined }}>{formatFen(v, r.currency)}</span>
      ),
    },
    { title: '创建时间', dataIndex: 'createdAt', width: 130, render: (v: string) => <TimeText value={v} /> },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      fixed: 'right',
      render: (_, r) => (
        <Button type="link" size="small" icon={<EyeOutlined />} onClick={(e) => { e.stopPropagation(); openDetail(r); }}>
          详情
        </Button>
      ),
    },
  ];

  const itemColumns: TableColumnsType<Row> = [
    { title: '商品名称', dataIndex: 'name', render: (v: string) => v || '-' },
    { title: '业务商品ID', dataIndex: 'bizItemId', width: 180, render: (v: string) => <span className="mono">{v}</span> },
    { title: '数量', dataIndex: 'quantity', width: 80, align: 'right' },
    { title: '单价', dataIndex: 'unitAmount', width: 110, align: 'right', render: (v: number) => formatFen(v, detail?.currency) },
    { title: '小计', dataIndex: 'totalAmount', width: 120, align: 'right', render: (v: number) => formatFen(v, detail?.currency) },
  ];

  const refundColumns: TableColumnsType<Row> = [
    { title: '退款单号', dataIndex: 'refundNo', width: 200, render: (v: string) => <span className="mono">{v}</span> },
    {
      title: '退款金额',
      dataIndex: 'refundAmount',
      width: 120,
      align: 'right',
      render: (v: number, r) => formatFen(v, r.currency),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 120,
      render: (v: string) => <RefundStatusTag status={v} />,
    },
    { title: '申请时间', dataIndex: 'requestedAt', width: 150, render: (v: string) => <TimeText value={v} full /> },
  ];

  const amount = detail?.amount || {};

  return (
    <div>
      <PageHead
        title="订单管理"
        desc="查询交易订单、金额快照与关联退款，按订单号 / 业务单号 / 状态 / 外部用户 / 创建时间筛选"
        extra={
          <Button icon={<ReloadOutlined />} onClick={load}>
            刷新
          </Button>
        }
      />

      <Card style={{ marginBottom: 16 }}>
        <Form form={form} layout="inline" style={{ rowGap: 12 }}>
          <Form.Item name="orderNo" label="订单号">
            <Input allowClear placeholder="订单号模糊" style={{ width: 180 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="bizOrderNo" label="业务单号">
            <Input allowClear placeholder="业务单号模糊" style={{ width: 180 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="status" label="状态">
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              placeholder="订单状态"
              style={{ width: 170 }}
              options={ORDER_STATUS_OPTIONS}
            />
          </Form.Item>
          <Form.Item name="externalUserId" label="外部用户">
            <Input allowClear placeholder="外部用户ID" style={{ width: 160 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="createdRange" label="创建时间">
            <RangePicker showTime={false} />
          </Form.Item>
          <Form.Item>
            <Space>
              <Button type="primary" icon={<SearchOutlined />} onClick={handleSearch}>
                查询
              </Button>
              <Button onClick={handleReset}>重置</Button>
            </Space>
          </Form.Item>
        </Form>
      </Card>

      <Card>
        <Table
          rowKey="orderNo"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1320 }}
          onRow={(r) => ({ onClick: () => openDetail(r), style: { cursor: 'pointer' } })}
          pagination={{
            current: page + 1,
            pageSize: size,
            total,
            showSizeChanger: true,
            pageSizeOptions: ['10', '20', '50'],
            showTotal: (t) => `共 ${t} 条`,
            onChange: (nextPage, nextSize) => {
              setPage(nextPage - 1);
              setSize(nextSize);
            },
          }}
        />
      </Card>

      <Drawer
        title="订单详情"
        width={760}
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        destroyOnClose
      >
        {detailLoading ? (
          <div style={{ textAlign: 'center', padding: '48px 0', color: '#94a3b8' }}>加载中…</div>
        ) : detail ? (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="订单号" span={2}>
                <span className="mono">{detail.orderNo}</span>
              </Descriptions.Item>
              <Descriptions.Item label="业务类型">{detail.bizType || '-'}</Descriptions.Item>
              <Descriptions.Item label="订单状态">
                <OrderStatusTag status={detail.status} />
              </Descriptions.Item>
              <Descriptions.Item label="业务单号">
                <span className="mono">{detail.bizOrderNo || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="外部用户">{detail.externalUserId || '-'}</Descriptions.Item>
              <Descriptions.Item label="应用ID">
                <span className="mono">{detail.appId || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="租户ID">
                <span className="mono">{detail.tenantId || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="商品总额">{formatFen(amount.totalAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="优惠金额">{formatFen(amount.discountAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="应付金额">{formatFen(amount.payableAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="已付金额">{formatFen(amount.paidAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="已退金额">{formatFen(amount.refundedAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="可退金额">{formatFen(amount.refundableAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="创建时间">
                <TimeText value={detail.createdAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="支付时间">
                <TimeText value={detail.paidAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="过期时间">
                <TimeText value={detail.expireAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="更新时间">
                <TimeText value={detail.updatedAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="回调地址" span={2}>
                <span className="mono" style={{ wordBreak: 'break-all' }}>{detail.notifyUrl || '-'}</span>
              </Descriptions.Item>
            </Descriptions>

            <div>
              <h3 style={{ fontSize: 14, marginBottom: 8 }}>商品明细（{detail.items?.length || 0}）</h3>
              <Table
                rowKey={(r) => r.bizItemId}
                size="small"
                pagination={false}
                columns={itemColumns}
                dataSource={detail.items || []}
              />
            </div>

            <div>
              <h3 style={{ fontSize: 14, marginBottom: 8 }}>关联退款（{refunds.length}）</h3>
              <Table
                rowKey="refundNo"
                size="small"
                pagination={false}
                columns={refundColumns}
                dataSource={refunds}
                locale={{ emptyText: '暂无退款记录' }}
              />
            </div>
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
}
