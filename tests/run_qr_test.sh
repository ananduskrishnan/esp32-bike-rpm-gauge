#!/bin/sh
# Compile+run pairing QR decode test. Needs JDK + zxing-core.jar
# (ZXING_JAR env, else workspace toolchain copy).
set -e
cd "$(dirname "$0")/.."
JAR="${ZXING_JAR:-$HOME/workspace/.toolchain/zxing-core.jar}"
JAVAC="${JAVAC:-javac}"; JAVA="${JAVA:-java}"
command -v "$JAVAC" >/dev/null || JAVAC="$HOME/workspace/.toolchain/jdk-17.0.21.1+2/bin/javac"
command -v "$JAVA" >/dev/null || JAVA="$HOME/workspace/.toolchain/jdk-17.0.21.1+2/bin/java"
OUT="$(mktemp -d)"
"$JAVAC" -cp "$JAR" -d "$OUT" tests/QrDecodeTest.java
"$JAVA" -cp "$OUT:$JAR" QrDecodeTest
