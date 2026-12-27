package com.minshu.asj.asj02;

import com.minshu.asj.common.RunSupport;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.state.InMemoryAgentStateStore;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 02 篇真跑：32 类事件清点、流式事件序列、RuntimeContext 在中间件与工具间的透传、两个用户的历史隔离。
 * 模型走 deepseek:deepseek-flash，Key 只从环境变量 DEEPSEEK_API_KEY 读取。
 */
public class Asj02RealRun {

    /** 工具内部读到的 RuntimeContext 身份序号，用于和调用方、中间件的记录对照。 */
    static final AtomicInteger TOOL_CTX_IDENTITY = new AtomicInteger();

    public static void main(String[] args) {
        RunSupport.requireEnv("DEEPSEEK_API_KEY");
        new Asj02RealRun().run();
    }

    private void run() {
        Map<String, Object> trace = new LinkedHashMap<>();

        // ---------- PART A：事件类型清点 ----------
        System.out.println("=== PART A · AgentEventType 清点 ===");
        AgentEventType[] types = AgentEventType.values();
        List<String> typeNames = Arrays.stream(types).map(Enum::name).toList();
        System.out.println("EVENT_TYPE_COUNT=" + types.length);
        System.out.println("EVENT_TYPES=" + String.join(",", typeNames));
        trace.put("event_type_count", types.length);
        trace.put("event_types", typeNames);

        // ---------- PART B：一次带工具调用的流式事件序列 ----------
        System.out.println("\n=== PART B · 流式事件序列（前端视角） ===");
        Toolkit stockToolkit = new Toolkit();
        stockToolkit.registerTool(new StockTools());
        CtxProbeMiddleware probe = new CtxProbeMiddleware();
        RuntimeContext streamCtx =
                RuntimeContext.builder()
                        .userId("alice")
                        .sessionId("sess-02-stream")
                        .put("tenant", "acme")
                        .build();

        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> seqTypes = new ArrayList<>();
        List<Integer> seqRuns = new ArrayList<>();
        List<String> toolNames = new ArrayList<>();
        List<String> toolStates = new ArrayList<>();
        StringBuilder reply = new StringBuilder();
        int[] total = {0};
        int[] textDeltas = {0};
        int[] firstDeltaIndex = {-1};
        int[] endIndex = {-1};

        Consumer<AgentEvent> collect =
                event -> {
                    total[0]++;
                    String type = event.getType().name();
                    counts.merge(type, 1, Integer::sum);
                    if (!seqTypes.isEmpty() && seqTypes.get(seqTypes.size() - 1).equals(type)) {
                        int last = seqRuns.size() - 1;
                        seqRuns.set(last, seqRuns.get(last) + 1);
                    } else {
                        seqTypes.add(type);
                        seqRuns.add(1);
                    }
                    if (event instanceof TextBlockDeltaEvent e) {
                        reply.append(e.getDelta());
                        textDeltas[0]++;
                        if (firstDeltaIndex[0] < 0) {
                            firstDeltaIndex[0] = total[0];
                        }
                    } else if (event instanceof ToolCallStartEvent e) {
                        toolNames.add(e.getToolCallName());
                    } else if (event instanceof ToolResultEndEvent e) {
                        toolStates.add(e.getToolCallName() + ":" + e.getState());
                    } else if (event instanceof AgentEndEvent) {
                        endIndex[0] = total[0];
                    }
                };

        try (ReActAgent agent =
                ReActAgent.builder()
                        .name("StreamAgent")
                        .sysPrompt("You are a helpful assistant. Use tools when appropriate.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(stockToolkit)
                        .middleware(probe)
                        .build()) {
            agent.streamEvents("帮我查一下 SKU-1024 的库存，然后用一句话回答。", streamCtx)
                    .doOnNext(collect::accept)
                    .blockLast();
        }

        List<String> compressed = new ArrayList<>();
        for (int i = 0; i < seqTypes.size(); i++) {
            compressed.add(seqTypes.get(i) + (seqRuns.get(i) > 1 ? " x" + seqRuns.get(i) : ""));
        }
        String replyText = reply.toString().trim();
        System.out.println("EVENTS_TOTAL=" + total[0] + " DISTINCT_TYPES=" + counts.size());
        System.out.println("EVENT_SEQUENCE=" + String.join(" -> ", compressed));
        System.out.println("TEXT_DELTAS=" + textDeltas[0]
                + " FIRST_DELTA_AT=" + firstDeltaIndex[0] + " AGENT_END_AT=" + endIndex[0]);
        System.out.println("TOOL_CALLS=" + toolNames + " TOOL_RESULTS=" + toolStates);
        System.out.println("REPLY=" + replyText);
        System.out.println("STREAM_MIDDLEWARE_EVENTS=" + probe.eventsSeen.get());
        List<String> notObserved =
                counts.keySet().stream()
                        .filter(t -> !probe.observedCounts.containsKey(t))
                        .toList();
        System.out.println("MIDDLEWARE_NOT_OBSERVED=" + notObserved);

        trace.put("stream_events_total", total[0]);
        trace.put("stream_distinct_types", counts.size());
        trace.put("stream_counts", counts);
        trace.put("stream_sequence", compressed);
        trace.put("stream_text_deltas", textDeltas[0]);
        trace.put("stream_first_delta_at", firstDeltaIndex[0]);
        trace.put("stream_agent_end_at", endIndex[0]);
        trace.put("stream_tool_calls", toolNames);
        trace.put("stream_tool_results", toolStates);
        trace.put("stream_reply", replyText);
        trace.put("stream_middleware_events", probe.eventsSeen.get());
        trace.put("stream_middleware_not_observed", notObserved);

        // ---------- PART C：RuntimeContext 透传 ----------
        System.out.println("\n=== PART C · RuntimeContext 透传：中间件与工具读到同一份身份 ===");
        CtxProbeMiddleware probe2 = new CtxProbeMiddleware();
        Toolkit whoToolkit = new Toolkit();
        whoToolkit.registerTool(new IdentityTools());
        RuntimeContext callCtx =
                RuntimeContext.builder()
                        .userId("alice")
                        .sessionId("sess-02-call")
                        .put("tenant", "acme")
                        .build();
        String whoReply;
        try (ReActAgent agent =
                ReActAgent.builder()
                        .name("WhoAgent")
                        .sysPrompt("You are a helpful assistant. Call the whoami tool when asked.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(whoToolkit)
                        .middleware(probe2)
                        .build()) {
            Msg msg =
                    agent.call(
                                    "请调用 whoami 工具一次，并把工具返回的原文原样回复给我，不要改写。",
                                    callCtx)
                            .block();
            whoReply = msg == null ? "" : msg.getTextContent().trim();
        }
        int callerId = System.identityHashCode(callCtx);
        System.out.println("CTX_ID_CALLER=" + callerId);
        System.out.println("CTX_ID_MIDDLEWARE=" + probe2.ctxIdentities);
        System.out.println("CTX_ID_TOOL=" + TOOL_CTX_IDENTITY.get());
        System.out.println("MIDDLEWARE_MODEL_CALLS=" + probe2.modelCallCtx);
        System.out.println("WHOAMI_REPLY=" + whoReply);
        boolean sameInstance =
                !probe2.ctxIdentities.isEmpty()
                        && probe2.ctxIdentities.get(0) == callerId
                        && TOOL_CTX_IDENTITY.get() == callerId;

        trace.put("ctx_identity_caller", callerId);
        trace.put("ctx_identity_middleware", probe2.ctxIdentities);
        trace.put("ctx_identity_tool", TOOL_CTX_IDENTITY.get());
        trace.put("ctx_same_instance", sameInstance);
        trace.put("middleware_model_call_ctx", probe2.modelCallCtx);
        trace.put("whoami_reply", whoReply);

        // ---------- PART D：同一 Agent 实例下两个用户的历史隔离 ----------
        System.out.println("\n=== PART D · 同一 Agent 实例、两个 userId 交替提问 ===");
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        RuntimeContext alice =
                RuntimeContext.builder().userId("alice").sessionId("sess-42").build();
        RuntimeContext bob = RuntimeContext.builder().userId("bob").sessionId("sess-42").build();
        String a1;
        String b1;
        String a2;
        String b2;
        int aliceSize;
        int bobSize;
        try (ReActAgent agent =
                ReActAgent.builder()
                        .name("MultiUserAgent")
                        .sysPrompt("You are a helpful assistant with memory across turns in one session.")
                        .model("deepseek:deepseek-flash")
                        .toolkit(new Toolkit())
                        .stateStore(store)
                        .build()) {
            a1 = call(agent, "请记住我的工号是 A-1024。只回复两个字：收到", alice);
            b1 = call(agent, "我的工号是多少？不知道就只回复：不知道", bob);
            a2 = call(agent, "我的工号是多少？", alice);
            b2 = call(agent, "那我的工号呢？", bob);
            aliceSize = agent.getAgentState(alice).getContext().size();
            bobSize = agent.getAgentState(bob).getContext().size();
        }
        boolean bobLeaked = b1.contains("A-1024") || b2.contains("A-1024");
        System.out.println("[alice turn1] " + a1);
        System.out.println("[bob   turn1] " + b1);
        System.out.println("[alice turn2] " + a2);
        System.out.println("[bob   turn2] " + b2);
        System.out.println("ALICE_CONTEXT_MESSAGES=" + aliceSize + " BOB_CONTEXT_MESSAGES=" + bobSize);
        System.out.println("BOB_LEAKED=" + bobLeaked + " ALICE_RECALLED=" + a2.contains("A-1024"));

        Map<String, Object> iso = new LinkedHashMap<>();
        iso.put("alice_turn1", a1);
        iso.put("bob_turn1", b1);
        iso.put("alice_turn2", a2);
        iso.put("bob_turn2", b2);
        iso.put("alice_context_messages", aliceSize);
        iso.put("bob_context_messages", bobSize);
        iso.put("bob_leaked", bobLeaked);
        iso.put("alice_recalled", a2.contains("A-1024"));
        trace.put("isolation", iso);

        RunSupport.printTrace(trace);
    }

    private static String call(ReActAgent agent, String text, RuntimeContext ctx) {
        Msg reply = agent.call(text, ctx).block();
        return reply == null ? "" : reply.getTextContent().trim();
    }

    /** 观测中间件：在模型调用边界与事件产出边界各读一次 RuntimeContext。 */
    static final class CtxProbeMiddleware implements MiddlewareBase {
        final List<String> modelCallCtx = new ArrayList<>();
        final List<Integer> ctxIdentities = new ArrayList<>();
        final AtomicInteger eventsSeen = new AtomicInteger();
        final Map<String, Integer> observedCounts = new ConcurrentHashMap<>();

        @Override
        public Flux<AgentEvent> onModelCall(
                Agent agent,
                RuntimeContext ctx,
                ModelCallInput input,
                Function<ModelCallInput, Flux<AgentEvent>> next) {
            modelCallCtx.add(
                    "userId=" + ctx.getUserId() + ",tenant=" + ctx.get("tenant"));
            ctxIdentities.add(System.identityHashCode(ctx));
            return next.apply(input);
        }

        @Override
        public void onAgentEvent(Agent agent, RuntimeContext ctx, AgentEvent event) {
            eventsSeen.incrementAndGet();
            observedCounts.merge(event.getType().name(), 1, Integer::sum);
        }
    }

    public static class StockTools {
        @Tool(description = "Query available stock for a SKU")
        public String check_stock(
                @ToolParam(name = "sku", description = "SKU code, for example SKU-1024") String sku) {
            if ("SKU-1024".equalsIgnoreCase(sku)) {
                return "SKU-1024 可用库存 37 件，仓库：上海一号仓";
            }
            return sku + " 暂无库存记录";
        }
    }

    public static class IdentityTools {
        @Tool(description = "Return the caller identity carried by the runtime context")
        public String whoami(RuntimeContext ctx) {
            TOOL_CTX_IDENTITY.set(System.identityHashCode(ctx));
            return "userId=" + ctx.getUserId()
                    + ",tenant=" + ctx.get("tenant")
                    + ",sessionId=" + ctx.getSessionId();
        }
    }
}
