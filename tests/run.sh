#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -x "$HOME/workspace/android-toolchain/jdk/bin/java" ]; then
  export PATH="$HOME/workspace/android-toolchain/jdk/bin:$PATH"
fi
./fetch-deps.sh >/dev/null
mkdir -p build/test-classes
javac -encoding UTF-8 -cp tests/json.jar -d build/test-classes \
  src/com/defha/montaji/Project.java \
  src/com/defha/montaji/EditMath.java \
  tests/TestMain.java
java -cp build/test-classes:tests/json.jar com.defha.montaji.TestMain
