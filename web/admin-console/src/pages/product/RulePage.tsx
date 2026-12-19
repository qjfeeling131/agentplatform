/**
 * 定价规则：创建 LADDER / DISCOUNT 规则 -> 校验 -> 发布 -> 查看版本快照。
 *
 * 后端没有规则列表 / GET 单个规则端点，因此：
 * 1) 本页会话内保留本次创建出的规则，可快速回填 ruleId；
 * 2) 也支持手动粘贴已有 ruleId 执行校验 / 发布 / 查看版本。
 */
import { useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Modal,
  Row as AntRow,
  Select,
  Space,
  Table,
  Tag,
  message,
} from 'antd';
import type { FormInstance, TableColumnsType } from 'antd';
import {
  MinusCircleOutlined,
  PlusOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
  SendOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { JsonBlock, PageHead, TimeText } from '../../../../shared/ui';
import {
  CALC_TYPE_OPTIONS,
  CHANNEL_OPTIONS,
  CategoryTreeSelect,
  SkuCascade,
  papi,
  useCategories,
  usePriceLists,
  useProducts,
  yuanToFen,
  type Row,
} from './productShared';

const { RangePicker } = DatePicker;

/** 阶梯行内根据计算类型切换值输入：金额按元（提交转分），折扣直接收基点。 */
function TierValueInput({ form, rowIndex }: { form: FormInstance; rowIndex: number }) {
  const calcType = Form.useWatch(['tiers', rowIndex, 'calculationType'], form);
  if (calcType === 'DISCOUNT_BPS') {
    return (
      <Form.Item
        name={[rowIndex, 'discountBps']}
        style={{ marginBottom: 0 }}
        rules={[{ required: true, message: '请输入折扣基点' }]}
      >
        <InputNumber min={0} max={10000} precision={0} placeholder="折扣基点 0-10000" style={{ width: 190 }} />
      </Form.Item>
    );
  }
  if (calcType === 'UNIT_DISCOUNT') {
    return (
      <Form.Item
        name={[rowIndex, 'unitDiscountYuan']}
        style={{ marginBottom: 0 }}
        rules={[{ required: true, message: '请输入直减金额' }]}
      >
        <InputNumber min={0} precision={2} prefix="¥" placeholder="每件直减（元）" style={{ width: 190 }} />
      </Form.Item>
    );
  }
  return (
    <Form.Item
      name={[rowIndex, 'priceYuan']}
      style={{ marginBottom: 0 }}
      rules={[{ required: true, message: '请输入阶梯单价' }]}
    >
      <InputNumber min={0} precision={2} prefix="¥" placeholder="阶梯固定单价（元）" style={{ width: 190 }} />
    </Form.Item>
  );
}

/** DISCOUNT 规则的统一动作值输入。 */
function ActionValueInput({ form }: { form: FormInstance }) {
  const calcType = Form.useWatch('actionCalcType', form);
  if (calcType === 'DISCOUNT_BPS') {
    return (
      <Form.Item name="actionDiscountBps" style={{ marginBottom: 0 }} rules={[{ required: true, message: '请输入折扣基点' }]}>
        <InputNumber min={0} max={10000} precision={0} placeholder="折扣基点，如 9000 = 9 折" style={{ width: 240 }} />
      </Form.Item>
    );
  }
  if (calcType === 'UNIT_DISCOUNT') {
    return (
      <Form.Item name="actionUnitDiscountYuan" style={{ marginBottom: 0 }} rules={[{ required: true, message: '请输入直减金额' }]}>
        <InputNumber min={0} precision={2} prefix="¥" placeholder="每件直减（元）" style={{ width: 240 }} />
      </Form.Item>
    );
  }
  return (
    <Form.Item name="actionPriceYuan" style={{ marginBottom: 0 }} rules={[{ required: true, message: '请输入固定单价' }]}>
      <InputNumber min={0} precision={2} prefix="¥" placeholder="统一固定单价（元）" style={{ width: 240 }} />
    </Form.Item>
  );
}

function parseSnapshot(raw?: string): unknown {
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return raw;
  }
}

