#!/usr/bin/env bash
# 가짜 Gemini Live 서버로 LiveEngine 을 PC(JVM)에서 돌려 보는 시험.
# 필요: kotlinc, java, python3 + websockets, 그리고 jar 들 (LIBS 폴더):
#   android-all (robolectric), okhttp-4.12.0, okio-jvm-3.6.0, json-20240303
# 사용: LIBS=~/libs KOTLINC=kotlinc ./run.sh "normal ko 9"   (상황: normal goaway drop dropalways badmodel badkey stall / 목표: ko 또는 ko,vi / 초)
set -e
cd "$(dirname "$0")"
M=../../app/src/main/java/com/ftork/gamma
: "${LIBS:?LIBS 폴더를 지정하세요}"; KOTLINC=${KOTLINC:-kotlinc}
AA=$(ls "$LIBS"/android-all*.jar | head -1)
rm -rf out && mkdir out
javac -d out stub/android/os/SystemClock.java stub/android/util/Base64.java
"$KOTLINC" -nowarn -cp "$AA:$LIBS/okhttp-4.12.0.jar:$LIBS/okio-jvm-3.6.0.jar:$LIBS/json-20240303.jar" Drive.kt $M/live/*.kt $M/speech/MicCapture.kt -d out
STD=$(dirname "$(readlink -f "$(command -v "$KOTLINC")")")/../lib/kotlin-stdlib.jar
python3 -u server.py > server.log 2>&1 & SP=$!; sleep 1
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "out:$LIBS/json-20240303.jar:$LIBS/okhttp-4.12.0.jar:$LIBS/okio-jvm-3.6.0.jar:$STD:$AA" DriveKt $1 || true
kill $SP; echo "--- server"; cat server.log
