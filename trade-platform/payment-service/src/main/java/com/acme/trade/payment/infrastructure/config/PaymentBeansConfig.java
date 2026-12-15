package com.acme.trade.payment.infrastructure.config;

import com.acme.trade.payment.infrastructure.security.AesGcmCredentialCipher;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.id.TimeBasedIdGenerator;
import com.acme.trade.shared.outbox.DomainEventSerializer;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.acme.trade.shared.outbox.OutboxStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 基础设施装配。
 */
@Configuration
public class PaymentBeansConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public IdGenerator idGenerator() {
        return new TimeBasedIdGenerator();
    }

    @Bean
    public DomainEventSerializer domainEventSerializer(ObjectMapper objectMapper) {
        return new JacksonDomainEventSerializer(objectMapper);
    }

    @Bean
    public OutboxEventAppender outboxEventAppender(OutboxStore outboxStore,
                                                   DomainEventSerializer domainEventSerializer) {
        return new OutboxEventAppender(outboxStore, domainEventSerializer);
    }

    @Bean
    public AesGcmCredentialCipher credentialCipher(
            @Value("${trade.payment.credential-key}") String passphrase) {
        return new AesGcmCredentialCipher(passphrase);
    }
}
