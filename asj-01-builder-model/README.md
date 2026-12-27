# asj-01-builder-model · 第 01 篇真跑工程

对应文章：`agentscope-java实战系列-Java 接入 AgentScope 怎么不把模型写死：共享 Builder、生命周期与备用切换`

## 运行

```bash
export DEEPSEEK_API_KEY=...
cd ~/Documents/GitHub/agentscope-java-demos && ./run.sh asj-01-builder-model
```

主类 `com.minshu.asj.asj01.Asj01RealRun`，模型 `deepseek:deepseek-flash`，Key 只从环境变量读取。

## 三段实验

1. **ModelRegistry 字符串解析**：`canResolve()` 探测五个 provider 字符串，`resolve("deepseek:deepseek-flash")` 取回真实模型名 `deepseek-flash`。可解析性取决于 classpath 里挂了哪些 provider 扩展与对应环境变量，业务代码只持字符串。
2. **共享 Builder + 每请求实例**：只建一次 `ReActAgent.Builder`，两次请求各自 `try (ReActAgent agent = sharedBuilder.build())` 调用并在结束后自动 `close()`；同一轮运行内 Builder 序号前后不变，两个 Agent 实例序号不同。
3. **主备故障切换**：主模型用故意无效的 Key 构造 `OpenAIChatModel`，`maxRetries(1)` 耗尽重试预算后由 `deepseek:deepseek-flash` 接管，`FailoverListener` 观测到 1 次 `deepseek-flash -> AuthenticationException`；备用模型回复「成功」，token 47/2，事件序列 8 类完整。

## 产物

- `output.txt`：文章引用的那一轮完整输出（Builder 序号 1936502650，两次 Agent 实例 1394356510 与 519303080）。
- `trace.json`：同一轮的结构化记录，字段含 registry_probe、shared_builder_identity、calls、failover_count、failover_events、failover_reply、token 与事件类型。

## 注意

`identityHashCode` 每次 JVM 启动重新分配，换一次运行三个序号都会变，但「Builder 前后不变、两次实例不同」的关系不变；文章引用的是 `output.txt` 这一轮。复跑会覆盖 `output.txt` 与 `trace.json`。
