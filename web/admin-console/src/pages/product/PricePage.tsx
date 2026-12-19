/** 价格管理：价格表列表/新建 + 按价格表录入 SKU 基准价/划线价/销售价（页面按元录入，接口按分传输）。 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button,
  Card,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Modal,
  Select,
  Space,
  Table,
  Tag,
  message,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { DollarOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { PageHead, TimeText } from '../../../../shared/ui';
import {
  CHANNEL_OPTIONS,
  CURRENCY_OPTIONS,
  papi,
  SkuCascade,
  usePriceLists,
  yuanToFen,
  type Row,
} from './productShared';

const { RangePicker } = DatePicker;

function PriceListModal({
  open,
  onClose,
  onSaved,
}: {
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (open) {
      form.resetFields();
      form.setFieldsValue({ currency: 'CNY', channelCode: 'WEB', status: 'ACTIVE' });
    }
  }, [open, form]);

  async function handleOk() {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await papi.post('/price-lists', {
        priceListCode: values.priceListCode,
        name: values.name,
        currency: values.currency,
        regionCode: values.regionCode || null,
        channelCode: values.channelCode,
        status: values.status,
        validFrom: values.validRange?.[0] ? values.validRange[0].toISOString() : null,
        validTo: values.validRange?.[1] ? values.validRange[1].toISOString() : null,
      });
      message.success('价格表已创建');
      onSaved();
      onClose();
    } catch (e: any) {
      message.error(e?.message || '价格表创建失败');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal title="新建价格表" open={open} width={560} confirmLoading={saving} okText="创建" cancelText="取消" onOk={handleOk} onCancel={onClose} destroyOnClose>
      <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
        <Space style={{ display: 'flex' }} size={16}>
          <Form.Item name="priceListCode" label="价格表编码" style={{ flex: 1 }} rules={[{ required: true, message: '请输入编码' }, { pattern: /^[A-Za-z0-9_-]+$/, message: '仅支持字母、数字、中划线与下划线' }]}>
            <Input placeholder="例如：LST-WEB-CNY" maxLength={64} />
          </Form.Item>
          <Form.Item name="name" label="价格表名称" style={{ flex: 1 }} rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="例如：官网人民币价表" maxLength={64} />
          </Form.Item>
        </Space>
        <Space style={{ display: 'flex' }} size={16}>
          <Form.Item name="currency" label="币种" style={{ flex: 1 }} rules={[{ required: true }]}>
            <Select options={CURRENCY_OPTIONS} />
          </Form.Item>
          <Form.Item name="channelCode" label="适用渠道" style={{ flex: 1 }} rules={[{ required: true }]}>
            <Select options={CHANNEL_OPTIONS} showSearch optionFilterProp="label" />
          </Form.Item>
          <Form.Item name="regionCode" label="区域" style={{ flex: 1 }}>
            <Input placeholder="如 CN，选填" maxLength={32} />
          </Form.Item>
        </Space>
        <Form.Item name="status" label="状态">
          <Select
            options={[
              { value: 'ACTIVE', label: '生效 ACTIVE' },
              { value: 'INACTIVE', label: '停用 INACTIVE' },
              { value: 'DRAFT', label: '草稿 DRAFT' },
            ]}
          />
        </Form.Item>
        <Form.Item name="validRange" label="有效区间（选填，不填表示长期有效）">
          <RangePicker showTime style={{ width: '100%' }} />
        </Form.Item>
      </Form>
    </Modal>
  );
}

function PriceUpsertModal({
  open,
  priceList,
  priceLists,
  onClose,
  onSaved,
}: {
  open: boolean;
  priceList?: Row | null;
  priceLists: Row[];
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);
  const [listId, setListId] = useState<string | undefined>(priceList?.priceListId);

  useEffect(() => {
    if (open) {
      form.resetFields();
      form.setFieldsValue({
        priceListId: priceList?.priceListId,
        currency: priceList?.currency || 'CNY',
        status: 'ACTIVE',
      });
      setListId(priceList?.priceListId);
    }
  }, [open, priceList, form]);

  const selectedList = priceLists.find((l) => l.priceListId === listId);

  async function handleOk() {
    const values = await form.validateFields();
    setSaving(true);
    try {
      const result = await papi.post<Row>(`/price-lists/${values.priceListId}/prices`, {
        skuId: values.skuId,
        basePrice: yuanToFen(values.basePriceYuan),
        listPrice: values.listPriceYuan === undefined || values.listPriceYuan === null ? null : yuanToFen(values.listPriceYuan),
        salePrice: values.salePriceYuan === undefined || values.salePriceYuan === null ? null : yuanToFen(values.salePriceYuan),
        currency: values.currency,
        status: values.status,
        effectiveFrom: values.effectiveRange?.[0] ? values.effectiveRange[0].toISOString() : null,
        effectiveTo: values.effectiveRange?.[1] ? values.effectiveRange[1].toISOString() : null,
      });
      message.success(`价格已保存：生效单价 ${(Number(result.unitPrice || 0) / 100).toFixed(2)} ${result.currency || ''}`);
      onSaved();
      onClose();
    } catch (e: any) {
      message.error(e?.message || '价格保存失败');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal title="录入 / 更新 SKU 价格" open={open} width={600} confirmLoading={saving} okText="保存价格" cancelText="取消" onOk={handleOk} onCancel={onClose} destroyOnClose>
      <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
        <Form.Item name="priceListId" label="价格表" rules={[{ required: true, message: '请选择价格表' }]}>
          <Select
            placeholder="选择价格表"
            showSearch
            optionFilterProp="label"
            options={priceLists.map((l) => ({ value: l.priceListId, label: `${l.name}（${l.code}）` }))}
            onChange={(v) => {
              setListId(v);
              const l = priceLists.find((x) => x.priceListId === v);
              if (l) form.setFieldValue('currency', l.currency);
            }}
          />
        </Form.Item>
        <Form.Item name="skuId" label="商品 / SKU" rules={[{ required: true, message: '请先选择商品再选择 SKU' }]}>
          <SkuCascade />
        </Form.Item>
        <Space style={{ display: 'flex' }} size={16} wrap>
          <Form.Item name="basePriceYuan" label="基准价（元）" style={{ flex: 1, minWidth: 150 }} rules={[{ required: true, message: '请输入基准价' }]}>
            <InputNumber min={0} precision={2} style={{ width: '100%' }} prefix="¥" placeholder="0.00" />
          </Form.Item>
          <Form.Item name="listPriceYuan" label="划线价（元）" style={{ flex: 1, minWidth: 150 }}>
            <InputNumber min={0} precision={2} style={{ width: '100%' }} prefix="¥" placeholder="选填" />
          </Form.Item>
          <Form.Item name="salePriceYuan" label="销售价（元）" style={{ flex: 1, minWidth: 150 }}>
            <InputNumber min={0} precision={2} style={{ width: '100%' }} prefix="¥" placeholder="选填，发布校验取有效销售价" />
          </Form.Item>
        </Space>
        <Space style={{ display: 'flex' }} size={16}>
          <Form.Item name="currency" label="币种" style={{ flex: 1 }} rules={[{ required: true }]}>
            <Select options={CURRENCY_OPTIONS} />
          </Form.Item>
          <Form.Item name="status" label="状态" style={{ flex: 1 }}>
            <Select options={[{ value: 'ACTIVE', label: '生效 ACTIVE' }, { value: 'INACTIVE', label: '停用 INACTIVE' }]} />
          </Form.Item>
        </Space>
        <Form.Item name="effectiveRange" label="价格生效区间（选填）">
          <RangePicker showTime style={{ width: '100%' }} />
        </Form.Item>
        {selectedList && (
          <div className="muted" style={{ fontSize: 12 }}>
            价格表渠道：{selectedList.channelCode} · 区域：{selectedList.regionCode || '默认'} · 价格以「分」落库，页面金额已自动换算。
          </div>
        )}
      </Form>
    </Modal>
  );
}

export default function PricePage() {
  const { priceLists, loading, reload } = usePriceLists();
  const [createOpen, setCreateOpen] = useState(false);
  const [upsertOpen, setUpsertOpen] = useState(false);
  const [activeList, setActiveList] = useState<Row | null>(null);

  const columns: TableColumnsType<Row> = [
    {
      title: '价格表',
      dataIndex: 'name',
      width: 220,
      render: (v: string, r) => (
        <Space direction="vertical" size={0}>
          <strong>{v}</strong>
          <span className="mono muted" style={{ fontSize: 12 }}>{r.code}</span>
        </Space>
      ),
    },
    { title: '币种', dataIndex: 'currency', width: 90, render: (v: string) => <Tag>{v}</Tag> },
    { title: '渠道', dataIndex: 'channelCode', width: 160, render: (v: string) => CHANNEL_OPTIONS.find((c) => c.value === v)?.label || v || '-' },
    { title: '区域', dataIndex: 'regionCode', width: 90, render: (v: string) => v || '-' },
    { title: '状态', dataIndex: 'status', width: 100, render: (v: string) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v}</Tag> },
    {
      title: '有效期',
      width: 280,
      render: (_, r) => (
        <span className="muted" style={{ fontSize: 12 }}>
          {r.validFrom ? <TimeText value={r.validFrom} full /> : '即刻'} ~ {r.validTo ? <TimeText value={r.validTo} full /> : '长期'}
        </span>
      ),
    },
    { title: '版本', dataIndex: 'version', width: 70, render: (v: number) => `v${v}` },
    {
      title: '操作',
      key: 'op',
      width: 130,
      fixed: 'right',
      render: (_, r) => (
        <Button type="link" size="small" icon={<DollarOutlined />} onClick={() => { setActiveList(r); setUpsertOpen(true); }}>
          录入价格
        </Button>
      ),
    },
  ];

  return (
    <div>
      <PageHead
        title="价格管理"
        desc="维护价格表与 SKU 基准价 / 划线价 / 销售价；发布商品前必须存在有效销售价"
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={reload}>刷新</Button>
            <Button icon={<DollarOutlined />} onClick={() => { setActiveList(null); setUpsertOpen(true); }}>录入 SKU 价格</Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreateOpen(true)}>新建价格表</Button>
          </Space>
        }
      />
      <Card>
        <Table rowKey="priceListId" columns={columns} dataSource={priceLists} loading={loading} pagination={false} scroll={{ x: 1100 }} />
      </Card>

      <PriceListModal open={createOpen} onClose={() => setCreateOpen(false)} onSaved={reload} />
      <PriceUpsertModal
        open={upsertOpen}
        priceList={activeList}
        priceLists={priceLists}
        onClose={() => setUpsertOpen(false)}
        onSaved={reload}
      />
    </div>
  );
}
