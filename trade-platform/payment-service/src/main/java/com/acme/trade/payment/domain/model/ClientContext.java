package com.acme.trade.payment.domain.model;

/**
 * 支付客户端上下文（终端类型、授权 openid 等），由业务系统透传，仅用于发起渠道支付。
 *
 * <p>不参与可信金额计算，也不会被回传给业务系统。</p>
 */
public record ClientContext(String terminal, String openid, String ipAddress) {

    public ClientContext {
        terminal = normalize(terminal);
        openid = normalize(openid);
        ipAddress = normalize(ipAddress);
    }

    public static ClientContext empty() {
        return new ClientContext(null, null, null);
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
