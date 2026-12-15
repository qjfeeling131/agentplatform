package com.acme.trade.shared.id;

/**
 * 业务单号生成器端口，实现由基础设施提供（时间片 + 原子序列）。
 */
public interface IdGenerator {

    /**
     * @param prefix 单号前缀，如 ORD / PAY / REF
     * @return 全局唯一业务单号
     */
    String next(String prefix);
}
