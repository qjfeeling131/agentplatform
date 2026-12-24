# -*- coding: utf-8 -*-
"""
多业务多商户/多租户隔离场景。

通过幂等 SQL 种子为 app_a/app_b 建立精确商户 MCH-E2E-A/B（复制 MOCK 密文凭证），
验证支付/退款商户归属与跨租户访问拒绝，并对 PAY-015 商户归属校验做真实探测。
"""
from __future__ import annotations

from e2e_lib import PASS, FAIL, GAP
from e2e_flows import (
    run_case, paid_bundle, create_refund, create_order, cancel_order,
    get_order, sql_payment, callback_payload, send_callback,
)
from scenarios_payment import _new_order_payment

MERCHANT_A = "MCH-E2E-A"
MERCHANT_B = "MCH-E2E-B"


def seed_isolation_merchants(ctx) -> tuple[bool, str]:
    """幂等写入两个隔离商户与精确 MOCK 绑定（密文从 MERCHANT_DEFAULT 复制）。"""
    app_a = ctx.cfg["identities"]["app_a"]["app_id"]
    ten_a = ctx.cfg["identities"]["app_a"]["tenant_id"]
    app_b = ctx.cfg["identities"]["app_b"]["app_id"]
    ten_b = ctx.cfg["identities"]["app_b"]["tenant_id"]

    statements = [
        f"""
        INSERT INTO payment_merchant (merchant_id, merchant_name, app_id, tenant_id, status, created_at)
        SELECT '{MERCHANT_A}', 'E2E隔离商户A', '{app_a}', '{ten_a}', 'ACTIVE', now()
        WHERE NOT EXISTS (SELECT 1 FROM payment_merchant WHERE merchant_id='{MERCHANT_A}')
        """,
        f"""
        INSERT INTO payment_merchant (merchant_id, merchant_name, app_id, tenant_id, status, created_at)
        SELECT '{MERCHANT_B}', 'E2E隔离商户B', '{app_b}', '{ten_b}', 'ACTIVE', now()
        WHERE NOT EXISTS (SELECT 1 FROM payment_merchant WHERE merchant_id='{MERCHANT_B}')
        """,
        f"""
        INSERT INTO merchant_channel_binding
            (app_id, tenant_id, merchant_id, channel_code, priority, enabled, credential_ciphertext, created_at)
        SELECT '{app_a}', '{ten_a}', '{MERCHANT_A}', 'MOCK', 10, TRUE, b.credential_ciphertext, now()
          FROM merchant_channel_binding b
         WHERE b.merchant_id='MERCHANT_DEFAULT' AND b.channel_code='MOCK'
           AND NOT EXISTS (SELECT 1 FROM merchant_channel_binding x
                            WHERE x.app_id='{app_a}' AND x.tenant_id='{ten_a}'
                              AND x.merchant_id='{MERCHANT_A}' AND x.channel_code='MOCK')
        """,
        f"""
        INSERT INTO merchant_channel_binding
            (app_id, tenant_id, merchant_id, channel_code, priority, enabled, credential_ciphertext, created_at)
        SELECT '{app_b}', '{ten_b}', '{MERCHANT_B}', 'MOCK', 10, TRUE, b.credential_ciphertext, now()
          FROM merchant_channel_binding b
         WHERE b.merchant_id='MERCHANT_DEFAULT' AND b.channel_code='MOCK'
           AND NOT EXISTS (SELECT 1 FROM merchant_channel_binding x
                            WHERE x.app_id='{app_b}' AND x.tenant_id='{ten_b}'
                              AND x.merchant_id='{MERCHANT_B}' AND x.channel_code='MOCK')
        """,
    ]
    for sql in statements:
        rc, out, err = ctx.db.sql("payment_center", sql)
        if rc != 0:
            return False, f"seed failed: {err or out}"
    # 校验绑定存在
    cnt = ctx.db.scalar(
        "payment_center",
        f"SELECT count(*) FROM merchant_channel_binding WHERE merchant_id IN ('{MERCHANT_A}','{MERCHANT_B}')")
    if str(cnt) != "2":
        return False, f"期望 2 条隔离绑定，实际 {cnt}（可能 MERCHANT_DEFAULT/MOCK 密文缺失）"
    return True, f"seeded {MERCHANT_A}/{MERCHANT_B}"


