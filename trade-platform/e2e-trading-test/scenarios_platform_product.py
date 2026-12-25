# -*- coding: utf-8 -*-
"""平台基础设施（PLAT）与商品中心（P-001/002/006/007/008/010/012）场景。"""
from __future__ import annotations

import json

from e2e_lib import PASS, FAIL, GAP, BLOCKED
from e2e_flows import (
    run_case, build_published_product, create_order, get_order, build_order_body,
)


def run_platform(ctx, rec, cfg):
    # ---- PLAT-001 网关鉴权：匿名访问交易接口必须 401 ----
    def c001(cr):
        r = ctx.http.request("GET", ctx.cfg["gateway"] + "/api/v1/orders",
                             headers={"Accept": "application/json"})
        body = {}
        try:
            body = r.json()
        except Exception:
            pass
        cr.check("匿名 GET /api/v1/orders 被网关拒绝(401/403)", r.status in (401, 403),
                 f"http={r.status} body={r.text[:200]}")
        cr.check("返回统一错误体 code 字段", bool(body.get("code")), f"body={r.text[:200]}")
        cr.add_evidence(http=r.status, code=body.get("code"), message=body.get("message"))
        cr.finish(PASS if cr.passed else FAIL, "网关鉴权拦截" if cr.passed else "匿名请求未被正确拦截")

    run_case(rec, "PLAT-001", c001)

    # ---- PLAT-002 直连交易服务缺少网关注入身份头必须被拒（防绕过）----
    def c002(cr):
        # 关键：必须使用“合法可通过 Bean Validation 的完整 body”，否则只会得到 400 参数错误，
        # 无法证明身份上下文校验真实生效（避免安全项假阳性）。
        valid_body, _ = build_order_body(ctx, "plat002", amount=100)

        r1 = ctx.http.request("POST", ctx.cfg["order_direct"] + "/api/v1/orders",
                              headers={"Accept": "application/json"}, body=valid_body)
        b1 = {}
        try:
            b1 = r1.json()
        except Exception:
            pass
        cr.check("合法下单 body 直连且无身份头 -> 401/403",
                 r1.status in (401, 403), f"http={r1.status} body={r1.text[:220]}")
        cr.check("错误码为 APP_CONTEXT_MISSING/T401001 类身份上下文错误",
                 "X-App-Id" in r1.text or "APP_CONTEXT" in str(b1.get("code", "")),
                 f"code={b1.get('code')} message={b1.get('message')}")

        r2 = ctx.http.request("GET", ctx.cfg["order_direct"] + "/api/v1/orders/ORD-PROBE-NOCTX",
                              headers={"Accept": "application/json"})
        cr.check("GET 直连同样被身份上下文拦截 -> 401/403",
                 r2.status in (401, 403), f"http={r2.status} body={r2.text[:200]}")

        # 即使携带网关注发的有效 JWT，只要缺少网关注入的 X-App-Id/X-Tenant-Id，仍应拒绝：
        # 证明服务只信任网关注入身份，不信任客户端可伪造的 Bearer/头。
        ctx.login("admin")
        r3 = ctx.http.request(
            "POST", ctx.cfg["order_direct"] + "/api/v1/orders",
            headers={"Accept": "application/json",
                     "Authorization": "Bearer " + ctx.tokens["admin"]},
            body=valid_body)
        cr.check("仅带 Bearer 但缺 X-App-Id/X-Tenant-Id 仍被拒（不信任 JWT 直连）",
                 r3.status in (401, 403), f"http={r3.status} body={r3.text[:220]}")
        cr.add_evidence(valid_post_no_ctx=r1.status, get_no_ctx=r2.status,
                         bearer_only=r3.status, code=b1.get("code"))
        cr.finish(PASS if cr.passed else FAIL,
                  "服务侧身份上下文校验生效（合法 body/GET/Bearer-only 三种绕过尝试均 401）"
                  if cr.passed else "直连存在身份绕过面")

    run_case(rec, "PLAT-002", c002)

    # ---- PLAT-003 统一错误体 / 安全响应头 / 健康检查 ----
    def c003(cr):
        h = ctx.http.request("GET", ctx.cfg["gateway"] + "/health")
        cr.check("网关 /health 200", h.status == 200, f"http={h.status} body={h.text[:160]}")
        r = ctx.http.request("GET", ctx.cfg["gateway"] + "/api/v1/orders",
                             headers={"Accept": "application/json"})
        body = {}
        try:
            body = r.json()
        except Exception:
            pass
        for field in ("code", "message", "trace_id"):
            cr.check(f"错误体包含 {field}", field in body, f"keys={list(body.keys())}")
        security_header = r.headers.get("x-content-type-options") or r.headers.get("X-Content-Type-Options")
        cr.check("安全响应头 X-Content-Type-Options 存在", bool(security_header),
                 f"headers={ {k: v for k, v in r.headers.items() if k.lower().startswith('x-')} }")
        cr.add_evidence(health=h.text[:160], error_body=body, xcto=security_header)
        cr.finish(PASS if cr.passed else FAIL, "统一错误体与基础安全头齐备" if cr.passed else "错误契约/安全头不完整")

    run_case(rec, "PLAT-003", c003)


