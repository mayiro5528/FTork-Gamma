# FTork-Gamma 번역 재설계 · 인계 문서

> 이 문서만 읽으면 어떤 Claude Code 세션(휴대폰·PC·웹)에서든 이어서 작업할 수 있게 정리했어요.
> 브랜치: `feature/gemini-live-listen` (main 에는 아직 합치지 않음)
> 마지막 갱신: 2026-12-13

## 0. 새 세션에서 시작하는 법

1. Claude Code 에서 저장소 `mayiro5528/FTork-Gamma` 를 열고 브랜치 `feature/gemini-live-listen` 으로 바꿔요.
2. "docs/HANDOFF.md 읽고 이어서 해줘"라고 말하면 돼요.
3. 지킬 것
   - main 에 바로 올리지 않기, 릴리스는 사용자 확인 후에만.
   - 참고 앱(MT5UREA, "MT 울트라") 코드는 복사하지 않고 방식만 참고해요.
   - 사용자 키·개인정보는 커밋하지 않아요.
   - 사용자는 한국어로 대화해요.

## 1. 목표

FTork-Gamma(안드로이드 번역 앱, 패키지 `com.ftork.gamma`)의 **듣기(상대 말 자막 번역)**와 **실시간 대화**가 잘 안 들리고 번역이 엉성한 문제를 뿌리부터 고쳐요.
잘 동작하는 참고 앱 MT5UREA v2.17 의 방식(Gemini Live 번역)을 분석해서 FTork 구조에 맞게 다시 만들어요.

- 분석 보고서(v2, 상세): https://claude.ai/artifact/9UujY4Rkbit2Vh9XZfT68i

## 2. 분석 요약 (왜 갈아엎나)

FTork 의 원래 구조는 세 겹이에요. `assets/index.html`(예전 FTalk Beta 화면) + `assets/ftolk-g.js`(덧붙임) + `FriendlyBridge.kt`(JS ↔ 안드로이드).

문제의 뿌리는 다섯 가지예요.
1. 화면(JS)이 말 한 덩어리마다 휴대폰 음성 인식기를 껐다 켜요. 그 사이에 한 말과 첫마디가 사라져요.
2. 실시간 대화에서 양방향 인식이 안 되는 휴대폰은 2.5초마다 언어를 번갈아 들어요.
3. 기기 내 양방향 인식 + 시간 상수 9개짜리 문장 나누기(SentenceSegmenter)가 불안정해요.
4. 번역이 조각마다 ML Kit / Google v2 로 따로 돌아요. 앞뒤 맥락도, 인식 오류 바로잡기도, 베트남 남북 말투 구분도 없어요.
5. 앞단 서비스가 없어서 화면이 꺼지면 끊기고, 번역 음성이 다시 마이크로 들어가요.

MT5 는 이렇게 해요.
- Gemini Live 웹소켓의 `translationConfig` 를 써요.
- 자체 AudioRecord 로 16kHz 소리를 100ms 조각으로 계속 보내요.
- 1.6초 동안 새 글자가 없으면 줄을 확정해요.
- 서버가 goAway(곧 끊김)를 보내면 새 연결로 교대해요.
- 앞단 서비스와 웨이크락으로 화면이 꺼져도 버텨요.
- 실패하면 기본 인식으로 돌아가요.

**핵심 발견:** `index.html` 에는 원래 "스트림" 통로(`FriendlyNative.streamStart/streamStop`, 이벤트 start/partial/pair/notice/error/end)가 있었는데, 안드로이드 쪽이 구현되지 않은 채였어요. 이번에 그 통로를 Gemini Live 로 구현해서 화면은 거의 손대지 않고 엔진만 바꿨어요.

## 3. 지금까지 한 일 (이 브랜치)

