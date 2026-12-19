package com.acme.trade.shared.error;

/**
 * 统一错误码。
 *
 * <p>业务异常与系统异常分离：{@link ErrorCategory#BUSINESS} 表示可预期、可引导用户处理的错误，
 * {@link ErrorCategory#SYSTEM} 表示依赖故障、需要告警与补偿的错误。</p>
 */
public enum TradeErrorCode {

    // ===== 通用 =====
    VALIDATION_ERROR("T400001", "请求参数不合法", 400, ErrorCategory.BUSINESS),
    APP_CONTEXT_MISSING("T401001", "缺少应用身份信息", 401, ErrorCategory.BUSINESS),
    SIGNATURE_INVALID("T401002", "签名校验失败", 401, ErrorCategory.BUSINESS),
    FORBIDDEN("T403001", "无权访问该资源", 403, ErrorCategory.BUSINESS),
    NOT_FOUND("T404001", "资源不存在", 404, ErrorCategory.BUSINESS),
    IDEMPOTENCY_KEY_REUSED("T409001", "幂等键已被不同请求占用", 409, ErrorCategory.BUSINESS),
    CONCURRENT_MODIFICATION("T409002", "数据已被其他请求修改，请重试", 409, ErrorCategory.BUSINESS),
    SYSTEM_ERROR("T500001", "系统内部错误", 500, ErrorCategory.SYSTEM),
    DEPENDENCY_UNAVAILABLE("T502001", "外部依赖不可用", 502, ErrorCategory.SYSTEM),

    // ===== 订单中心 =====
    ORDER_NOT_FOUND("T404101", "订单不存在", 404, ErrorCategory.BUSINESS),
    ORDER_AMOUNT_INVALID("T400101", "订单金额不合法", 400, ErrorCategory.BUSINESS),
    ORDER_STATE_CONFLICT("T409101", "订单当前状态不允许该操作", 409, ErrorCategory.BUSINESS),
    ORDER_ALREADY_PAID("T409102", "订单已支付，不能取消", 409, ErrorCategory.BUSINESS),
    ORDER_EXPIRED("T409103", "订单已过期", 409, ErrorCategory.BUSINESS),
    ORDER_EXISTS("T409104", "订单已存在", 409, ErrorCategory.BUSINESS),
    ORDER_EVENT_INVALID("T400102", "订单事件不合法", 400, ErrorCategory.BUSINESS),

    // ===== 支付中心 =====
    PAYMENT_NOT_FOUND("T404201", "支付单不存在", 404, ErrorCategory.BUSINESS),
    PAYMENT_STATE_CONFLICT("T409201", "支付单当前状态不允许该操作", 409, ErrorCategory.BUSINESS),
    PAYMENT_AMOUNT_MISMATCH("T409202", "支付金额与订单应付金额不一致", 409, ErrorCategory.BUSINESS),
    PAYMENT_ORDER_NOT_PAYABLE("T409203", "订单当前不可支付", 409, ErrorCategory.BUSINESS),
    PAYMENT_ALREADY_SUCCEEDED("T409204", "支付单已支付成功", 409, ErrorCategory.BUSINESS),
    PAYMENT_CHANNEL_UNSUPPORTED("T400201", "不支持的支付渠道", 400, ErrorCategory.BUSINESS),
    PAYMENT_CHANNEL_FAILED("T502201", "支付渠道调用失败", 502, ErrorCategory.SYSTEM),
    MERCHANT_ROUTE_NOT_FOUND("T400202", "未找到可用的商户渠道配置", 400, ErrorCategory.BUSINESS),
    CHANNEL_NOTIFICATION_INVALID("T400203", "渠道回调报文不合法", 400, ErrorCategory.BUSINESS),

    // ===== 退款 =====
    REFUND_NOT_FOUND("T404301", "退款单不存在", 404, ErrorCategory.BUSINESS),
    REFUND_AMOUNT_EXCEEDED("T409301", "退款金额超过可退金额", 409, ErrorCategory.BUSINESS),
    REFUND_STATE_CONFLICT("T409302", "退款单当前状态不允许该操作", 409, ErrorCategory.BUSINESS),

    // ===== 商品中心 =====
    PRODUCT_NOT_FOUND("T404401", "商品不存在", 404, ErrorCategory.BUSINESS),
    CATEGORY_NOT_FOUND("T404402", "商品类目不存在", 404, ErrorCategory.BUSINESS),
    SKU_NOT_FOUND("T404403", "商品 SKU 不存在", 404, ErrorCategory.BUSINESS),
    PRICE_LIST_NOT_FOUND("T404404", "价格表不存在", 404, ErrorCategory.BUSINESS),
    PRICE_RULE_NOT_FOUND("T422401", "定价规则不存在", 422, ErrorCategory.BUSINESS),
    PRICE_QUOTE_NOT_FOUND("T404405", "报价单不存在", 404, ErrorCategory.BUSINESS),
    GRANT_NOT_FOUND("T404406", "渠道授权不存在", 404, ErrorCategory.BUSINESS),
    PRODUCT_STATE_INVALID("T409401", "商品当前状态不允许该操作", 409, ErrorCategory.BUSINESS),
    PRODUCT_NOT_AUTHORIZED("T403401", "商品未授权在该渠道销售", 403, ErrorCategory.BUSINESS),
    PRICE_RULE_CONFLICT("T409402", "定价规则与已发布规则冲突", 409, ErrorCategory.BUSINESS),
    PRICE_QUOTE_EXPIRED("T409403", "报价已过期，请重新试算", 409, ErrorCategory.BUSINESS),
    PRICE_RULE_INVALID("T400401", "定价规则不合法", 400, ErrorCategory.BUSINESS),
    PRICE_NOT_CONFIGURED("T422402", "商品未配置有效销售价格", 422, ErrorCategory.BUSINESS),
    CATEGORY_CYCLE_DETECTED("T400402", "类目父级关系存在环", 400, ErrorCategory.BUSINESS),
    SKU_CODE_DUPLICATED("T409404", "SKU 编码在租户内已存在", 409, ErrorCategory.BUSINESS),
    GRANT_REVOKED("T409405", "渠道授权已撤销", 409, ErrorCategory.BUSINESS),

    // ===== 应用登记 =====
    APP_NOT_FOUND("T404501", "应用不存在", 404, ErrorCategory.BUSINESS),
    APP_EXISTS("T409501", "应用已存在", 409, ErrorCategory.BUSINESS),
    APP_BINDING_NOT_FOUND("T404502", "应用与租户绑定不存在", 404, ErrorCategory.BUSINESS),
    APP_ACCESS_DENIED("T403501", "应用或租户绑定已失效", 403, ErrorCategory.BUSINESS);

    private final String code;
    private final String message;
    private final int httpStatus;
    private final ErrorCategory category;

    TradeErrorCode(String code, String message, int httpStatus, ErrorCategory category) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
        this.category = category;
    }

    public String code() {
        return code;
    }

    public String message() {
        return message;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public ErrorCategory category() {
        return category;
    }

    public enum ErrorCategory {
        BUSINESS,
        SYSTEM
    }
}
