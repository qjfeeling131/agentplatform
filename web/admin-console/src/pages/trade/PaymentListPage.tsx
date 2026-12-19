/**
 * 交易中心 - 支付单：服务端分页 / 筛选，抽屉展示 PaymentView 全字段与失败原因。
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
  CHANNEL_OPTIONS,
  ChannelTag,
  PAYMENT_STATUS_OPTIONS,
  PaymentStatusTag,
  tapi,
  type PageData,
  type Row,
} from './tradeShared';

const { RangePicker } = DatePicker;

interface PaymentFilters {
  paymentNo?: string;
  orderNo?: string;
  channelCode?: string;
  status?: string;
  from?: string;
  to?: string;
}

export default function PaymentListPage() {
  const [form] = Form.useForm();
  const [data, setData] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [filters, setFilters] = useState<PaymentFilters>({});
  const [loading, setLoading] = useState(false);
  const [detail, setDetail] = useState<Row | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await tapi.get<PageData<Row>>('/payments', { page, size, ...filters });
      setData(res?.items || []);
      setTotal(res?.total || 0);
    } catch (e: any) {
      message.error(e?.message || '支付单列表加载失败');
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
      paymentNo: v.paymentNo?.trim() || undefined,
      orderNo: v.orderNo?.trim() || undefined,
      channelCode: v.channelCode || undefined,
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

  const columns: TableColumnsType<Row> = [
    {
      title: '支付单号',
      dataIndex: 'paymentNo',
      width: 210,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    {
      title: '订单号',
      dataIndex: 'orderNo',
      width: 200,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
    {
      title: '渠道',
      dataIndex: 'channelCode',
      width: 110,
      render: (v: string) => <ChannelTag code={v} />,
    },
    {
      title: '金额',
      dataIndex: 'amount',
      width: 110,
      align: 'right',
      render: (v: number, r) => formatFen(v, r.currency),
    },
    {
      title: '已退',
      dataIndex: 'refundedAmount',
      width: 100,
      align: 'right',
      render: (v: number, r) => formatFen(v, r.currency),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (v: string) => <PaymentStatusTag status={v} />,
    },
    { title: '创建时间', dataIndex: 'createdAt', width: 130, render: (v: string) => <TimeText value={v} /> },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      fixed: 'right',
      render: (_, r) => (
        <Button type="link" size="small" icon={<EyeOutlined />} onClick={(e) => { e.stopPropagation(); setDetail(r); }}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHead
        title="支付单"
        desc="查询支付单、渠道、金额与退款情况，按支付单号 / 订单号 / 渠道 / 状态 / 创建时间筛选"
        extra={
          <Button icon={<ReloadOutlined />} onClick={load}>
            刷新
          </Button>
        }
      />

      <Card style={{ marginBottom: 16 }}>
        <Form form={form} layout="inline" style={{ rowGap: 12 }}>
          <Form.Item name="paymentNo" label="支付单号">
            <Input allowClear placeholder="支付单号模糊" style={{ width: 180 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="orderNo" label="订单号">
            <Input allowClear placeholder="订单号模糊" style={{ width: 180 }} onPressEnter={handleSearch} />
          </Form.Item>
          <Form.Item name="channelCode" label="渠道">
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              placeholder="全部渠道"
              style={{ width: 150 }}
              options={CHANNEL_OPTIONS}
            />
          </Form.Item>
          <Form.Item name="status" label="状态">
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              placeholder="支付状态"
              style={{ width: 150 }}
              options={PAYMENT_STATUS_OPTIONS}
            />
          </Form.Item>
          <Form.Item name="createdRange" label="创建时间">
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
          rowKey="paymentNo"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1280 }}
          onRow={(r) => ({ onClick: () => setDetail(r), style: { cursor: 'pointer' } })}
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

      <Drawer title="支付单详情" width={680} open={!!detail} onClose={() => setDetail(null)} destroyOnClose>
        {detail ? (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            {detail.failReason ? (
              <Alert type="error" showIcon message="支付失败原因" description={detail.failReason} />
            ) : null}
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="支付单号" span={2}>
                <span className="mono">{detail.paymentNo}</span>
              </Descriptions.Item>
              <Descriptions.Item label="订单号" span={2}>
                <span className="mono">{detail.orderNo || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="支付状态">
                <PaymentStatusTag status={detail.status} />
              </Descriptions.Item>
              <Descriptions.Item label="渠道">
                <ChannelTag code={detail.channelCode} />
              </Descriptions.Item>
              <Descriptions.Item label="支付方式">{detail.paymentMethod || '-'}</Descriptions.Item>
              <Descriptions.Item label="商户主体">
                <span className="mono">{detail.merchantId || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="应用ID">
                <span className="mono">{detail.appId || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="租户ID">
                <span className="mono">{detail.tenantId || '-'}</span>
              </Descriptions.Item>
              <Descriptions.Item label="支付金额">{formatFen(detail.amount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="已退金额">{formatFen(detail.refundedAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="可退金额">{formatFen(detail.refundableAmount, detail.currency)}</Descriptions.Item>
              <Descriptions.Item label="币种">{detail.currency || '-'}</Descriptions.Item>
              <Descriptions.Item label="支付时间">
                <TimeText value={detail.paidAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="创建时间">
                <TimeText value={detail.createdAt} full />
              </Descriptions.Item>
              <Descriptions.Item label="更新时间" span={2}>
                <TimeText value={detail.updatedAt} full />
              </Descriptions.Item>
            </Descriptions>
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
}
