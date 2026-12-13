#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# 幻影坦克算法的桌面验证：Kotlin 实现 vs Python 参考实现，逐像素比对。
#
#   bash tools/verify-mirage/run_verify.sh
#
# 用 Gradle 缓存里的 kotlin-compiler-embeddable 编译（纯 JVM，不需要联网，
# 也不需要往 App 里塞测试依赖），再跑验证程序。
#
# 参考实现 mirage_ref.py 忠实复刻了原项目（TankFactory/Mirage_Colored）的
# JS 数值语义：Uint8ClampedArray 的 clamp + round-half-to-even、
# 彩色分支 alpha 除 255、黑白分支不除 255、a=0 的除零处理。
#
# 改了 core/MirageTank.kt 之后跑一次，输出 "VERIFICATION PASSED" 才算数。
# ---------------------------------------------------------------------------
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
CACHE="${GRADLE_CACHE:-$ROOT/../AsciiConverter-1.4.5/workspace/.build-env/gradle-home}/caches/modules-2/files-2.1/org.jetbrains.kotlin"
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"

find_jar() {
  find "$1/$2" -name "$3" 2>/dev/null | sort | tail -1
}

# 编译器与标准库尽量用同一版本（KGP 2.2.0）
COMPILER="$(find_jar "$CACHE" "kotlin-compiler-embeddable" "kotlin-compiler-embeddable-2.2.0.jar")"
[ -z "$COMPILER" ] && COMPILER="$(find_jar "$CACHE" "kotlin-compiler-embeddable" "kotlin-compiler-embeddable-*.jar")"
STDLIB="$(find_jar "$CACHE" "kotlin-stdlib" "kotlin-stdlib-2.2.0.jar")"
[ -z "$STDLIB" ] && STDLIB="$(find_jar "$CACHE" "kotlin-stdlib" "kotlin-stdlib-*.jar")"
if [ -z "$COMPILER" ] || [ -z "$STDLIB" ]; then
  echo "找不到 kotlin 编译器/标准库，请设置 GRADLE_CACHE 指向 Gradle 缓存目录" >&2
  exit 1
fi

# kotlin-compiler-embeddable 自己的运行时依赖（缺一个就 NoClassDefFoundError）
MODULES="$CACHE/.."
EXTRA=""
for spec in \
  "org.jetbrains.kotlin/kotlin-script-runtime:kotlin-script-runtime-2.2.0.jar" \
  "org.jetbrains.kotlin/kotlin-daemon-embeddable:kotlin-daemon-embeddable-2.2.0.jar" \
  "org.jetbrains.kotlin/kotlin-reflect:kotlin-reflect-2.2.0.jar" \
  "org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm:kotlinx-coroutines-core-jvm-1.10.2.jar" \
  "org.jetbrains.intellij.deps/trove4j:trove4j-1.0.20200330.jar" \
  "org.jetbrains/annotations:annotations-13.0.jar"
do
  dir="${spec%%:*}"; pattern="${spec##*:}"
  jar="$(find_jar "$MODULES" "$dir" "$pattern")"
  if [ -n "$jar" ]; then
    if command -v cygpath >/dev/null 2>&1; then
      jar="$(cygpath -w "$jar")"
    fi
    EXTRA="$EXTRA$jar;"
  fi
done
# Windows 上的 java.exe 用 ';' 分隔 classpath
SEP=";"
case "$(uname -s)" in
  Linux) SEP=":" ;;
esac

# Git Bash 里 pwd 是 /m/... 这种 POSIX 路径，Windows 的 java.exe 不认，统一转成 M:\...
winpath() {
  if command -v cygpath >/dev/null 2>&1; then
    cygpath -w "$1"
  else
    printf '%s' "$1"
  fi
}

OUT="$HERE/out"
mkdir -p "$OUT"

echo "[1/3] 编译 Kotlin 验证程序"
"$JAVA_BIN" -cp "$(winpath "$COMPILER")$SEP$(winpath "$STDLIB")$SEP$EXTRA" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  "$(winpath "$HERE/MirageVerify.kt")" \
  "$(winpath "$ROOT/AsciiConverterApp/app/src/main/java/com/dragonxash/asciiconverter/core/MirageTank.kt")" \
  -d "$(winpath "$OUT")" -cp "$(winpath "$STDLIB")" -no-stdlib -jvm-target 17

echo "[2/3] 生成 Python 参考图（素材缺失会自动生成合成测试图）"
PY="${PYTHON:-C:/Users/dragon/.workbuddy/binaries/python/versions/3.13.12/python.exe}"
"$PY" "$HERE/mirage_ref.py" "$HERE"

echo "[3/3] 逐像素比对"
"$JAVA_BIN" -cp "$(winpath "$OUT")$SEP$(winpath "$STDLIB")" MirageVerifyKt "$(winpath "$HERE")"
