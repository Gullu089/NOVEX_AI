/**
 * NOVEX DOOM-Inspired Cinematic Voice Engine (Modular JavaScript)
 *
 * - Uses browser SpeechSynthesis API only (no ElevenLabs, no paid APIs).
 * - Dynamically inspects available system voices without hardcoding unavailable
 *   voice names or claiming any voice is guaranteed to be male.
 * - Provides a Web Audio API cinematic processing chain:
 *     1. Low-frequency EQ enhancement (lowshelf + intelligibility clarity peak)
 *     2. Subtle soft saturation (WaveShaperNode tanh curve)
 *     3. Dynamic compression (DynamicsCompressorNode)
 *     4. Very subtle cinematic dark reverb (procedural ConvolverNode)
 *     5. Master gain control
 * - Unlocks AudioContext strictly after explicit user interaction.
 * - Supports English and Nepali text with automatic script/token detection.
 * - Provides immediate stop() and graceful fallbacks when Web Audio or voice
 *   enumeration is unavailable.
 */
(function (global) {
  'use strict';

  const DEFAULT_CONFIG = Object.freeze({
    deepness: 75,        // 0..100 (maps to pitch 1.05..0.58)
    bass: 70,            // 0..100 (maps to low-shelf EQ 0..+11 dB)
    speed: 0.92,         // 0.65..1.35 (utterance rate)
    volume: 0.92,        // 0.0..1.0 (utterance volume + master gain)
    cinematicFx: true    // Enables Web Audio API EQ/saturation/compression/reverb bus
  });

  const NEPALI_HINTS = new Set([
    'namaste', 'namaskar', 'kasto', 'cha', 'chha', 'chhu', 'sanchai',
    'tapai', 'mero', 'timro', 'khola', 'kholdinu', 'banda', 'garnus',
    'huncha', 'mausam', 'samaya', 'aaja', 'dhanyabad', 'bataunus', 'naam'
  ]);

  // Non-guaranteed heuristic hints for picking deeper / male-leaning voices when labeled.
  const MALE_HINT_REGEX = /\b(male|man|baritone|bass|deep|guy|david|daniel|george|mark|arthur|brian|eric|ryan|oliver|thomas|adam|alex|fred|rishi|prabhat|sagar)\b/i;
  const FEMALE_HINT_REGEX = /\b(female|woman|girl|samantha|victoria|karen|moira|tessa|fiona|zira|susan|heera|neerja|kalpana|swara)\b/i;

  function clamp(val, min, max) {
    return Math.min(max, Math.max(min, val));
  }

  function detectTextLanguage(text, mode) {
    if (mode === 'en') return 'en';
    if (mode === 'ne') return 'ne';
    const raw = String(text || '').trim();
    if (!raw) return 'en';
    if (/[\u0900-\u097F]/.test(raw)) return 'ne';
    const tokens = raw.toLowerCase().replace(/[^a-z0-9\s]/g, ' ').split(/\s+/).filter(Boolean);
    const hits = tokens.filter((t) => NEPALI_HINTS.has(t)).length;
    if (hits >= 2 || (tokens.length <= 3 && hits >= 1)) return 'ne';
    return 'en';
  }

  function createSaturationCurve(driveAmount) {
    const samples = 2048;
    const curve = new Float32Array(samples);
    const k = clamp(driveAmount, 0.2, 6.0);
    const norm = Math.tanh(k);
    for (let i = 0; i < samples; i++) {
      const x = (i * 2) / samples - 1;
      curve[i] = Math.tanh(k * x) / norm;
    }
    return curve;
  }

  function buildDarkReverbImpulse(ctx, durationSec, decayRate) {
    const length = Math.max(1, Math.floor(ctx.sampleRate * durationSec));
    const impulse = ctx.createBuffer(2, length, ctx.sampleRate);
    for (let ch = 0; ch < 2; ch++) {
      const data = impulse.getChannelData(ch);
      let prev = 0;
      for (let i = 0; i < length; i++) {
        const env = Math.pow(1 - i / length, decayRate);
        // Low-pass filtered white noise produces a dark, non-metallic tail.
        const white = (Math.random() * 2 - 1) * env;
        prev = prev * 0.72 + white * 0.28;
        data[i] = prev * 0.8;
      }
    }
    return impulse;
  }

  class DoomAudioProcessor {
    constructor() {
      this.ctx = null;
      this.inputGain = null;
      this.lowShelf = null;
      this.clarityPeak = null;
      this.saturator = null;
      this.compressor = null;
      this.convolver = null;
      this.dryGain = null;
      this.wetGain = null;
      this.masterGain = null;
      this.available = typeof (global.AudioContext || global.webkitAudioContext) === 'function';
      this.initialized = false;
      this.activeSources = new Set();
    }

    /**
     * Must be called inside or after a user gesture so Android browsers allow playback.
     */
    unlock() {
      if (!this.available) return false;
      try {
        if (!this.ctx) {
          const AudioCtx = global.AudioContext || global.webkitAudioContext;
          this.ctx = new AudioCtx();
          this._buildGraph();
          this.initialized = true;
        }
        if (this.ctx.state === 'suspended') {
          this.ctx.resume().catch(() => {});
        }
        return true;
      } catch (_err) {
        this.available = false;
        return false;
      }
    }

    _buildGraph() {
      const ctx = this.ctx;
      this.inputGain = ctx.createGain();
      this.inputGain.gain.value = 1.0;

      // 1. Low-frequency EQ enhancement (deep chest weight around 115 Hz)
      this.lowShelf = ctx.createBiquadFilter();
      this.lowShelf.type = 'lowshelf';
      this.lowShelf.frequency.value = 115;
      this.lowShelf.gain.value = 7.0;

      // Subtle presence boost at 2.6 kHz keeps deep speech crisp and intelligible
      this.clarityPeak = ctx.createBiquadFilter();
      this.clarityPeak.type = 'peaking';
      this.clarityPeak.frequency.value = 2600;
      this.clarityPeak.Q.value = 1.1;
      this.clarityPeak.gain.value = 2.6;

      // 2. Subtle harmonic saturation
      this.saturator = ctx.createWaveShaper();
      this.saturator.curve = createSaturationCurve(1.65);
      this.saturator.oversample = '2x';

      // 3. Dynamic compression for commanding, even cinematic presence
      this.compressor = ctx.createDynamicsCompressor();
      this.compressor.threshold.value = -22;
      this.compressor.knee.value = 18;
      this.compressor.ratio.value = 4.5;
      this.compressor.attack.value = 0.008;
      this.compressor.release.value = 0.18;

      // 4. Very subtle dark cinematic reverb (short ~0.95s tail, ~11% wet mix)
      this.convolver = ctx.createConvolver();
      this.convolver.buffer = buildDarkReverbImpulse(ctx, 0.95, 2.8);

      this.dryGain = ctx.createGain();
      this.dryGain.gain.value = 0.89;

      this.wetGain = ctx.createGain();
      this.wetGain.gain.value = 0.11;

      this.masterGain = ctx.createGain();
      this.masterGain.gain.value = 0.92;

      // Wire signal chain: Input -> LowShelf -> Clarity -> Saturator -> Compressor -> (Dry + Reverb) -> Master -> Out
      this.inputGain.connect(this.lowShelf);
      this.lowShelf.connect(this.clarityPeak);
      this.clarityPeak.connect(this.saturator);
      this.saturator.connect(this.compressor);

      this.compressor.connect(this.dryGain);
      this.compressor.connect(this.convolver);
      this.convolver.connect(this.wetGain);

      this.dryGain.connect(this.masterGain);
      this.wetGain.connect(this.masterGain);
      this.masterGain.connect(ctx.destination);
    }

    applySettings(cfg) {
      if (!this.initialized || !this.ctx) return;
      const now = this.ctx.currentTime;
      const bassDb = cfg.cinematicFx ? (clamp(cfg.bass, 0, 100) / 100) * 11.0 : 0.0;
      const clarityDb = cfg.cinematicFx ? 2.4 : 0.0;
      const wet = cfg.cinematicFx ? 0.08 + (clamp(cfg.deepness, 0, 100) / 100) * 0.06 : 0.0;
      const drive = cfg.cinematicFx ? 1.15 + (clamp(cfg.bass, 0, 100) / 100) * 0.95 : 0.25;

      try {
        this.lowShelf.gain.setTargetAtTime(bassDb, now, 0.03);
        this.clarityPeak.gain.setTargetAtTime(clarityDb, now, 0.03);
        this.saturator.curve = createSaturationCurve(drive);
        this.wetGain.gain.setTargetAtTime(wet, now, 0.03);
        this.dryGain.gain.setTargetAtTime(1.0 - wet * 0.45, now, 0.03);
        this.masterGain.gain.setTargetAtTime(clamp(cfg.volume, 0, 1), now, 0.03);
      } catch (_err) {
        // Ignore parameter automation errors on older WebViews
      }
    }

    /**
     * Route any HTMLMediaElement or MediaStream through the DOOM Web Audio chain when supported.
     */
    connectStream(stream) {
      if (!this.unlock() || !this.ctx || !stream) return null;
      try {
        const src = this.ctx.createMediaStreamSource(stream);
        src.connect(this.inputGain);
        this.activeSources.add(src);
        return src;
      } catch (_err) {
        return null;
      }
    }

    /**
     * Plays a brief, subtle cinematic low-end activation pulse through the full DSP chain
     * when the user explicitly tests/triggers speech (never plays continuously or unprompted).
     */
    playOnsetCue(cfg) {
      if (!cfg.cinematicFx || !this.unlock() || !this.ctx) return;
      try {
        this.applySettings(cfg);
        const now = this.ctx.currentTime;
        const osc = this.ctx.createOscillator();
        const env = this.ctx.createGain();
        osc.type = 'triangle';
        const baseFreq = 68 - (clamp(cfg.deepness, 0, 100) / 100) * 18;
        osc.frequency.setValueAtTime(baseFreq * 1.35, now);
        osc.frequency.exponentialRampToValueAtTime(baseFreq, now + 0.16);
        env.gain.setValueAtTime(0.0001, now);
        env.gain.linearRampToValueAtTime(0.11 * clamp(cfg.volume, 0, 1), now + 0.025);
        env.gain.exponentialRampToValueAtTime(0.0001, now + 0.24);

        osc.connect(env);
        env.connect(this.inputGain);
        this.activeSources.add(osc);
        osc.onended = () => {
          this.activeSources.delete(osc);
          try { osc.disconnect(); env.disconnect(); } catch (_e) {}
        };
        osc.start(now);
        osc.stop(now + 0.26);
      } catch (_err) {
        // Non-fatal fallback
      }
    }

    stopAllNodes() {
      this.activeSources.forEach((node) => {
        try {
          if (typeof node.stop === 'function') node.stop();
          node.disconnect();
        } catch (_err) {}
      });
      this.activeSources.clear();
    }
  }

  class NovexDoomVoiceEngine {
    constructor(options) {
      this.opts = options || {};
      this.config = Object.assign({}, DEFAULT_CONFIG, this.opts.initialConfig || {});
      this.synth = (typeof global.speechSynthesis !== 'undefined') ? global.speechSynthesis : null;
      this.dsp = new DoomAudioProcessor();
      this.voices = [];
      this.selectedEnglishVoice = null;
      this.selectedNepaliVoice = null;
      this.selectionNote = 'Voices not loaded yet';
      this.isSpeaking = false;
      this.onStateChange = typeof this.opts.onStateChange === 'function' ? this.opts.onStateChange : () => {};
      this.onVoicesUpdated = typeof this.opts.onVoicesUpdated === 'function' ? this.opts.onVoicesUpdated : () => {};
      this._initVoices();
    }

    _initVoices() {
      if (!this.synth) {
        this.selectionNote = 'Browser SpeechSynthesis unavailable';
        return;
      }
      const refresh = () => {
        try {
          this.voices = this.synth.getVoices() || [];
          this._pickBestVoices();
          this.onVoicesUpdated(this.getVoiceStatus());
        } catch (_err) {
          this.selectionNote = 'Unable to inspect browser voices';
        }
      };
      refresh();
      if ('onvoiceschanged' in this.synth) {
        this.synth.onvoiceschanged = refresh;
      }
    }

    _scoreEnglishVoice(voice) {
      let score = 0;
      const lang = String(voice.lang || '').toLowerCase();
      const name = String(voice.name || '');

      if (lang === 'en-us' || lang === 'en-gb') score += 30;
      else if (lang.startsWith('en-')) score += 22;
      else return -1000;

      if (voice.localService) score += 10;
      if (MALE_HINT_REGEX.test(name)) score += 28;
      if (FEMALE_HINT_REGEX.test(name)) score -= 24;
      if (voice.default) score += 3;
      return score;
    }

    _scoreNepaliVoice(voice) {
      const lang = String(voice.lang || '').toLowerCase();
      const name = String(voice.name || '');
      let score = -1000;
      if (lang.startsWith('ne')) score = 50;
      else if (lang.startsWith('hi-in') || lang.startsWith('hi')) score = 20;
      else return -1000;

      if (voice.localService) score += 8;
      if (MALE_HINT_REGEX.test(name)) score += 14;
      if (FEMALE_HINT_REGEX.test(name)) score -= 8;
      return score;
    }

    _pickBestVoices() {
      if (!this.voices.length) {
        this.selectedEnglishVoice = null;
        this.selectedNepaliVoice = null;
        this.selectionNote = 'System default (no voice list exposed)';
        return;
      }

      const enCandidates = this.voices
        .map((v) => ({ v, score: this._scoreEnglishVoice(v) }))
        .filter((x) => x.score > -500)
        .sort((a, b) => b.score - a.score);

      this.selectedEnglishVoice = enCandidates.length ? enCandidates[0].v : null;

      const neCandidates = this.voices
        .map((v) => ({ v, score: this._scoreNepaliVoice(v) }))
        .filter((x) => x.score > -500)
        .sort((a, b) => b.score - a.score);

      this.selectedNepaliVoice = neCandidates.length ? neCandidates[0].v : null;

      if (this.selectedEnglishVoice) {
        const hintMatched = MALE_HINT_REGEX.test(String(this.selectedEnglishVoice.name || ''));
        this.selectionNote = hintMatched
          ? `${this.selectedEnglishVoice.name} (male-leaning heuristic — not guaranteed)`
          : `${this.selectedEnglishVoice.name} (system English fallback — gender unverified)`;
      } else {
        this.selectionNote = 'System default voice (no English voice list match)';
      }
    }

    getVoiceStatus() {
      return {
        speechSynthesisAvailable: Boolean(this.synth),
        webAudioAvailable: Boolean(this.dsp.available),
        englishVoiceName: this.selectedEnglishVoice ? this.selectedEnglishVoice.name : 'System Default',
        nepaliVoiceName: this.selectedNepaliVoice ? this.selectedNepaliVoice.name : 'System Default (EN/HI fallback)',
        voiceCount: this.voices.length,
        selectionNote: this.selectionNote,
        dspPipelineNote: this.dsp.available
          ? 'Web Audio DSP ready (direct SpeechSynthesis stream routing depends on browser sandboxing)'
          : 'Web Audio unavailable — using pitch/rate/volume shaping only'
      };
    }

    updateConfig(partial) {
      if (!partial || typeof partial !== 'object') return this.config;
      if (partial.deepness !== undefined) this.config.deepness = clamp(Number(partial.deepness), 0, 100);
      if (partial.bass !== undefined) this.config.bass = clamp(Number(partial.bass), 0, 100);
      if (partial.speed !== undefined) this.config.speed = clamp(Number(partial.speed), 0.65, 1.35);
      if (partial.volume !== undefined) this.config.volume = clamp(Number(partial.volume), 0, 1);
      if (partial.cinematicFx !== undefined) this.config.cinematicFx = Boolean(partial.cinematicFx);
      this.dsp.applySettings(this.config);
      return Object.assign({}, this.config);
    }

    unlockFromGesture() {
      return this.dsp.unlock();
    }

    speak(rawText, options) {
      const opts = options || {};
      const cleaned = String(rawText || '')
        .replace(/```[\s\S]*?```/g, 'Code snippet displayed on screen.')
        .replace(/[*_#`]+/g, '')
        .trim()
        .slice(0, 1400);

      if (!cleaned) return false;
      if (!this.synth) {
        this.onStateChange({ speaking: false, error: 'SpeechSynthesis unavailable in this browser' });
        return false;
      }

      // Stop any active speech or FX immediately before starting new line
      this.stop();

      const lang = detectTextLanguage(cleaned, opts.languageMode || 'auto');
      if (opts.userGesture) {
        this.dsp.unlock();
        if (opts.playCue) {
          this.dsp.playOnsetCue(this.config);
        }
      }

      try {
        const utterance = new SpeechSynthesisUtterance(cleaned);
        if (lang === 'ne') {
          utterance.lang = this.selectedNepaliVoice ? this.selectedNepaliVoice.lang : 'ne-NP';
          if (this.selectedNepaliVoice) utterance.voice = this.selectedNepaliVoice;
        } else {
          utterance.lang = this.selectedEnglishVoice ? this.selectedEnglishVoice.lang : 'en-US';
          if (this.selectedEnglishVoice) utterance.voice = this.selectedEnglishVoice;
        }

        // Map Deepness (0..100) to commanding deep pitch (1.05 -> 0.58) preserving intelligibility
        const pitch = clamp(1.05 - (this.config.deepness / 100) * 0.47, 0.52, 1.15);
        utterance.pitch = pitch;
        utterance.rate = clamp(this.config.speed, 0.65, 1.35);
        utterance.volume = clamp(this.config.volume, 0, 1);

        utterance.onstart = () => {
          this.isSpeaking = true;
          this.onStateChange({ speaking: true, language: lang, pitch });
        };

        const finish = () => {
          this.isSpeaking = false;
          this.onStateChange({ speaking: false, language: lang });
          if (typeof opts.onComplete === 'function') opts.onComplete();
        };

        utterance.onend = finish;
        utterance.onerror = () => {
          this.isSpeaking = false;
          this.onStateChange({ speaking: false, error: 'Speech playback interrupted' });
          if (typeof opts.onComplete === 'function') opts.onComplete();
        };

        this.synth.speak(utterance);
        return true;
      } catch (_err) {
        this.isSpeaking = false;
        this.onStateChange({ speaking: false, error: 'SpeechSynthesis failed' });
        return false;
      }
    }

    stop() {
      this.dsp.stopAllNodes();
      if (this.synth) {
        try {
          this.synth.cancel();
        } catch (_err) {}
      }
      if (this.isSpeaking) {
        this.isSpeaking = false;
        this.onStateChange({ speaking: false });
      }
    }
  }

  global.NovexDoomVoiceEngine = NovexDoomVoiceEngine;
})(window);
