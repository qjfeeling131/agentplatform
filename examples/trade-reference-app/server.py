#!/usr/bin/env python3
"""参考业务应用 B：云订 SaaS 订阅商城（EAP 双业务应用接入验收）。

定位：与 wemini（外卖站点管理系统）相互独立的第二个真实业务应用，
场景为 SaaS 订阅下单。服务端仅使用 Python 标准库，持有 svc_refmall
服务账号 JWT，经 EAP 平台网关调用公共订单/支付服务：

    浏览器 H5 → 本应用 :8090 → EAP 网关 :3000 → order/payment 服务

安全约定：服务账号密码不写入源码，只从环境变量 EAP_REF_PASSWORD
（或 EAP_PASSWORD）读取。
"""

from __future__ import annotations

import json
import os
import sys
import time
import uuid
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Lock

GATEWAY = os.getenv("EAP_GATEWAY", "http://localhost:3000").rstrip("/")
APP_ID = os.getenv("REF_APP_ID", "5d1e9843-a7a5-56da-84a3-5bd8d2f01e92")
TENANT_ID = os.getenv("REF_TENANT_ID", "5694e201-d98a-4ded-9814-0d40de05d117")
USERNAME = os.getenv("REF_USERNAME", "svc_refmall")
PASSWORD = os.getenv("EAP_REF_PASSWORD") or os.getenv("EAP_PASSWORD") or ""
PORT = int(os.getenv("REF_APP_PORT", "8090"))

# 订阅方案，金额单位为整数分（与 EAP 交易金额口径一致）
PLANS = {
    "basic": {"code": "basic", "name": "基础版", "price_fen": 990, "period": "月",
              "blurb": "单门店上架、基础订单与账单能力"},
    "pro": {"code": "pro", "name": "专业版", "price_fen": 2990, "period": "月",
            "blurb": "多门店协同、渠道对接与对账导出"},
    "ultimate": {"code": "ultimate", "name": "旗舰版", "price_fen": 9900, "period": "年",
                 "blurb": "全量能力、专属配额与年度服务"},
}


def _expire_at() -> str:
    return (
        (datetime.now(timezone.utc) + timedelta(minutes=30))
        .isoformat()
        .replace("+00:00", "Z")
    )


