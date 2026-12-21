package com.acme.trade.payment.infrastructure.config;

import com.acme.trade.payment.infrastructure.channel.AlipayChannelAdapter;
import com.acme.trade.payment.infrastructure.channel.MockChannelAdapter;
import com.acme.trade.payment.infrastructure.channel.WechatPayChannelAdapter;
import com.acme.trade.payment.infrastructure.security.AesGcmCredentialCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 渠道与商户配置初始化。
 *
 * <p>首次启动时写入内置渠道、默认商户主体与通配绑定（app_id/tenant_id 为 *），
 * 保证本地联调可用；生产环境必须替换为真实商户主体与精确绑定，并通过 KMS 管理密钥。</p>
 */
@Component
public class PaymentChannelBootstrapper implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PaymentChannelBootstrapper.class);

    private static final String INSERT_CHANNEL = """
            INSERT INTO payment_channel (channel_code, channel_name, enabled, created_at)
            VALUES (?, ?, ?, ?)
            """;

    private static final String INSERT_MERCHANT = """
            INSERT INTO payment_merchant (merchant_id, merchant_name, app_id, tenant_id, status, created_at)
            VALUES (?, ?, '*', '*', 'ACTIVE', ?)
            """;

    private static final String INSERT_BINDING = """
            INSERT INTO merchant_channel_binding (app_id, tenant_id, merchant_id, channel_code, priority,
                enabled, credential_ciphertext, created_at)
            VALUES (?, ?, ?, ?, ?, TRUE, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AesGcmCredentialCipher cipher;
    private final boolean enabled;
    private final String defaultMerchantId;

    public PaymentChannelBootstrapper(JdbcTemplate jdbcTemplate,
                                      AesGcmCredentialCipher cipher,
                                      @Value("${trade.payment.bootstrap.enabled:true}") boolean enabled,
                                      @Value("${trade.payment.bootstrap.merchant-id:MERCHANT_DEFAULT}") String defaultMerchantId) {
        this.jdbcTemplate = jdbcTemplate;
        this.cipher = cipher;
        this.enabled = enabled;
        this.defaultMerchantId = defaultMerchantId;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            log.info("渠道配置初始化已关闭（trade.payment.bootstrap.enabled=false）");
            return;
        }
        Instant now = Instant.now();
        insertQuietly(INSERT_CHANNEL, MockChannelAdapter.CHANNEL_CODE, "Mock 渠道", true, Timestamp.from(now));
        // 微信支付仅有桩实现，未具备真实签名/验签能力，默认禁用且不生成商户绑定。
        insertQuietly(INSERT_CHANNEL, WechatPayChannelAdapter.CHANNEL_CODE, "微信支付", false, Timestamp.from(now));
        insertQuietly(INSERT_CHANNEL, AlipayChannelAdapter.CHANNEL_CODE, "支付宝", true, Timestamp.from(now));

        insertQuietly(INSERT_MERCHANT, defaultMerchantId, "默认商户主体", Timestamp.from(now));

        List<String> channels = List.of(
                MockChannelAdapter.CHANNEL_CODE,
                AlipayChannelAdapter.CHANNEL_CODE);
        for (String channel : channels) {
            String credentials = "sign_secret=dev-" + channel.toLowerCase().replace('_', '-') + "-sign-secret";
            insertQuietly(INSERT_BINDING, "*", "*", defaultMerchantId, channel, 100,
                    cipher.encrypt(credentials), Timestamp.from(now));
        }
        log.info("渠道配置初始化完成，默认商户主体={} 渠道数={}", defaultMerchantId, channels.size());
    }

    private void insertQuietly(String sql, Object... args) {
        try {
            jdbcTemplate.update(sql, args);
        } catch (DuplicateKeyException e) {
            log.debug("配置已存在，跳过初始化: {}", args.length > 0 ? args[0] : sql);
        }
    }
}
