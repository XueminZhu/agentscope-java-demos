package com.minshu.asj.asj01;

import com.minshu.asj.common.RunSupport;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.AgentStartEvent;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.ModelCallStartEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelRegistry;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.extensions.model.openai.compat.deepseek.DeepSeekFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 第 01 篇真跑：共享 Builder / 每请求 build()+close() / ModelRegistry 字符串解析 / 主备故障切换。
 * 模型 Key 仅从环境变量 DEEPSEEK_API_KEY 读取，不写入源码或仓库。
 */
public class Asj01RealRun {

    public static void main(String[] args) {
        RunSupport.requireEnv("DEEPSEEK_API_KEY");
        Map<String, Object> trace = new LinkedHashMap<>();
        List<Map<String, Object>> calls = new ArrayList<>();

        System.out.println("=== PART A · ModelRegistry 字符串解析探测 ===");
        String[] ids = {
            "deepseek:deepseek-flash",
            "openai:gpt-4o",
            "dashscope:qwen-plus",
            "anthropic:claude-sonnet-4-5",
            "ollama:llama3"
        };
        Map<String, Boolean> probe = new LinkedHashMap<>();
        for (String id : ids) {
            boolean ok = ModelRegistry.canResolve(id);
            probe.put(id, ok);
            System.out.printf("canResolve(%-32s) = %s%n", id, ok);
        }
        trace.put("registry_probe", probe);
        Model resolved = ModelRegistry.resolve("deepseek:deepseek-flash");
        System.out.println("resolved_model_name=" + resolved.getModelName());
        trace.put("resolved_model_name", resolved.getModelName());

        System.out.println("\n=== PART B · 共享 Builder + 每请求 build()/close() ===");
        ReActAgent.Builder sharedBuilder =
                ReActAgent.builder()
                        .name("Agent01Demo")
                        .sysPrompt("You are a concise assistant. Reply in one short sentence.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(new Toolkit());
        System.out.println("shared_builder_identity=" + System.identityHashCode(sharedBuilder));

        String[] questions = {"用一句话说明什么是 ModelRegistry", "用一句话说明什么是 RuntimeContext"};
        for (int i = 0; i < questions.length; i++) {
            int idx = i + 1;
            try (ReActAgent agent = sharedBuilder.build()) {
                Msg reply = agent.call(new UserMessage("user", questions[i])).block();
                System.out.printf("[request %d] agent_identity=%d%n", idx, System.identityHashCode(agent));
                System.out.println("[request " + idx + "] Q=" + questions[i]);
                System.out.println(
                        "[request " + idx + "] A="
                                + (reply == null ? "(null)" : reply.getTextContent().trim()));
                Map<String, Object> rec = new LinkedHashMap<>();
                rec.put("request", idx);
                rec.put("agent_identity", System.identityHashCode(agent));
                rec.put("question", questions[i]);
                rec.put("answer", reply == null ? "" : reply.getTextContent().trim());
                calls.add(rec);
            }
        }
        System.out.println("shared_builder_identity_after=" + System.identityHashCode(sharedBuilder));
        trace.put("shared_builder_identity", System.identityHashCode(sharedBuilder));
        trace.put("calls", calls);

        System.out.println("\n=== PART C · 主模型故障 → 备用模型接管（FailoverListener 观测） ===");
        Model badPrimary =
                OpenAIChatModel.builder()
                        .apiKey("invalid-key-for-failover-test")
                        .modelName("deepseek-flash")
                        .baseUrl("https://api.deepseek.com")
                        .stream(true)
                        .formatter(new DeepSeekFormatter())
                        .build();
        AtomicInteger failoverCount = new AtomicInteger();
        List<String> failoverEvents = new ArrayList<>();
        ReActAgent.Builder failoverBuilder =
                ReActAgent.builder()
                        .name("FailoverDemo")
                        .sysPrompt("You are a concise assistant. Reply in one short sentence.")
                        .model(badPrimary)
                        .maxRetries(1)
                        .fallbackModel("deepseek:deepseek-flash")
                        .failoverListener(
                                (primary, error) -> {
                                    failoverCount.incrementAndGet();
                                    String line =
                                            primary.getModelName()
                                                    + " -> "
                                                    + error.getClass().getSimpleName();
                                    failoverEvents.add(line);
                                    System.out.println(
                                            "[FAILOVER] " + line + " : " + brief(error.getMessage()));
                                })
                        .toolkit(new Toolkit());

        StringBuilder finalReply = new StringBuilder();
        List<String> eventTypes = new ArrayList<>();
        int[] inputTokens = {0};
        int[] outputTokens = {0};
        try (ReActAgent agent = failoverBuilder.build()) {
            agent.streamEvents(new UserMessage("user", "只回复两个字：成功"))
                    .doOnNext(
                            event -> {
                                eventTypes.add(String.valueOf(event.getType()));
                                if (event instanceof AgentStartEvent e) {
                                    System.out.println("[AGENT_START] " + e.getName());
                                } else if (event instanceof ModelCallStartEvent) {
                                    System.out.println("[MODEL_CALL_START]");
                                } else if (event instanceof TextBlockDeltaEvent e) {
                                    finalReply.append(e.getDelta());
                                } else if (event instanceof ModelCallEndEvent e) {
                                    if (e.getUsage() != null) {
                                        inputTokens[0] += e.getUsage().getInputTokens();
                                        outputTokens[0] += e.getUsage().getOutputTokens();
                                        System.out.printf(
                                                "[MODEL_CALL_END] inputTokens=%d outputTokens=%d%n",
                                                e.getUsage().getInputTokens(),
                                                e.getUsage().getOutputTokens());
                                    }
                                } else if (event instanceof AgentEndEvent) {
                                    System.out.println("[AGENT_END]");
                                }
                            })
                    .blockLast();
        }
        System.out.println("FAILOVER_COUNT=" + failoverCount.get());
        System.out.println("FALLBACK_REPLY=" + finalReply.toString().trim());
        System.out.println("TOKENS=" + inputTokens[0] + "/" + outputTokens[0]);

        trace.put("failover_count", failoverCount.get());
        trace.put("failover_events", failoverEvents);
        trace.put("failover_reply", finalReply.toString().trim());
        trace.put("failover_input_tokens", inputTokens[0]);
        trace.put("failover_output_tokens", outputTokens[0]);
        trace.put("failover_event_types", eventTypes);

        RunSupport.printTrace(trace);
    }

    /** 异常信息压成一行并截断，避免把整段 HTTP 响应体刷到终端。 */
    private static String brief(String message) {
        String oneLine = String.valueOf(message).replaceAll("\\s+", " ");
        return oneLine.length() > 120 ? oneLine.substring(0, 120) : oneLine;
    }
}
