# asj-00-global-map · 序篇 00 真跑工程

对应文章：`agentscope-java实战系列-接手 AgentScope 没全局图：模块分层、调用链路与三层状态`

## 运行

```bash
export DEEPSEEK_API_KEY=...
cd ~/Documents/GitHub/agentscope-java-demos && ./run.sh asj-00-global-map
```

主类 `com.minshu.asj.asj00.Asj00RealRun`，模型 `deepseek:deepseek-flash`，与官方 `BasicChatExample`、`AgentEventStreamExample` 同构，只把模型换成 DeepSeek 通道并加了统计。

## 两段场景

1. **纯文本流式调用**：问一句 RuntimeContext 的作用，统计 `TextBlockDeltaEvent` 的增量分片数。
2. **带工具调用的事件流**：注册 `get_weather`，问北京和上海天气，打印完整事件序列、两次模型调用的 token、两次工具结果的 `state`。

## 产物与数字

- `output.txt`：文章引用的那一轮完整输出。分片数 95；两次模型调用 token 为 318/69 与 429/52；两次 `get_weather` 均 `SUCCESS`；事件序列从 `AGENT_START` 到 `AGENT_END`。
- 没有单独的 `trace.json`：序篇驱动先于工程化改造，文章记录以 `output.txt` 为准；改动后的驱动会额外打印 `TRACE_JSON` 段，复跑时 `run.sh` 会自动生成。

## 注意

大模型每次回复措辞不同，分片数与 token 数会变。`output.txt` 固定为文章写作那一轮，复跑会覆盖它。
