/**
 * 报价试算：按 渠道 + 价格表编码 + SKU 数量 调用 /prices/quote，
 * 展示原价、优惠、应付总额与逐行成交价 / 命中规则；支持按 quoteId 回查。
 *
 * 注意：报价接口的 priceListCode 是价格表「编码 code」，不是 priceListId。
 */
import { useState } from 'react';
import {
  Button,
  Card,
  Col,
  Descriptions,
  Form,
  Input,
  InputNumber,
  Row as AntRow,
  Select,
  Space,
  Statistic,
  Table,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { DeleteOutlined, PlusOutlined, SearchOutlined, TagsOutlined } from '@ant-design/icons';
import { JsonBlock, PageHead, TimeText } from '../../../../shared/ui';
import {
  CHANNEL_OPTIONS,
  MoneyText,
  SkuCascade,
  fenToYuan,
  papi,
  usePriceLists,
  type Row,
} from './productShared';

export default function QuotePage() {
  const [form] = Form.useForm();
  const { priceLists, loading: listsLoading } = usePriceLists();
  const [quoting, setQuoting] = useState(false);
  const [quote, setQuote] = useState<Row | null>(null);
  const [lookupId, setLookupId] = useState('');
  const [lookingUp, setLookingUp] = useState(false);

  // 报价入参使用 priceList.code（业务编码），而非主键 priceListId。
  const codeOptions = priceLists.map((l) => ({ value: l.code, label: `${l.name}（${l.code}）` }));

  async function handleQuote() {
    const values = await form.validateFields();
    setQuoting(true);
    try {
      const result = await papi.post<Row>('/prices/quote', {
        channelCode: values.channelCode,
        priceListCode: values.priceListCode,
        userSegment: values.userSegment?.trim() || null,
        items: (values.items || []).map((i: Row) => ({
          skuId: i.skuId,
          quantity: Number(i.quantity),
        })),
      });
      setQuote(result);
      setLookupId(result.quoteId);
      message.success(`试算完成：应付 ${fenToYuan(result.payableAmount)} ${result.currency || ''}`);
    } catch (e: any) {
      if (e?.errorFields) return;
      message.error(e?.message || '报价试算失败');
    } finally {
      setQuoting(false);
    }
  }

  async function handleLookup() {
    const quoteId = lookupId.trim();
    if (!quoteId) {
      message.warning('请输入 quoteId');
      return;
    }
    setLookingUp(true);
    try {
      const result = await papi.get<Row>(`/prices/quotes/${quoteId}`);
      setQuote(result);
      message.success('报价单已载入');
    } catch (e: any) {
      message.error(e?.message || '报价单查询失败');
    } finally {
      setLookingUp(false);
    }
  }

  const itemColumns: TableColumnsType<Row> = [
    { title: 'SKU', dataIndex: 'skuId', width: 210, render: (v: string) => <span className="mono">{v}</span> },
    { title: '商品', dataIndex: 'productId', width: 190, render: (v: string) => <span className="mono muted">{v}</span> },
    { title: '数量', dataIndex: 'quantity', width: 80, align: 'right' },
    { title: '基准单价', dataIndex: 'baseUnitPrice', width: 120, align: 'right', render: (v: number, r) => <MoneyText value={v} currency={r.currency} /> },
    {
      title: '成交单价',
      dataIndex: 'finalUnitPrice',
      width: 120,
      align: 'right',
      render: (v: number, r) => <strong style={{ color: '#059669' }}><MoneyText value={v} currency={r.currency} /></strong>,
    },
    { title: '行原价', dataIndex: 'totalAmount', width: 120, align: 'right', render: (v: number, r) => <MoneyText value={v} currency={r.currency} /> },
    { title: '行优惠', dataIndex: 'discountAmount', width: 120, align: 'right', render: (v: number, r) => (Number(v) > 0 ? <span style={{ color: '#dc2626' }}>-<MoneyText value={v} currency={r.currency} /></span> : <span className="muted">-</span>) },
    {
      title: '命中规则 / 阶梯',
      key: 'rule',
      render: (_, r) =>
        r.ruleCode ? (
          <Space size={4} wrap>
            <Tag color="orange">{r.ruleCode}</Tag>
            {(r.tierMinQty !== undefined && r.tierMinQty !== null) && (
              <Tag>
                阶梯 [{r.tierMinQty}, {r.tierMaxQty === null || r.tierMaxQty === undefined ? '∞' : r.tierMaxQty})
              </Tag>
            )}
          </Space>
        ) : (
          <span className="muted">未命中规则</span>
        ),
    },
  ];

  return (
    <div>
      <PageHead
        title="报价试算"
        desc="选择渠道、价格表与 SKU 数量，实时试算阶梯价 / 折扣规则后的成交价；报价单生成后可凭 quoteId 回查"
      />

      <AntRow gutter={[16, 16]}>
        <Col xs={24} xl={9}>
          <Card title="试算条件">
            <Form
              form={form}
              layout="vertical"
              initialValues={{
                channelCode: 'WEB',
                priceListCode: undefined,
                userSegment: undefined,
                items: [{ quantity: 1 }],
              }}
            >
              <Form.Item name="channelCode" label="渠道" rules={[{ required: true, message: '请选择渠道' }]}>
                <Select showSearch optionFilterProp="label" options={CHANNEL_OPTIONS} placeholder="选择渠道" />
              </Form.Item>
              <Form.Item name="priceListCode" label="价格表（按编码 code）" rules={[{ required: true, message: '请选择价格表' }]}>
                <Select
                  showSearch
                  loading={listsLoading}
                  optionFilterProp="label"
                  placeholder="选择价格表编码"
                  options={codeOptions}
                />
              </Form.Item>
              <Form.Item name="userSegment" label="用户分群（选填）">
                <Input placeholder="如 VIP / WHOLESALE" maxLength={64} />
              </Form.Item>

              <Form.Item label="报价明细（商品 → SKU → 数量）" required>
                <Form.List name="items">
                  {(fields, { add, remove }) => (
                    <div>
                      {fields.map((field) => (
                        <Space key={field.key} align="start" style={{ display: 'flex', marginBottom: 8 }}>
                          <Form.Item name={[field.name, 'skuId']} style={{ flex: 1, marginBottom: 0 }} rules={[{ required: true, message: '请选择 SKU' }]}>
                            <SkuCascade />
                          </Form.Item>
                          <Form.Item name={[field.name, 'quantity']} style={{ marginBottom: 0 }} rules={[{ required: true, message: '数量' }]}>
                            <InputNumber min={1} precision={0} addonAfter="件" style={{ width: 138 }} />
                          </Form.Item>
                          <Button
                            type="text"
                            danger
                            icon={<DeleteOutlined />}
                            disabled={fields.length <= 1}
                            onClick={() => remove(field.name)}
                          />
                        </Space>
                      ))}
                      <Button type="dashed" block icon={<PlusOutlined />} onClick={() => add({ quantity: 1 })}>
                        添加明细行
                      </Button>
                    </div>
                  )}
                </Form.List>
              </Form.Item>

              <Button type="primary" block icon={<TagsOutlined />} loading={quoting} onClick={handleQuote}>
                开始试算
              </Button>
            </Form>
          </Card>
        </Col>

        <Col xs={24} xl={15}>
          <Card
            title="试算结果"
            extra={
              <Space.Compact style={{ width: 320 }}>
                <Input
                  placeholder="按 quoteId 回查"
                  value={lookupId}
                  onChange={(e) => setLookupId(e.target.value)}
                />
                <Button icon={<SearchOutlined />} loading={lookingUp} onClick={handleLookup}>
                  查询
                </Button>
              </Space.Compact>
            }
          >
            {!quote ? (
              <div className="chart-empty">填写左侧条件并点击「开始试算」，结果将展示在这里</div>
            ) : (
              <Space direction="vertical" size={16} style={{ width: '100%' }}>
                <AntRow gutter={16}>
                  <Col span={8}>
                    <Card size="small">
                      <Statistic title="商品总额" value={Number(fenToYuan(quote.totalAmount))} precision={2} prefix={quote.currency === 'CNY' ? '¥' : ''} />
                    </Card>
                  </Col>
                  <Col span={8}>
                    <Card size="small">
                      <Statistic
                        title="优惠金额"
                        value={Number(fenToYuan(quote.discountAmount))}
                        precision={2}
                        prefix="-"
                        valueStyle={{ color: '#dc2626' }}
                      />
                    </Card>
                  </Col>
                  <Col span={8}>
                    <Card size="small" style={{ background: '#f0fdf4', borderColor: '#bbf7d0' }}>
                      <Statistic
                        title="应付总额"
                        value={Number(fenToYuan(quote.payableAmount))}
                        precision={2}
                        prefix={quote.currency === 'CNY' ? '¥' : ''}
                        valueStyle={{ color: '#15803d', fontWeight: 700 }}
                      />
                    </Card>
                  </Col>
                </AntRow>

                <Descriptions size="small" column={{ xs: 1, sm: 2, md: 3 }} bordered>
                  <Descriptions.Item label="quoteId">
                    <span className="mono" style={{ wordBreak: 'break-all' }}>{quote.quoteId}</span>
                  </Descriptions.Item>
                  <Descriptions.Item label="渠道">{quote.channelCode}</Descriptions.Item>
                  <Descriptions.Item label="价格表编码">{quote.priceListCode}</Descriptions.Item>
                  <Descriptions.Item label="币种">{quote.currency}</Descriptions.Item>
                  <Descriptions.Item label="用户分群">{quote.userSegment || '-'}</Descriptions.Item>
                  <Descriptions.Item label="报价失效时间">
                    <TimeText value={quote.expiresAt} full />
                  </Descriptions.Item>
                </Descriptions>

                <Table
                  rowKey={(r) => r.skuId}
                  size="small"
                  columns={itemColumns}
                  dataSource={quote.items || []}
                  pagination={false}
                  scroll={{ x: 1000 }}
                />

                <div>
                  <div className="section-title">appliedRules（应用规则明细）</div>
                  <JsonBlock value={quote.appliedRules || []} maxHeight={220} />
                </div>
              </Space>
            )}
          </Card>
        </Col>
      </AntRow>
    </div>
  );
}
