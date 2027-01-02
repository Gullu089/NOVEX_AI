/**
 * NOVEX 3D Holographic AI Core (Three.js + Graceful 3D Canvas2D Fallback)
 *
 * Uses Three.js (window.THREE) when available for a true WebGL 3D energy sphere,
 * tilted orbital torus rings, and glowing particle cloud. Automatically falls back
 * to a lightweight 3D perspective-projected Canvas2D renderer when running offline
 * without an external Three.js bundle or when WebGL is disabled.
 *
 * Voice States:
 *   - OFFLINE:   Dim red core, slow drift
 *   - IDLE:      Slow rotating cyan holographic core
 *   - LISTENING: Pulsing cyan energy reacting to mic amplitude
 *   - THINKING:  Faster orbital rotation with electric purple energy
 *   - SPEAKING:  Pulsating cyan/purple core synced with audio amplitude
 */
(() => {
  'use strict';

  const STATE_COLORS = {
    OFFLINE:   { primary: 0xd62839, secondary: 0x6b1420, bright: 0xff7a88, pRgb: [214, 40, 57], sRgb: [107, 20, 32], bRgb: [255, 130, 145], speed: 0.35 },
    IDLE:      { primary: 0x00f0ff, secondary: 0xa855f7, bright: 0x7cf8ff, pRgb: [0, 240, 255], sRgb: [168, 85, 247], bRgb: [124, 248, 255], speed: 0.85 },
    LISTENING: { primary: 0x00f0ff, secondary: 0x38bdf8, bright: 0xcffafe, pRgb: [0, 240, 255], sRgb: [56, 189, 248], bRgb: [207, 250, 254], speed: 1.35 },
    THINKING:  { primary: 0xa855f7, secondary: 0x00f0ff, bright: 0xd8b4fe, pRgb: [168, 85, 247], sRgb: [0, 240, 255], bRgb: [216, 180, 254], speed: 2.8 },
    SPEAKING:  { primary: 0x00f0ff, secondary: 0xa855f7, bright: 0xe9d5ff, pRgb: [0, 240, 255], sRgb: [168, 85, 247], bRgb: [233, 213, 255], speed: 1.85 }
  };

  function rotate3D(p, ax, ay, az) {
    const cx = Math.cos(ax), sx = Math.sin(ax);
    const y1 = p.y * cx - p.z * sx;
    const z1 = p.y * sx + p.z * cx;
    const cy = Math.cos(ay), sy = Math.sin(ay);
    const x2 = p.x * cy + z1 * sy;
    const z2 = -p.x * sy + z1 * cy;
    const cz = Math.cos(az), sz = Math.sin(az);
    return { x: x2 * cz - y1 * sz, y: x2 * sz + y1 * cz, z: z2 };
  }

  function createFibonacciSphere(count) {
    const pts = [];
    const golden = Math.PI * (3 - Math.sqrt(5));
    for (let i = 0; i < count; i++) {
      const y = 1 - (i / (count - 1)) * 2;
      const r = Math.sqrt(Math.max(0, 1 - y * y));
      const theta = golden * i;
      pts.push({ x: Math.cos(theta) * r, y, z: Math.sin(theta) * r });
    }
    return pts;
  }

  class NovexHoloCore {
    constructor(canvas) {
      this.canvas = canvas;
      this.state = 'OFFLINE';
      this.audioLevel = 0;
      this.theme = 'cyan_neural';
      this.mode = 'none';
      this.rafId = null;
      this.lastMs = 0;
      this.phase = 0;
      this.running = true;
      this.reducedMotion = Boolean(
        window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches
      );
      if (window.matchMedia) {
        const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
        const onMq = (e) => { this.reducedMotion = Boolean(e.matches); this._renderOnce(); };
        if (mq.addEventListener) mq.addEventListener('change', onMq);
      }

      if (!canvas) return;
      if (window.THREE && this._initThree()) {
        this.mode = 'three';
      } else {
        this._initCanvas2D();
        this.mode = 'canvas2d';
      }

      this._onResize = () => this.resize();
      this._onVisibility = () => {
        if (document.hidden) {
          this.pause();
        } else {
          this.resume();
        }
      };

      window.addEventListener('resize', this._onResize);
      document.addEventListener('visibilitychange', this._onVisibility);
      window.addEventListener('pagehide', () => this.pause());

      this.resize();
      this.resume();
    }

    setState(voiceState, audioLevel = 0, theme = 'cyan_neural') {
      const key = STATE_COLORS[voiceState] ? voiceState : 'IDLE';
      this.state = key;
      this.audioLevel = Math.max(0, Math.min(1, Number(audioLevel) || 0));
      this.theme = theme || 'cyan_neural';
      if (this.reducedMotion) this._renderOnce();
    }

    _renderOnce() {
      const pal = this._getPalette();
      const liveAmp = (this.state === 'SPEAKING' || this.state === 'LISTENING')
        ? this.audioLevel
        : this.state === 'THINKING' ? 0.25 : 0;
      if (this.mode === 'three' && this._three) {
        this._renderThree(pal, liveAmp);
      } else if (this.ctx) {
        this._renderCanvas2D(pal, liveAmp);
      }
    }

    getRendererMode() {
      return this.mode;
    }

    _getPalette() {
      const base = STATE_COLORS[this.state] || STATE_COLORS.IDLE;
      if (this.theme === 'purple_pulse' && (this.state === 'IDLE' || this.state === 'LISTENING')) {
        return {
          ...base,
          primary: 0xa855f7, secondary: 0x00f0ff, bright: 0xd8b4fe,
          pRgb: [168, 85, 247], sRgb: [0, 240, 255], bRgb: [216, 180, 254]
        };
      }
      if (this.theme === 'quantum_blue' && (this.state === 'IDLE' || this.state === 'LISTENING')) {
        return {
          ...base,
          primary: 0x38bdf8, secondary: 0x818cf8, bright: 0xbae6fd,
          pRgb: [56, 189, 248], sRgb: [129, 140, 248], bRgb: [186, 230, 253]
        };
      }
      return base;
    }

    _initThree() {
      try {
        const THREE = window.THREE;
        const renderer = new THREE.WebGLRenderer({ canvas: this.canvas, alpha: true, antialias: true, powerPreference: 'low-power' });
        renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));

        const scene = new THREE.Scene();
        const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 100);
        camera.position.z = 5.4;

        const group = new THREE.Group();
        scene.add(group);

        // Central holographic wireframe sphere
        const sphereGeo = new THREE.IcosahedronGeometry(1.15, 2);
        const sphereMat = new THREE.MeshBasicMaterial({ color: 0x00f0ff, wireframe: true, transparent: true, opacity: 0.45 });
        const sphere = new THREE.Mesh(sphereGeo, sphereMat);
        group.add(sphere);

        // Inner energy core
        const coreGeo = new THREE.SphereGeometry(0.56, 24, 24);
        const coreMat = new THREE.MeshBasicMaterial({ color: 0x7cf8ff, transparent: true, opacity: 0.72 });
        const core = new THREE.Mesh(coreGeo, coreMat);
        group.add(core);

        // 4 multi-axis orbital rings
        const rings = [];
        const ringSpecs = [
          { r: 1.55, tube: 0.018, tiltX: 1.15, tiltY: 0.3, color: 0x00f0ff },
          { r: 1.78, tube: 0.015, tiltX: -0.88, tiltY: 0.65, color: 0xa855f7 },
          { r: 2.02, tube: 0.012, tiltX: 0.45, tiltY: -1.05, color: 0x7cf8ff },
          { r: 2.24, tube: 0.01, tiltX: 1.38, tiltY: -0.45, color: 0xa855f7 }
        ];
        ringSpecs.forEach((spec) => {
          const geo = new THREE.TorusGeometry(spec.r, spec.tube, 8, 96);
          const mat = new THREE.MeshBasicMaterial({ color: spec.color, transparent: true, opacity: 0.78 });
          const mesh = new THREE.Mesh(geo, mat);
          mesh.rotation.x = spec.tiltX;
          mesh.rotation.y = spec.tiltY;
          group.add(mesh);
          rings.push(mesh);
        });

        // Orbiting glowing particle field
        const pCount = 240;
        const positions = new Float32Array(pCount * 3);
        for (let i = 0; i < pCount; i++) {
          const r = 1.35 + Math.random() * 1.45;
          const theta = Math.random() * Math.PI * 2;
          const phi = Math.acos(2 * Math.random() - 1);
          positions[i * 3] = r * Math.sin(phi) * Math.cos(theta);
          positions[i * 3 + 1] = r * Math.cos(phi);
          positions[i * 3 + 2] = r * Math.sin(phi) * Math.sin(theta);
        }
        const pGeo = new THREE.BufferGeometry();
        pGeo.setAttribute('position', new THREE.BufferAttribute(positions, 3));
        const pMat = new THREE.PointsMaterial({ color: 0x7cf8ff, size: 0.045, transparent: true, opacity: 0.75 });
        const points = new THREE.Points(pGeo, pMat);
        group.add(points);

        this._three = { renderer, scene, camera, sphere, sphereMat, core, coreMat, rings, points, pMat };
        return true;
      } catch (_err) {
        return false;
      }
    }

    _initCanvas2D() {
      this.ctx = this.canvas.getContext('2d');
      this.nodes = createFibonacciSphere(84);
      this.particles = Array.from({ length: 48 }, (_, idx) => ({
        radiusFactor: 0.62 + ((idx * 23) % 100) / 170,
        inclination: ((idx * 37) % 180) * (Math.PI / 180) - Math.PI / 2,
        azimuth: idx * 2.39996,
        speed: (0.45 + (idx % 5) * 0.2) * (idx % 2 === 0 ? 1 : -1),
        size: 1.3 + (idx % 4) * 0.65,
        secondary: idx % 3 === 0
      }));
    }

    resize() {
      if (!this.canvas) return;
      const rect = this.canvas.getBoundingClientRect();
      const w = Math.max(1, rect.width);
      const h = Math.max(1, rect.height);
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);

      if (this.mode === 'three' && this._three) {
        this._three.renderer.setSize(w, h, false);
        this._three.camera.aspect = w / h;
        this._three.camera.updateProjectionMatrix();
      } else if (this.ctx) {
        this.canvas.width = Math.floor(w * dpr);
        this.canvas.height = Math.floor(h * dpr);
        this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        this._w = w;
        this._h = h;
      }
    }

    pause() {
      this.running = false;
      if (this.rafId !== null) {
        cancelAnimationFrame(this.rafId);
        this.rafId = null;
      }
    }

    resume() {
      this.running = true;
      this.lastMs = 0;
      if (this.rafId === null) {
        this.rafId = requestAnimationFrame((ms) => this._tick(ms));
      }
    }

    _tick(nowMs) {
      this.rafId = null;
      if (!this.running || document.hidden) return;

      const minInterval = (this.state === 'IDLE' || this.state === 'OFFLINE') ? 38 : 22;
      if (nowMs - this.lastMs < minInterval) {
        this.rafId = requestAnimationFrame((ms) => this._tick(ms));
        return;
      }
      const dt = Math.min(0.06, this.lastMs > 0 ? (nowMs - this.lastMs) / 1000 : 0.03);
      this.lastMs = nowMs;

      const pal = this._getPalette();
      if (!this.reducedMotion) {
        this.phase += dt * pal.speed;
      }

      const liveAmp =
        this.state === 'SPEAKING' ? this.audioLevel :
        this.state === 'LISTENING' ? this.audioLevel :
        this.state === 'THINKING' ? (this.reducedMotion ? 0.25 : 0.22 + Math.abs(Math.sin(this.phase * 4)) * 0.2) :
        this.state === 'IDLE' ? (this.reducedMotion ? 0.04 : 0.05 + Math.abs(Math.sin(this.phase * 1.5)) * 0.05) : 0;

      if (this.mode === 'three' && this._three) {
        this._renderThree(pal, liveAmp);
      } else if (this.ctx) {
        this._renderCanvas2D(pal, liveAmp);
      }

      if (!this.reducedMotion) {
        this.rafId = requestAnimationFrame((ms) => this._tick(ms));
      }
    }

    _renderThree(pal, liveAmp) {
      const { renderer, scene, camera, sphere, sphereMat, core, coreMat, rings, points, pMat } = this._three;
      const t = this.phase;

      sphereMat.color.setHex(pal.primary);
      coreMat.color.setHex(pal.bright);
      pMat.color.setHex(this.state === 'THINKING' ? pal.secondary : pal.bright);

      const scale = 1 + liveAmp * 0.14;
      sphere.scale.setScalar(scale);
      sphere.rotation.y = t * 0.55;
      sphere.rotation.x = 0.28 + Math.sin(t * 0.4) * 0.18;

      core.scale.setScalar(0.92 + liveAmp * 0.32);
      coreMat.opacity = this.state === 'OFFLINE' ? 0.24 : 0.58 + liveAmp * 0.3;

      rings.forEach((ring, i) => {
        ring.material.color.setHex(i % 2 === 0 ? pal.primary : pal.secondary);
        ring.material.opacity = this.state === 'OFFLINE' ? 0.25 : 0.72;
        ring.rotation.z += 0.008 * (i % 2 === 0 ? 1 : -1) * pal.speed;
      });

      points.rotation.y = -t * 0.22;
      points.rotation.x = t * 0.11;
      renderer.render(scene, camera);
    }

    _renderCanvas2D(pal, liveAmp) {
      const ctx = this.ctx;
      const w = this._w || 300;
      const h = this._h || 300;
      const cx = w / 2;
      const cy = h / 2;
      const maxR = Math.min(w, h) * 0.45;
      if (maxR <= 6) return;

      const t = this.phase;
      const [pr, pg, pb] = pal.pRgb;
      const [sr, sg, sb] = pal.sRgb;
      const [br, bg, bb] = pal.bRgb;
      const offline = this.state === 'OFFLINE';
      const sphereR = maxR * (0.48 + liveAmp * 0.08);
      const fov = maxR * 3.1;

      const proj = (p) => {
        const sc = Math.max(0.45, Math.min(1.8, fov / (fov + p.z * maxR)));
        return { x: cx + p.x * sc, y: cy + p.y * sc, sc };
      };

      ctx.clearRect(0, 0, w, h);

      // Ambient volumetric halo (cyan + electric blue + purple)
      const halo = ctx.createRadialGradient(cx, cy, maxR * 0.05, cx, cy, maxR * 1.22);
      const ha = offline ? 0.14 : 0.28 + liveAmp * 0.24;
      halo.addColorStop(0, `rgba(${pr},${pg},${pb},${ha})`);
      halo.addColorStop(0.45, `rgba(41,121,255,${offline ? 0.05 : ha * 0.45})`);
      halo.addColorStop(0.75, `rgba(${sr},${sg},${sb},${ha * 0.34})`);
      halo.addColorStop(1, 'rgba(0,0,0,0)');
      ctx.fillStyle = halo;
      ctx.beginPath();
      ctx.arc(cx, cy, maxR * 1.22, 0, Math.PI * 2);
      ctx.fill();

      // Subtle radial light rays behind sphere when active
      if (!offline) {
        const bgRays = 18;
        const rLen = maxR * (0.95 + liveAmp * 0.18);
        ctx.lineWidth = 2.2;
        ctx.lineCap = 'round';
        for (let i = 0; i < bgRays; i++) {
          const ang = (i * Math.PI * 2) / bgRays + t * 0.09;
          const ra = (0.045 + liveAmp * 0.08) * (i % 2 === 0 ? 1 : 0.55);
          const rc = i % 3 === 0 ? `${sr},${sg},${sb}` : (i % 2 === 0 ? `${pr},${pg},${pb}` : '41,121,255');
          ctx.strokeStyle = `rgba(${rc},${ra})`;
          ctx.beginPath();
          ctx.moveTo(cx + Math.cos(ang) * sphereR * 0.55, cy + Math.sin(ang) * sphereR * 0.55);
          ctx.lineTo(cx + Math.cos(ang) * rLen, cy + Math.sin(ang) * rLen);
          ctx.stroke();
        }
      }

      // 4 tilted 3D orbital rings
      const drawRing = (r, tx, ty, sz, rgb, width, dashed) => {
        const segs = 60;
        ctx.lineCap = 'round';
        for (let i = 0; i < segs; i++) {
          if (dashed && Math.floor(i / 3) % 2 === 1) continue;
          const a1 = (i * Math.PI * 2) / segs;
          const a2 = ((i + 1) * Math.PI * 2) / segs;
          const p1 = rotate3D({ x: Math.cos(a1) * r, y: Math.sin(a1) * r, z: 0 }, tx, ty, sz);
          const p2 = rotate3D({ x: Math.cos(a2) * r, y: Math.sin(a2) * r, z: 0 }, tx, ty, sz);
          const o1 = proj(p1);
          const o2 = proj(p2);
          const depth = Math.max(0.18, Math.min(1, (p1.z / r) * 0.5 + 0.5));
          ctx.strokeStyle = `rgba(${rgb[0]},${rgb[1]},${rgb[2]},${depth * (offline ? 0.35 : 0.85)})`;
          ctx.lineWidth = width * (0.6 + depth * 0.55);
          ctx.beginPath();
          ctx.moveTo(o1.x, o1.y);
          ctx.lineTo(o2.x, o2.y);
          ctx.stroke();
        }
      };

      drawRing(maxR * 0.90, 1.18, 0.32 + t * 0.14, t * 0.45, pal.pRgb, 2.4, true);
      drawRing(maxR * 0.80, -0.92 + t * 0.1, 0.65, -t * 0.72, pal.sRgb, 2.0, false);
      drawRing(maxR * 0.70, 0.48, -1.05 + t * 0.22, t * 0.95, pal.bRgb, 1.5, true);
      drawRing(maxR * 0.60, 1.38, -0.45, -t * 1.1, pal.pRgb, 1.3, false);

      // 3D wireframe sphere (lat/long)
      const rx = 0.36 + Math.sin(t * 0.42) * 0.22;
      const ry = t * 0.62;
      const segs = 32;

      for (let li = 1; li < 7; li++) {
        const phi = -Math.PI / 2 + (Math.PI * li) / 7;
        const ringY = Math.sin(phi) * sphereR;
        const ringR = Math.cos(phi) * sphereR;
        ctx.strokeStyle = `rgba(${pr},${pg},${pb},${offline ? 0.18 : 0.35 + liveAmp * 0.2})`;
        ctx.lineWidth = 1.0;
        ctx.beginPath();
        for (let si = 0; si <= segs; si++) {
          const theta = (si * Math.PI * 2) / segs;
          const v = rotate3D({ x: Math.cos(theta) * ringR, y: ringY, z: Math.sin(theta) * ringR }, rx, ry, 0);
          const pt = proj(v);
          if (si === 0) ctx.moveTo(pt.x, pt.y); else ctx.lineTo(pt.x, pt.y);
        }
        ctx.stroke();
      }

      for (let li = 0; li < 8; li++) {
        const theta = (li * Math.PI) / 8;
        const rgb = li % 2 === 0 ? pal.pRgb : pal.sRgb;
        ctx.strokeStyle = `rgba(${rgb[0]},${rgb[1]},${rgb[2]},${offline ? 0.15 : 0.30 + liveAmp * 0.2})`;
        ctx.lineWidth = 1.0;
        ctx.beginPath();
        for (let si = 0; si <= segs; si++) {
          const phi = (si * Math.PI * 2) / segs;
          const v = rotate3D({
            x: Math.cos(phi) * Math.cos(theta) * sphereR,
            y: Math.sin(phi) * sphereR,
            z: Math.cos(phi) * Math.sin(theta) * sphereR
          }, rx, ry, 0);
          const pt = proj(v);
          if (si === 0) ctx.moveTo(pt.x, pt.y); else ctx.lineTo(pt.x, pt.y);
        }
        ctx.stroke();
      }

      // Inner plasma glow
      const coreR = sphereR * (0.68 + liveAmp * 0.22);
      const coreGrad = ctx.createRadialGradient(cx, cy, 2, cx, cy, coreR);
      coreGrad.addColorStop(0, `rgba(255,255,255,${offline ? 0.22 : 0.65})`);
      coreGrad.addColorStop(0.42, `rgba(${br},${bg},${bb},${offline ? 0.25 : 0.55})`);
      coreGrad.addColorStop(1, 'rgba(0,0,0,0)');
      ctx.fillStyle = coreGrad;
      ctx.beginPath();
      ctx.arc(cx, cy, coreR, 0, Math.PI * 2);
      ctx.fill();

      // Fibonacci geodesic glowing energy nodes
      this.nodes.forEach((n, idx) => {
        const wob = (this.state === 'SPEAKING' || this.state === 'LISTENING')
          ? 1 + Math.sin(t * 5 + idx * 0.85) * (0.04 + liveAmp * 0.1)
          : 1;
        const v = rotate3D({ x: n.x * sphereR * wob, y: n.y * sphereR * wob, z: n.z * sphereR * wob }, rx, ry, t * 0.08);
        const pt = proj(v);
        const depth = Math.max(0.15, Math.min(1, (v.z / sphereR) * 0.5 + 0.5));
        const rgb = idx % 4 === 0 ? pal.sRgb : pal.bRgb;
        ctx.fillStyle = `rgba(${rgb[0]},${rgb[1]},${rgb[2]},${depth * (offline ? 0.3 : 0.85)})`;
        ctx.beginPath();
        ctx.arc(pt.x, pt.y, (1.4 + depth * 1.9 + liveAmp) * pt.sc * 0.9, 0, Math.PI * 2);
        ctx.fill();
      });

      // Audio-reactive filaments
      if (this.state === 'LISTENING' || this.state === 'SPEAKING' || this.state === 'THINKING') {
        const rays = 36;
        for (let i = 0; i < rays; i++) {
          const ang = (i * Math.PI * 2) / rays + t * 0.45;
          const wave = Math.abs(Math.sin(i * 1.45 + t * (this.state === 'THINKING' ? 5.5 : 4.2)));
          const r1 = sphereR * 1.05;
          const r2 = r1 + 6 + wave * (14 + liveAmp * 22);
          const rgb = (this.state === 'THINKING' || i % 3 === 0) ? pal.sRgb : pal.bRgb;
          ctx.strokeStyle = `rgba(${rgb[0]},${rgb[1]},${rgb[2]},${0.42 + wave * 0.45})`;
          ctx.lineWidth = 1.9;
          ctx.beginPath();
          ctx.moveTo(cx + Math.cos(ang) * r1, cy + Math.sin(ang) * r1);
          ctx.lineTo(cx + Math.cos(ang) * r2, cy + Math.sin(ang) * r2);
          ctx.stroke();
        }
      }

      // Orbiting particles
      this.particles.forEach((p) => {
        const pr = maxR * p.radiusFactor;
        const a = p.azimuth + t * p.speed * 0.55;
        const v = rotate3D({ x: Math.cos(a) * pr, y: Math.sin(a) * pr * 0.65, z: Math.sin(a) * pr }, p.inclination, t * 0.22, 0);
        const pt = proj(v);
        const depth = Math.max(0.18, Math.min(1, (v.z / pr) * 0.5 + 0.5));
        const rgb = p.secondary ? pal.sRgb : pal.bRgb;
        ctx.fillStyle = `rgba(${rgb[0]},${rgb[1]},${rgb[2]},${depth * (offline ? 0.25 : 0.72)})`;
        ctx.beginPath();
        ctx.arc(pt.x, pt.y, p.size * pt.sc * 0.85, 0, Math.PI * 2);
        ctx.fill();
      });
    }
  }

  window.NovexHoloCore = NovexHoloCore;
})();
