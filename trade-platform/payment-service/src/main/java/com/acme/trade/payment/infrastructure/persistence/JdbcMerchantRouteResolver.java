package com.acme.trade.payment.infrastructure.persistence;

import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.infrastructure.security.AesGcmCredentialCipher;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商户渠道路由解析：按应用/租户/渠道选择优先级最高的可用绑定（支持 * 通配兜底）。
 */
@Repository
public class JdbcMerchantRouteResolver implements MerchantRouteResolver {

    private static final String SELECT_BY_SCOPE = """
            SELECT b.merchant_id, b.channel_code, b.credential_ciphertext
              FROM merchant_channel_binding b
              JOIN payment_merchant m ON m.merchant_id = b.merchant_id
              JOIN payment_channel c ON c.channel_code = b.channel_code
             WHERE (b.app_id = ? OR b.app_id = '*')
               AND (b.tenant_id = ? OR b.tenant_id = '*')
               AND b.channel_code = ?
               AND b.enabled = TRUE
               AND m.status = 'ACTIVE'
               AND c.enabled = TRUE
             ORDER BY CASE WHEN b.app_id = '*' THEN 1 ELSE 0 END,
                      CASE WHEN b.tenant_id = '*' THEN 1 ELSE 0 END,
                      b.priority
             LIMIT 1
            """;

    private static final String SELECT_BY_MERCHANT = """
            SELECT b.merchant_id, b.channel_code, b.credential_ciphertext
              FROM merchant_channel_binding b
             WHERE b.merchant_id = ? AND b.channel_code = ? AND b.enabled = TRUE
             ORDER BY b.priority
             LIMIT 1
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AesGcmCredentialCipher cipher;

    public JdbcMerchantRouteResolver(JdbcTemplate jdbcTemplate, AesGcmCredentialCipher cipher) {
        this.jdbcTemplate = jdbcTemplate;
        this.cipher = cipher;
    }

    @Override
    public MerchantRoute resolve(String appId, String tenantId, String channelCode) {
        return query(SELECT_BY_SCOPE, appId, tenantId, channelCode)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.MERCHANT_ROUTE_NOT_FOUND,
                        "未找到可用的商户渠道配置: app=%s tenant=%s channel=%s"
                                .formatted(appId, tenantId, channelCode)));
    }

    @Override
    public MerchantRoute resolveByMerchant(String merchantId, String channelCode) {
        return query(SELECT_BY_MERCHANT, merchantId, channelCode)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.MERCHANT_ROUTE_NOT_FOUND,
                        "未找到商户渠道凭证: merchant=%s channel=%s".formatted(merchantId, channelCode)));
    }

    private java.util.Optional<MerchantRoute> query(String sql, Object... args) {
        List<MerchantRoute> routes = jdbcTemplate.query(sql,
                (rs, rowNum) -> new MerchantRoute(
                        rs.getString("merchant_id"),
                        rs.getString("channel_code"),
                        parseCredentials(cipher.decrypt(rs.getString("credential_ciphertext")))),
                args);
        return routes.stream().findFirst();
    }

    /**
     * 凭证格式：key1=value1;key2=value2
     */
    private Map<String, String> parseCredentials(String plaintext) {
        Map<String, String> credentials = new LinkedHashMap<>();
        if (plaintext == null || plaintext.isBlank()) {
            return credentials;
        }
        for (String pair : plaintext.split(";")) {
            int index = pair.indexOf('=');
            if (index > 0) {
                credentials.put(pair.substring(0, index).trim(), pair.substring(index + 1).trim());
            }
        }
        return credentials;
    }
}
