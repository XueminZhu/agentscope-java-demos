# asj-02-events-runtime-context · 第 02 篇真跑工程

对应文章：`agentscope-java实战系列-前端边生成边显示、多用户还不串线：32 类事件分发与 RuntimeContext 透传`

## 运行

```bash
export DEEPSEEK_API_KEY=...
cd ~/Documents/GitHub/agentscope-java-demos && ./run.sh asj-02-events-runtime-context
```

主类 `com.minshu.asj.asj02.Asj02RealRun`，模型 `deepseek:deepseek-flash`，Key 只从环境变量读取。

## 四段实验

1. **事件类型清点**：`AgentEventType.values()` 输出 32 个类型名与总数。
2. **一次带工具调用的流式事件序列**：注册 `check_stock` 工具，问 SKU-1024 库存，用 `streamEvents` 收集全部事件并按连续同类压缩，记录文本增量个数、首个文本增量所在位置与 `AGENT_END` 位置；同时挂一个观测中间件统计 `onAgentEvent` 实际看到的事件数。
3. **RuntimeContext 透传**：调用方构造带 `userId`、`sessionId` 与 `tenant` 的上下文，中间件在 `onModelCall` 读身份，工具 `whoami` 直接声明 `RuntimeContext` 参数读取同一份身份；打印调用方、中间件、工具三处的对象序号与读到内容。
4. **多用户隔离**：同一个 `ReActAgent` 实例配 `InMemoryAgentStateStore`，alice 与 bob 共用 `sess-42`，交替提问；核对 alice 能回忆工号、bob 两次都答不知道、各自上下文消息数。

## 本篇输出里的数字

- 事件类型 32 个；一次真跑产出 73 个事件、命中 17 类；文本增量 20 个，第 1 个在第 50 个事件，第 73 个才是 `AGENT_END`。
- 中间件 `onAgentEvent` 看到 70 个，差的外层 3 个是 `AGENT_START`、`AGENT_RESULT`、`AGENT_END`。
- 调用方上下文对象序号 831654622，中间件与工具看到的是框架派生的同一个对象 453244826。
- alice 与 bob 的上下文各 4 条消息；alice 回忆出 A-1024，bob 两次都答「不知道」，`BOB_LEAKED=false`。

## 注意

对象序号与模型措辞每轮会变，`output.txt` 与 `trace.json` 固定为文章引用那一轮，复跑会覆盖。