def run_product(ctx, rec, cfg):
    bundle = build_published_product(ctx, "admin", tag="p001", price=10000, with_grant=True)
    ctx.state["product_bundle"] = bundle

    # ---- P-001 商品全链路：类目/商品/SKU/价表/规则/上架/授权/渠道可见 ----
    def p001(cr):
        cr.add_evidence(**{k: v for k, v in bundle.items()
                           if k in ("category_id", "product_id", "sku_id", "price_list_id",
                                    "price_list_code", "rule_id", "grant_id", "grant_http",
                                    "grant_status", "channel_http", "channel_visible")})
        cr.check("商品构建器无错误", bundle.get("ok") is True, bundle.get("error", ""))
        pid = bundle.get("product_id")
        if pid:
            g = ctx.call("GET", f"/api/v1/products/{pid}", identity="admin")
            d = g.json()
            cr.check("GET 商品详情 200 且状态 PUBLISHED",
                     g.status == 200 and d.get("status") == "PUBLISHED",
                     f"http={g.status} status={d.get('status')}")
            skus = d.get("skus") or []
            cr.check("商品详情包含已创建 SKU",
                     any(s.get("skuId") == bundle.get("sku_id") for s in skus),
                     f"skus={[s.get('skuId') for s in skus]}")
        cr.check("渠道商品列表对授权应用可见", bundle.get("channel_visible") is True,
                 f"channelHttp={bundle.get('channel_http')}")
        cr.finish(PASS if cr.passed else FAIL,
                  "商品中心配置-定价-审核上架-授权-渠道可见全链路通过" if cr.passed
                  else "商品主链路存在失败步骤，见证据")

    run_case(rec, "P-001", p001)

    # ---- P-002 价格试算/报价 ----
    def p002(cr):
        if not bundle.get("ok"):
            cr.finish(BLOCKED, "P-001 商品构建失败，报价前置不成立")
            return
        uniq = ctx.nid("quote")
        r = ctx.call("POST", "/api/v1/prices/quote", identity="admin", body={
            "channelCode": "WEB",
            "priceListCode": bundle["price_list_code"],
            "requestId": "Q-" + uniq,
            "items": [{"skuId": bundle["sku_id"], "quantity": 1}],
        }, idem="IDEM-Q-" + uniq)
        d = r.json()
        cr.add_evidence(http=r.status, quote_id=d.get("quoteId"), body=d)
        cr.check("报价接口返回 201 且 quoteId", r.status == 201 and bool(d.get("quoteId")),
                 f"http={r.status} body={r.text[:260]}")
        items = d.get("items") or []
        payable = (d.get("amount") or {}).get("payableAmount") if isinstance(d.get("amount"), dict) else d.get("payableAmount")
        unit = None
        if items:
            unit = items[0].get("finalUnitPrice") or items[0].get("salePrice") or items[0].get("unitPrice")
        cr.check("1 件报价命中 10000 分阶梯价",
                 payable == 10000 or unit == 10000,
                 f"payable={payable} unit={unit} items={items[:1]}")
        cr.finish(PASS if cr.passed else FAIL, "价格试算与阶梯价生效" if cr.passed else "报价/阶梯价不符")

    run_case(rec, "P-002", p002)

    # ---- P-007 篡改商品价格：目录核价路径必须由 order-service 调商品中心重新核价并拒绝 ----
    def p007(cr):
        if not bundle.get("sku_id") or not bundle.get("product_id"):
            cr.finish(BLOCKED, "缺少真实 skuId/productId")
            return
        # 先实时调用商品中心报价，取得权威成交单价作为取证基线（商品此时仍为 PUBLISHED）。
        uniq = ctx.nid("q7")
        q = ctx.call("POST", "/api/v1/prices/quote", identity="admin", body={
            "channelCode": "WEB",
            "priceListCode": bundle["price_list_code"],
            "requestId": "Q-" + uniq,
            "items": [{"skuId": bundle["sku_id"], "quantity": 1}],
        }, idem="IDEM-Q-" + uniq)
        qd = q.json()
        qitems = qd.get("items") or []
        authoritative_unit = None
        if qitems:
            authoritative_unit = (qitems[0].get("finalUnitPrice")
                                  or qitems[0].get("salePrice")
                                  or qitems[0].get("unitPrice"))
        cr.add_evidence(quote_http=q.status, quote_id=qd.get("quoteId"),
                        authoritative_unit=authoritative_unit, quote_body=qd)
        cr.check("前置实时报价成功且权威单价=10000",
                 q.status == 201 and authoritative_unit == 10000,
                 f"http={q.status} unit={authoritative_unit} body={q.text[:220]}")

        # 提交篡改价：1 分 vs 权威 10000 分；显式走目录核价路径。
        o = create_order(ctx, "admin", tag="p007", amount=1, unit_amount=1,
                         total_amount=1, biz_item_id=bundle["sku_id"],
                         name="价格篡改探测单", catalog=True,
                         sku_id=bundle["sku_id"], product_id=bundle["product_id"],
                         channel_code="WEB")
        odata = o.get("data") if isinstance(o.get("data"), dict) else {}
        cr.add_evidence(http=o["status"], order_no=o["no"],
                        request_unit_amount=1, request_total_amount=1,
                        authoritative_sale_price=authoritative_unit if authoritative_unit is not None else 10000,
                        rejection_code=odata.get("code"), rejection_message=odata.get("message"),
                        response=o["data"])
        if o["status"] in (200, 201) and o["no"]:
            cr.check("服务端拒绝与商品中心权威价严重不符的目录订单", False,
                     f"篡改价订单竟被接受 orderNo={o['no']} http={o['status']}")
            cr.finish(FAIL, "价格复核失效：目录核价路径接受了 1 分的篡改订单")
            return
        cr.check("篡改价目录订单被拒绝(HTTP>=400 且未生成 orderNo)",
                 o["status"] >= 400 and not o["no"],
                 f"http={o['status']} no={o['no']} code={odata.get('code')} body={o['r'].text[:220]}")
        cr.check("拒绝原因为金额不合法 T400101（服务端核价不一致）",
                 odata.get("code") == "T400101",
                 f"code={odata.get('code')} message={odata.get('message')}")
        cr.finish(PASS if cr.passed else FAIL,
                  "服务端核价已生效：篡改单价 1 分 vs 权威 10000 分被拒绝"
                  if cr.passed else "价格复核未按预期拒绝或错误码不符")

    run_case(rec, "P-007", p007)

    # ---- P-012 商品改名/改价不影响已生成订单快照 ----
    def p012(cr):
        if not bundle.get("ok"):
            cr.finish(BLOCKED, "P-001 商品构建失败")
            return
        pid = bundle["product_id"]
        sku_id = bundle["sku_id"]
        snapshot_name = "下单时商品名-" + ctx.nid("snap")[-8:]
        o = create_order(ctx, "admin", tag="p012", amount=100, biz_item_id=sku_id,
                         name=snapshot_name)
        cr.check("快照订单创建成功", bool(o["no"]), f"http={o['status']} body={o['r'].text[:200]}")
        if not o["no"]:
            cr.finish(FAIL, "快照订单创建失败")
            return
        before = get_order(ctx, o["no"], "admin")["data"]
        bitems = before.get("items") or []
        matched = [it for it in bitems if it.get("bizItemId") == sku_id]
        cr.check("订单明细固化下单时名称与单价",
                 bool(matched) and matched[0].get("name") == snapshot_name
                 and matched[0].get("unitAmount") == 100,
                 f"items={bitems}")

        # 已发布商品受状态机保护（实测直接 PUT 返回 409 PRODUCT_STATE_INVALID）：
        # 先下架 -> 在 UNPUBLISHED 态改名（乐观锁 version 取最新详情）-> 重新发布恢复 PUBLISHED，
        # 以便后续 P-006 仍可执行“下架”动作。
        off0 = ctx.call("POST", f"/api/v1/products/{pid}/off-shelf", identity="admin",
                        body={"comment": "P-012 改名前下架"})
        cr.check("改名前按状态机下架成功(200/UNPUBLISHED)",
                 off0.status == 200 and off0.json().get("status") == "UNPUBLISHED",
                 f"http={off0.status} body={off0.text[:200]}")
        gd = ctx.call("GET", f"/api/v1/products/{pid}", identity="admin").json()
        new_name = (gd.get("name") or "E2E商品") + "-改名" + ctx.nid("rn")[-6:]
        u = ctx.call("PUT", f"/api/v1/products/{pid}", identity="admin", body={
            "name": new_name,
            "description": gd.get("description"),
            "categoryId": gd.get("categoryId"),
            "brandName": gd.get("brandName"),
            "version": gd.get("version"),
        })
        cr.check("下架态商品改名 PUT 200", u.status == 200, f"http={u.status} body={u.text[:200]}")
        after_product = ctx.call("GET", f"/api/v1/products/{pid}", identity="admin").json()
        cr.check("商品主数据名称已变更", after_product.get("name") == new_name,
                 f"name={after_product.get('name')} expect={new_name}")
        rep = ctx.call("POST", f"/api/v1/products/{pid}/publish", identity="admin",
                       body={"comment": "P-012 改名后恢复上架"})
        cr.check("改名后重新发布恢复 PUBLISHED（供 P-006 再下架）",
                 rep.status == 200 and rep.json().get("status") == "PUBLISHED",
                 f"http={rep.status} body={rep.text[:200]}")

        after = get_order(ctx, o["no"], "admin")["data"]
        aitems = after.get("items") or []
        amat = [it for it in aitems if it.get("bizItemId") == sku_id]
        cr.add_evidence(order_no=o["no"], before_items=bitems, after_items=aitems,
                        product_name_after=new_name)
        cr.check("商品改名后订单明细快照不变",
                 bool(amat) and amat[0].get("name") == snapshot_name
                 and amat[0].get("unitAmount") == 100,
                 f"after={amat}")
        cr.finish(PASS if cr.passed else FAIL,
                  "订单快照与商品主数据解耦" if cr.passed else "订单快照被商品变更污染")

    run_case(rec, "P-012", p012)

    # ---- P-006 下架商品通过目录核价路径下单必须被拒（状态/授权强校验） ----
    def p006(cr):
        if not bundle.get("product_id"):
            cr.finish(BLOCKED, "缺少 productId")
            return
        pid = bundle["product_id"]
        off = ctx.call("POST", f"/api/v1/products/{pid}/off-shelf", identity="admin",
                       body={"comment": "e2e P-006 下架"})
        off_ok = off.status == 200 and off.json().get("status") == "UNPUBLISHED"
        # 重复下架应 409
        off2 = ctx.call("POST", f"/api/v1/products/{pid}/off-shelf", identity="admin",
                        body={"comment": "重复下架"})
        cr.check("下架成功 UNPUBLISHED", off_ok, f"http={off.status} body={off.text[:200]}")
        cr.check("重复下架被拒绝(409)", off2.status == 409, f"http={off2.status}")
        # 显式目录核价路径：下架态必须被商品状态（T409401）或授权校验拦截。
        o = create_order(ctx, "admin", tag="p006", amount=100,
                          biz_item_id=bundle.get("sku_id"), catalog=True,
                          sku_id=bundle.get("sku_id"), product_id=pid, channel_code="WEB")
        odata = o.get("data") if isinstance(o.get("data"), dict) else {}
        cr.add_evidence(off_http=off.status, off_body=off.text[:160],
                        repeat_off_http=off2.status, order_http=o["status"],
                        order_no=o["no"], rejection_code=odata.get("code"),
                        rejection_message=odata.get("message"), order_body=o["r"].text[:220])
        if o["status"] in (200, 201) and o["no"]:
            cr.check("下架商品不可再下目录订单", False,
                     f"下架后目录核价订单仍被创建 orderNo={o['no']} http={o['status']}")
            cr.finish(FAIL, "商品状态/授权校验缺口：下架商品仍可通过目录核价路径下单")
            return
        cr.check("下架商品目录下单被拒绝(HTTP>=400 且无 orderNo)",
                 o["status"] >= 400 and not o["no"],
                 f"http={o['status']} no={o['no']} code={odata.get('code')} body={o['r'].text[:220]}")
        cr.check("拒绝码为商品状态非法 T409401 或授权类 T403401/T409405",
                 odata.get("code") in ("T409401", "T403401", "T409405"),
                 f"code={odata.get('code')} message={odata.get('message')}")
        cr.finish(PASS if cr.passed else FAIL,
                  "下架拦截已生效（商品中心目录强校验）" if cr.passed else "下架拦截不符合预期")

    run_case(rec, "P-006", p006)

    # ---- P-008 伪造/不存在的 SKU 在目录核价路径必须被拒（SKU 归属/存在性） ----
    def p008(cr):
        fake = "FAKE-SKU-" + ctx.nid("ghost")
        # 走显式目录核价路径并携带伪造 skuId；AGENT_SERVICE 自由行项目按设计不参与目录引用完整性。
        o = create_order(ctx, "admin", tag="p008", amount=100, biz_item_id=fake,
                         name="幽灵商品探测单", catalog=True, sku_id=fake,
                         channel_code="WEB")
        odata = o.get("data") if isinstance(o.get("data"), dict) else {}
        cr.add_evidence(fake_biz_item_id=fake, http=o["status"], order_no=o["no"],
                        rejection_code=odata.get("code"), rejection_message=odata.get("message"),
                        response=o["data"])
        if o["status"] in (200, 201) and o["no"]:
            cr.check("不存在的 SKU 应在目录核价路径被拒绝", False,
                     f"伪造 SKU 目录订单竟被创建 orderNo={o['no']} http={o['status']}")
            cr.finish(FAIL, "SKU 存在性校验失效：目录核价路径接受了伪造 SKU")
            return
        cr.check("伪造 SKU 目录订单被拒绝(HTTP>=400 且无 orderNo)",
                 o["status"] >= 400 and not o["no"],
                 f"http={o['status']} no={o['no']} code={odata.get('code')} body={o['r'].text[:220]}")
        cr.check("拒绝码为 SKU_NOT_FOUND T404403",
                 odata.get("code") == "T404403",
                 f"code={odata.get('code')} message={odata.get('message')}")
        cr.finish(PASS if cr.passed else FAIL,
                  "目录核价路径的 SKU 存在性/归属校验已生效" if cr.passed
                  else "伪造 SKU 未按 T404403 拒绝")

    run_case(rec, "P-008", p008)
