package com.acme.trade.payment.infrastructure.channel.alipay;

import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 下载支付宝账单文件。账单地址由 openapi 生成，带临时签名，无需额外鉴权头。
 */
public final class AlipayBillDownloader {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public byte[] download(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .GET()
                .build();
        try {
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() / 100 != 2) {
                throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                        "支付宝账单下载失败，HTTP 状态码 " + response.statusCode());
            }
            return response.body();
        } catch (IOException e) {
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "支付宝账单下载失败: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SystemException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "支付宝账单下载被中断", e);
        }
    }
}
