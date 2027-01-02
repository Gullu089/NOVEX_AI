(() => {
  'use strict';

  const bridge = window.NovexAndroid || null;
  let currentState = {
    poweredOn: false,
    serviceRunning: false,
    voiceState: 'OFFLINE',
    detectedLanguage: 'en',
    partialTranscript: '',
    statusDetail: 'System Standby — Disconnected',
    audioLevel: 0,
    codeBlackActive: false,
    codeBlackTapCount: 0,
    telemetry: null,
    weather: { available: false },
    memories: [],
    messages: [],
    config: {}
  };

  let mapZoom = 13;
  let lastMapKey = '';
  let toastTimer = null;
  let lastMessageCount = -1;
  let lastMemoryCount = -1;

  // Strictly real telemetry only — zero fabricated seed values
  const cpuHistory = [];
  const ramHistory = [];
  const reducedMotion = Boolean(
    window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );

  const $ = (id) => document.getElementById(id);

  // Initialize modular 3D holographic core (Three.js + graceful Canvas2D fallback)
  const holoCore = (typeof window.NovexHoloCore === 'function')
    ? new window.NovexHoloCore($('reactorCanvas'))
    : null;

  // Initialize dual-profile local voice engine (ATLAS & NOVA, zero paid APIs)
  const doomVoice = (typeof window.NovexDoomVoiceEngine === 'function')
    ? new window.NovexDoomVoiceEngine({
        onVoicesUpdated: (status) => {
          if ($('voiceSelectedStatus')) $('voiceSelectedStatus').textContent = status.selectionNote;
          if ($('voiceDspStatus')) $('voiceDspStatus').textContent = status.dspPipelineNote;
          if ($('atlasVoiceNote')) $('atlasVoiceNote').textContent = status.atlasNote || '';
          if ($('novaVoiceNote')) $('novaVoiceNote').textContent = status.novaNote || '';
        },
        onStateChange: (vs) => {
          if (vs && vs.speaking) {
            setVisualVoiceState('SPEAKING', 0.65);
          } else if (vs && !vs.speaking && currentState.voiceState === 'SPEAKING') {
            setVisualVoiceState(currentState.poweredOn ? 'IDLE' : 'OFFLINE', 0);
          }
          if (vs && vs.error) showToast(vs.error);
        }
      })
    : null;

  // Web Audio API live waveform analyzer (unlocks after user interaction)
  let waveCtx = null;
  let waveAnalyser = null;
  let waveData = null;

  async function enableWebAudioMicVisualizer() {
    if (waveAnalyser || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return;
    try {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      if (!waveCtx) waveCtx = new AC();
      if (waveCtx.state === 'suspended') await waveCtx.resume();
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const src = waveCtx.createMediaStreamSource(stream);
      waveAnalyser = waveCtx.createAnalyser();
      waveAnalyser.fftSize = 64;
      waveData = new Uint8Array(waveAnalyser.frequencyBinCount);
      src.connect(waveAnalyser);
    } catch (_err) {
      // Graceful fallback to amplitude-driven waveform when mic stream is unavailable
    }
  }

  ['click', 'touchstart'].forEach((evt) => {
    window.addEventListener(evt, () => {
      if (doomVoice) doomVoice.unlockFromGesture();
    }, { once: true, passive: true });
  });

  function mapToFiveState(rawState, poweredOn, codeBlackActive) {
    if (codeBlackActive || !poweredOn) return 'OFFLINE';
    if (rawState === 'LISTENING') return 'LISTENING';
    if (rawState === 'PROCESSING' || rawState === 'THINKING') return 'THINKING';
    if (rawState === 'SPEAKING') return 'SPEAKING';
    return 'IDLE';
  }

  function setVisualVoiceState(visualState, level = 0) {
    document.body.setAttribute('data-state', visualState);
    $('coreStatusLabel').textContent = visualState === 'OFFLINE' ? 'DISCONNECTED' : visualState;
    $('reactorSub').textContent = currentState.codeBlackActive
      ? 'CODE BLACK'
      : visualState === 'OFFLINE' ? 'DISCONNECTED' : visualState;
    const theme = (currentState.config && currentState.config.hudTheme) || 'cyan_neural';
    if (holoCore) holoCore.setState(visualState, level, theme);
  }

  function showToast(msg) {
    const el = $('hudToast');
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { el.hidden = true; }, 2200);
  }

  // Live Clock & Date
  function updateClock() {
    if (document.hidden) return;
    const now = new Date();
    const hh = String(now.getHours()).padStart(2, '0');
    const mm = String(now.getMinutes()).padStart(2, '0');
    const ss = String(now.getSeconds()).padStart(2, '0');
    $('clockDisplay').textContent = `${hh}:${mm}:${ss}`;
    $('dateDisplay').textContent = now.toLocaleDateString('en-US', {
      weekday: 'short', day: '2-digit', month: 'short', year: 'numeric'
    }).toUpperCase();
  }
  updateClock();
  setInterval(updateClock, 1000);

  // Browser Battery (shown ONLY when real data is exposed by device/browser)
  if (navigator.getBattery) {
    navigator.getBattery().then((batt) => {
      const paint = () => {
        if (!currentState.telemetry && typeof batt.level === 'number' && batt.level >= 0) {
          const pct = Math.round(batt.level * 100);
          $('topBattChip').textContent = batt.charging ? `BATT ⚡${pct}%` : `BATT ${pct}%`;
          $('topBattChip').hidden = false;
        }
      };
      paint();
      batt.addEventListener('levelchange', paint);
      batt.addEventListener('chargingchange', paint);
    }).catch(() => {});
  }
  if (!currentState.telemetry && typeof navigator.onLine === 'boolean') {
    $('netChip').textContent = navigator.onLine ? 'ONLINE' : 'OFFLINE';
  }
  window.addEventListener('online', () => { if (!currentState.telemetry) $('netChip').textContent = 'ONLINE'; });
  window.addEventListener('offline', () => { if (!currentState.telemetry) $('netChip').textContent = 'OFFLINE'; });

  // Sparkline renderer for CPU & RAM
  function drawSparkline(canvasId, series, strokeHex) {
    const c = $(canvasId);
    if (!c || !series.length) return;
    const ctx = c.getContext('2d');
    const w = c.width;
    const h = c.height;
    ctx.clearRect(0, 0, w, h);
    if (series.length < 2) return;
    const step = w / (series.length - 1);
    ctx.strokeStyle = strokeHex;
    ctx.lineWidth = 1.8;
    ctx.lineCap = 'round';
    ctx.beginPath();
    series.forEach((v, i) => {
      const x = i * step;
      const y = h - (Math.max(0, Math.min(100, v)) / 100) * (h - 2) - 1;
      if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    });
    ctx.stroke();
    ctx.strokeStyle = 'rgba(255,255,255,0.12)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(0, h - 1);
    ctx.lineTo(w, h - 1);
    ctx.stroke();
  }

  // Animated Web Audio / amplitude-synced horizontal waveform loop
  let wavePhase = 0;
  let waveRaf = null;
  function drawWaveform() {
    waveRaf = null;
    if (document.hidden) return;
    const c = $('waveformCanvas');
    if (c) {
      const ctx = c.getContext('2d');
      const w = c.width;
      const h = c.height;
      ctx.clearRect(0, 0, w, h);
      const vs = document.body.getAttribute('data-state') || 'OFFLINE';
      const bars = 34;
      const slot = w / bars;
      const bw = Math.max(2, slot * 0.52);
      const cy = h / 2;
      let rms = Number(currentState.audioLevel || 0);

      if (waveAnalyser && waveData && vs === 'LISTENING') {
        waveAnalyser.getByteFrequencyData(waveData);
        let sum = 0;
        for (let i = 0; i < waveData.length; i++) sum += waveData[i];
        rms = Math.max(rms, (sum / waveData.length) / 200);
      }

      if (!reducedMotion) {
        wavePhase += (vs === 'THINKING' ? 0.14 : vs === 'SPEAKING' ? 0.11 : 0.06);
      }

      for (let i = 0; i < bars; i++) {
        const cf = 1 - Math.abs((i - (bars - 1) / 2) / (bars / 2));
        const env = cf * cf;
        let amp = 0.08;
        if (vs === 'IDLE') amp = reducedMotion ? 0.14 : 0.14 + Math.abs(Math.sin(wavePhase + i * 0.35)) * 0.18 * env;
        else if (vs === 'LISTENING') amp = 0.12 + rms * Math.abs(Math.sin(wavePhase * 1.4 + i * 0.55)) * env;
        else if (vs === 'THINKING') amp = reducedMotion ? 0.28 : 0.22 + Math.abs(Math.sin(wavePhase * 2.1 + i * 0.7)) * 0.62 * env;
        else if (vs === 'SPEAKING') amp = 0.12 + rms * Math.abs(Math.sin(wavePhase * 1.8 + i * 0.6)) * env;

        const bh = Math.max(2.5, amp * h * 0.9);
        const x = i * slot + (slot - bw) / 2;
        const frac = i / (bars - 1);
        if (vs === 'OFFLINE') {
          ctx.fillStyle = 'rgba(214,40,57,0.45)';
        } else if (vs === 'THINKING') {
          ctx.fillStyle = `rgba(${Math.round(168 + frac * 50)},${Math.round(85 + frac * 95)},254,0.9)`;
        } else {
          ctx.fillStyle = `rgba(${Math.round(frac * 168)},${Math.round(240 - frac * 155)},${Math.round(255 - frac * 8)},0.9)`;
        }
        ctx.fillRect(x, cy - bh / 2, bw, bh);
      }
    }
    if (!reducedMotion) {
      waveRaf = requestAnimationFrame(drawWaveform);
    }
  }
  drawWaveform();

  document.addEventListener('visibilitychange', () => {
    if (document.hidden && waveRaf !== null) {
      cancelAnimationFrame(waveRaf);
      waveRaf = null;
    } else if (!document.hidden && waveRaf === null) {
      drawWaveform();
    }
  });

  // Weather & Map helpers
  function weatherGlyph(icon) {
    switch (icon) {
      case 'sun': return '☀';
      case 'moon': return '☾';
      case 'partly_cloudy': return '⛅';
      case 'cloud': return '☁';
      case 'rain': return '🌧';
      case 'snow': return '❄';
      case 'storm': return '⚡';
      default: return '◎';
    }
  }

  function latLonToTile(lat, lon, z) {
    const n = Math.pow(2, z);
    const x = Math.floor(((lon + 180) / 360) * n);
    const latRad = (lat * Math.PI) / 180;
    const y = Math.floor(((1 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2) * n);
    return { x, y };
  }

  function updateMap(lat, lon) {
    const key = `${lat.toFixed(3)}:${lon.toFixed(3)}:${mapZoom}`;
    if (key === lastMapKey) return;
    lastMapKey = key;
    const { x, y } = latLonToTile(lat, lon, mapZoom);
    $('mapTileLayer').style.backgroundImage = `url("https://tile.openstreetmap.org/${mapZoom}/${x}/${y}.png")`;
    $('mapCoords').textContent = `${lat.toFixed(2)}, ${lon.toFixed(2)}`;
  }

  function renderWeather(weather, unit) {
    if (!weather || !weather.available) {
      $('weatherIcon').textContent = '◎';
      $('weatherTemp').textContent = unit === 'F' ? '--°F' : '--°C';
      $('weatherLocation').textContent = (weather && weather.locationLabel) || 'GPS Offline';
      return;
    }
    const rawC = Number(weather.temperatureC || 0);
    const tempVal = unit === 'F' ? Math.round((rawC * 9) / 5 + 32) : Math.round(rawC);
    $('weatherIcon').textContent = weatherGlyph(weather.conditionIcon);
    $('weatherTemp').textContent = `${tempVal}°${unit}`;
    $('weatherLocation').textContent = String(weather.locationLabel || 'Current Location');
    if (weather.latitude || weather.longitude) {
      updateMap(Number(weather.latitude), Number(weather.longitude));
    }
  }

  function renderTelemetry(t) {
    if (!t) return;
    const rawCpu = Number(t.cpuPercent);
    const rawRam = Number(t.ramPercent);
    const rawBatt = Number(t.batteryPercent);
    const rawTemp = Number(t.batteryTempC);

    if (Number.isFinite(rawCpu) && rawCpu >= 0) {
      cpuHistory.push(Math.max(0, Math.min(100, rawCpu)));
      if (cpuHistory.length > 20) cpuHistory.shift();
      $('cpuVal').textContent = `${Math.round(rawCpu)}%`;
    } else {
      $('cpuVal').textContent = t.cpuSource === 'calibrating' ? 'CAL' : 'N/A';
    }

    if (Number.isFinite(rawRam) && rawRam >= 0) {
      ramHistory.push(Math.max(0, Math.min(100, rawRam)));
      if (ramHistory.length > 20) ramHistory.shift();
      $('ramVal').textContent = `${Math.round(rawRam)}%`;
    } else {
      $('ramVal').textContent = 'N/A';
    }

    $('ramUsedLabel').textContent = (Number(t.ramTotalMb) > 0) ? `${t.ramUsedMb} MB` : 'UNAVAIL';
    $('tempVal').textContent = (Number.isFinite(rawTemp) && rawTemp >= 0) ? `${rawTemp.toFixed(1)}°C` : 'N/A';

    if (Number.isFinite(rawBatt) && rawBatt >= 0) {
      $('topBattChip').textContent = t.isCharging ? `BATT ⚡${Math.round(rawBatt)}%` : `BATT ${Math.round(rawBatt)}%`;
      $('topBattChip').hidden = false;
    } else {
      $('topBattChip').hidden = true;
    }

    $('netChip').textContent = String(t.networkType || 'OFFLINE');
    const activeProfile = (doomVoice && doomVoice.config.profile) || (currentState.config && currentState.config.voiceProfile) || 'atlas';
    $('coreModeLabel').textContent = `VOICE: ${String(activeProfile).toUpperCase()}`;

    drawSparkline('cpuSpark', cpuHistory, '#00f0ff');
    drawSparkline('ramSpark', ramHistory, '#a855f7');

    const grid = $('sysInfoGrid');
    if (grid && !$('settingsModal').hidden) {
      grid.textContent = '';
      const entries = [
        ['DEVICE', t.deviceModel || 'Unavailable'],
        ['OS', t.androidVersion || 'Unavailable'],
        ['CPU', (Number.isFinite(rawCpu) && rawCpu >= 0) ? `${Math.round(rawCpu)}% (${t.cpuCores || '?'} cores)` : (t.cpuSource === 'calibrating' ? 'Calibrating…' : 'Unavailable')],
        ['RAM', (Number(t.ramTotalMb) > 0) ? `${t.ramUsedMb} / ${t.ramTotalMb} MB` : 'Unavailable'],
        ['BATTERY', (Number.isFinite(rawBatt) && rawBatt >= 0) ? `${Math.round(rawBatt)}%${(Number.isFinite(rawTemp) && rawTemp >= 0) ? ` · ${rawTemp.toFixed(1)}°C` : ''}` : 'Unavailable'],
        ['STORAGE', (Number(t.storageTotalGb) > 0) ? `${t.storageUsedGb} / ${t.storageTotalGb} GB` : 'Unavailable'],
        ['SERVICE', currentState.serviceRunning ? 'ACTIVE (FGS)' : 'STOPPED'],
        ['3D ENGINE', holoCore ? holoCore.getRendererMode().toUpperCase() : 'OFF'],
        ['NETWORK', t.networkType || 'OFFLINE'],
        ['LOCATION', (currentState.weather && currentState.weather.available) ? String(currentState.weather.locationLabel || 'Available') : 'Unavailable']
      ];
      entries.forEach(([k, v]) => {
        const card = document.createElement('div');
        card.className = 'sys-stat';
        const ke = document.createElement('div');
        ke.className = 'sys-stat-k';
        ke.textContent = k;
        const ve = document.createElement('div');
        ve.className = 'sys-stat-v';
        ve.textContent = String(v);
        card.appendChild(ke);
        card.appendChild(ve);
        grid.appendChild(card);
      });
    }
  }

  function renderMessages(msgs) {
    if (!Array.isArray(msgs)) return;
    if (msgs.length === lastMessageCount && msgs.length > 0) return;
    lastMessageCount = msgs.length;
    const list = $('messagesList');
    list.textContent = '';
    if (msgs.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'msg-bubble msg-assistant';
      empty.textContent = 'Ready. Tap the microphone orb for voice or type a command below.';
      list.appendChild(empty);
      $('latestMsgPreview').textContent = 'Tap microphone to activate NOVEX.';
      return;
    }
    msgs.slice(-60).forEach((m) => {
      const b = document.createElement('div');
      b.className = `msg-bubble msg-${m.role === 'user' ? 'user' : m.role === 'system' ? 'system' : 'assistant'}`;
      b.textContent = String(m.content || '');
      list.appendChild(b);
    });
    list.scrollTop = list.scrollHeight;
    $('latestMsgPreview').textContent = String(msgs[msgs.length - 1].content || '').replace(/\s+/g, ' ');
  }

  function renderMemories(mems) {
    if (!Array.isArray(mems)) return;
    if (mems.length === lastMemoryCount) return;
    lastMemoryCount = mems.length;
    const container = $('memoryList');
    container.textContent = '';
    if (mems.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'memory-item';
      const txt = document.createElement('span');
      txt.className = 'memory-text';
      txt.textContent = 'No saved memories yet. Say "Remember that…" or add one above.';
      empty.appendChild(txt);
      container.appendChild(empty);
      return;
    }
    mems.forEach((mem) => {
      const row = document.createElement('div');
      row.className = 'memory-item';
      const wrap = document.createElement('div');
      wrap.className = 'memory-text';
      const cat = document.createElement('div');
      cat.className = 'memory-cat';
      cat.textContent = String(mem.category || 'fact');
      const content = document.createElement('div');
      content.textContent = String(mem.content || '');
      wrap.appendChild(cat);
      wrap.appendChild(content);

      const del = document.createElement('button');
      del.className = 'memory-del';
      del.type = 'button';
      del.textContent = '✕';
      del.setAttribute('aria-label', 'Delete memory');
      del.addEventListener('click', () => {
        if (bridge) bridge.deleteMemory(Number(mem.id));
        lastMemoryCount = -1;
      });

      row.appendChild(wrap);
      row.appendChild(del);
      container.appendChild(row);
    });
  }

  function syncConfigInputs(cfg) {
    if (!cfg) return;
    const validTheme = ['cyan_neural', 'purple_pulse', 'quantum_blue'].includes(cfg.hudTheme)
      ? cfg.hudTheme
      : 'cyan_neural';
    document.body.setAttribute('data-theme', validTheme);
    $('selectTheme').value = validTheme;
    $('orKeyStatus').textContent = cfg.openRouterKeyMasked ? `SET (${cfg.openRouterKeyMasked})` : 'NOT SET';

    const modelId = cfg.openRouterModel || 'openai/gpt-4o-mini';
    $('activeModelPill').textContent = modelId.includes('/') ? modelId.split('/')[1] : modelId;
    if ([...$('selectOpenRouterModel').options].some((o) => o.value === modelId)) {
      $('selectOpenRouterModel').value = modelId;
    }
    $('inputCustomModel').value = modelId;
    $('inputOpenRouterEndpoint').value = cfg.openRouterEndpoint || 'https://openrouter.ai/api/v1/chat/completions';
    $('selectLanguage').value = cfg.languageMode || 'auto';

    const profile = (cfg.voiceProfile === 'nova' || cfg.voiceProfile === 'atlas')
      ? cfg.voiceProfile
      : ((doomVoice && doomVoice.config.profile) || 'atlas');
    const pitchOffset = Number(cfg.voicePitchOffset ?? (doomVoice ? doomVoice.config.pitchOffset : 0));
    const deepness = Number(cfg.voiceDeepness ?? 75);
    const bass = Number(cfg.voiceBass ?? 70);
    const speed = Number(cfg.speechSpeed ?? 0.92);
    const vol = Number(cfg.voiceVolume ?? 92);
    const fx = cfg.cinematicFxEnabled !== false;

    applyProfileUi(profile);
    $('rangePitchOffset').value = pitchOffset.toFixed(2);
    $('valPitchOffset').textContent = `${pitchOffset >= 0 ? '+' : ''}${pitchOffset.toFixed(2)}`;
    $('rangeDeepness').value = String(deepness);
    $('valDeepness').textContent = `${Math.round(deepness)}%`;
    $('rangeBass').value = String(bass);
    $('valBass').textContent = `${Math.round(bass)}%`;
    $('rangeSpeed').value = speed.toFixed(2);
    $('valSpeed').textContent = `${speed.toFixed(2)}x`;
    $('rangeVolume').value = String(vol);
    $('valVolume').textContent = `${Math.round(vol)}%`;
    $('toggleCinematicFx').checked = fx;
    $('rangeSensitivity').value = Number(cfg.voiceSensitivity || 7);
    $('valSensitivity').textContent = String(cfg.voiceSensitivity || 7);

    if (doomVoice) {
      doomVoice.updateConfig({ profile, pitchOffset, deepness, bass, speed, volume: vol / 100, cinematicFx: fx });
      const st = doomVoice.getVoiceStatus();
      if ($('voiceSelectedStatus')) $('voiceSelectedStatus').textContent = st.selectionNote;
      if ($('voiceDspStatus')) $('voiceDspStatus').textContent = st.dspPipelineNote;
      if ($('atlasVoiceNote')) $('atlasVoiceNote').textContent = st.atlasNote || '';
      if ($('novaVoiceNote')) $('novaVoiceNote').textContent = st.novaNote || '';
    }

    $('inputUserName').value = cfg.userName || '';
    $('toggleMemoryEnabled').checked = cfg.memoryEnabled !== false;
    $('selectWeatherUnit').value = cfg.weatherUnit || 'C';
    $('selectWeatherRefresh').value = String(cfg.weatherAutoRefreshMinutes || 15);
    $('toggleAutoListen').checked = cfg.autoStartListeningOnPowerOn !== false;
    $('toggleWakeLock').checked = cfg.wakeLockEnabled !== false;
    $('toggleCbSound').checked = cfg.codeBlackSoundEnabled !== false;
  }

  function applyProfileUi(profile) {
    const isNova = profile === 'nova';
    $('cardProfileAtlas').classList.toggle('active', !isNova);
    $('cardProfileNova').classList.toggle('active', isNova);
    document.querySelectorAll('.atlas-only').forEach((el) => {
      el.hidden = isNova;
    });
    if ($('labelDspToggle')) {
      $('labelDspToggle').textContent = isNova
        ? 'CLARITY DSP (LIGHT COMP & WARMTH)'
        : 'CINEMATIC DSP (EQ / SAT / COMP / REVERB)';
    }
    if ($('coreModeLabel')) {
      $('coreModeLabel').textContent = `VOICE: ${isNova ? 'NOVA' : 'ATLAS'}`;
    }
  }

  function applyState(incoming, forceConfigSync = false) {
    if (!incoming || typeof incoming !== 'object') return;
    currentState = {
      ...currentState,
      ...incoming,
      weather: incoming.weather !== undefined ? incoming.weather : currentState.weather,
      memories: incoming.memories !== undefined ? incoming.memories : currentState.memories,
      messages: incoming.messages !== undefined ? incoming.messages : currentState.messages,
      config: incoming.config !== undefined ? incoming.config : currentState.config
    };

    const visualState = mapToFiveState(currentState.voiceState, currentState.poweredOn, currentState.codeBlackActive);
    setVisualVoiceState(visualState, Number(currentState.audioLevel || 0));

    const micChip = $('micChip');
    if (micChip) {
      const micOn = currentState.poweredOn && visualState === 'LISTENING';
      micChip.textContent = micOn ? 'MIC ON' : 'MIC READY';
      micChip.classList.toggle('active', micOn);
    }

    const langMode = (currentState.config && currentState.config.languageMode) || 'auto';
    const detected = (currentState.detectedLanguage || 'en').toUpperCase();
    $('langBadge').textContent = langMode === 'auto' ? `${detected} / AUTO` : `${langMode.toUpperCase()} LOCK`;
    $('voiceStatusText').textContent = String(currentState.statusDetail || 'System Standby — Disconnected');
    $('partialCaption').textContent = String(currentState.partialTranscript || '');
    $('btnPower').classList.toggle('active', Boolean(currentState.poweredOn));
    $('btnStopInline').hidden = visualState !== 'SPEAKING';

    $('codeBlackOverlay').hidden = !currentState.codeBlackActive;
    const tapCount = Number(currentState.codeBlackTapCount || 0);
    $('cbTapDots').querySelectorAll('span').forEach((d, idx) => d.classList.toggle('lit', idx < tapCount));

    const unit = (currentState.config && currentState.config.weatherUnit) || 'C';
    if (incoming.weather !== undefined || forceConfigSync) renderWeather(currentState.weather, unit);
    if (incoming.telemetry !== undefined || forceConfigSync) renderTelemetry(currentState.telemetry);
    if (incoming.messages !== undefined || forceConfigSync) renderMessages(currentState.messages);
    if (incoming.memories !== undefined || forceConfigSync) renderMemories(currentState.memories);
    if (forceConfigSync && currentState.config) syncConfigInputs(currentState.config);
  }

  window.__novexUpdateState = (payload, forceConfigSync) => {
    try { applyState(payload, Boolean(forceConfigSync)); } catch (_e) {}
  };
  window.__novexToast = (message) => showToast(String(message || ''));
  window.__novexSetInsets = (topPx, bottomPx, leftPx, rightPx) => {
    const r = document.documentElement.style;
    r.setProperty('--safe-top', `${topPx}px`);
    r.setProperty('--safe-bottom', `${bottomPx}px`);
    r.setProperty('--safe-left', `${leftPx}px`);
    r.setProperty('--safe-right', `${rightPx}px`);
  };

  function openModal(tabName) {
    if (currentState.config) syncConfigInputs(currentState.config);
    lastMemoryCount = -1;
    renderMemories(currentState.memories);
    renderTelemetry(currentState.telemetry);
    switchTab(tabName || 'brain');
    $('settingsModal').hidden = false;
  }
  function closeModal() { $('settingsModal').hidden = true; }
  function switchTab(tabName) {
    document.querySelectorAll('.tab-btn').forEach((btn) => btn.classList.toggle('active', btn.dataset.tab === tabName));
    document.querySelectorAll('.tab-pane').forEach((pane) => pane.classList.toggle('active', pane.id === `pane-${tabName}`));
    const titles = { brain: 'AI BRAIN CONFIG', voice: 'VOICE LAB // PROFILES', system: 'SYSTEM TELEMETRY', config: 'CONFIG & MEMORY' };
    $('modalTitle').textContent = titles[tabName] || 'SYSTEM CONSOLE';
  }

  // Event wiring (4 navigation sections)
  $('btnBrain').addEventListener('click', () => openModal('brain'));
  $('btnVoice').addEventListener('click', () => openModal('voice'));
  $('btnSysInfo').addEventListener('click', () => openModal('system'));
  $('btnSettings').addEventListener('click', () => openModal('config'));
  $('btnTopSettings').addEventListener('click', () => openModal('config'));
  $('btnCloseModal').addEventListener('click', closeModal);
  document.querySelectorAll('.tab-btn').forEach((btn) => btn.addEventListener('click', () => switchTab(btn.dataset.tab)));

  $('btnToggleTranscript').addEventListener('click', () => {
    const isOpen = $('transcriptDrawer').classList.toggle('open');
    $('btnToggleTranscript').setAttribute('aria-expanded', String(isOpen));
  });

  $('btnPower').addEventListener('click', () => {
    enableWebAudioMicVisualizer();
    if (bridge) {
      bridge.togglePower();
    } else {
      // Standalone interactive preview state cycling
      currentState.poweredOn = !currentState.poweredOn;
      currentState.voiceState = currentState.poweredOn ? 'LISTENING' : 'OFFLINE';
      currentState.statusDetail = currentState.poweredOn ? 'Listening… (local demo)' : 'System Standby — Disconnected';
      applyState(currentState, false);
    }
  });

  $('chatForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const input = $('chatInput');
    const text = input.value.trim();
    if (!text) return;
    input.value = '';
    $('transcriptDrawer').classList.add('open');
    if (bridge) {
      bridge.sendUserMessage(text);
    } else {
      currentState.poweredOn = true;
      currentState.voiceState = 'THINKING';
      currentState.messages = [...currentState.messages, { role: 'user', content: text }];
      applyState(currentState, false);
      setTimeout(() => {
        currentState.voiceState = 'SPEAKING';
        applyState(currentState, false);
        setTimeout(() => {
          currentState.voiceState = 'IDLE';
          applyState(currentState, false);
        }, 1200);
      }, 900);
    }
  });

  document.querySelectorAll('.quick-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      if (chip.dataset.action === 'codeblack') {
        if (bridge) bridge.activateCodeBlack();
        return;
      }
      if (chip.dataset.cmd && bridge) bridge.sendUserMessage(chip.dataset.cmd);
    });
  });

  $('btnRefreshWeather').addEventListener('click', () => { if (bridge) bridge.refreshWeather(); showToast('Updating GPS & weather…'); });
  $('weatherPanel').addEventListener('click', (e) => { if (!e.target.closest('button') && bridge) bridge.requestLocationAndRefresh(); });
  $('btnMapZoomIn').addEventListener('click', () => { mapZoom = Math.min(18, mapZoom + 1); lastMapKey = ''; if (currentState.weather && currentState.weather.available) updateMap(Number(currentState.weather.latitude), Number(currentState.weather.longitude)); });
  $('btnMapZoomOut').addEventListener('click', () => { mapZoom = Math.max(4, mapZoom - 1); lastMapKey = ''; if (currentState.weather && currentState.weather.available) updateMap(Number(currentState.weather.latitude), Number(currentState.weather.longitude)); });
  $('mapViewport').addEventListener('click', () => { if (bridge) bridge.openCurrentLocationOnMaps(); });

  $('selectOpenRouterModel').addEventListener('change', (e) => { $('inputCustomModel').value = e.target.value; });
  $('btnSaveBrain').addEventListener('click', () => {
    const payload = {
      openRouterApiKey: $('inputOpenRouterKey').value.trim(),
      openRouterModel: $('inputCustomModel').value.trim() || $('selectOpenRouterModel').value,
      openRouterEndpoint: $('inputOpenRouterEndpoint').value.trim(),
      languageMode: $('selectLanguage').value
    };
    if (bridge) bridge.saveBrainConfig(JSON.stringify(payload));
    $('inputOpenRouterKey').value = '';
    showToast('AI Brain settings saved securely.');
  });

  let selectedProfile = (doomVoice && doomVoice.config.profile) || 'atlas';

  function pushVoiceConfigPreview() {
    if (!doomVoice) return;
    doomVoice.updateConfig({
      profile: selectedProfile,
      pitchOffset: Number($('rangePitchOffset').value),
      deepness: Number($('rangeDeepness').value),
      bass: Number($('rangeBass').value),
      speed: Number($('rangeSpeed').value),
      volume: Number($('rangeVolume').value) / 100,
      cinematicFx: Boolean($('toggleCinematicFx').checked)
    });
    const st = doomVoice.getVoiceStatus();
    if ($('voiceSelectedStatus')) $('voiceSelectedStatus').textContent = st.selectionNote;
  }

  [$('cardProfileAtlas'), $('cardProfileNova')].forEach((card) => {
    card.addEventListener('click', () => {
      selectedProfile = card.dataset.profile === 'nova' ? 'nova' : 'atlas';
      applyProfileUi(selectedProfile);
      pushVoiceConfigPreview();
    });
  });

  $('rangePitchOffset').addEventListener('input', (e) => {
    const v = Number(e.target.value);
    $('valPitchOffset').textContent = `${v >= 0 ? '+' : ''}${v.toFixed(2)}`;
    pushVoiceConfigPreview();
  });
  $('rangeDeepness').addEventListener('input', (e) => { $('valDeepness').textContent = `${e.target.value}%`; pushVoiceConfigPreview(); });
  $('rangeBass').addEventListener('input', (e) => { $('valBass').textContent = `${e.target.value}%`; pushVoiceConfigPreview(); });
  $('rangeSpeed').addEventListener('input', (e) => { $('valSpeed').textContent = `${Number(e.target.value).toFixed(2)}x`; pushVoiceConfigPreview(); });
  $('rangeVolume').addEventListener('input', (e) => { $('valVolume').textContent = `${e.target.value}%`; pushVoiceConfigPreview(); });
  $('toggleCinematicFx').addEventListener('change', pushVoiceConfigPreview);
  $('rangeSensitivity').addEventListener('input', (e) => { $('valSensitivity').textContent = String(e.target.value); });

  $('btnSaveVoice').addEventListener('click', () => {
    const payload = {
      voiceProfile: selectedProfile,
      voicePitchOffset: Number($('rangePitchOffset').value),
      voiceDeepness: Number($('rangeDeepness').value),
      voiceBass: Number($('rangeBass').value),
      speechSpeed: Number($('rangeSpeed').value),
      voiceVolume: Number($('rangeVolume').value),
      cinematicFxEnabled: Boolean($('toggleCinematicFx').checked),
      voiceSensitivity: Number($('rangeSensitivity').value)
    };
    pushVoiceConfigPreview();
    if (bridge) bridge.saveVoiceConfig(JSON.stringify(payload));
    showToast(`${selectedProfile.toUpperCase()} voice profile saved.`);
  });

  const stopSpeechNow = () => {
    if (doomVoice) doomVoice.stop();
    if (bridge && typeof bridge.stopVoice === 'function') bridge.stopVoice();
    showToast('Speech stopped.');
  };
  $('btnStopVoice').addEventListener('click', stopSpeechNow);
  $('btnStopInline').addEventListener('click', stopSpeechNow);

  $('btnTestVoice').addEventListener('click', () => {
    pushVoiceConfigPreview();
    if (bridge) bridge.testVoice('en');
    else if (doomVoice) doomVoice.preview(selectedProfile, 'en');
  });
  $('btnTestVoiceNe').addEventListener('click', () => {
    pushVoiceConfigPreview();
    if (bridge) bridge.testVoice('ne');
    else if (doomVoice) doomVoice.preview(selectedProfile, 'ne');
  });

  const clearChatNow = () => {
    if (bridge) bridge.clearConversation();
    currentState.messages = [];
    lastMessageCount = -1;
    renderMessages([]);
    showToast('Conversation cleared.');
  };
  $('btnClearChat').addEventListener('click', clearChatNow);
  $('btnClearChatInline').addEventListener('click', clearChatNow);

  $('inputUserName').addEventListener('change', (e) => { if (bridge) bridge.saveSystemConfig(JSON.stringify({ userName: e.target.value.trim() })); });
  $('toggleMemoryEnabled').addEventListener('change', (e) => { if (bridge) bridge.saveSystemConfig(JSON.stringify({ memoryEnabled: Boolean(e.target.checked) })); });
  $('btnAddMemory').addEventListener('click', () => {
    const val = $('inputNewMemory').value.trim();
    if (!val) return;
    $('inputNewMemory').value = '';
    if (bridge) bridge.addMemory('project', val);
    lastMemoryCount = -1;
    showToast('Memory saved.');
  });
  $('btnClearMemories').addEventListener('click', () => { if (bridge) bridge.clearAllMemories(); lastMemoryCount = -1; showToast('All memories cleared.'); });

  ['selectWeatherUnit', 'selectWeatherRefresh', 'toggleAutoListen', 'toggleWakeLock', 'selectTheme', 'toggleCbSound'].forEach((id) => {
    $(id).addEventListener('change', () => {
      const payload = {
        weatherUnit: $('selectWeatherUnit').value,
        weatherAutoRefreshMinutes: Number($('selectWeatherRefresh').value),
        autoStartListeningOnPowerOn: Boolean($('toggleAutoListen').checked),
        wakeLockEnabled: Boolean($('toggleWakeLock').checked),
        hudTheme: $('selectTheme').value,
        codeBlackSoundEnabled: Boolean($('toggleCbSound').checked)
      };
      document.body.setAttribute('data-theme', payload.hudTheme);
      currentState.config = { ...currentState.config, ...payload };
      if (holoCore) holoCore.setState(document.body.getAttribute('data-state') || 'OFFLINE', currentState.audioLevel, payload.hudTheme);
      if (bridge) bridge.saveSystemConfig(JSON.stringify(payload));
    });
  });

  $('btnReqPermissions').addEventListener('click', () => { if (bridge) bridge.requestAllPermissions(); });
  $('btnBatteryOpt').addEventListener('click', () => { if (bridge) bridge.openBatteryOptimizationSettings(); });
  $('btnNotifSettings').addEventListener('click', () => { if (bridge) bridge.openNotificationSettings(); });
  $('btnTriggerCodeBlack').addEventListener('click', () => { closeModal(); if (bridge) bridge.activateCodeBlack(); });
  $('cbExitCorner').addEventListener('click', (e) => { e.stopPropagation(); if (bridge) bridge.registerCodeBlackCornerTap(); });

  applyProfileUi(selectedProfile);
  if (bridge && typeof bridge.requestInitialSync === 'function') {
    bridge.requestInitialSync();
  }
})();
