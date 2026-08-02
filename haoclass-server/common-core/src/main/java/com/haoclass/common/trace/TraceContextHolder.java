package com.haoclass.common.trace;

import org.slf4j.MDC;

/**
 * 链路追踪上下文持有者 — 基于 ThreadLocal + MDC
 * <p>
 * 在 Filter 中设置 traceId，在 finally 中清理。
 * 同时写入 MDC，确保日志框架能通过 %X{traceId} 输出 traceId。
 * </p>
 */
public final class TraceContextHolder {

    private TraceContextHolder() {}

    private static final ThreadLocal<String> TRACE_ID_HOLDER = new ThreadLocal<>();

    /**
     * 获取或创建 traceId
     *
     * @param headerTraceId 请求头中的 traceId（可能为 null）
     * @return traceId
     */
    public static String getOrCreateTraceId(String headerTraceId) {
        String existing = TRACE_ID_HOLDER.get();
        if (existing != null) {
            return existing;
        }
        String traceId = headerTraceId != null && !headerTraceId.isBlank()
                ? headerTraceId
                : TraceIdGenerator.generate();
        TRACE_ID_HOLDER.set(traceId);
        MDC.put(TraceConstants.TRACE_ID_MDC_KEY, traceId);
        return traceId;
    }

    /**
     * 获取当前 traceId（可能为 null）
     */
    public static String getTraceId() {
        return TRACE_ID_HOLDER.get();
    }

    /**
     * 获取或创建 traceId（无 header traceId 时自动生成）
     */
    public static String getOrCreateTraceId() {
        return getOrCreateTraceId(null);
    }

    /**
     * 清理 ThreadLocal 和 MDC，防止内存泄漏
     */
    public static void clear() {
        TRACE_ID_HOLDER.remove();
        MDC.remove(TraceConstants.TRACE_ID_MDC_KEY);
    }
}
