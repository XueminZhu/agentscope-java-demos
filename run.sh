#!/usr/bin/env bash
# 用法：
#   export DEEPSEEK_API_KEY=...        # 模型 Key 只走环境变量，脚本不读 .env、不落盘
#   ./run.sh asj-00-global-map        # 序篇 00
#   ./run.sh asj-01-builder-model     # 第 01 篇
# 运行成功后会把标准输出写成模块下的 output.txt，并把 TRACE_JSON 段截成 trace.json。
set -euo pipefail

MODULE="${1:-}"
if [[ -z "$MODULE" ]]; then
  echo "用法: $0 <asj-00-global-map|asj-01-builder-model|asj-02-events-runtime-context>" >&2
  exit 2
fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MODULE_DIR="$ROOT/$MODULE"

case "$MODULE" in
  asj-00-global-map)    MAIN_CLASS=com.minshu.asj.asj00.Asj00RealRun ;;
  asj-01-builder-model) MAIN_CLASS=com.minshu.asj.asj01.Asj01RealRun ;;
  asj-02-events-runtime-context) MAIN_CLASS=com.minshu.asj.asj02.Asj02RealRun ;;
  *) echo "未知模块: $MODULE" >&2; exit 2 ;;
esac

if [[ -z "${DEEPSEEK_API_KEY:-}" ]]; then
  echo "DEEPSEEK_API_KEY 未设置，请先在终端 export" >&2
  exit 1
fi

# 1) 编译并安装本模块与依赖（asj-common）；首次会补齐缺失的传递依赖
mvn -q -f "$ROOT/pom.xml" -pl "$MODULE" -am install -DskipTests

# 2) 解析运行时 classpath（依赖来自 ~/.m2）
CP_FILE="$MODULE_DIR/target/classpath.txt"
mvn -q -f "$ROOT/pom.xml" -pl "$MODULE" dependency:build-classpath -Dmdep.outputFile="$CP_FILE"

# 3) 运行，先落临时文件，成功后再覆盖模块下的 output.txt
OUT="$MODULE_DIR/target/run-output.txt"
java -cp "$MODULE_DIR/target/classes:$(cat "$CP_FILE")" "$MAIN_CLASS" | tee "$OUT"
cp "$OUT" "$MODULE_DIR/output.txt"

# 4) 截出 TRACE_JSON 段写 trace.json
awk '/^=== TRACE_JSON ===/{flag=1; next} flag' "$OUT" > "$MODULE_DIR/trace.json"
