/**
 * 交易中心 - 对账批次：批次分页 / 筛选、新建批次，抽屉查看批次详情与对账明细。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button,
  Card,
  DatePicker,
  Descriptions,
  Drawer,
  Form,
  Modal,
  Select,
  Space,
  Table,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { AuditOutlined, PlusOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { PageHead, TimeText } from '../../../../shared/ui';
import { formatFen } from '../product/productShared';
import {
  CHANNEL_OPTIONS,
  ChannelTag,
  DiffTypeTag,
  tapi,
  type PageData,
  type Row,
} from './tradeShared';

interface BatchFilters {
  bizDate?: string;
  channelCode?: string;
}

export default function ReconciliationPage() {
  const [filterForm] = Form.useForm();
  const [createForm] = Form.useForm();

  const [data, setData] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [filters, setFilters] = useState<BatchFilters>({});
  const [loading, setLoading] = useState(false);

  const [createOpen, setCreateOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detail, setDetail] = useState<Row | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await tapi.get<PageData<Row>>('/reconciliation/batches', { page, size, ...filters });
      setData(res?.items || []);
      setTotal(res?.total || 0);
    } catch (e: any) {
      message.error(e?.message || '对账批次加载失败');
    } finally {
      setLoading(false);
    }
  }, [page, size, filters]);

  useEffect(() => {
    load();
  }, [load]);

  function handleSearch() {
    const v = filterForm.getFieldsValue();
    setPage(0);
    setFilters({
      bizDate: v.bizDate ? v.bizDate.format('YYYY-MM-DD') : undefined,
      channelCode: v.channelCode || undefined,
    });
  }

  function handleReset() {
    filterForm.resetFields();
    setPage(0);
    setFilters({});
  }

  function openCreate() {
    createForm.resetFields();
    createForm.setFieldsValue({ bizDate: dayjs(), channelCode: 'MOCK' });
    setCreateOpen(true);
  }

  async function handleCreate() {
    const v = await createForm.validateFields();
    setSubmitting(true);
    try {
      const result = await tapi.post<Row>('/reconciliation/batches', {
        bizDate: v.bizDate.format('YYYY-MM-DD'),
        channelCode: v.channelCode,
      });
      message.success(`对账批次已创建：${result?.batchNo || ''}`);
      setCreateOpen(false);
      createForm.resetFields();
      setPage(0);
      load();
    } catch (e: any) {
      if (e?.errorFields) return; // 表单校验错误由 Form 展示
      message.error(e?.message || '创建对账批次失败');
    } finally {
      setSubmitting(false);
    }
  }

  async function openDetail(row: Row) {
    setDrawerOpen(true);
    setDetailLoading(true);
    setDetail(null);
    try {
      const result = await tapi.get<Row>(`/reconciliation/batches/${row.batchNo}`);
      setDetail(result);
    } catch (e: any) {
      message.error(e?.message || '对账批次详情加载失败');
    } finally {
      setDetailLoading(false);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '批次号',
      dataIndex: 'batchNo',
      width: 230,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    { title: '业务日期', dataIndex: 'bizDate', width: 120 },
    {
      title: '渠道',
      dataIndex: 'channelCode',
      width: 120,
      render: (v: string) => <ChannelTag code={v} />,
    },
    { title: '总笔数', dataIndex: 'totalCount', width: 90, align: 'right' },
    {
      title: '匹配',
      dataIndex: 'matchedCount',
      width: 90,
      align: 'right',
      render: (v: number) => <span style={{ color: '#389e0d' }}>{v ?? 0}</span>,
    },
    {
      title: '差异',
      dataIndex: 'mismatchedCount',
      width: 90,
      align: 'right',
      render: (v: number) =>
        Number(v) > 0 ? <Tag color="red" style={{ marginInlineEnd: 0 }}>{v}</Tag> : <span>0</span>,
    },
    { title: '创建时间', dataIndex: 'createdAt', width: 150, render: (v: string) => <TimeText value={v} full /> },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      fixed: 'right',
      render: (_, r) => (
        <Button type="link" size="small" icon={<AuditOutlined />} onClick={(e) => { e.stopPropagation(); openDetail(r); }}>
          明细
        </Button>
      ),
    },
  ];

  const detailColumns: TableColumnsType<Row> = [
    {
      title: '支付单号',
      dataIndex: 'paymentNo',
      width: 210,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    {
      title: '本地金额',
      dataIndex: 'localAmount',
      width: 120,
      align: 'right',
      render: (v: number) => formatFen(v),
    },
    {
      title: '渠道金额',
      dataIndex: 'channelAmount',
      width: 120,
      align: 'right',
      render: (v: number) => formatFen(v),
    },
    {
      title: '差异类型',
      dataIndex: 'diffType',
      width: 120,
      render: (v: string) => <DiffTypeTag value={v} />,
    },
    { title: '备注', dataIndex: 'remark', render: (v: string) => v || '-' },
    { title: '创建时间', dataIndex: 'createdAt', width: 150, render: (v: string) => <TimeText value={v} full /> },
  ];

  return (
    <div>
      <PageHead
        title="对账批次"
        desc="按业务日期与渠道生成对账批次，查看本地支付流水与渠道账单的匹配 / 差异明细"
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load}>
              刷新
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
              新建对账批次
            </Button>
          </Space>
        }
      />

      <Card style={{ marginBottom: 16 }}>
        <Form form={filterForm} layout="inline" style={{ rowGap: 12 }}>
          <Form.Item name="bizDate" label="业务日期">
            <DatePicker placeholder="选择日期" allowClear />
          </Form.Item>
          <Form.Item name="channelCode" label="渠道">
            <Select
              allowClear
              showSearch
              optionFilterProp="label"
              placeholder="全部渠道"
              style={{ width: 160 }}
              options={CHANNEL_OPTIONS}
            />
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
          rowKey="batchNo"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1180 }}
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

      <Modal
        title="新建对账批次"
        open={createOpen}
        width={460}
        confirmLoading={submitting}
        okText="创建并执行对账"
        cancelText="取消"
        onOk={handleCreate}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form form={createForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="bizDate" label="业务日期" rules={[{ required: true, message: '请选择业务日期' }]}>
            <DatePicker style={{ width: '100%' }} allowClear={false} />
          </Form.Item>
          <Form.Item name="channelCode" label="对账渠道" rules={[{ required: true, message: '请选择渠道' }]}>
            <Select options={CHANNEL_OPTIONS} placeholder="选择渠道" />
          </Form.Item>
        </Form>
      </Modal>

      <Drawer title="对账批次详情" width={860} open={drawerOpen} onClose={() => setDrawerOpen(false)} destroyOnClose>
        {detailLoading ? (
          <div style={{ textAlign: 'center', padding: '48px 0', color: '#94a3b8' }}>加载中…</div>
        ) : detail ? (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="批次号" span={2}>
                <span className="mono">{detail.batchNo}</span>
              </Descriptions.Item>
              <Descriptions.Item label="业务日期">{detail.bizDate}</Descriptions.Item>
              <Descriptions.Item label="渠道">
                <ChannelTag code={detail.channelCode} />
              </Descriptions.Item>
              <Descriptions.Item label="总笔数">{detail.totalCount ?? 0}</Descriptions.Item>
              <Descriptions.Item label="匹配笔数">
                <span style={{ color: '#389e0d' }}>{detail.matchedCount ?? 0}</span>
              </Descriptions.Item>
              <Descriptions.Item label="差异笔数">
                {Number(detail.mismatchedCount) > 0 ? (
                  <Tag color="red" style={{ marginInlineEnd: 0 }}>{detail.mismatchedCount}</Tag>
                ) : (
                  0
                )}
              </Descriptions.Item>
              <Descriptions.Item label="创建时间">
                <TimeText value={detail.createdAt} full />
              </Descriptions.Item>
            </Descriptions>

            <div>
              <h3 style={{ fontSize: 14, marginBottom: 8 }}>对账明细（{detail.details?.length || 0}）</h3>
              <Table
                rowKey={(r) => `${r.batchNo}-${r.paymentNo}`}
                size="small"
                pagination={false}
                columns={detailColumns}
                dataSource={detail.details || []}
                scroll={{ x: 760 }}
                locale={{ emptyText: '该批次暂无明细（账期内无支付流水）' }}
              />
            </div>
          </Space>
        ) : null}
      </Drawer>
    </div>
  );
}
