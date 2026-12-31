(() => {
  'use strict';

  const bridge = window.NovexAndroid || null;
  let currentState = {
    poweredOn: false,
    serviceRunning: false,
    voiceState: 'OFFLINE',
    detectedLanguage: 'en',
    partialTranscript: '',
    statusDetail: 'System Standby',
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

  // DOM helpers
  const $ = (id) => document.getElementById(id);

  function showToast(msg) {
    const el = $('hudToast');
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { el.hidden = true; }, 2200);
  }

  // Live Clock & Date (pauses when hidden)
  function updateClock() {
    if (document.hidden) return;
    const now = new Date();
    const hh = String(now.getHours()).padStart(2, '0');
    const mm = String(now.getMinutes()).padStart(2, '0');
    const ss = String(now.getSeconds()).padStart(2, '0');
    $('clockDisplay').textContent = `${hh}:${mm}:${ss}`;
    const opts = { weekday: 'short', day: '2-digit', month: 'short', year: 'numeric' };
    $('dateDisplay').textContent = now.toLocaleDateString('en-US', opts).toUpperCase();
  }
  updateClock();
  setInterval(updateClock, 1000);

  // Weather Icon Mapper (clean Unicode glyphs)
  function weatherGlyph(icon) {
    switch (icon) {
      case 'sun': return '☀';
      case 'moon': return '☾';
      case 'partly_cloudy': return '⛅';
      case 'cloud': return '☁';
      case 'fog': return '≡';
      case 'rain': return '🌧';
      case 'snow': return '❄';
      case 'storm': return '⚡';
      default: return '◎';
    }
  }

  // Slippy map tile URL from lat/lon/zoom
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
    const tileUrl = `https://tile.openstreetmap.org/${mapZoom}/${x}/${y}.png`;
    $('mapTileLayer').style.backgroundImage = `url("${tileUrl}")`;
    $('mapCoords').textContent = `${lat.toFixed(3)}, ${lon.toFixed(3)}`;
  }

  function renderWeather(weather, unit) {
    if (!weather || !weather.available) {
      $('weatherIcon').textContent = '◎';
      $('weatherTemp').textContent = unit === 'F' ? '--°F' : '--°C';
      $('weatherCondition').textContent = (weather && weather.conditionText) || 'TAP TO LOCATE';
      $('weatherLocation').textContent = (weather && weather.locationLabel) || 'GPS Offline';
      $('weatherHumidity').textContent = 'HUM --%';
      $('weatherWind').textContent = 'WND -- km/h';
      return;
    }
    const rawC = Number(weather.temperatureC || 0);
    const tempVal = unit === 'F' ? Math.round((rawC * 9) / 5 + 32) : Math.round(rawC);
    $('weatherIcon').textContent = weatherGlyph(weather.conditionIcon);
    $('weatherTemp').textContent = `${tempVal}°${unit}`;
    $('weatherCondition').textContent = String(weather.conditionText || 'FAIR').toUpperCase();
    $('weatherLocation').textContent = String(weather.locationLabel || 'Current Location');
    $('weatherHumidity').textContent = `HUM ${weather.humidityPercent || 0}%`;
    $('weatherWind').textContent = `WND ${Math.round(weather.windKmh || 0)} km/h`;
    if (weather.latitude || weather.longitude) {
      updateMap(Number(weather.latitude), Number(weather.longitude));
    }
  }

  function renderTelemetry(t) {
    if (!t) return;
    const cpu = Math.max(0, Math.min(100, Number(t.cpuPercent || 0)));
    const ram = Math.max(0, Math.min(100, Number(t.ramPercent || 0)));
    const batt = Math.max(0, Math.min(100, Number(t.batteryPercent || 0)));
    $('cpuVal').textContent = `${cpu}%`;
    $('cpuBar').style.width = `${cpu}%`;
    $('ramVal').textContent = `${ram}%`;
    $('ramBar').style.width = `${ram}%`;
    $('battLabel').textContent = t.isCharging ? 'BATT ⚡' : 'BATT';
    $('battVal').textContent = `${batt}%`;
    $('battBar').style.width = `${batt}%`;
    $('netChip').textContent = String(t.networkType || 'NET');

    // Update detailed system grid if open
    const grid = $('sysInfoGrid');
    if (grid && !$('settingsModal').hidden) {
      grid.textContent = '';
      const entries = [
        ['DEVICE', t.deviceModel || 'Android'],
        ['OS', t.androidVersion || '-'],
        ['CPU CORES', `${t.cpuCores || '-'} Cores`],
        ['CPU LOAD', `${cpu}% (${t.cpuSource === 'proc' ? 'kernel' : 'app'})`],
        ['RAM', `${t.ramUsedMb || 0} / ${t.ramTotalMb || 0} MB`],
        ['BATTERY', `${batt}% · ${(t.batteryTempC || 0).toFixed(1)}°C`],
        ['STORAGE', `${t.storageUsedGb || 0} / ${t.storageTotalGb || 0} GB`],
        ['SERVICE', currentState.serviceRunning ? 'ACTIVE (FGS)' : 'STOPPED'],
        ['BATTERY OPT', t.ignoringBatteryOptimizations ? 'EXEMPT' : 'RESTRICTED'],
        ['NETWORK', t.networkType || 'OFFLINE']
      ];
      for (const [k, v] of entries) {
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
      }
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
      empty.textContent = 'Ready. Tap POWER ON for voice mode or type a command below.';
      list.appendChild(empty);
      $('latestMsgPreview').textContent = 'Press POWER ON to initialize NOVEX.';
      return;
    }

    for (const m of msgs.slice(-60)) {
      const b = document.createElement('div');
      b.className = `msg-bubble msg-${m.role === 'user' ? 'user' : m.role === 'system' ? 'system' : 'assistant'}`;
      b.textContent = String(m.content || '');
      list.appendChild(b);
    }
    list.scrollTop = list.scrollHeight;
    const latest = msgs[msgs.length - 1];
    $('latestMsgPreview').textContent = String(latest.content || '').replace(/\s+/g, ' ');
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
    for (const mem of mems) {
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
    }
  }

  function syncConfigInputs(cfg) {
    if (!cfg) return;
    document.body.setAttribute('data-theme', cfg.hudTheme || 'amber_classic');
    $('selectTheme').value = cfg.hudTheme || 'amber_classic';
    $('orKeyStatus').textContent = cfg.openRouterKeyMasked ? `SET (${cfg.openRouterKeyMasked})` : 'NOT SET';
    $('elKeyStatus').textContent = cfg.elevenLabsKeyMasked ? `SET (${cfg.elevenLabsKeyMasked})` : 'NOT SET';

    const modelId = cfg.openRouterModel || 'openai/gpt-4o-mini';
    const shortModel = modelId.includes('/') ? modelId.split('/')[1] : modelId;
    $('activeModelPill').textContent = shortModel;
    const selectModel = $('selectOpenRouterModel');
    if ([...selectModel.options].some((o) => o.value === modelId)) {
      selectModel.value = modelId;
    }
    $('inputCustomModel').value = modelId;
    $('inputOpenRouterEndpoint').value = cfg.openRouterEndpoint || 'https://openrouter.ai/api/v1/chat/completions';
    $('selectLanguage').value = cfg.languageMode || 'auto';

    $('selectVoiceProvider').value = cfg.voiceProvider || 'auto';
    $('inputElevenVoiceId').value = cfg.elevenLabsVoiceId || '';
    $('selectElevenModel').value = cfg.elevenLabsModel || 'eleven_multilingual_v2';
    $('rangeSpeed').value = Number(cfg.speechSpeed || 1.0).toFixed(2);
    $('valSpeed').textContent = `${Number(cfg.speechSpeed || 1.0).toFixed(2)}x`;
    $('rangeStability').value = Number(cfg.voiceStability ?? 0.5).toFixed(2);
    $('valStability').textContent = Number(cfg.voiceStability ?? 0.5).toFixed(2);
    $('rangeStyle').value = Number(cfg.voiceStyle ?? 0.25).toFixed(2);
    $('valStyle').textContent = Number(cfg.voiceStyle ?? 0.25).toFixed(2);
    $('rangeSensitivity').value = Number(cfg.voiceSensitivity || 7);
    $('valSensitivity').textContent = String(cfg.voiceSensitivity || 7);

    $('inputUserName').value = cfg.userName || '';
    $('toggleMemoryEnabled').checked = cfg.memoryEnabled !== false;
    $('selectWeatherUnit').value = cfg.weatherUnit || 'C';
    $('selectWeatherRefresh').value = String(cfg.weatherAutoRefreshMinutes || 15);
    $('toggleAutoListen').checked = cfg.autoStartListeningOnPowerOn !== false;
    $('toggleWakeLock').checked = cfg.wakeLockEnabled !== false;
    $('toggleCbSound').checked = cfg.codeBlackSoundEnabled !== false;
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
    const state = currentState;
    const voiceState = state.voiceState || 'OFFLINE';
    document.body.setAttribute('data-state', voiceState);

    $('coreStatusLabel').textContent = state.poweredOn ? voiceState : 'STANDBY';
    $('reactorSub').textContent = state.codeBlackActive
      ? 'ALERT MODE'
      : state.poweredOn
        ? voiceState
        : 'NEURAL CORE';

    const langMode = (state.config && state.config.languageMode) || 'auto';
    const detected = (state.detectedLanguage || 'en').toUpperCase();
    $('langBadge').textContent = langMode === 'auto' ? `${detected} / AUTO` : `${langMode.toUpperCase()} LOCK`;

    $('voiceStatusText').textContent = String(state.statusDetail || 'System Standby');
    $('partialCaption').textContent = String(state.partialTranscript || '');

    const powerBtn = $('btnPower');
    powerBtn.classList.toggle('active', Boolean(state.poweredOn));
    $('powerLabel').textContent = state.poweredOn ? 'OFF' : 'ON';

    // Voice equalizer bars respond to real RMS or speaking pulse
    const barEls = $('voiceBars').querySelectorAll('span');
    const level = Number(state.audioLevel || 0);
    const active = voiceState === 'LISTENING' || voiceState === 'SPEAKING';
    barEls.forEach((bar, i) => {
      let h = 4;
      if (voiceState === 'SPEAKING') {
        h = 5 + Math.abs(Math.sin(performance.now() / 120 + i * 0.9)) * 10;
      } else if (active) {
        h = 4 + Math.min(10, level * 12 + Math.abs(Math.sin(performance.now() / 190 + i)) * 3);
      }
      bar.style.height = `${Math.round(h)}px`;
    });

    // Code Black overlay
    const cbOverlay = $('codeBlackOverlay');
    cbOverlay.hidden = !state.codeBlackActive;
    const tapCount = Number(state.codeBlackTapCount || 0);
    const dots = $('cbTapDots').querySelectorAll('span');
    dots.forEach((d, idx) => d.classList.toggle('lit', idx < tapCount));

    const unit = (state.config && state.config.weatherUnit) || 'C';
    if (incoming.weather !== undefined || forceConfigSync) renderWeather(state.weather, unit);
    if (incoming.telemetry !== undefined || forceConfigSync) renderTelemetry(state.telemetry);
    if (incoming.messages !== undefined || forceConfigSync) renderMessages(state.messages);
    if (incoming.memories !== undefined || forceConfigSync) renderMemories(state.memories);
    if (forceConfigSync && state.config) syncConfigInputs(state.config);
  }

  // Native bridge callback entry point
  window.__novexUpdateState = (payload, forceConfigSync) => {
    try {
      applyState(payload, Boolean(forceConfigSync));
    } catch (err) {
      // Never break UI loop
    }
  };

  window.__novexToast = (message) => showToast(String(message || ''));

  window.__novexSetInsets = (topPx, bottomPx, leftPx, rightPx) => {
    const r = document.documentElement.style;
    r.setProperty('--safe-top', `${topPx}px`);
    r.setProperty('--safe-bottom', `${bottomPx}px`);
    r.setProperty('--safe-left', `${leftPx}px`);
    r.setProperty('--safe-right', `${rightPx}px`);
  };

  // --- Modal helpers ---
  function openModal(tabName) {
    if (currentState.config) syncConfigInputs(currentState.config);
    lastMemoryCount = -1;
    renderMemories(currentState.memories);
    renderTelemetry(currentState.telemetry);
    switchTab(tabName || 'brain');
    $('settingsModal').hidden = false;
  }

  function closeModal() {
    $('settingsModal').hidden = true;
  }

  function switchTab(tabName) {
    document.querySelectorAll('.tab-btn').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.tab === tabName);
    });
    document.querySelectorAll('.tab-pane').forEach((pane) => {
      pane.classList.toggle('active', pane.id === `pane-${tabName}`);
    });
    const titles = {
      brain: 'AI BRAIN CONFIG',
      voice: 'VOICE SUBSYSTEM',
      memory: 'MEMORY VAULT',
      system: 'SYSTEM TELEMETRY',
      security: 'THEME & CODE BLACK'
    };
    $('modalTitle').textContent = titles[tabName] || 'SYSTEM CONSOLE';
  }

  // --- Wire UI events ---
  $('btnBrain').addEventListener('click', () => openModal('brain'));
  $('btnVoice').addEventListener('click', () => openModal('voice'));
  $('btnSysInfo').addEventListener('click', () => openModal('system'));
  $('btnSettings').addEventListener('click', () => openModal('brain'));
  $('btnCloseModal').addEventListener('click', closeModal);

  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.addEventListener('click', () => switchTab(btn.dataset.tab));
  });

  // Transcript drawer toggle
  $('btnToggleTranscript').addEventListener('click', () => {
    const drawer = $('transcriptDrawer');
    const isOpen = drawer.classList.toggle('open');
    $('btnToggleTranscript').setAttribute('aria-expanded', String(isOpen));
  });

  // Power ON/OFF
  $('btnPower').addEventListener('click', () => {
    if (!bridge) {
      showToast('Native service bridge unavailable.');
      return;
    }
    bridge.togglePower();
  });

  // Chat submit
  $('chatForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const input = $('chatInput');
    const text = input.value.trim();
    if (!text) return;
    input.value = '';
    $('transcriptDrawer').classList.add('open');
    if (bridge) bridge.sendUserMessage(text);
  });

  // Quick chips
  document.querySelectorAll('.quick-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      if (chip.dataset.action === 'codeblack') {
        if (bridge) bridge.activateCodeBlack();
        return;
      }
      const cmd = chip.dataset.cmd;
      if (cmd && bridge) bridge.sendUserMessage(cmd);
    });
  });

  // Weather & Map controls
  $('btnRefreshWeather').addEventListener('click', () => {
    if (bridge) bridge.refreshWeather();
    showToast('Updating GPS & weather…');
  });

  $('weatherPanel').addEventListener('click', (e) => {
    if (e.target.closest('button')) return;
    if (bridge) bridge.requestLocationAndRefresh();
  });

  $('btnMapZoomIn').addEventListener('click', () => {
    mapZoom = Math.min(18, mapZoom + 1);
    lastMapKey = '';
    if (currentState.weather && currentState.weather.available) {
      updateMap(Number(currentState.weather.latitude), Number(currentState.weather.longitude));
    }
  });

  $('btnMapZoomOut').addEventListener('click', () => {
    mapZoom = Math.max(4, mapZoom - 1);
    lastMapKey = '';
    if (currentState.weather && currentState.weather.available) {
      updateMap(Number(currentState.weather.latitude), Number(currentState.weather.longitude));
    }
  });

  $('mapViewport').addEventListener('click', () => {
    if (bridge) bridge.openCurrentLocationOnMaps();
  });

  // Brain settings save
  $('selectOpenRouterModel').addEventListener('change', (e) => {
    $('inputCustomModel').value = e.target.value;
  });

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

  // Voice sliders & save
  $('rangeSpeed').addEventListener('input', (e) => { $('valSpeed').textContent = `${Number(e.target.value).toFixed(2)}x`; });
  $('rangeStability').addEventListener('input', (e) => { $('valStability').textContent = Number(e.target.value).toFixed(2); });
  $('rangeStyle').addEventListener('input', (e) => { $('valStyle').textContent = Number(e.target.value).toFixed(2); });
  $('rangeSensitivity').addEventListener('input', (e) => { $('valSensitivity').textContent = String(e.target.value); });

  $('btnSaveVoice').addEventListener('click', () => {
    const payload = {
      voiceProvider: $('selectVoiceProvider').value,
      elevenLabsApiKey: $('inputElevenKey').value.trim(),
      elevenLabsVoiceId: $('inputElevenVoiceId').value.trim(),
      elevenLabsModel: $('selectElevenModel').value,
      speechSpeed: Number($('rangeSpeed').value),
      voiceStability: Number($('rangeStability').value),
      voiceStyle: Number($('rangeStyle').value),
      voiceSensitivity: Number($('rangeSensitivity').value)
    };
    if (bridge) bridge.saveVoiceConfig(JSON.stringify(payload));
    $('inputElevenKey').value = '';
    showToast('Voice config saved securely.');
  });

  $('btnTestVoice').addEventListener('click', () => {
    if (bridge) bridge.testVoice($('selectLanguage').value === 'ne' ? 'ne' : 'en');
  });

  // Memory actions
  $('inputUserName').addEventListener('change', (e) => {
    if (bridge) bridge.saveSystemConfig(JSON.stringify({ userName: e.target.value.trim() }));
  });

  $('toggleMemoryEnabled').addEventListener('change', (e) => {
    if (bridge) bridge.saveSystemConfig(JSON.stringify({ memoryEnabled: Boolean(e.target.checked) }));
  });

  $('btnAddMemory').addEventListener('click', () => {
    const val = $('inputNewMemory').value.trim();
    if (!val) return;
    $('inputNewMemory').value = '';
    if (bridge) bridge.addMemory('project', val);
    lastMemoryCount = -1;
    showToast('Memory saved.');
  });

  $('btnClearChat').addEventListener('click', () => {
    if (bridge) bridge.clearConversation();
    lastMessageCount = -1;
    showToast('Conversation log cleared.');
  });

  $('btnClearMemories').addEventListener('click', () => {
    if (bridge) bridge.clearAllMemories();
    lastMemoryCount = -1;
    showToast('All memories cleared.');
  });

  // System settings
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
      if (bridge) bridge.saveSystemConfig(JSON.stringify(payload));
    });
  });

  $('btnReqPermissions').addEventListener('click', () => {
    if (bridge) bridge.requestAllPermissions();
  });

  $('btnBatteryOpt').addEventListener('click', () => {
    if (bridge) bridge.openBatteryOptimizationSettings();
  });

  $('btnNotifSettings').addEventListener('click', () => {
    if (bridge) bridge.openNotificationSettings();
  });

  $('btnTriggerCodeBlack').addEventListener('click', () => {
    closeModal();
    if (bridge) bridge.activateCodeBlack();
  });

  // EXACT TOP-RIGHT 4-TAP CODE BLACK DEACTIVATION
  $('cbExitCorner').addEventListener('click', (e) => {
    e.stopPropagation();
    if (bridge) bridge.registerCodeBlackCornerTap();
  });

  // =========================================================================
  // HOLOGRAPHIC JARVIS ARC REACTOR CANVAS ENGINE (60 FPS)
  // =========================================================================
  const canvas = $('reactorCanvas');
  const ctx = canvas.getContext('2d');
  const particles = Array.from({ length: 42 }, (_, i) => ({
    angle: (Math.PI * 2 * i) / 42 + Math.random() * 0.4,
    radiusFactor: 0.42 + Math.random() * 0.56,
    speed: (Math.random() * 0.004 + 0.0012) * (Math.random() > 0.5 ? 1 : -1),
    size: 1.0 + Math.random() * 2.1,
    alpha: 0.25 + Math.random() * 0.65
  }));

  function resizeCanvas() {
    const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
    const rect = canvas.getBoundingClientRect();
    canvas.width = Math.max(1, Math.floor(rect.width * dpr));
    canvas.height = Math.max(1, Math.floor(rect.height * dpr));
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }
  resizeCanvas();
  window.addEventListener('resize', resizeCanvas);

  function getThemeRgb() {
    const theme = document.body.getAttribute('data-theme');
    if (theme === 'solar_gold') return [255, 191, 0];
    if (theme === 'ember_deep') return [255, 106, 26];
    return [255, 149, 0];
  }

  let t = 0;
  let rafId = null;
  let lastDrawMs = 0;
  let cachedW = 0;
  let cachedH = 0;
  let cachedColorKey = '';
  let cachedAuraGrad = null;
  let cachedSweepGrad = null;

  function ensureGradients(cx, cy, baseR, r, g, b, powered) {
    const colorKey = `${Math.round(cx)}:${Math.round(cy)}:${Math.round(baseR)}:${r},${g},${b}:${powered ? 1 : 0}`;
    if (colorKey === cachedColorKey && cachedAuraGrad && cachedSweepGrad) return;
    cachedColorKey = colorKey;
    const auraBase = powered ? 0.28 : 0.12;
    const ag = ctx.createRadialGradient(cx, cy, baseR * 0.1, cx, cy, baseR * 1.15);
    ag.addColorStop(0, `rgba(${r},${g},${b},${auraBase})`);
    ag.addColorStop(0.55, `rgba(${r},${g},${b},${auraBase * 0.34})`);
    ag.addColorStop(1, 'rgba(0,0,0,0)');
    cachedAuraGrad = ag;

    const sg = ctx.createLinearGradient(0, 0, baseR * 0.98, 0);
    sg.addColorStop(0, `rgba(${r},${g},${b},0.0)`);
    sg.addColorStop(1, `rgba(${r},${g},${b},${powered ? 0.24 : 0.09})`);
    cachedSweepGrad = sg;
  }

  function drawReactor(nowMs) {
    rafId = null;
    if (document.hidden) return;

    const state = currentState.voiceState;
    const powered = currentState.poweredOn;
    const minFrameMs = (state === 'LISTENING' || state === 'SPEAKING' || state === 'PROCESSING') ? 28 : 42;
    if (nowMs - lastDrawMs < minFrameMs) {
      rafId = requestAnimationFrame(drawReactor);
      return;
    }
    const dt = Math.min(0.08, lastDrawMs > 0 ? (nowMs - lastDrawMs) / 1000 : 0.032);
    lastDrawMs = nowMs;

    try {
      const rect = canvas.getBoundingClientRect();
      const w = rect.width;
      const h = rect.height;
      if (w <= 0 || h <= 0) {
        rafId = requestAnimationFrame(drawReactor);
        return;
      }
      if (Math.abs(w - cachedW) > 1 || Math.abs(h - cachedH) > 1) {
        cachedW = w;
        cachedH = h;
        resizeCanvas();
      }
      const cx = w / 2;
      const cy = h / 2;
      const baseR = Math.min(w, h) * 0.44;
      const [r, g, b] = currentState.codeBlackActive ? [255, 34, 34] : getThemeRgb();
      const rms = Number(currentState.audioLevel || 0);

      const speedMul =
        state === 'PROCESSING' ? 2.4 :
        state === 'SPEAKING' ? 1.75 :
        state === 'LISTENING' ? 1.3 :
        powered ? 0.95 : 0.4;

      t += dt * speedMul;

      ctx.clearRect(0, 0, w, h);

      ensureGradients(cx, cy, baseR, r, g, b, powered);

      // Cached core radial aura (zero per-frame gradient allocations)
      ctx.fillStyle = cachedAuraGrad;
      ctx.beginPath();
      ctx.arc(cx, cy, baseR * 1.15, 0, Math.PI * 2);
      ctx.fill();

      // Cached scanning radar cone
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate(t * 0.72);
      ctx.fillStyle = cachedSweepGrad;
      ctx.beginPath();
      ctx.moveTo(0, 0);
      ctx.arc(0, 0, baseR * 0.96, -0.22, 0.04);
      ctx.closePath();
      ctx.fill();
      ctx.restore();

      // Outer degree ticks
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate(t * 0.11);
      const tickCount = 60;
      for (let i = 0; i < tickCount; i++) {
        const a = (i / tickCount) * Math.PI * 2;
        const major = i % 5 === 0;
        const r1 = baseR * (major ? 0.91 : 0.94);
        const r2 = baseR * 1.0;
        ctx.strokeStyle = `rgba(${r},${g},${b},${major ? 0.72 : 0.24})`;
        ctx.lineWidth = major ? 1.8 : 0.9;
        ctx.beginPath();
        ctx.moveTo(Math.cos(a) * r1, Math.sin(a) * r1);
        ctx.lineTo(Math.cos(a) * r2, Math.sin(a) * r2);
        ctx.stroke();
      }
      ctx.restore();

      // Counter-rotating segmented holographic arcs
      function arcRing(radius, thickness, segments, offset, alpha, gap = 0.26) {
        ctx.save();
        ctx.translate(cx, cy);
        ctx.rotate(offset);
        ctx.strokeStyle = `rgba(${r},${g},${b},${alpha})`;
        ctx.lineWidth = thickness;
        ctx.lineCap = 'butt';
        const step = (Math.PI * 2) / segments;
        for (let i = 0; i < segments; i++) {
          ctx.beginPath();
          ctx.arc(0, 0, radius, i * step + gap * 0.5, (i + 1) * step - gap * 0.5);
          ctx.stroke();
        }
        ctx.restore();
      }

      arcRing(baseR * 0.84, 3.2, 4, -t * 0.38, powered ? 0.78 : 0.34, 0.34);
      arcRing(baseR * 0.76, 1.5, 12, t * 0.52, powered ? 0.52 : 0.24, 0.2);
      arcRing(baseR * 0.65, 5.2, 3, -t * 0.85, powered ? 0.86 : 0.4, 0.45);
      arcRing(baseR * 0.54, 1.4, 24, t * 0.28, powered ? 0.45 : 0.22, 0.14);

      // Inner energy pulse ring using layered translucent strokes
      const livePulse =
        state === 'SPEAKING' ? 0.045 * Math.sin(t * 9.5) + 0.04 :
        state === 'LISTENING' ? rms * 0.11 :
        powered ? 0.015 * Math.sin(t * 3.1) : 0;
      const coreR = baseR * (0.45 + livePulse);

      ctx.strokeStyle = `rgba(${r},${g},${b},${powered ? 0.28 : 0.12})`;
      ctx.lineWidth = powered ? 8 : 4;
      ctx.beginPath();
      ctx.arc(cx, cy, coreR, 0, Math.PI * 2);
      ctx.stroke();

      ctx.strokeStyle = `rgba(255, 226, 150, ${powered ? 0.92 : 0.48})`;
      ctx.lineWidth = powered ? 2.4 : 1.4;
      ctx.beginPath();
      ctx.arc(cx, cy, coreR, 0, Math.PI * 2);
      ctx.stroke();

      // Crosshair laser lines
      ctx.strokeStyle = `rgba(${r},${g},${b},${powered ? 0.28 : 0.12})`;
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(cx - baseR * 1.12, cy);
      ctx.lineTo(cx - coreR * 1.06, cy);
      ctx.moveTo(cx + coreR * 1.06, cy);
      ctx.lineTo(cx + baseR * 1.12, cy);
      ctx.moveTo(cx, cy - baseR * 1.12);
      ctx.lineTo(cx, cy - coreR * 1.06);
      ctx.moveTo(cx, cy + coreR * 1.06);
      ctx.lineTo(cx, cy + baseR * 1.12);
      ctx.stroke();

      // Orbiting floating amber particles
      for (const p of particles) {
        p.angle += p.speed * speedMul;
        const pr = baseR * (p.radiusFactor + Math.sin(t * 1.2 + p.angle * 3) * 0.025);
        const px = cx + Math.cos(p.angle) * pr;
        const py = cy + Math.sin(p.angle) * pr;
        ctx.fillStyle = `rgba(255, ${Math.min(255, g + 55)}, ${Math.min(255, b + 80)}, ${p.alpha * (powered ? 1 : 0.5)})`;
        ctx.beginPath();
        ctx.arc(px, py, p.size, 0, Math.PI * 2);
        ctx.fill();
      }

      // Equalizer circular spikes when listening or speaking
      if (state === 'LISTENING' || state === 'SPEAKING') {
        const spikes = 32;
        for (let i = 0; i < spikes; i++) {
          const a = (i / spikes) * Math.PI * 2 + t * 0.5;
          const amp = state === 'SPEAKING'
            ? 6 + Math.abs(Math.sin(t * 8 + i * 0.7)) * 12
            : 3 + rms * 18 * Math.abs(Math.sin(i * 1.4 + t * 5));
          const rIn = baseR * 0.49;
          const rOut = rIn + amp;
          ctx.strokeStyle = 'rgba(255, 224, 130, 0.75)';
          ctx.lineWidth = 1.6;
          ctx.beginPath();
          ctx.moveTo(cx + Math.cos(a) * rIn, cy + Math.sin(a) * rIn);
          ctx.lineTo(cx + Math.cos(a) * rOut, cy + Math.sin(a) * rOut);
          ctx.stroke();
        }
      }
    } catch (_err) {
      // Prevent animation loop errors from halting the HUD
    }
    if (!document.hidden) {
      rafId = requestAnimationFrame(drawReactor);
    }
  }

  document.addEventListener('visibilitychange', () => {
    if (document.hidden) {
      if (rafId !== null) {
        cancelAnimationFrame(rafId);
        rafId = null;
      }
    } else {
      lastDrawMs = 0;
      updateClock();
      if (rafId === null) {
        rafId = requestAnimationFrame(drawReactor);
      }
    }
  });

  window.addEventListener('pagehide', () => {
    if (rafId !== null) {
      cancelAnimationFrame(rafId);
      rafId = null;
    }
  });

  rafId = requestAnimationFrame(drawReactor);

  // Pull initial state once loaded
  if (bridge && typeof bridge.requestInitialSync === 'function') {
    bridge.requestInitialSync();
  }
})();
