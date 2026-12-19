package com.acme.trade.payment.application.view;

import java.util.List;

/**
 * 通用分页视图，JSON 结构与 product-service 的 ProductViews.PageView 完全同形：
 * {@code {"items":[...],"page":0,"size":20,"total":123}}，page 从 0 开始。
 */
public record PageView<T>(List<T> items, int page, int size, long total) {
}