| 파일 | 내용 |
|---|---|
| `live/LiveProtocol.kt` | Live 번역 setup/소리/응답 메시지 (순수 Kotlin) |
| `live/LiveSession.kt` | 웹소켓 연결 하나(목표 언어 하나). goAway 이면 새 연결을 미리 열고 교대해요. 갑자기 끊기면 1분에 3번까지 다시 연결해요. 처음 연결이 안 되면 다음 후보 모델로 바꿔요. 키 오류는 바로 멈춰요. |
| `live/LineAssembler.kt` | 줄 확정 규칙. 1.6초 조용하면 확정해요. 번역이 늦으면 최대 10초 기다려요. 말하는 언어가 바뀌면 줄을 끊되, 늦게 온 번역은 앞 줄에 붙여요. |
| `live/LiveEngine.kt` | 마이크 하나를 여러 연결에 나눠 보내요(듣기 1개, 대화 2개: 목표 ko / vi, echo 끔). 지연을 재고, 서버가 멈추면 알려요. |
| `speech/MicCapture.kt` | 자체 AudioRecord(VOICE_RECOGNITION, 16kHz, 100ms). TTS 중에는 음소거해요. 시험용 가짜 입력(feedFrom)도 있어요. |
| `data/KeyVault.kt` | 키스토어 AES-GCM 으로 키를 암호화해 저장해요. |
| `data/UsageMeter.kt` | 하루 사용 시간과 한도 |
| `ai/GeminiClient.kt` | Gemini 글 모델 호출, 모델 목록, 속도 측정, 모델 대체(아직 화면 번역에는 안 씀) |
| `service/ListenService.kt` | 마이크 앞단 서비스 + 웨이크락(최대 3시간) |
| `FriendlyBridge.kt` | streamStart/streamStop 구현, 설정(getConfig/setLive/saveKey("gemini")/testCloud("gemini")), 실패 시 `ftolkLiveFallback` 호출, TTS 중 음소거 |
| `MainActivity.kt` | adb 측정: `--es live_bench <파일> --es live_targets ko` |
| `assets/ftolk-g.js` | 듣기·실시간 대화에서 스트림 길을 쓰게 해요(`useStream/useRealtime` 덮어쓰기). Gemini 설정 칸, 실패 시 기존 방식으로 자동 재시작, 상태 문구를 추가했어요. |
| `AndroidManifest.xml`, `build.gradle.kts` | FGS·웨이크락·알림 권한, ListenService, OkHttp 4.12.0 |

동작 요약
- **듣기**: 연결 1개, 목표 = 내 언어(ko).
- **실시간 대화**: 연결 2개(ko, vi)에 같은 소리를 보내요. 이미 목표 언어인 말은 그 연결이 조용히 넘어가요. 그래서 누가 말해도 맞는 쪽으로만 번역돼요.
- **눌러 말하기**: 기존 방식 그대로예요(다음 단계에서 Gemini 글 번역 적용 예정).
- **실패하면**: 키가 없거나, 꺼져 있거나, 오늘 한도를 넘었거나, 한 줄도 못 받고 끊기면 기존 휴대폰 음성 인식으로 자동 전환해요.

## 4. 설정과 권장값

| 설정 | 기본값 | 권장 |
|---|---|---|
| Gemini 실시간 번역 켜기 | 켬 | 켬 |
| Gemini API 키 | 없음 | **결제를 연결한 프로젝트의 키**. 무료 등급은 번역이 1분 넘게 밀리는 사례가 보고돼 있어요. |
| 실시간 번역 모델 | `gemini-3.5-live-translate-preview` | 공식 문서 기준 이름이에요. 바뀌면 여기서 고쳐요(코드 후보 2순위: `gemini-4-live-translate`). |
| 글 번역·사진 모델 | `gemini-3.5-flash-lite` | 빠르고 싸요. |
| 하루 사용 한도(분) | 0(제한 없음) | 처음엔 60분 정도로 두고 요금을 확인해요. |

비용 메모: 실시간 대화는 연결이 2개라 듣기보다 비용이 두 배쯤 들어요.

## 5. 조사로 확인한 위험과 대응

출처: Gemini API 문서(Context7), discuss.ai.google.dev 사용자 측정 글.

1. **연결 수명 약 10분.** 9분쯤 goAway 가 오고 10분쯤 끊겨요. 교대 로직으로 대응했고, 가짜 서버 시험을 통과했어요.
2. **세션 15분 제한**(압축 없이 소리만). 10분마다 새 세션으로 교대하니 걸리지 않아요. 세션 재개(sessionResumption)는 쓰지 않아요. 사용자 측정에서 성공률이 98%에서 65%로 떨어졌다는 보고가 있어요.
3. **서버가 조용히 멈춤(8~51초).** 연결은 살아 있는데 번역이 안 오다가 몰아서 와요. 대응은 두 가지예요.
   - 10초 넘게 번역이 없으면 "번역이 늦어지고 있어요" 알림을 띄워요.
   - 원문만 있는 줄은 번역을 10초까지 기다려요.