class EapClient:
    """服务账号登录 + 网关调用（JWT 缓存，401 自动重登一次）。"""

    def __init__(self) -> None:
        self._token: str | None = None
        self._lock = Lock()

    def _raw_request(
        self, method: str, url: str, body: dict | None,
        headers: dict[str, str], timeout: float = 30.0,
    ) -> tuple[int, object]:
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(url, data=data, method=method)
        req.add_header("Accept", "application/json")
        if body is not None:
            req.add_header("Content-Type", "application/json")
        for k, v in headers.items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                text = resp.read().decode("utf-8")
                return resp.status, (json.loads(text) if text else {})
        except urllib.error.HTTPError as exc:
            text = exc.read().decode("utf-8", errors="replace")
            try:
                return exc.code, json.loads(text)
            except json.JSONDecodeError:
                return exc.code, {"raw": text[:500]}

    def login(self, force: bool = False) -> str:
        with self._lock:
            if self._token and not force:
                return self._token
            if not PASSWORD:
                raise RuntimeError(
                    "参考应用缺少服务账号密码：请设置环境变量 EAP_REF_PASSWORD 或 EAP_PASSWORD"
                )
            status, payload = self._raw_request(
                "POST", f"{GATEWAY}/api/v1/auth/login",
                {"username": USERNAME, "password": PASSWORD,
                 "app_id": APP_ID, "tenant_id": TENANT_ID}, {},
            )
            token = ((payload or {}).get("data") or {}).get("access_token") \
                if isinstance(payload, dict) else None
            if status != 200 or not token:
                raise RuntimeError(f"服务账号登录失败 HTTP {status}: {payload}")
            self._token = token
            return token

    def call(
        self, method: str, path: str, body: dict | None = None,
        idempotency_key: str | None = None, _retry: bool = True,
    ) -> dict:
        headers = {"Authorization": f"Bearer {self.login()}"}
        if idempotency_key:
            headers["Idempotency-Key"] = idempotency_key
        status, payload = self._raw_request(
            method, f"{GATEWAY}{path}", body, headers,
        )
        if status == 401 and _retry:
            self.login(force=True)
            return self.call(method, path, body, idempotency_key, _retry=False)
        if status >= 400:
            code = payload.get("code") if isinstance(payload, dict) else None
            message = payload.get("message") if isinstance(payload, dict) else None
            raise RuntimeError(f"EAP 网关调用失败 {method} {path} HTTP {status} "
                               f"code={code} message={message}")
        if not isinstance(payload, dict):
            return {"data": payload}
        # 登录等 Python 服务包络；Java 交易视图为裸对象
        if payload.get("code") == "SUCCESS" and "data" in payload \
                and "orderNo" not in payload and "paymentNo" not in payload:
            data = payload.get("data")
            return data if isinstance(data, dict) else {"data": data}
        return payload

    def subscribe(self, plan_code: str) -> dict:
        plan = PLANS[plan_code]
        started = time.monotonic()
        biz_order_no = f"REFMALL-{int(time.time())}-{uuid.uuid4().hex[:8]}"
        amount_fen = plan["price_fen"]

        order = self.call("POST", "/api/v1/orders", {
            "bizType": "AGENT_SERVICE",
            "bizOrderNo": biz_order_no,
            "externalUserId": "u-refmall-h5-001",
            "currency": "CNY",
            "amount": {"totalAmount": amount_fen, "discountAmount": 0,
                       "payableAmount": amount_fen},
            "items": [{"bizItemId": f"{biz_order_no}-plan-{plan['code']}",
                       "name": f"云订SaaS-{plan['name']}({plan['period']})",
                       "quantity": 1, "unitAmount": amount_fen,
                       "totalAmount": amount_fen}],
            "expireAt": _expire_at(),
        }, idempotency_key=f"IDEM-REFMALL-ORDER-{biz_order_no}")
        eap_order_no = order.get("orderNo")
        if not eap_order_no:
            raise RuntimeError(f"EAP 建单未返回 orderNo: {order}")

        payment = self.call("POST", "/api/v1/payments", {
            "orderNo": eap_order_no, "channelCode": "MOCK",
            "paymentMethod": "BALANCE", "terminal": "H5",
            "clientIp": "127.0.0.1",
        }, idempotency_key=f"IDEM-REFMALL-PAY-{biz_order_no}")
        payment_no = payment.get("paymentNo")
        if not payment_no:
            raise RuntimeError(f"EAP 创建支付未返回 paymentNo: {payment}")

        pay_result = self.call("POST", f"/api/v1/payments/{payment_no}/pay", {
            "paymentMethod": "BALANCE", "terminal": "H5", "clientIp": "127.0.0.1",
        })

        order_status = None
        for _ in range(20):
            view = self.call("GET", f"/api/v1/orders/{eap_order_no}")
            order_status = view.get("status")
            if order_status in ("PAID", "PARTIALLY_REFUNDED", "CLOSED", "CANCELLED"):
                break
            time.sleep(1)

        return {
            "ok": True,
            "plan": {"code": plan["code"], "name": plan["name"],
                     "period": plan["period"], "amount_fen": amount_fen},
            "biz_order_no": biz_order_no,
            "eap_order_no": eap_order_no,
            "payment_no": payment_no,
            "pay_status": pay_result.get("paymentStatus"),
            "order_status": order_status,
            "elapsed_ms": int((time.monotonic() - started) * 1000),
        }


EAP = EapClient()


