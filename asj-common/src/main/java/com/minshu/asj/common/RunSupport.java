package com.minshu.asj.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/** 各篇驱动类共用的运行支撑，只做环境校验与 trace 输出，不掺业务。 */
public final class RunSupport {

    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private RunSupport() {}

    /** 从环境变量取模型 Key；缺失时直接报错退出，绝不回退到源码里的默认值。 */
    public static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("环境变量 " + name + " 未设置，请先在终端导出模型 Key 再运行");
        }
        return value;
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化 trace 失败", e);
        }
    }

    /** 统一用 TRACE_JSON 标记收尾，run.sh 会把它截出来写成 trace.json。 */
    public static void printTrace(Object trace) {
        System.out.println("\n=== TRACE_JSON ===");
        System.out.println(toJson(trace));
    }

    public static void section(String title) {
        System.out.println("\n=== " + title + " ===");
    }
}
