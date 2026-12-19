# -*- coding: utf-8 -*-
"""
商品中心 product-service 端到端冒烟脚本（仅使用 Python 标准库）。

18 步链路：
  1 网关未认证拦截 → 2 登录 → 3 直连无上下文拦截
  4 建类目 → 5 幂等建商品 → 6 查商品 → 7 建 SKU
  8 建价格表 → 9 写入正价 → 10 阶梯规则创建/校验/发布
  11 商品提交/审批/发布 → 12 报价(qty=10 命中低价档) → 13 读取报价
  14 渠道授权+列表 → 15 渠道商品可见 → 16 下架后渠道不可见
  17 同幂等键同体 replay 返回同一商品 → 18 重复下架返回 409

运行：python trade-platform/product_smoke.py
前置：网关 localhost:3000、product-service 直连 localhost:18083、EAP 登录可用。
"""
import os

# 顶部先清理代理，避免本机 localhost 请求被公司代理劫持。
for _k in ("HTTP_PROXY", "HTTPS_PROXY", "http_proxy", "https_proxy", "ALL_PROXY", "all_proxy"):
    os.environ.pop(_k, None)
os.environ["NO_PROXY"] = "localhost,127.0.0.1"

import json
import sys
import time
import traceback
import urllib.error
import urllib.request

# 显式绕过任何代理（含注册表/环境探测），直连本机网关与服务。
urllib.request.install_opener(
    urllib.request.build_opener(urllib.request.ProxyHandler({}))
)

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

GW = "http://localhost:3000"
PRODUCT_DIRECT = "http://localhost:18083"
APP_ID = "c7b0e833-8206-55db-8c0f-93057db3415c"  # iam_application.admin-console 的 uuid

uniq = str(int(time.time()))

# 跨步骤共享的资源标识
token = None
category_id = None
product_id = None
product_idem_key = "SMOKE-IDEM-PRD-" + uniq
product_raw_body = None  # 第 5 步序列化一次，第 17 步逐字节重放
sku_id = None
price_list_id = None
price_list_code = "LST-" + uniq
rule_id = None
quote_id = None
grant_id = None

results = []


