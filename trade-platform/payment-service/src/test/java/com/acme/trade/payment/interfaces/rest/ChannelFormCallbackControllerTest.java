package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.ChannelNotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 支付宝表单回调入口测试：验证 form 参数被拍平为 JSON 并复用通知服务，
 * 且对渠道返回纯文本 success（支付宝据此停止重试）。
 */
class ChannelFormCallbackControllerTest {

    @Test
    void formCallbackShouldFlattenToJsonAndReturnPlainSuccess() throws Exception {
        ChannelNotificationService service = mock(ChannelNotificationService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new ChannelFormCallbackController(service, objectMapper))
                .build();

        mockMvc.perform(post("/api/v1/channel-callbacks/ALIPAY")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("out_trade_no", "PAY1")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("total_amount", "1198.00"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string("success"));

        ArgumentCaptor<String> rawBody = ArgumentCaptor.forClass(String.class);
        verify(service).handleNotification(eq("ALIPAY"), anyMap(), rawBody.capture());

        JsonNode node = objectMapper.readTree(rawBody.getValue());
        assertEquals("PAY1", node.get("out_trade_no").asText());
        assertEquals("TRADE_SUCCESS", node.get("trade_status").asText());
        assertEquals("1198.00", node.get("total_amount").asText());
    }
}
