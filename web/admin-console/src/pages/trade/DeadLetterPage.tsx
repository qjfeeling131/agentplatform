/**
 * 交易中心 - 死信事件：查询支付 outbox 死信列表（裸 List，无分页），支持单条重投。
 */
import { useCallback, useEffect, useState } from 'react';
import { Button, Card, Popconfirm, Select, Space, Table, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { RedoOutlined, ReloadOutlined } from '@ant-design/icons';
import { PageHead, TimeText } from '../../../../shared/ui';
import { tapi, type Row } from './tradeShared';

const LIMIT_OPTIONS = [
  { value: 20, label: '最近 20 条' },
  { value: 50, label: '最近 50 条' },
  { value: 100, label: '最近 100 条' },
];

export default function DeadLetterPage() {
  const [data, setData] = useState<Row[]>([]);
  const [limit, setLimit] = useState(50);
  const [loading, setLoading] = useState(false);
  const [reloadingId, setReloadingId] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const list = await tapi.get<Row[]>('/payments/operations/outbox/dead-letters', { limit });
      setData(Array.isArray(list) ? list : []);
    } catch (e: any) {
      message.error(e?.message || '死信事件加载失败');
    } finally {
      setLoading(false);
    }
  }, [limit]);

  useEffect(() => {
    load();
  }, [load]);

  async function requeue(eventId: string) {
    setReloadingId(eventId);
    try {
      await tapi.post(`/payments/operations/outbox/dead-letters/${encodeURIComponent(eventId)}/requeue`);
      message.success(`事件已重新投递：${eventId}`);
      await load();
    } catch (e: any) {
      message.error(e?.message || '重投失败');
    } finally {
      setReloadingId(null);
    }
  }

  const columns: TableColumnsType<Row> = [
    {
      title: '事件ID',
      dataIndex: 'eventId',
      width: 240,
      ellipsis: true,
      render: (v: string) => <span className="mono">{v}</span>,
    },
    {
      title: '聚合类型',
      dataIndex: 'aggregateType',
      width: 130,
      render: (v: string) => (v ? <Tag color="geekblue">{v}</Tag> : '-'),
    },
    {
      title: '聚合ID',
      dataIndex: 'aggregateId',
      width: 220,
      ellipsis: true,
      render: (v: string) => <span className="mono">{v || '-'}</span>,
    },
    { title: '事件类型', dataIndex: 'eventType', width: 200, render: (v: string) => <span className="mono">{v || '-'}</span> },
    { title: '发生时间', dataIndex: 'occurredAt', width: 160, render: (v: string) => <TimeText value={v} full /> },
    {
      title: '操作',
      key: 'actions',
      width: 100,
      fixed: 'right',
      render: (_, r) => (
        <Popconfirm
          title="确认重新投递该事件？"
          description="将重新进入 outbox 投递链路"
          okText="重投"
          cancelText="取消"
          onConfirm={() => requeue(r.eventId)}
        >
          <Button type="link" size="small" icon={<RedoOutlined />} loading={reloadingId === r.eventId}>
            重投
          </Button>
        </Popconfirm>
      ),
    },
  ];

  return (
    <div>
      <PageHead
        title="死信事件"
        desc="支付 outbox 多次投递失败后进入死信的领域事件，可人工确认后重新投递"
        extra={
          <Space>
            <Select
              value={limit}
              style={{ width: 140 }}
              options={LIMIT_OPTIONS}
              onChange={(v) => setLimit(v)}
            />
            <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>
              刷新
            </Button>
          </Space>
        }
      />

      <Card>
        <Table
          rowKey="eventId"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data}
          scroll={{ x: 1120 }}
          pagination={false}
          locale={{ emptyText: '暂无死信事件' }}
        />
      </Card>
    </div>
  );
}