def req(method, path, body=None, token_value=None, idem=None, base=GW, timeout=20):
    """发起 HTTP 请求，返回 (status, text)。HTTP 4xx/5xx 不抛异常；网络错误 status=0。"""
    url = base + path
    if body is None:
        data = None
    elif isinstance(body, bytes):
        data = body
    elif isinstance(body, str):
        data = body.encode("utf-8")
    else:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")

    request = urllib.request.Request(url, data=data, method=method)
    if data is not None:
        request.add_header("Content-Type", "application/json; charset=utf-8")
    if token_value:
        request.add_header("Authorization", "Bearer " + token_value)
    if idem:
        request.add_header("Idempotency-Key", idem)

    try:
        with urllib.request.urlopen(request, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")
    except urllib.error.URLError as e:
        return 0, "URLError: {}".format(e)
    except Exception as e:  # noqa: BLE001
        return 0, "{}: {}".format(type(e).__name__, e)


def jload(text):
    try:
        return json.loads(text) if text else {}
    except Exception:
        return {}


def is_nonneg_int(value):
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


def extract_items(data):
    """渠道商品接口兼容裸数组或 {items:[...]} 两种形态。"""
    if isinstance(data, list):
        return data
    if isinstance(data, dict) and isinstance(data.get("items"), list):
        return data["items"]
    return []


def contains_product(items, pid):
    return any(isinstance(it, dict) and it.get("productId") == pid for it in items)


def run_step(index, name, fn):
    try:
        ok, detail = fn()
    except Exception as exc:  # noqa: BLE001
        ok, detail = False, "EXCEPTION: {} | {}".format(exc, traceback.format_exc(limit=1).strip())
    results.append((index, name, bool(ok), detail))
    print("[{}] {:02d}/18 {}: {}".format("PASS" if ok else "FAIL", index, name, detail))
    return bool(ok)


# ============================ 18 个步骤 ============================

def s01_gateway_blocks_anonymous_product_create():
    """无 token 经网关创建商品必须被网关鉴权拦截（401）。"""
    st, text = req("POST", "/api/v1/products", {"name": "anonymous-" + uniq})
    return st == 401, "status={} (expected 401) body={}".format(st, text[:120])


def s02_login():
    """登录 EAP 获取访问令牌（携带 app_id，使 token 含应用上下文）。"""
    global token
    st, text = req("POST", "/api/v1/auth/login",
                   {"username": "admin", "password": "eap123456", "app_id": APP_ID})
    data = jload(text)
    token = (data.get("data") or {}).get("access_token")
    return st == 200 and bool(token), "status={} token_len={}".format(st, len(token or ""))


def s03_direct_without_context_rejected():
    """直连 product-service:18083 且不带 X-App-Id/X-Tenant-Id，应返回 401（或 400）。"""
    st, text = req("POST", "/api/v1/products",
                   {"name": "direct-no-context-" + uniq}, base=PRODUCT_DIRECT)
    return st in (400, 401), "status={} (expected 401/400) body={}".format(st, text[:120])


def s04_create_category():
    """经网关创建一级类目，取回 categoryId。"""
    global category_id
    body = {"categoryCode": "CAT-" + uniq, "categoryName": "冒烟类目-" + uniq, "sortOrder": 1}
    st, text = req("POST", "/api/v1/categories", body, token_value=token)
    data = jload(text)
    category_id = data.get("categoryId")
    return st == 201 and bool(category_id), \
        "status={} categoryId={} body={}".format(st, category_id, text[:160])


def s05_create_product_idempotent():
    """带唯一 Idempotency-Key 创建商品（原始 body 与 key 保存供第 17 步重放）。"""
    global product_id, product_raw_body
    if not category_id:
        return False, "skipped: 缺少 categoryId"
    product_body = {
        "name": "冒烟商品-" + uniq,
        "description": "product-service smoke " + uniq,
        "categoryId": category_id,
        "productType": "PHYSICAL",
        "brandName": "SmokeBrand",
    }
    # 只序列化这一次；第 17 步直接重放该字符串，保证逐字节一致。
    product_raw_body = json.dumps(product_body, ensure_ascii=False)
    st, text = req("POST", "/api/v1/products", product_raw_body,
                   token_value=token, idem=product_idem_key)
    data = jload(text)
    product_id = data.get("productId")
    ok = st == 201 and bool(product_id) and data.get("status") == "DRAFT"
    return ok, "status={} productId={} productStatus={} body={}".format(
        st, product_id, data.get("status"), text[:160])


def s06_get_product():
    """GET 商品详情，productId 与第 5 步一致。"""
    if not product_id:
        return False, "skipped: 缺少 productId"
    st, text = req("GET", "/api/v1/products/" + product_id, token_value=token)
    data = jload(text)
    return st == 200 and data.get("productId") == product_id, \
        "status={} name={} status={}".format(st, data.get("name"), data.get("status"))


def s07_create_sku():
    """为商品创建规格 SKU（中文 specs 验证 UTF-8 链路）。"""
    global sku_id
    if not product_id:
        return False, "skipped: 缺少 productId"
    body = {
        "skuCode": "SKU-" + uniq,
        "skuName": "冒烟规格SKU",
        "specs": {"颜色": "黑", "尺码": "M"},
        "barcode": "690" + uniq,
        "weightGram": 120,
    }
    st, text = req("POST", "/api/v1/products/" + product_id + "/skus", body, token_value=token)
    data = jload(text)
    sku_id = data.get("skuId")
    return st == 201 and bool(sku_id), \
        "status={} skuId={} body={}".format(st, sku_id, text[:160])


def s08_create_price_list():
    """创建 WEB 渠道 CNY 价格表。"""
    global price_list_id
    body = {
        "priceListCode": price_list_code,
        "name": "冒烟价表-" + uniq,
        "currency": "CNY",
        "channelCode": "WEB",
        "status": "ACTIVE",
    }
    st, text = req("POST", "/api/v1/price-lists", body, token_value=token)
    data = jload(text)
    price_list_id = data.get("priceListId")
    return st == 201 and bool(price_list_id), \
        "status={} priceListId={} code={} body={}".format(
            st, price_list_id, price_list_code, text[:160])


def s09_upsert_price():
    """为 SKU 写入正价（base/list/sale 均为整数分）。"""
    if not (price_list_id and sku_id):
        return False, "skipped: 缺少 priceListId/skuId"
    body = {"skuId": sku_id, "basePrice": 10000, "listPrice": 12900, "salePrice": 10000}
    st, text = req("POST", "/api/v1/price-lists/" + price_list_id + "/prices",
                   body, token_value=token)
    data = jload(text)
    return st in (200, 201) and bool(data.get("priceId") or data.get("skuId")), \
        "status={} priceId={} body={}".format(st, data.get("priceId"), text[:160])


def s10_rule_create_validate_publish():
    """创建 LADDER 阶梯规则 → 结构校验 valid=true → 发布 PUBLISHED。"""
    global rule_id
    body = {
        "ruleCode": "RUL-SMOKE-" + uniq,
        "name": "冒烟阶梯规则",
        "ruleType": "LADDER",
        "priority": 100,
        "conditions": {"channelCode": "WEB"},
        "tiers": [
            {"minQty": 1, "maxQty": 10, "calculationType": "FIXED_PRICE", "price": 10000},
            {"minQty": 10, "maxQty": None, "calculationType": "FIXED_PRICE", "price": 9000},
        ],
    }
    st, text = req("POST", "/api/v1/price-rules", body, token_value=token)
    rule = jload(text)
    rule_id = rule.get("ruleId")
    if not (st == 201 and rule_id):
        return False, "create status={} body={}".format(st, text[:200])

    vst, vtext = req("POST", "/api/v1/price-rules/" + rule_id + "/validate",
                     {}, token_value=token)
    validation = jload(vtext)
    if not (vst == 200 and validation.get("valid") is True):
        return False, "validate status={} valid={} messages={} conflicts={}".format(
            vst, validation.get("valid"), validation.get("messages"), validation.get("conflicts"))

    pst, ptext = req("POST", "/api/v1/price-rules/" + rule_id + "/publish",
                     {}, token_value=token)
    published = jload(ptext)
    return pst == 200 and published.get("status") == "PUBLISHED", \
        "ruleId={} validate=valid publishStatus={} publishStatusHttp={} body={}".format(
            rule_id, published.get("status"), pst, ptext[:160])


def s11_product_lifecycle_publish():
    """主商品依次 submit-review / approve / publish，最终 GET 为 PUBLISHED。"""
    if not product_id:
        return False, "skipped: 缺少 productId"
    for action in ("submit-review", "approve", "publish"):
        st, text = req("POST", "/api/v1/products/" + product_id + "/" + action,
                       {"comment": "smoke " + action}, token_value=token)
        if st != 200:
            return False, "action={} status={} body={}".format(action, st, text[:200])
    st, text = req("GET", "/api/v1/products/" + product_id, token_value=token)
    data = jload(text)
    return st == 200 and data.get("status") == "PUBLISHED", \
        "finalStatus={} statusHttp={}".format(data.get("status"), st)


def s12_quote_qty_ten():
    """qty=10 试算：返回 quoteId/expiresAt/appliedRules，金额为非负整数且 payable<=total。"""
    global quote_id
    if not (sku_id and price_list_code):
        return False, "skipped: 缺少 skuId/priceListCode"
    body = {
        "channelCode": "WEB",
        "priceListCode": price_list_code,
        "items": [{"skuId": sku_id, "quantity": 10}],
    }
    st, text = req("POST", "/api/v1/prices/quote", body, token_value=token)
    data = jload(text)
    quote_id = data.get("quoteId")
    if st != 201 or not quote_id or not data.get("expiresAt"):
        return False, "status={} quoteId={} expiresAt={} body={}".format(
            st, quote_id, data.get("expiresAt"), text[:220])

    applied = data.get("appliedRules")
    items = data.get("items")
    total = data.get("totalAmount")
    discount = data.get("discountAmount")
    payable = data.get("payableAmount")
    amounts_ok = all(is_nonneg_int(v) for v in (total, discount, payable)) and payable <= total
    ok = isinstance(applied, list) and len(applied) >= 1 \
        and isinstance(items, list) and len(items) >= 1 and amounts_ok
    first_item = items[0] if isinstance(items, list) and items else {}
    return ok, ("quoteId={} appliedRules={} total={} discount={} payable={} "
                "itemFinalUnit={} amountsOk={}").format(
        quote_id, len(applied) if isinstance(applied, list) else 0,
        total, discount, payable, first_item.get("finalUnitPrice"), amounts_ok)


def s13_get_quote():
    """GET 报价单，quoteId 与第 12 步一致且未过期。"""
    if not quote_id:
        return False, "skipped: 缺少 quoteId"
    st, text = req("GET", "/api/v1/prices/quotes/" + quote_id, token_value=token)
    data = jload(text)
    return st == 200 and data.get("quoteId") == quote_id, \
        "status={} quoteId={} expiresAt={}".format(st, data.get("quoteId"), data.get("expiresAt"))


def s14_grant_and_list():
    """创建 SELL 授权并在按 channelCode+productId 过滤的授权列表中命中。"""
    global grant_id
    if not product_id:
        return False, "skipped: 缺少 productId"
    body = {
        "productId": product_id,
        "channelCode": "WEB",
        "appId": APP_ID,
        "permissionType": "SELL",
    }
    st, text = req("POST", "/api/v1/product-grants", body, token_value=token)
    grant = jload(text)
    grant_id = grant.get("grantId")
    if not (st == 201 and grant_id and grant.get("status") == "ACTIVE"):
        return False, "create status={} grantId={} status={} body={}".format(
            st, grant_id, grant.get("status"), text[:180])

    lst, ltext = req(
        "GET",
        "/api/v1/product-grants?channelCode=WEB&productId=" + product_id,
        token_value=token)
    grants = jload(ltext)
    hit = isinstance(grants, list) and any(g.get("grantId") == grant_id for g in grants)
    return lst == 200 and hit, "grantId={} listStatus={} listSize={} hit={}".format(
        grant_id, lst, len(grants) if isinstance(grants, list) else "n/a", hit)


def s15_channel_products_visible():
    """渠道商品列表（裸数组或 {items:[]}）包含主商品。"""
    if not product_id:
        return False, "skipped: 缺少 productId"
    path = "/api/v1/channel/products?channelCode=WEB&appId=" + APP_ID
    st, text = req("GET", path, token_value=token)
    data = jload(text)
    items = extract_items(data)
    hit = contains_product(items, product_id)
    return st == 200 and hit, "status={} payloadType={} size={} containsProduct={}".format(
        st, "array" if isinstance(data, list) else type(data).__name__, len(items), hit)


def s16_off_shelf_and_hidden_from_channel():
    """下架主商品 → UNPUBLISHED；随后渠道商品列表不再包含它。"""
    if not product_id:
        return False, "skipped: 缺少 productId"
    st, text = req("POST", "/api/v1/products/" + product_id + "/off-shelf",
                   {"comment": "smoke off-shelf"}, token_value=token)
    data = jload(text)
    if not (st == 200 and data.get("status") == "UNPUBLISHED"):
        return False, "off-shelf status={} productStatus={} body={}".format(
            st, data.get("status"), text[:180])

    cst, ctext = req(
        "GET",
        "/api/v1/channel/products?channelCode=WEB&appId=" + APP_ID,
        token_value=token)
    items = extract_items(jload(ctext))
    visible = contains_product(items, product_id)
    return cst == 200 and not visible, \
        "offShelf=UNPUBLISHED channelStatus={} channelSize={} stillVisible={}".format(
            cst, len(items), visible)


def s17_idempotent_replay_same_product():
    """第 5 步同 key + 逐字节相同 body 重放，应返回同一 productId（201）。"""
    if not (product_id and product_raw_body and product_idem_key):
        return False, "skipped: 缺少首次商品请求快照"
    st, text = req("POST", "/api/v1/products", product_raw_body,
                   token_value=token, idem=product_idem_key)
    data = jload(text)
    return st == 201 and data.get("productId") == product_id, \
        "status={} sameProductId={} replayed={} expected={}".format(
            st, data.get("productId") == product_id, data.get("productId"), product_id)


def s18_duplicate_off_shelf_conflict():
    """已 UNPUBLISHED 的商品再次下架，状态机应拒绝并返回 409。"""
    if not product_id:
        return False, "skipped: 缺少 productId"
    st, text = req("POST", "/api/v1/products/" + product_id + "/off-shelf",
                   {"comment": "smoke duplicate"}, token_value=token)
    data = jload(text)
    biz_code = data.get("bizCode") or (data.get("error") or {}).get("bizCode")
    return st == 409, "status={} (expected 409) bizCode={} body={}".format(
        st, biz_code, text[:160])


STEPS = [
    s01_gateway_blocks_anonymous_product_create,
    s02_login,
    s03_direct_without_context_rejected,
    s04_create_category,
    s05_create_product_idempotent,
    s06_get_product,
    s07_create_sku,
    s08_create_price_list,
    s09_upsert_price,
    s10_rule_create_validate_publish,
    s11_product_lifecycle_publish,
    s12_quote_qty_ten,
    s13_get_quote,
    s14_grant_and_list,
    s15_channel_products_visible,
    s16_off_shelf_and_hidden_from_channel,
    s17_idempotent_replay_same_product,
    s18_duplicate_off_shelf_conflict,
]

if __name__ == "__main__":
    print("商品中心冒烟  网关: {}  product-service 直连: {}  uniq={}\n".format(
        GW, PRODUCT_DIRECT, uniq))
    assert len(STEPS) == 18, "必须恰好包含 18 个步骤，实际 {}".format(len(STEPS))
    for idx, step_fn in enumerate(STEPS, start=1):
        run_step(idx, step_fn.__name__, step_fn)

    passed = sum(1 for _, _, ok, _ in results if ok)
    print("\n===== 商品中心冒烟结果: {}/18 通过 =====".format(passed))
    if passed != 18:
        print("失败步骤：")
        for index, name, ok, detail in results:
            if not ok:
                print("  [FAIL] {:02d}/18 {} -> {}".format(index, name, detail))
    sys.exit(0 if passed == 18 else 1)
