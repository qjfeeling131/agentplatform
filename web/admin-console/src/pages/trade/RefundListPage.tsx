/**
 * 交易中心 - 退款单：服务端分页 / 筛选（时间过滤 requested_at），
 * 抽屉通过 GET /refunds/{refundNo} 拉取详情并展示全部字段。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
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
  REFUND_STATUS_OPTIONS,
  RefundStatusTag,
  tapi,
  type PageData,
  type Row,
} from './tradeShared';

const { RangePicker } = DatePicker;

interface RefundFilters {
  refundNo?: string;
  paymentNo?: string;
  orderNo?: string;
  status?: string;
  from?: string;
  to?: string;
}

export default function RefundListPage() {
  const [form] = Form.useForm();
  const [data, setData] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [filters, setFilters] = useState<RefundFilters>({});
  const [loading, setLoading] = useState(false);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detail, setDetail] = useState<Row | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await tapi.get<PageData<Row>>('/refunds', { page, size, ...filters });
      setData(res?.items || []);
      setTotal(res?.total || 0);
    } catch (e: any) {
      message.error(e?.message || '退款单列表加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, filters]);

  useEffect(() => {
    load();
  }, [load]);

  function handleSearch() {
    const v = form.getFieldsValue();
    const range = v.requestedRange as [any, any] | undefined;
    setPage(0);
    setFilters({
      refundNo: v.refundNo?.trim() || undefined,
      paymentNo: v.paymentNo?.trim() || undefined,
      orderNo: v.orderNo?.trim() || undefined,
      status: v.status || undefined,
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
    try {
      const result = await tapi.get<Row>(`/refunds/${row.refundNo}`);
      setDetail(result);
    } catch (e: any) {
      message.error(e?.message || '退款详情加载失败');
    } finally {
      setDetailLoading(false);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '退款单号',
      dataIndex: 'refundNo',
      width: 210,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    {
      title: '支付单号',
      dataIndex: 'paymentNo',
      width: 200,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
    {
      title: '订单号',
      dataIndex: 'orderNo',
      width: 200,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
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
    {
      title: '渠道退款单号',
      dataIndex: 'channelRefundNo',
      width: 190,
      render: (v: string) => (v ? <span className="mono">{v}</span> : '-'),
    },
    { title: '申请时间', dataIndex: 'requestedAt', width: 140, render: (v: string) => <TimeText value={v} /> },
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

  return (
    <div>
      <PageHead
        title="退款单"
        desc="查询退款申请、渠道退款单号与处理状态，按退款单号 / 支付单号 / 订单号 / 状态 / 申请时间筛选"
        extra={
          <Button icon={<ReloadOutlined />} onClick={load}>
            刷新
          </Button>
        }
      />

      <Card style={{ marginBottom: 16 }}>
        <Form form={form} layout="inline" style={{ rowGap: 12 }}>
          <Form.Item name="refundNo" label="退款单号">
            <Input allowClear placeholder="退款单号模糊" style={{ width: 170 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="paymentNo" label="支付单号">
            <Input allowClear placeholder="支付单号模糊" style={{ width: 170 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="orderNo" label="订单号">
            <Input allowClear placeholder="订单号模糊" style={{ width: 170 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="status" label="状态">
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              placeholder="退款状态"
              style={{ width: 150 }}
              options={REFUND_STATUS_OPTIONS}
            />
          </Form.Item>
          <Form.Item name="requestedRange" label="申请时间">
            <RangePicker />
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
          rowKey="refundNo"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1400 }}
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

      <Drawer title="退款单详情" width={640} open={drawerOpen} onClose={() => setDrawerOpen(false)} destroyOnClose>
        {detailLoading ? (
          <div style={{ textAlign: 'center', padding: '48px 0', color: '#94a3b8' }}>加载中…</div>
        ) : detail ? (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            {detail.failReason ? (
              <Alert type="error" showIcon message="退款失败原因" description={detail.failReason} />
            ) : null}
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="退款单号" span={2}>
                <span className="mono">{detail.refundNo}</span>
              </Descriptions.Item>
              <Descriptions.Item label="支付单号" span={2}>
                <span className="mono">{detail.paymentNo || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="订单号" span={2}>
                <span className="mono">{detail.orderNo || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="退款状态">
                <RefundStatusTag status={detail.status} />
              </Descriptions.Item>
              <Descriptions.Item label="退款金额">{formatFen(detail.refundAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="币种">{detail.currency || '-'}</Descriptions.Item>
              <Descriptions.Item label="渠道退款单号">
                {detail.channelRefundNo ? <span className="mono">{detail.channelRefundNo}</span> : '-'}
              </Descriptions.Item>
              <Descriptions.Item label="申请时间">
                <TimeText value={detail.requestedAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="完成时间" span={2}>
                <TimeText value={detail.finishedAt} full />
              </Descriptions.Item>
            </Descriptions>
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
}
