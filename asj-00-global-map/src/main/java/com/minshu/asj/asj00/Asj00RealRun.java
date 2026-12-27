package com.minshu.asj.asj00;

import com.minshu.asj.common.RunSupport;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentStartEvent;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.ModelCallStartEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallEndEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 序篇 00 真跑驱动：一次纯文本流式调用 + 一次带工具调用的事件流。
 * 模型走 deepseek:deepseek-flash，Key 只从环境变量 DEEPSEEK_API_KEY 读取。
 */
public class Asj00RealRun {

    private final List<String> eventTypes = new ArrayList<>();
    private final List<Map<String, Object>> toolCalls = new ArrayList<>();
    private final List<Map<String, Object>> toolResults = new ArrayList<>();
    private final List<Map<String, Object>> modelCalls = new ArrayList<>();
    private final StringBuilder part2Reply = new StringBuilder();

    public static void main(String[] args) {
        RunSupport.requireEnv("DEEPSEEK_API_KEY");
        new Asj00RealRun().run();
    }

    private void run() {
        Map<String, Object> trace = new LinkedHashMap<>();
        System.out.println("MODEL=deepseek:deepseek-flash");

        System.out.println("=== PART 1 · BasicChatExample (incremental text) ===");
        String reply1;
        int chunks;
        try (ReActAgent agent =
                ReActAgent.builder()
                        .name("Assistant")
                        .sysPrompt("You are a helpful AI assistant. Be friendly and concise.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(new Toolkit())
                        .build()) {
            Msg userMsg = new UserMessage("用一句话说明 AgentScope 里 RuntimeContext 的作用");
            StringBuilder sb = new StringBuilder();
            int[] count = {0};
            agent.streamEvents(userMsg)
                    .doOnNext(
                            event -> {
                                if (event instanceof TextBlockDeltaEvent e) {
                                    sb.append(e.getDelta());
                                    count[0]++;
                                }
                            })
                    .blockLast();
            reply1 = sb.toString().trim();
            chunks = count[0];
            System.out.println("REPLY=" + reply1);
            System.out.println("TEXT_DELTA_CHUNKS=" + chunks);
        }
        trace.put("text_delta_chunks", chunks);
        trace.put("part1_reply", reply1);

        System.out.println("\n=== PART 2 · AgentEventStreamExample (full events + tool call) ===");
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new WeatherTools());
        try (ReActAgent agent =
                ReActAgent.builder()
                        .name("WeatherAgent")
                        .sysPrompt("You are a helpful assistant. Use tools when appropriate.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(toolkit)
                        .build()) {
            Msg userMsg = new UserMessage("user", "What is the weather like in Beijing and Shanghai?");
            System.out.println("User: What is the weather like in Beijing and Shanghai?");
            agent.streamEvents(userMsg).doOnNext(this::handleEvent).blockLast();
        }

        trace.put("event_types", eventTypes);
        trace.put("tool_calls", toolCalls);
        trace.put("tool_results", toolResults);
        trace.put("model_calls", modelCalls);
        trace.put("part2_reply", part2Reply.toString().trim());
        RunSupport.printTrace(trace);
    }

    private void handleEvent(AgentEvent event) {
        eventTypes.add(String.valueOf(event.getType()));
        if (event instanceof AgentStartEvent e) {
            System.out.printf(
                    "[AGENT_START]        agent=%s  replyId=%s%n", e.getName(), e.getReplyId());
        } else if (event instanceof ModelCallStartEvent e) {
            System.out.printf("[MODEL_CALL_START]   replyId=%s%n", e.getReplyId());
        } else if (event instanceof TextBlockDeltaEvent e) {
            part2Reply.append(e.getDelta());
            System.out.print(e.getDelta());
        } else if (event instanceof ModelCallEndEvent e) {
            System.out.println();
            if (e.getUsage() != null) {
                System.out.printf(
                        "[MODEL_CALL_END]     inputTokens=%d  outputTokens=%d%n",
                        e.getUsage().getInputTokens(), e.getUsage().getOutputTokens());
                Map<String, Object> usage = new LinkedHashMap<>();
                usage.put("input_tokens", e.getUsage().getInputTokens());
                usage.put("output_tokens", e.getUsage().getOutputTokens());
                modelCalls.add(usage);
            } else {
                System.out.println("[MODEL_CALL_END]");
            }
        } else if (event instanceof ToolCallStartEvent e) {
            System.out.printf(
                    "[TOOL_CALL_START]    tool=%s  callId=%s%n",
                    e.getToolCallName(), e.getToolCallId());
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("tool", e.getToolCallName());
            rec.put("call_id", e.getToolCallId());
            toolCalls.add(rec);
        } else if (event instanceof ToolCallEndEvent e) {
            System.out.printf("[TOOL_CALL_END]      callId=%s%n", e.getToolCallId());
        } else if (event instanceof ToolResultEndEvent e) {
            System.out.printf(
                    "[TOOL_RESULT_END]    callId=%s  state=%s%n", e.getToolCallId(), e.getState());
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("call_id", e.getToolCallId());
            rec.put("state", String.valueOf(e.getState()));
            toolResults.add(rec);
        } else if (event instanceof AgentEndEvent e) {
            System.out.printf("[AGENT_END]          replyId=%s%n", e.getReplyId());
        } else {
            System.out.printf("[%-24s] (skipped)%n", event.getType());
        }
    }

    public static class WeatherTools {
        @Tool(description = "Get the current weather for a city")
        public String get_weather(
                @ToolParam(name = "city", description = "City name") String city) {
            return switch (city.toLowerCase()) {
                case "beijing" -> "Beijing: 28°C, partly cloudy";
                case "shanghai" -> "Shanghai: 32°C, humid and sunny";
                default -> city + ": 25°C, clear skies";
            };
        }
    }
}