PAGE_HTML = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>云订 CloudSub · 参考业务应用</title>
<style>
:root{--ink:#16203a;--muted:#6b7591;--line:#e6e9f2;--bg:#f5f7fb;--accent:#3358ff;--accent-dark:#2442d6;--ok:#0f9d6e;--warn:#b7791f;--mono:ui-monospace,SFMono-Regular,Consolas,Menlo,monospace}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif;-webkit-font-smoothing:antialiased}
.topbar{background:#0e1730;color:#fff;padding:14px 28px;display:flex;align-items:center;gap:14px;flex-wrap:wrap}
.brand{font-size:17px;font-weight:700;letter-spacing:.5px}
.brand span{color:#8fa4ff;font-weight:600}
.chip{font:11px/1.5 var(--mono);background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.14);padding:3px 9px;border-radius:999px;color:#cdd7ff}
.chip b{color:#fff;font-weight:600}
.wrap{max-width:1060px;margin:0 auto;padding:34px 22px 60px}
.hero{margin-bottom:26px;animation:rise .5s ease both}
.hero h1{font-size:28px;margin:0 0 8px;letter-spacing:.5px}
.hero p{margin:0;color:var(--muted);font-size:14px}
.grid{display:grid;grid-template-columns:1.05fr .95fr;gap:22px;align-items:start}
@media(max-width:820px){.grid{grid-template-columns:1fr}}
.panel{background:#fff;border:1px solid var(--line);border-radius:16px;padding:22px;animation:rise .55s ease both}
.panel h2{font-size:15px;margin:0 0 16px;display:flex;align-items:center;gap:8px}
.panel h2::before{content:"";width:4px;height:15px;border-radius:2px;background:var(--accent)}
.plan{display:flex;align-items:center;gap:14px;padding:15px 16px;border:1.5px solid var(--line);border-radius:13px;margin-bottom:11px;cursor:pointer;transition:border-color .18s,background .18s,transform .18s}
.plan:hover{border-color:#b9c6ff;transform:translateY(-1px)}
.plan.sel{border-color:var(--accent);background:#f6f8ff}
.dot{width:17px;height:17px;border-radius:50%;border:2px solid #c2c9dc;flex:none;position:relative;transition:border-color .18s}
.plan.sel .dot{border-color:var(--accent)}
.plan.sel .dot::after{content:"";position:absolute;inset:3px;border-radius:50%;background:var(--accent)}
.plan .meta{flex:1;min-width:0}
.plan .name{font-size:14.5px;font-weight:650}
.plan .blurb{font-size:12px;color:var(--muted);margin-top:3px}
.price{font-size:20px;font-weight:750;font-variant-numeric:tabular-nums}
.price small{font-size:11px;font-weight:500;color:var(--muted);margin-left:2px}
.summary{border-top:1px dashed var(--line);margin-top:16px;padding-top:16px;font-size:13px}
.sumrow{display:flex;justify-content:space-between;margin-bottom:9px;color:var(--muted)}
.sumrow b{color:var(--ink);font-weight:650}
.paybtn{width:100%;margin-top:14px;border:0;border-radius:12px;padding:14px;font-size:15px;font-weight:700;color:#fff;background:var(--accent);cursor:pointer;transition:background .18s,transform .1s}
.paybtn:hover{background:var(--accent-dark)}
.paybtn:active{transform:scale(.99)}
.paybtn:disabled{background:#9aa8e8;cursor:wait}
.ghost{width:100%;margin-top:10px;border:1px solid var(--line);background:#fff;border-radius:11px;padding:11px;font-size:13px;font-weight:600;color:var(--ink);cursor:pointer}
.ghost:hover{border-color:#b9c6ff;color:var(--accent)}
.result{margin-top:18px;border-radius:13px;background:#0e1730;color:#d8e1ff;padding:15px 16px;font:11.5px/1.85 var(--mono);white-space:pre-wrap;word-break:break-all;display:none;animation:rise .35s ease both}
.result.show{display:block}
.result .ok{color:#54e0b0;font-weight:700}
.result .k{color:#8fa4ff}
.steps{margin:14px 0 0;padding:0;list-style:none;font-size:12.5px}
.steps li{padding:7px 0 7px 26px;position:relative;color:var(--muted);border-left:2px solid var(--line);margin-left:8px;padding-left:18px}
.steps li::before{content:"";position:absolute;left:-6px;top:11px;width:10px;height:10px;border-radius:50%;background:#c2c9dc}
.steps li.run{color:var(--accent);font-weight:650}
.steps li.run::before{background:var(--accent);box-shadow:0 0 0 4px rgba(51,88,255,.15)}
.steps li.done{color:var(--ok)}
.steps li.done::before{background:var(--ok)}
.foot{margin-top:26px;text-align:center;font-size:11.5px;color:#9aa2b8}
@keyframes rise{from{opacity:0;transform:translateY(10px)}to{opacity:1;transform:none}}
@media(prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
</style>
</head>
<body>
<header class="topbar">
  <div class="brand">云订 <span>CloudSub</span></div>
  <div class="chip">参考业务应用 B · <b>reference-mall</b></div>
  <div class="chip">app_id <b>__APP_SHORT__</b></div>
  <div class="chip">tenant <b>__TENANT_CODE__</b></div>
  <div class="chip">网关 <b>__GATEWAY__</b></div>
</header>
<main class="wrap">
  <section class="hero">
    <h1>SaaS 订阅续费</h1>
    <p>选择套餐并通过 EAP 交易平台完成支付。本应用为独立业务系统，服务端持服务账号 JWT 代调网关。</p>
  </section>
  <div class="grid">
    <section class="panel">
      <h2>选择订阅方案</h2>
      <div id="plans"></div>
    </section>
    <section class="panel">
      <h2>订单与支付</h2>
      <div class="summary">
        <div class="sumrow"><span>方案</span><b id="s-name">—</b></div>
        <div class="sumrow"><span>计费周期</span><b id="s-period">—</b></div>
        <div class="sumrow"><span>应付金额</span><b id="s-price">—</b></div>
        <div class="sumrow"><span>支付渠道</span><b>EAP · MOCK / BALANCE / H5</b></div>
      </div>
      <button class="paybtn" id="pay-btn" type="button">立即订阅并支付</button>
      <button class="ghost" id="refresh-btn" type="button" disabled>刷新 EAP 订单状态</button>
      <ul class="steps" id="steps">
        <li data-k="order">创建 EAP 交易订单</li>
        <li data-k="payment">创建支付单并发起 MOCK 支付</li>
        <li data-k="poll">轮询订单至 PAID</li>
      </ul>
      <div class="result" id="result"></div>
    </section>
  </div>
  <p class="foot">EAP 双业务应用接入验收 · 应用 B（SaaS 订阅）· 与 wemini 外卖账单场景相互独立 · 金额单位：分</p>
</main>
<script>
var PLANS = __PLANS_JSON__;
var selected = "pro";
var lastOrderNo = null;
function fenYuan(f){ return (f/100).toFixed(2); }
function renderPlans(){
  var box = document.getElementById("plans");
  box.innerHTML = "";
  Object.keys(PLANS).forEach(function(code){
    var p = PLANS[code];
    var row = document.createElement("div");
    row.className = "plan" + (code === selected ? " sel" : "");
    row.innerHTML = '<div class="dot"></div><div class="meta"><div class="name">' + p.name +
      '</div><div class="blurb">' + p.blurb + '</div></div><div class="price">¥' + fenYuan(p.price_fen) +
      '<small>/' + p.period + '</small></div>';
    row.addEventListener("click", function(){ selected = code; renderPlans(); renderSummary(); });
    box.appendChild(row);
  });
}
function renderSummary(){
  var p = PLANS[selected];
  document.getElementById("s-name").textContent = p.name;
  document.getElementById("s-period").textContent = p.period;
  document.getElementById("s-price").textContent = "¥" + fenYuan(p.price_fen) + " （" + p.price_fen + " 分）";
}
function setStep(k, state){
  var li = document.querySelector('#steps li[data-k="' + k + '"]');
  if(li){ li.className = state || ""; }
}
function renderResult(r){
  var el = document.getElementById("result");
  el.classList.add("show");
  if(r.error){
    el.innerHTML = '<span class="k">结果：</span><span class="ok" style="color:#ff8b8b">ERROR</span>\\n' + escapeHtml(r.error);
    return;
  }
  el.innerHTML =
    '<span class="k">结果：</span><span class="ok">支付闭环完成</span>\\n' +
    '<span class="k">本应用业务单号：</span>' + r.biz_order_no + '\\n' +
    '<span class="k">EAP 订单号：</span>' + r.eap_order_no + '\\n' +
    '<span class="k">EAP 支付号：</span>' + r.payment_no + '\\n' +
    '<span class="k">支付状态：</span>' + r.pay_status + ' / 订单状态：' + r.order_status + '\\n' +
    '<span class="k">金额：</span>' + r.plan.amount_fen + ' 分（' + r.plan.name + '） · 耗时 ' + r.elapsed_ms + ' ms';
}
function escapeHtml(s){ return String(s).replace(/[&<>"]/g, function(c){ return {"&":"&amp;","<":"&lt;",">":"&gt;","\\"":"&quot;"}[c]; }); }
async function refreshOrder(){
  if(!lastOrderNo){ return; }
  var btn = document.getElementById("refresh-btn");
  btn.disabled = true; btn.textContent = "查询中…";
  try{
    var resp = await fetch("/api/orders/" + encodeURIComponent(lastOrderNo));
    var data = await resp.json();
    var el = document.getElementById("result");
    el.classList.add("show");
    el.innerHTML += '\\n\\n<span class="k">刷新查询：</span>status=' + data.status +
      ' total=' + ((data.amount||{}).totalAmount) + ' paid=' + ((data.amount||{}).paidAmount) +
      ' refunded=' + ((data.amount||{}).refundedAmount);
  }catch(e){ /* 保留首次结果 */ }
  finally{ btn.disabled = false; btn.textContent = "刷新 EAP 订单状态"; }
}
document.getElementById("pay-btn").addEventListener("click", async function(){
  var btn = this; btn.disabled = true; btn.textContent = "正在提交…";
  document.getElementById("result").classList.remove("show");
  ["order","payment","poll"].forEach(function(k){ setStep(k,""); });
  setStep("order","run");
  try{
    var resp = await fetch("/api/subscribe", {method:"POST", headers:{"Content-Type":"application/json"},
      body: JSON.stringify({plan_code: selected})});
    setStep("order","done"); setStep("payment","run");
    var data = await resp.json();
    if(!resp.ok || data.ok === false){ throw new Error(data.error || ("HTTP " + resp.status)); }
    setStep("payment","done"); setStep("poll","run");
    if(data.order_status === "PAID"){ setStep("poll","done"); } else { setStep("poll","run"); }
    lastOrderNo = data.eap_order_no;
    document.getElementById("refresh-btn").disabled = false;
    renderResult(data);
    if(data.order_status !== "PAID"){ setTimeout(refreshOrder, 2000); }
  }catch(e){
    ["order","payment","poll"].forEach(function(k){ var li=document.querySelector('#steps li[data-k="'+k+'"]'); if(li && li.className==="run"){ li.className=""; } });
    renderResult({error: e.message});
  }finally{ btn.disabled = false; btn.textContent = "立即订阅并支付"; }
});
document.getElementById("refresh-btn").addEventListener("click", refreshOrder);
renderPlans(); renderSummary();
</script>
</body>
</html>
"""


def _render_page() -> str:
    plans_json = json.dumps(PLANS, ensure_ascii=False)
    return (
        PAGE_HTML
        .replace("__PLANS_JSON__", plans_json)
        .replace("__APP_SHORT__", APP_ID.split("-")[0])
        .replace("__TENANT_CODE__", "ref-mall / " + TENANT_ID.split("-")[0])
        .replace("__GATEWAY__", GATEWAY)
    )


class Handler(BaseHTTPRequestHandler):
    server_version = "RefMall/1.0"

    def _send_json(self, status: int, payload: dict) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path in ("/", "/index.html"):
            body = _render_page().encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if path == "/health":
            self._send_json(200, {"ok": True, "app": "reference-mall",
                                  "gateway": GATEWAY, "username": USERNAME,
                                  "password_configured": bool(PASSWORD)})
            return
        if path.startswith("/api/orders/"):
            order_no = path.rsplit("/", 1)[-1]
            try:
                self._send_json(200, EAP.call("GET", f"/api/v1/orders/{order_no}"))
            except RuntimeError as exc:
                self._send_json(502, {"ok": False, "error": str(exc)})
            return
        self._send_json(404, {"ok": False, "error": "not found"})

    def do_POST(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path != "/api/subscribe":
            self._send_json(404, {"ok": False, "error": "not found"})
            return
        if not PASSWORD:
            self._send_json(503, {"ok": False,
                                  "error": "服务账号密码未配置（设置 EAP_REF_PASSWORD 环境变量后重启）"})
            return
        try:
            length = int(self.headers.get("Content-Length") or 0)
            raw = self.rfile.read(length) if length else b"{}"
            req = json.loads(raw.decode("utf-8") or "{}")
        except (ValueError, json.JSONDecodeError):
            self._send_json(400, {"ok": False, "error": "请求体不是合法 JSON"})
            return
        plan_code = req.get("plan_code") or "pro"
        if plan_code not in PLANS:
            self._send_json(400, {"ok": False, "error": f"未知套餐: {plan_code}"})
            return
        try:
            self._send_json(200, EAP.subscribe(plan_code))
        except (RuntimeError, urllib.error.URLError) as exc:
            self._send_json(502, {"ok": False, "error": str(exc)})

    def log_message(self, fmt: str, *args) -> None:  # 精简访问日志
        sys.stderr.write("[ref-mall] %s - %s\n" % (self.address_string(), fmt % args))


def main() -> int:
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print(f"reference-mall listening on http://127.0.0.1:{PORT} "
          f"(gateway={GATEWAY}, app={APP_ID[:8]}, password_configured={bool(PASSWORD)})")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