4. **연결 직후 다시 열면 느림.** 닫은 지 약 1초 만에 새 세션을 열면 첫 응답이 10~12초 걸리고, 12초 간격이면 4~5초 걸린다는 보고가 있어요. 그래서 앱을 껐다 켤 때 연결을 깔끔하게 닫아요(AUDIO_END + close 1000).
5. **무료 등급 지연.** 위 4번 표의 키 권장 참고.
6. **에코.** 번역을 휴대폰 음성으로 읽는 동안 마이크를 음소거해요. 스피커 소리가 크면 그래도 새어 들어갈 수 있으니 실기기에서 확인해야 해요.
7. **안드로이드 14 이상 앞단 서비스.** 마이크 FGS 는 화면이 켜진 상태(사용 중)에서 시작해야 해요. 지금은 시작 버튼을 누를 때 시작하니 괜찮아요. 실기기에서 확인해야 해요.
8. **대화 모드 연결 2개 방식은 실기기 검증 전이에요.** 언어 감지가 섞이면 줄이 엉킬 수 있어요. 안 되면 대안 B(Live 한 방향 + 눌러 말하기)로 바꿔요.

## 6. 시험 현황

| 시험 | 결과 |
|---|---|
| 단위 테스트(LineAssembler, LiveProtocol) 12개 | 통과 |
| 새 코드 컴파일 점검(kotlinc + android-all) | 통과. 전체 APK 빌드는 이 환경에 Android SDK 가 없어 못 했어요. |
| 가짜 Gemini 서버 시험(`tools/livetest`): 정상, goAway 교대, 갑자기 끊김, 계속 끊김(3번 뒤 멈춤), 잘못된 모델(다음 후보로), 잘못된 키(바로 멈춤), 서버 지연, 양방향 대화 | 모두 기대대로 동작 |
| 웹 화면 시험(`tools/webtest`, 가짜 앱 연결 + 크롬): 설정 칸, 키 저장·테스트, 듣기 자막, 실시간 대화, 실패 시 자동 전환, 지연 알림, 눌러 말하기는 기존 방식 유지 | 통과, 화면 오류 0건 |
| 실기기(휴대폰) | **아직 안 함** |

시험에서 찾아서 고친 것
- 번역이 1.6초보다 늦게 오면 원문과 번역이 다른 줄로 쪼개졌어요. 이제 번역을 기다려요.
- 언어가 바뀌는 순간 앞 줄이 통째로 사라졌어요. 이제 줄을 나누고 번역을 앞 줄에 붙여요.
- 지연 측정이 말할 때마다 처음부터 다시 재져서 서버 멈춤을 못 잡았어요. 고쳤어요.
- 실시간 대화 상태 문구가 예전 "번갈아 듣기" 문구로 나왔어요. 고쳤어요.

## 7. 다음 단계 (순서대로)

1. 사용자와 시안 검토: 설정 칸 위치와 문구, 권장값.
2. 실기기 시험. 사용자가 가능할 때 해요.
   - `./gradlew assembleDebug` 로 빌드해서 설치해요.
   - 설정 > Gemini 칸에서 키를 넣고 연결 테스트를 해요.
   - 듣기와 실시간 대화를 써 봐요.
   - adb 측정: `adb shell am start -n com.ftork.gamma/.MainActivity --es live_bench <녹음파일> --es live_targets ko`
3. 눌러 말하기에 Gemini 글 번역(GeminiTranslator)을 적용해요. 앞 3~5턴 맥락, 인식 오류 바로잡기, 베트남 남북 말투와 존댓말을 반영해요.
4. BasicEngine: 키가 없을 때 쓰는 기본 방식을 앱 안 반복 인식으로 다듬어요(MT5 Basic 방식).
5. 정리: LiveMic, CloudSpeech, Missed*, SentenceSpans, SentenceSegmenter, 예전 양방향 경로, 필요 없어진 JS 덧붙임을 걷어내요.
6. 사진 AI와 비서 기능.

## 8. 빌드·시험 방법

- **앱 빌드:** Android Studio 또는 `./gradlew assembleDebug`(Android SDK 필요).
- **단위 테스트:** `./gradlew testDebugUnitTest`
- **가짜 서버 엔진 시험:** `tools/livetest/run.sh "normal ko 9"`
  - 상황은 normal, goaway, drop, dropalways, badmodel, badkey, stall 중에서 골라요.
  - 목표는 `ko` 또는 `ko,vi` 예요.
  - LIBS 폴더에 android-all(robolectric), okhttp 4.12.0, okio-jvm 3.6.0, json 20240303 jar 가 필요해요. python `websockets` 도 필요해요. 자세한 건 스크립트 머리말을 봐요.
- **웹 화면 시험:**
  ```
  cd tools/webtest
  npm i puppeteer-core@23
  CHROME=/path/to/chrome node run.js
  ```
  화면 캡처는 `tools/webtest/shots/` 에 저장돼요. 가짜 앱 연결은 `stub.js` 이고, `__S.scenario` 를 `ok`, `fail`, `stall` 로 바꿔 상황을 고를 수 있어요.
