# AgentScope Java 实战系列 · 示例工程

公众号「敏叔侃技术」AgentScope Java 实战系列的真跑代码。一篇文章对应一个 Maven 模块，模块之间只共享 `asj-common` 里的环境校验与 trace 输出，不共享业务代码。

## 目录结构

```
agentscope-java-demos/
├── pom.xml                       父 pom：统一 JDK 21、依赖版本与插件版本
├── run.sh                        唯一入口：编译、解析 classpath、运行、写产物
├── asj-common/                   公共支撑 RunSupport（环境变量校验、TRACE_JSON 输出）
├── asj-00-global-map/            序篇 00：流式调用与带工具调用的事件序列
└── asj-01-builder-model/         第 01 篇：共享 Builder、生命周期与主备切换
```

每个模块固定为：

```
asj-01-builder-model/
├── pom.xml
├── src/main/java/com/minshu/asj/asj01/Asj01RealRun.java
├── output.txt                    真跑标准输出（文章引用的数字出自这里）
├── trace.json                    TRACE_JSON 段截出的结构化记录
└── README.md                     本模块跑了什么、结论是什么
```

后续第 02 到 18 篇按同样方式新增模块：`asj-02-<slug>`，包名 `com.minshu.asj.asj02`，并在父 pom 的 `<modules>` 与 `run.sh` 的 `case` 里各加一行。

## 先装依赖（一次性）

工程独立成库、不复制 AgentScope 源码，依赖从本地 Maven 仓库解析。当前 checkout 的版本是 `2.1.0-SNAPSHOT`，先把它装进 `~/.m2`：

```bash
cd /Users/zhuxuemin/Documents/GitHub/agentscope-java
mvn -q -pl agentscope-core,agentscope-extensions/agentscope-extensions-model/agentscope-extensions-model-openai \
    -am install -Dmaven.test.skip=true -Dspotless.check.skip=true -Dcheckstyle.skip=true -Dmaven.javadoc.skip=true
mvn -q -pl agentscope-dependencies-bom install -Dmaven.test.skip=true
```

只装 core 与 openai 扩展两个模块，不整编 `agentscope-examples`（它会拉 playwright driver-bundle 大依赖）。

## 运行

```bash
cd ~/Documents/GitHub/agentscope-java-demos
export DEEPSEEK_API_KEY=...        # 模型 Key 只走环境变量，不写入源码与仓库
./run.sh asj-00-global-map
./run.sh asj-01-builder-model
```

`run.sh` 做四件事：`mvn install` 本模块与 `asj-common`、`dependency:build-classpath` 解析运行时依赖、`java` 跑主类、把标准输出与 `TRACE_JSON` 段分别写成 `output.txt` 与 `trace.json`。第一次运行会补下少量传递依赖，之后可离线复跑。

模型走 `deepseek:deepseek-flash`，由 `DeepSeekModelProvider` 自动读取 `DEEPSEEK_API_KEY`，默认 baseUrl 为 `https://api.deepseek.com`。

## 两条读产物须知

- `System.identityHashCode` 是每次 JVM 启动重新分配的，同一轮运行内 Builder 的序号前后不变、两个 Agent 实例的序号互不相同，这是第 01 篇要证明的事；具体数值换一次运行就会变，文章引用的是 `output.txt` 里那一轮。
- `output.txt` 与 `trace.json` 是文章写作时那一轮的真实记录。重新跑 `run.sh` 会覆盖它们，大模型回复的措辞与 token 数也会随采样变化。

## 环境

JDK 21、Maven 3.9；本机实测通过的是 JDK 21.0.6 与 Maven 3.9.11。工程不使用 Lombok、不做代码生成，`mvn compile` 即可读源码对照。