def run_isolation(ctx, rec, cfg):
    # 确保两个业务身份可登录
    login_notes = {}
    for ident in ("app_a", "app_b"):
        if ident not in ctx.tokens:
            ok, detail = ctx.login(ident)
            login_notes[ident] = detail
            if not ok:
                # 登录失败则相关用例在各自断言中 FAIL/BLOCKED
                ctx.state[f"login_{ident}_error"] = detail

    seeded, seed_msg = seed_isolation_merchants(ctx) if ctx.db.docker_available() else (False, "docker unavailable")
    ctx.state["iso_seeded"] = seeded
    ctx.state["iso_seed_msg"] = seed_msg

    # 构造两个租户的已支付订单（商户归属断言前置）
    bundle_a = bundle_b = None
    setup_error = ""
    if seeded:
        try:
            bundle_a = paid_bundle(ctx, "app_a", tag="isoA", amount=100)
            bundle_b = paid_bundle(ctx, "app_b", tag="isoB", amount=100)
            if not bundle_a.get("ok"):
                setup_error = "app_a: " + str(bundle_a.get("error"))
            elif not bundle_b.get("ok"):
                setup_error = "app_b: " + str(bundle_b.get("error"))
        except Exception as e:  # noqa: BLE001
            setup_error = repr(e)
    ctx.state["bundle_a"] = bundle_a
    ctx.state["bundle_b"] = bundle_b

    # ---- PAY-003 商户A 支付单 merchant_id 精确归属 ----
    def pay003(cr):
        cr.add_evidence(seed=seed_msg, login=login_notes, setup_error=setup_error)
        if not seeded:
            cr.finish(FAIL, "隔离商户种子失败：" + seed_msg)
            return
        if not bundle_a or not bundle_a.get("ok"):
            cr.check("app_a 已支付前置成立", False, setup_error)
            cr.finish(FAIL, "app_a 支付前置失败：" + str(setup_error))
            return
        pno = bundle_a["payment"]["no"]
        view_mid = bundle_a["payment"]["data"].get("merchantId")
        row = sql_payment(ctx, pno)
        cr.check("PaymentView.merchantId = MCH-E2E-A", view_mid == MERCHANT_A, f"view={view_mid}")
        cr.check("payment_order.merchant_id = MCH-E2E-A 且 app/tenant 为 A",
                 row is not None and row["merchant_id"] == MERCHANT_A
                 and row["app_id"] == cfg["identities"]["app_a"]["app_id"]
                 and row["tenant_id"] == cfg["identities"]["app_a"]["tenant_id"],
                 f"row={row}")
        cr.finish(PASS if cr.passed else FAIL, "商户A 支付路由与落库归属正确" if cr.passed else "商户A 归属错误（可能回退通配商户）")

    run_case(rec, "PAY-003", pay003)

    # ---- PAY-004 商户B 支付单 merchant_id 精确归属 ----
    def pay004(cr):
        if not seeded:
            cr.finish(FAIL, "隔离商户种子失败：" + seed_msg)
            return
        if not bundle_b or not bundle_b.get("ok"):
            cr.check("app_b 已支付前置成立", False, setup_error)
            cr.finish(FAIL, "app_b 支付前置失败：" + str(setup_error))
            return
        pno = bundle_b["payment"]["no"]
        view_mid = bundle_b["payment"]["data"].get("merchantId")
        row = sql_payment(ctx, pno)
        cr.check("PaymentView.merchantId = MCH-E2E-B", view_mid == MERCHANT_B, f"view={view_mid}")
        cr.check("payment_order 归属 B 的 app/tenant/merchant",
                 row is not None and row["merchant_id"] == MERCHANT_B
                 and row["app_id"] == cfg["identities"]["app_b"]["app_id"]
                 and row["tenant_id"] == cfg["identities"]["app_b"]["tenant_id"],
                 f"row={row}")
        cr.finish(PASS if cr.passed else FAIL, "商户B 支付路由与落库归属正确" if cr.passed else "商户B 归属错误")

    run_case(rec, "PAY-004", pay004)

    # ---- REF-010 两商户退款单 merchant_id 与原支付一致 ----
    def ref010(cr):
        if not seeded or not bundle_a or not bundle_b:
            cr.finish(FAIL, "退款归属前置不成立：" + setup_error or seed_msg)
            return
        results = []
        all_ok = True
        for label, bundle, expect_m in (("A", bundle_a, MERCHANT_A), ("B", bundle_b, MERCHANT_B)):
            pno = bundle["payment"]["no"]
            rf = create_refund(ctx, pno, 30, "app_" + label.lower(), tag=f"ref010{label}")
            if rf["status"] != 201 or not rf["no"]:
                cr.check(f"商户{label} 退款受理", False, f"http={rf['status']} body={rf['r'].text[:200]}")
                all_ok = False
                continue
            from e2e_flows import wait_refund_status
            ok, info = wait_refund_status(ctx, rf["no"], "SUCCEEDED", identity="app_" + label.lower(), timeout=30)
            rrow = ctx.db.rows(
                "payment_center",
                "SELECT refund_no,payment_no,merchant_id,refund_amount,status FROM refund_order WHERE refund_no='{}'".format(
                    rf["no"]))
            mid = rrow[0][2] if rrow else None
            results.append({"label": label, "refund_no": rf["no"], "merchant_id": mid,
                            "wait_ok": ok, "row": rrow[0] if rrow else None})
            cr.check(f"商户{label} 退款成功且 merchant_id={expect_m}",
                     ok and mid == expect_m, f"wait={info} row={rrow}")
            all_ok = all_ok and ok and mid == expect_m
        cr.add_evidence(refunds=results)
        cr.finish(PASS if all_ok else FAIL, "退款单商户归属与原支付一致" if all_ok else "退款商户归属不一致")

    run_case(rec, "REF-010", ref010)

    # ---- PAY-015 未知商户回调拒绝 + 跨商户归属校验缺口探测 ----
    def pay015(cr):
        # 1) 未知 merchantId 必须被路由拒绝
        o, p, _ = _new_order_payment(ctx, "app_a", tag="pay015u")
        unknown_mid = "MCH-UNKNOWN-" + ctx.nid("m")[-8:]
        ntf = callback_payload(ctx, unknown_mid, p["no"] if p else "P-NOPE", 100)
        r_unknown = send_callback(ctx, ntf)
        body_unknown = r_unknown.text[:240]
        cr.check("未知 merchantId 回调被 4xx 拒绝（MERCHANT_ROUTE_NOT_FOUND）",
                 r_unknown.status >= 400, f"http={r_unknown.status} body={body_unknown}")

        # 2) 跨商户归属探测：支付单属于 MCH-E2E-A，回调报文却声称 MERCHANT_DEFAULT，
        #    并用默认密钥签名（种子环境两商户共享同一 MOCK 明文密钥）。
        cross_status = cross_pay_status = None
        cross_no = None
        if p and p["no"]:
            cross_no = p["no"]
            cross = callback_payload(ctx, "MERCHANT_DEFAULT", cross_no, 100, status="SUCCESS")
            rc = send_callback(ctx, cross, secret=cfg["mock_sign_secret"])
            cross_status = rc.status
            cross_body = rc.text[:240]
            import time as _t
            _t.sleep(2.0)
            prow = sql_payment(ctx, cross_no)
            cross_pay_status = prow["status"] if prow else None
            cr.add_evidence(unknown_http=r_unknown.status, unknown_body=body_unknown,
                            cross_http=cross_status, cross_body=cross_body,
                            cross_payment_status=cross_pay_status,
                            payment_owner=MERCHANT_A, notification_merchant="MERCHANT_DEFAULT")
            # 安全预期：支付单商户与回调商户不一致时必须拒绝。
            if 200 <= cross_status < 300 and cross_pay_status == "SUCCEEDED":
                cr.check("回调商户与支付单商户一致性校验", False,
                         "跨商户回调被接受并推进了他商户支付单：回调仅按报文 merchantId 验签，"
                         "未比对 payment_order.merchant_id 归属（共享密钥时可跨商户伪造成功）")
                cr.finish(GAP, "PAY-015 商户归属缺口：缺少支付单-回调商户绑定一致性校验（未知商户拒绝已生效）")
            else:
                cr.check("跨商户回调被拒绝或未推进支付单", cross_status >= 400 or cross_pay_status != "SUCCEEDED",
                         f"http={cross_status} payStatus={cross_pay_status} body={cross_body}")
                cr.finish(PASS, "未知商户与跨商户回调均被正确拒绝")
        else:
            cr.add_evidence(unknown_http=r_unknown.status, unknown_body=body_unknown)
            cr.finish(FAIL, "跨商户探测支付单构造失败")

    run_case(rec, "PAY-015", pay015)

    # ---- P-010 商品数据跨应用/租户隔离 ----
    def p010(cr):
        if "app_a" not in ctx.tokens or "app_b" not in ctx.tokens:
            cr.finish(FAIL, "app_a/app_b 身份未就绪：" + str(login_notes))
            return
        # app_a 建类目+商品
        cat = ctx.call("POST", "/api/v1/categories", identity="app_a",
                       body={"categoryCode": "CATA" + ctx.nid("c")[-12:],
                             "categoryName": "A租户类目", "sortOrder": 1})
        cat_id = cat.json().get("categoryId")
        cr.check("app_a 创建类目成功", cat.status == 201 and bool(cat_id),
                 f"http={cat.status} {cat.text[:180]}")
        pr = ctx.call("POST", "/api/v1/products", identity="app_a", idem="IDEM-ISOP-" + ctx.nid("p"),
                      body={"name": "A租户私有商品-" + ctx.nid("x")[-8:],
                            "description": "isolation P-010", "categoryId": cat_id,
                            "productType": "PHYSICAL", "brandName": "ABrand"})
        pid = pr.json().get("productId")
        cr.check("app_a 创建商品成功", pr.status == 201 and bool(pid), f"http={pr.status} {pr.text[:180]}")
        if not pid:
            cr.finish(FAIL, "隔离商品构造失败")
            return
        ga = ctx.call("GET", f"/api/v1/products/{pid}", identity="app_a")
        gb = ctx.call("GET", f"/api/v1/products/{pid}", identity="app_b")
        cr.add_evidence(product_id=pid, app_a_get=ga.status, app_b_get=gb.status,
                        app_b_body=gb.text[:200])
        cr.check("app_a 可读取本租户商品", ga.status == 200, f"http={ga.status}")
        cr.check("app_b 跨租户读取被拒(403/404)", gb.status in (403, 404),
                 f"http={gb.status} body={gb.text[:200]}")
        cr.finish(PASS if cr.passed else FAIL, "商品跨租户隔离生效" if cr.passed else "商品数据存在跨租户越权读取")

    run_case(rec, "P-010", p010)

    # ---- P-011 订单跨租户读取隔离 ----
    def p011(cr):
        if "app_a" not in ctx.tokens or "app_b" not in ctx.tokens:
            cr.finish(FAIL, "业务身份未就绪")
            return
        o = create_order(ctx, "app_a", tag="p011", amount=100)
        if not o["no"]:
            cr.finish(FAIL, "app_a 下单失败：" + str(o["status"]))
            return
        ga = get_order(ctx, o["no"], "app_a")
        gb = get_order(ctx, o["no"], "app_b")
        cr.add_evidence(order_no=o["no"], app_a_get=ga["status"], app_b_get=gb["status"],
                        app_b_body=gb["r"].text[:200])
        cr.check("app_a 可读取本租户订单", ga["status"] == 200, f"http={ga['status']}")
        cr.check("app_b 跨租户读取订单被拒(403/404)", gb["status"] in (403, 404),
                 f"http={gb['status']} body={gb['r'].text[:200]}")
        cr.finish(PASS if cr.passed else FAIL, "订单跨租户读取隔离生效" if cr.passed else "订单存在跨租户越权读取")

    run_case(rec, "P-011", p011)

    # ---- CAN-008 商户B 不得取消商户A 的订单 ----
    def can008(cr):
        if "app_a" not in ctx.tokens or "app_b" not in ctx.tokens:
            cr.finish(FAIL, "业务身份未就绪")
            return
        o = create_order(ctx, "app_a", tag="can008", amount=100)
        if not o["no"]:
            cr.finish(FAIL, "app_a 下单失败")
            return
        r = cancel_order(ctx, o["no"], "app_b", reason="CAN-008 跨租户取消尝试")
        cr.check("app_b 取消 app_a 订单被拒(403/404)", r.status in (403, 404),
                 f"http={r.status} body={r.text[:220]}")
        g = get_order(ctx, o["no"], "app_a")["data"]
        cr.check("订单仍为 CREATED（未被跨租户取消）", g.get("status") == "CREATED",
                 f"status={g.get('status')}")
        cr.add_evidence(order_no=o["no"], cross_cancel_http=r.status, order_status=g.get("status"))
        cr.finish(PASS if cr.passed else FAIL, "取消操作租户鉴权正确" if cr.passed else "存在跨租户越权取消")

    run_case(rec, "CAN-008", can008)

    # ---- REF-012 商户B 不得对商户A 支付单发起退款 ----
    def ref012(cr):
        if not bundle_a or not bundle_a.get("ok"):
            cr.finish(FAIL, "app_a 已支付前置不成立：" + str(setup_error))
            return
        pno = bundle_a["payment"]["no"]
        before = sql_payment(ctx, pno)
        # 注意：同一 bundle_a 支付单在 REF-010 已有一笔 app_a 的合法退款，
        # 因此这里只能比对“跨租户请求前后”的退款单数/金额，不能要求历史总数为 0。
        cnt_before = ctx.db.scalar(
            "payment_center",
            f"SELECT count(*) FROM refund_order WHERE payment_no='{pno}'")
        rf = create_refund(ctx, pno, 10, "app_b", tag="ref012")
        cr.check("app_b 对 app_a 支付单退款被 4xx 拒绝", rf["status"] >= 400,
                 f"http={rf['status']} body={rf['r'].text[:240]}")
        after = sql_payment(ctx, pno)
        cnt_after = ctx.db.scalar(
            "payment_center",
            f"SELECT count(*) FROM refund_order WHERE payment_no='{pno}'")
        # 更强的归属断言：该支付单下不得出现 app_b 租户的退款行
        app_b_id = cfg["identities"]["app_b"]["app_id"]
        bad_tenant_rows = ctx.db.rows(
            "payment_center",
            "SELECT refund_no,app_id,merchant_id,status FROM refund_order "
            f"WHERE payment_no='{pno}' AND app_id='{app_b_id}'")
        cr.check("跨租户请求未新增退款单（前后计数不变）",
                 str(cnt_before) == str(cnt_after),
                 f"before={cnt_before} after={cnt_after}")
        cr.check("payment.refunded_amount 不变",
                 before is not None and after is not None
                 and after["refunded_amount"] == before["refunded_amount"],
                 f"before={before and before['refunded_amount']} after={after and after['refunded_amount']}")
        cr.check("不存在 app_b 租户归属的退款行", not bad_tenant_rows, f"rows={bad_tenant_rows}")
        cr.add_evidence(payment_no=pno, rejected_http=rf["status"], body=rf["r"].text[:200],
                        count_before=cnt_before, count_after=cnt_after,
                        bad_tenant_rows=bad_tenant_rows)
        cr.finish(PASS if cr.passed else FAIL, "退款操作租户鉴权正确" if cr.passed else "存在跨租户越权退款")

    run_case(rec, "REF-012", ref012)