export default function RulePage() {
  const [form] = Form.useForm();
  const ruleType = Form.useWatch('ruleType', form);
  const { treeData: categoryTree } = useCategories();
  const { options: productOptions } = useProducts();
  const { options: priceListOptions } = usePriceLists();

  const [creating, setCreating] = useState(false);
  const [activeRule, setActiveRule] = useState<Row | null>(null);
  const [sessionRules, setSessionRules] = useState<Row[]>([]);
  const [ruleIdInput, setRuleIdInput] = useState('');

  const [validating, setValidating] = useState(false);
  const [validation, setValidation] = useState<Row | null>(null);
  const [publishing, setPublishing] = useState(false);

  const [versions, setVersions] = useState<Row[]>([]);
  const [versionsLoading, setVersionsLoading] = useState(false);
  const [snapshotVersion, setSnapshotVersion] = useState<Row | null>(null);

  function resolveRuleId(): string {
    return (ruleIdInput || activeRule?.ruleId || '').trim();
  }

  async function handleCreate() {
    const values = await form.validateFields();
    setCreating(true);
    try {
      const conditions: Row = {};
      if (values.condChannelCode) conditions.channelCode = values.condChannelCode;
      if (values.userSegment?.trim()) conditions.userSegment = values.userSegment.trim();
      if (values.categoryId) conditions.categoryId = values.categoryId;
      if (values.productId) conditions.productId = values.productId;
      if (values.condSkuId) conditions.skuId = values.condSkuId;
      if (values.minQuantity !== undefined && values.minQuantity !== null) {
        conditions.minQuantity = Number(values.minQuantity);
      }

      let tiers: Row[] | null = null;
      let actions: Row | null = null;

      if (values.ruleType === 'LADDER') {
        const rawTiers: Row[] = values.tiers || [];
        if (rawTiers.length === 0) {
          message.warning('阶梯规则至少需要一个阶梯');
          setCreating(false);
          return;
        }
        tiers = rawTiers.map((t) => {
          const tier: Row = {
            minQty: Number(t.minQty),
            maxQty: t.maxQty === undefined || t.maxQty === null || t.maxQty === '' ? null : Number(t.maxQty),
            calculationType: t.calculationType,
          };
          if (t.calculationType === 'FIXED_PRICE') tier.price = yuanToFen(t.priceYuan);
          if (t.calculationType === 'UNIT_DISCOUNT') tier.unitDiscount = yuanToFen(t.unitDiscountYuan);
          if (t.calculationType === 'DISCOUNT_BPS') tier.discountBps = Number(t.discountBps);
          return tier;
        });
      } else {
        const actionType = values.actionCalcType;
        const action: Row = { type: actionType };
        if (actionType === 'FIXED_PRICE') action.value = yuanToFen(values.actionPriceYuan);
        if (actionType === 'UNIT_DISCOUNT') action.value = yuanToFen(values.actionUnitDiscountYuan);
        if (actionType === 'DISCOUNT_BPS') action.value = Number(values.actionDiscountBps);
        actions = action;
      }

      const body = {
        ruleCode: values.ruleCode.trim(),
        name: values.name.trim(),
        ruleType: values.ruleType,
        priority: values.priority ?? 100,
        priceListId: values.priceListId || null,
        conditions: Object.keys(conditions).length ? conditions : null,
        actions,
        tiers,
        effectiveFrom: values.effectiveRange?.[0] ? values.effectiveRange[0].toISOString() : null,
        effectiveTo: values.effectiveRange?.[1] ? values.effectiveRange[1].toISOString() : null,
      };

      const created = await papi.post<Row>('/price-rules', body);
      message.success(`规则已创建：${created.ruleCode}（${created.status}）`);
      setActiveRule(created);
      setRuleIdInput(created.ruleId);
      setSessionRules((prev) => [created, ...prev.filter((r) => r.ruleId !== created.ruleId)]);
      setValidation(null);
      setVersions([]);
      // 创建后立即做一次服务端校验，便于在发布前暴露配置问题。
      void runValidate(created.ruleId);
    } catch (e: any) {
      if (e?.errorFields) return; // 表单校验错误由 antd 展示
      message.error(e?.message || '规则创建失败');
    } finally {
      setCreating(false);
    }
  }

  async function runValidate(idOverride?: string) {
    const ruleId = (idOverride || resolveRuleId()).trim();
    if (!ruleId) {
      message.warning('请先创建规则，或在右侧输入已有 ruleId');
      return;
    }
    setValidating(true);
    try {
      const view = await papi.post<Row>(`/price-rules/${ruleId}/validate`);
      setValidation(view);
      if (view?.valid) message.success('服务端校验通过，规则可以发布');
      else message.warning('校验未通过，请按提示调整后重试');
    } catch (e: any) {
      message.error(e?.message || '校验请求失败');
    } finally {
      setValidating(false);
    }
  }

  async function runPublish() {
    const ruleId = resolveRuleId();
    if (!ruleId) {
      message.warning('请先创建规则，或输入已有 ruleId');
      return;
    }
    setPublishing(true);
    try {
      const published = await papi.post<Row>(`/price-rules/${ruleId}/publish`);
      message.success(`规则已发布：v${published.version} · ${published.status}`);
      setActiveRule(published);
      setSessionRules((prev) => [published, ...prev.filter((r) => r.ruleId !== published.ruleId)]);
      setValidation(null);
      await loadVersions(ruleId);
    } catch (e: any) {
      message.error(e?.message || '发布失败，请先确认规则校验通过');
    } finally {
      setPublishing(false);
    }
  }

  async function loadVersions(idOverride?: string) {
    const ruleId = (idOverride || resolveRuleId()).trim();
    if (!ruleId) {
      message.warning('请先输入 ruleId');
      return;
    }
    setVersionsLoading(true);
    try {
      const list = await papi.get<Row[]>(`/price-rules/${ruleId}/versions`);
      setVersions(Array.isArray(list) ? list : []);
    } catch (e: any) {
      message.error(e?.message || '版本加载失败');
    } finally {
      setVersionsLoading(false);
    }
  }

  const versionColumns: TableColumnsType<Row> = [
    { title: '版本号', dataIndex: 'versionNo', width: 90, render: (v: number) => <Tag color="blue">v{v}</Tag> },
    { title: '规则编码', dataIndex: 'ruleCode', width: 200, render: (v: string) => <span className="mono">{v}</span> },
    { title: '发布人', dataIndex: 'publishedBy', width: 160, render: (v: string) => <span className="mono">{v || '-'}</span> },
    { title: '发布时间', dataIndex: 'publishedAt', width: 180, render: (v: string) => <TimeText value={v} full /> },
    {
      title: '快照',
      key: 'snapshot',
      width: 110,
      render: (_, r) => (
        <Button type="link" size="small" onClick={() => setSnapshotVersion(r)}>
          查看快照
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHead
        title="定价规则"
        desc="配置阶梯价（LADDER）或统一折扣 / 直减 / 固定价（DISCOUNT），经服务端校验通过后发布，发布版本保留不可变快照"
      />

      <AntRow gutter={[16, 16]}>
        <Col xs={24} xl={14}>
          <Card title="① 创建规则" extra={<ThunderboltOutlined style={{ color: '#d97706' }} />}>
            <Form
              form={form}
              layout="vertical"
              initialValues={{
                ruleType: 'LADDER',
                priority: 100,
                condChannelCode: 'WEB',
                actionCalcType: 'DISCOUNT_BPS',
                tiers: [{ minQty: 1, maxQty: null, calculationType: 'FIXED_PRICE', priceYuan: undefined }],
              }}
            >
              <Space style={{ display: 'flex' }} size={16} wrap>
                <Form.Item name="ruleCode" label="规则编码" style={{ flex: 1, minWidth: 200 }} rules={[{ required: true, message: '请输入规则编码' }, { pattern: /^[A-Za-z0-9_-]+$/, message: '仅支持字母、数字、中划线与下划线' }]}>
                  <Input placeholder="例如：RUL-WEB-LADDER-01" maxLength={64} />
                </Form.Item>
                <Form.Item name="name" label="规则名称" style={{ flex: 1, minWidth: 200 }} rules={[{ required: true, message: '请输入规则名称' }]}>
                  <Input placeholder="例如：官网批量采购阶梯价" maxLength={128} />
                </Form.Item>
              </Space>

              <Space style={{ display: 'flex' }} size={16} wrap>
                <Form.Item name="ruleType" label="规则类型" style={{ flex: 1, minWidth: 180 }} rules={[{ required: true }]}>
                  <Select options={[
                    { value: 'LADDER', label: '阶梯价 LADDER' },
                    { value: 'DISCOUNT', label: '统一动作 DISCOUNT' },
                  ]} />
                </Form.Item>
                <Form.Item name="priority" label="优先级（0 - 1,000,000，越大越先匹配）" style={{ flex: 1, minWidth: 220 }}>
                  <InputNumber min={0} max={1000000} precision={0} style={{ width: '100%' }} />
                </Form.Item>
                <Form.Item name="priceListId" label="绑定价格表（选填）" style={{ flex: 1, minWidth: 220 }}>
                  <Select allowClear showSearch optionFilterProp="label" placeholder="不绑定则对全部价表生效" options={priceListOptions} />
                </Form.Item>
              </Space>

              <Card size="small" type="inner" title="匹配条件 conditions（全部选填，留空表示不限制）" style={{ marginBottom: 16 }}>
                <Space style={{ display: 'flex' }} size={12} wrap>
                  <Form.Item name="condChannelCode" label="渠道" style={{ minWidth: 190, marginBottom: 8 }}>
                    <Select allowClear showSearch optionFilterProp="label" placeholder="不限渠道" options={CHANNEL_OPTIONS} />
                  </Form.Item>
                  <Form.Item name="userSegment" label="用户分群" style={{ minWidth: 160, marginBottom: 8 }}>
                    <Input placeholder="如 VIP / WHOLESALE" maxLength={64} />
                  </Form.Item>
                  <Form.Item name="minQuantity" label="最小数量" style={{ minWidth: 140, marginBottom: 8 }}>
                    <InputNumber min={1} precision={0} style={{ width: '100%' }} placeholder="如 10" />
                  </Form.Item>
                </Space>
                <Form.Item name="categoryId" label="限定类目" style={{ marginBottom: 8 }}>
                  <CategoryTreeSelect treeData={categoryTree} placeholder="不限类目" />
                </Form.Item>
                <Form.Item name="productId" label="限定商品" style={{ marginBottom: 8 }}>
                  <Select allowClear showSearch optionFilterProp="label" placeholder="不限商品" options={productOptions} />
                </Form.Item>
                <Form.Item name="condSkuId" label="限定 SKU" style={{ marginBottom: 0 }}>
                  <SkuCascade />
                </Form.Item>
              </Card>

              {ruleType === 'LADDER' ? (
                <Form.Item label="阶梯配置 tiers（区间左闭右开，不可重叠；金额按元输入）" required>
                  <Form.List name="tiers">
                    {(fields, { add, remove }) => (
                      <div>
                        {fields.map((field) => (
                          <div className="rule-tier-row" key={field.key}>
                            <Form.Item name={[field.name, 'minQty']} style={{ marginBottom: 0 }} rules={[{ required: true, message: '最小数量' }]}>
                              <InputNumber min={1} precision={0} placeholder="最小数量" style={{ width: 110 }} />
                            </Form.Item>
                            <Form.Item name={[field.name, 'maxQty']} style={{ marginBottom: 0 }}>
                              <InputNumber min={1} precision={0} placeholder="最大数量（空 = ∞）" style={{ width: 150 }} />
                            </Form.Item>
                            <Form.Item name={[field.name, 'calculationType']} style={{ marginBottom: 0 }} rules={[{ required: true }]}>
                              <Select style={{ width: 210 }} options={CALC_TYPE_OPTIONS} />
                            </Form.Item>
                            <TierValueInput form={form} rowIndex={field.name} />
                            <Button
                              type="text"
                              danger
                              icon={<MinusCircleOutlined />}
                              disabled={fields.length <= 1}
                              onClick={() => remove(field.name)}
                            />
                          </div>
                        ))}
                        <Button type="dashed" block icon={<PlusOutlined />} onClick={() => add({ minQty: 1, maxQty: null, calculationType: 'FIXED_PRICE' })}>
                          添加阶梯
                        </Button>
                      </div>
                    )}
                  </Form.List>
                </Form.Item>
              ) : (
                <Card size="small" type="inner" title="统一动作 actions（tiers 留空时必填）" style={{ marginBottom: 16 }}>
                  <Space wrap>
                    <Form.Item name="actionCalcType" style={{ marginBottom: 0 }} rules={[{ required: true }]}>
                      <Select style={{ width: 240 }} options={CALC_TYPE_OPTIONS} />
                    </Form.Item>
                    <ActionValueInput form={form} />
                  </Space>
                </Card>
              )}

              <Form.Item name="effectiveRange" label="规则有效期（选填）" style={{ marginBottom: 16 }}>
                <RangePicker showTime style={{ width: '100%' }} />
              </Form.Item>

              <Button type="primary" icon={<PlusOutlined />} loading={creating} onClick={handleCreate}>
                创建规则
              </Button>
            </Form>
          </Card>
        </Col>

        <Col xs={24} xl={10}>
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            <Card title="② 校验 / 发布操作台">
              <Alert
                type="info"
                showIcon
                style={{ marginBottom: 14 }}
                message="后端不提供规则列表与单条查询"
                description="可使用本页会话创建的规则，或直接粘贴已知 ruleId 执行操作。"
              />
              {sessionRules.length > 0 && (
                <Select
                  allowClear
                  showSearch
                  style={{ width: '100%', marginBottom: 10 }}
                  placeholder="选择本页创建过的规则"
                  optionFilterProp="label"
                  value={activeRule?.ruleId}
                  options={sessionRules.map((r) => ({ value: r.ruleId, label: `${r.ruleCode} · ${r.name}（${r.status}）` }))}
                  onChange={(id) => {
                    const found = sessionRules.find((r) => r.ruleId === id) || null;
                    setActiveRule(found);
                    setRuleIdInput(id || '');
                    setValidation(null);
                    setVersions([]);
                  }}
                />
              )}
              <Space.Compact style={{ width: '100%', marginBottom: 10 }}>
                <Input
                  placeholder="ruleId，例如 3f2c..."
                  value={ruleIdInput}
                  onChange={(e) => setRuleIdInput(e.target.value)}
                />
                <Button icon={<SafetyCertificateOutlined />} loading={validating} onClick={() => runValidate()}>
                  校验
                </Button>
                <Button type="primary" icon={<SendOutlined />} loading={publishing} onClick={runPublish}>
                  发布
                </Button>
              </Space.Compact>

              {activeRule && (
                <Alert
                  style={{ marginBottom: 12 }}
                  type="success"
                  showIcon
                  message={
                    <Space size={8} wrap>
                      <strong>{activeRule.name}</strong>
                      <span className="mono">{activeRule.ruleId}</span>
                      <Tag color={activeRule.status === 'PUBLISHED' ? 'green' : 'orange'}>{activeRule.status}</Tag>
                      <span className="muted">v{activeRule.version}</span>
                    </Space>
                  }
                />
              )}

              {validation && (
                <Alert
                  type={validation.valid ? 'success' : 'error'}
                  showIcon
                  message={validation.valid ? '校验通过，规则可发布' : '校验未通过'}
                  description={
                    <div>
                      {Array.isArray(validation.messages) && validation.messages.length > 0 ? (
                        <ul style={{ margin: '6px 0', paddingLeft: 18 }}>
                          {validation.messages.map((m, i) => (
                            <li key={i} style={{ fontSize: 12.5 }}>{m}</li>
                          ))}
                        </ul>
                      ) : (
                        <div className="muted">服务端未返回额外消息</div>
                      )}
                      {Array.isArray(validation.conflicts) && validation.conflicts.length > 0 && (
                        <JsonBlock value={validation.conflicts} maxHeight={180} />
                      )}
                    </div>
                  }
                />
              )}
            </Card>

            <Card
              title="③ 发布版本"
              extra={<Button size="small" icon={<ReloadOutlined />} loading={versionsLoading} onClick={() => loadVersions()}>刷新版本</Button>}
            >
              <Table
                rowKey="versionId"
                size="small"
                columns={versionColumns}
                dataSource={versions}
                loading={versionsLoading}
                pagination={false}
                locale={{ emptyText: '发布后在此展示不可变版本快照' }}
                scroll={{ x: 560 }}
              />
            </Card>
          </Space>
        </Col>
      </AntRow>

      <Modal
        title={`规则版本快照 · v${snapshotVersion?.versionNo ?? ''}`}
        open={!!snapshotVersion}
        width={820}
        footer={null}
        onCancel={() => setSnapshotVersion(null)}
      >
        {snapshotVersion && (
          <Space direction="vertical" size={12} style={{ width: '100%' }}>
            <div>
              <div className="section-title">ruleSnapshot</div>
              <JsonBlock value={parseSnapshot(snapshotVersion.ruleSnapshot)} maxHeight={260} />
            </div>
            <div>
              <div className="section-title">tiersSnapshot</div>
              <JsonBlock value={parseSnapshot(snapshotVersion.tiersSnapshot)} maxHeight={260} />
            </div>
          </Space>
        )}
      </Modal>
    </div>
  );
}
