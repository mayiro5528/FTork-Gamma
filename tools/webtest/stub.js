(() => {
  const S = { gemKey: '', liveEnabled: true, liveModel: 'gemini-3.5-live-translate-preview', textModel: 'gemini-3.5-flash-lite', limit: 60, todaySec: 754, broken: '', scenario: 'ok', calls: [] };
  window.__S = S;
  const ev = (id, k, p) => window.friendlyNativeSpeechEvent(id, k, p);
  const J = JSON.stringify;
  const timers = {};
  function later(id, ms, fn) { (timers[id] = timers[id] || []).push(setTimeout(fn, ms)); }
  const scriptListen = [
    [900, 'partial', { text: 'Xin chào anh,', result: '', from: 'vi', to: 'ko' }],
    [1300, 'partial', { text: 'Xin chào anh, hôm nay trời đẹp quá.', result: '안녕하세요,', from: 'vi', to: 'ko' }],
    [1700, 'partial', { text: 'Xin chào anh, hôm nay trời đẹp quá.', result: '안녕하세요, 오늘 날씨 정말 좋네요.', from: 'vi', to: 'ko' }],
    [3300, 'pair', { from: 'vi', to: 'ko', text: 'Xin chào anh, hôm nay trời đẹp quá.', result: '안녕하세요, 오늘 날씨 정말 좋네요.' }],
    [4200, 'partial', { text: 'Anh muốn đi ăn phở', result: '쌀국수 먹으러', from: 'vi', to: 'ko' }],
    [5600, 'pair', { from: 'vi', to: 'ko', text: 'Anh muốn đi ăn phở không?', result: '쌀국수 먹으러 가실래요?' }],
  ];
  const scriptLive = [
    [900, 'partial', { text: 'Xin chào anh, hôm nay trời đẹp quá.', result: '안녕하세요, 오늘 날씨', from: 'vi', to: 'ko' }],
    [2600, 'pair', { from: 'vi', to: 'ko', text: 'Xin chào anh, hôm nay trời đẹp quá.', result: '안녕하세요, 오늘 날씨 정말 좋네요.' }],
    [3300, 'partial', { text: '네, 정말 좋네요. 같이 산책할까요?', result: 'Vâng, đẹp thật.', from: 'ko', to: 'vi' }],
    [5000, 'pair', { from: 'ko', to: 'vi', text: '네, 정말 좋네요. 같이 산책할까요?', result: 'Vâng, đẹp thật. Mình đi dạo cùng nhau nhé?' }],
    [5600, 'pair', { from: 'vi', to: 'ko', text: 'Được, đi thôi!', result: '좋아요, 가요!' }],
  ];
  const N = {
    getConfig: () => J({ stt: 'android', translate: 'mlkit', realtime: false, whisperInstalled: true, hasOpenaiKey: false, hasGoogleKey: false, googleKey: '', package: 'com.ftork.gamma', sha1: 'AB:CD',
      speechService: 'Google 음성 인식', cloudSpeech: false, hasGeminiKey: !!S.gemKey, geminiKey: S.gemKey ? S.gemKey.slice(0, 6) + '…' + S.gemKey.slice(-4) : '',
      liveEnabled: S.liveEnabled, liveModel: S.liveModel, textModel: S.textModel, liveLimit: S.limit, liveTodaySec: S.todaySec,
      liveReady: N.liveReady(), liveBroken: S.broken }),
    liveReady: () => S.liveEnabled && !S.broken && !!S.gemKey && !(S.limit && S.todaySec >= S.limit * 60),
    saveKey: (k, v) => { S.calls.push('saveKey ' + k); if (k === 'gemini') { S.gemKey = v; S.broken = ''; } },
    setLive: j => { const o = JSON.parse(j); S.calls.push('setLive ' + j); if ('enabled' in o) { S.liveEnabled = o.enabled; S.broken = ''; } if (o.model) S.liveModel = o.model; if (o.textModel) S.textModel = o.textModel; if ('limit' in o) S.limit = o.limit; },
    testCloud: k => { S.calls.push('testCloud ' + k); setTimeout(() => window.friendlyNativeAi && window.friendlyNativeAi('test', J({ message: '연결 성공 · Gemini 글 모델 (gemini-3.5-flash-lite, 612ms): 안녕하세요 → Xin chào\n연결 성공 · Gemini 실시간 번역 (gemini-3.5-live-translate-preview, 840ms)' })), 600); },
    streamStart: (id, o) => {
      o = JSON.parse(o); S.calls.push('streamStart ' + J(o));
      if (S.scenario === 'fail') { later(id, 1500, () => { S.broken = '연결하지 못했어요 · 닫힘 1008'; ev(id, 'end', ''); window.ftolkLiveFallback(S.broken); }); return; }
      later(id, 400, () => ev(id, 'start', ''));
      if (S.scenario === 'stall') { later(id, 1200, () => ev(id, 'notice', '번역이 늦어지고 있어요 (Gemini 서버 지연) · 곧 몰아서 나와요')); return; }
      const script = o.outputs.length > 1 ? scriptLive : scriptListen;
      for (const [ms, k, p] of script) later(id, ms, () => ev(id, k, J(p)));
    },
    streamStop: id => { S.calls.push('streamStop'); (timers[id] || []).forEach(clearTimeout); setTimeout(() => ev(id, 'end', ''), 200); },
    startRecognition: (id) => { S.calls.push('OLD startRecognition'); setTimeout(() => window.friendlyNativeSpeechEvent(id, 'start', ''), 100); },
    speak: () => {}, stopSpeaking: () => {},
  };
  window.FriendlyNative = new Proxy(N, { get: (t, k) => (k in t ? t[k] : (typeof k === 'string' ? (() => '') : undefined)) });
})();
