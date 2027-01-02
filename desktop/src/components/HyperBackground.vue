<script setup lang="ts">
import { ref, onMounted, onUnmounted, watch } from 'vue'
import { hyperBackgroundVertexShader, hyperBackgroundFragmentShader } from '@/shaders/hyperBackground'
import {
  targetFrameIntervalMsForBackgroundMode,
  type NowPlayingBackgroundMode,
} from '@/modules/playback/nowPlayingVisual'
import { createLogger } from '@/utils/logger'

const log = createLogger('hyper-background')

const props = withDefaults(defineProps<{
  colors?: [number[], number[], number[], number[], number[]]
  mode?: NowPlayingBackgroundMode
  isPlaying?: boolean
  active?: boolean
  lightOffset?: number
  saturateOffset?: number
  lightMode?: boolean
}>(), {
  colors: () => [
    [0.18, 0.20, 0.24, 1],
    [0.26, 0.29, 0.34, 1],
    [0.36, 0.39, 0.44, 1],
    [0.09, 0.10, 0.12, 1],
    [0.22, 0.25, 0.30, 1],
  ],
  mode: 'hyper_balanced',
  isPlaying: true,
  active: true,
  lightOffset: 0,
  saturateOffset: 0,
  lightMode: false,
})

const canvas = ref<HTMLCanvasElement>()
let gl: WebGLRenderingContext | null = null
let program: WebGLProgram | null = null
let quadBuffer: WebGLBuffer | null = null
let animFrame = 0
let lastClockMs = 0
let lastDrawnMs = 0
let animTimeSec = 0

// 与 Android NowPlayingHyperBackdrop 保持一致的柔和流速与调色板过渡时长
const ANIM_SPEED_RAD_PER_SEC = 0.52
const PALETTE_TRANSITION_MS = 560

const smoothColors: number[][] = props.colors.map(c => c.slice())
let smoothLightOffset = props.lightOffset
let smoothSaturateOffset = props.saturateOffset
let smoothLightMode = props.lightMode ? 1 : 0
const transStartColors: number[][] = smoothColors.map(c => c.slice())
let transStartLight = props.lightOffset
let transStartSaturate = props.saturateOffset
let transStartLightMode = smoothLightMode
let transStartMs = 0
let transitioning = false
const targetColors: number[][] = smoothColors.map(c => c.slice())
let targetLight = props.lightOffset
let targetSaturate = props.saturateOffset
let targetLightMode = smoothLightMode

let uResolution: WebGLUniformLocation | null = null
let uTime: WebGLUniformLocation | null = null
let uColor0: WebGLUniformLocation | null = null
let uColor1: WebGLUniformLocation | null = null
let uColor2: WebGLUniformLocation | null = null
let uColor3: WebGLUniformLocation | null = null
let uColor4: WebGLUniformLocation | null = null
let uLightOffset: WebGLUniformLocation | null = null
let uSaturateOffset: WebGLUniformLocation | null = null
let uLightMode: WebGLUniformLocation | null = null

function lerpVal(current: number, target: number, t: number): number {
  return current + (target - current) * t
}

function easeInOutCubic(t: number): number {
  const x = t < 0 ? 0 : t > 1 ? 1 : t
  if (x < 0.5) return 4 * x * x * x
  const f = -2 * x + 2
  return 1 - (f * f * f) / 2
}

function colorsChanged(): boolean {
  for (let i = 0; i < 5; i++) {
    for (let j = 0; j < 4; j++) {
      if (targetColors[i][j] !== props.colors[i][j]) return true
    }
  }
  const nextLightMode = props.lightMode ? 1 : 0
  return targetLight !== props.lightOffset
    || targetSaturate !== props.saturateOffset
    || targetLightMode !== nextLightMode
}

function startTransitionIfNeeded(nowMs: number) {
  if (!colorsChanged()) return
  for (let i = 0; i < 5; i++) transStartColors[i] = smoothColors[i].slice()
  transStartLight = smoothLightOffset
  transStartSaturate = smoothSaturateOffset
  transStartLightMode = smoothLightMode
  for (let i = 0; i < 5; i++) {
    for (let j = 0; j < 4; j++) targetColors[i][j] = props.colors[i][j]
  }
  targetLight = props.lightOffset
  targetSaturate = props.saturateOffset
  targetLightMode = props.lightMode ? 1 : 0
  transStartMs = nowMs
  transitioning = true
}

function compileShader(ctx: WebGLRenderingContext, src: string, type: number): WebGLShader | null {
  const shader = ctx.createShader(type)
  if (!shader) return null
  ctx.shaderSource(shader, src)
  ctx.compileShader(shader)
  if (!ctx.getShaderParameter(shader, ctx.COMPILE_STATUS)) {
    log.error('Shader compile error:', ctx.getShaderInfoLog(shader))
    ctx.deleteShader(shader)
    return null
  }
  return shader
}

function drawFrame(nowMs: number) {
  if (!gl || !program || !canvas.value) return
  const c = canvas.value
  const dprCap = window.devicePixelRatio >= 2 ? 1.5 : 1.0
  const dpr = Math.min(window.devicePixelRatio || 1, dprCap)
  const w = Math.max(1, Math.round(c.clientWidth * dpr))
  const h = Math.max(1, Math.round(c.clientHeight * dpr))
  if (c.width !== w || c.height !== h) {
    c.width = w
    c.height = h
  }
  gl.viewport(0, 0, w, h)

  startTransitionIfNeeded(nowMs)
  if (transitioning) {
    const raw = (nowMs - transStartMs) / PALETTE_TRANSITION_MS
    const f = easeInOutCubic(raw)
    for (let i = 0; i < 5; i++) {
      for (let j = 0; j < 4; j++) {
        smoothColors[i][j] = lerpVal(transStartColors[i][j], targetColors[i][j], f)
      }
    }
    smoothLightOffset = lerpVal(transStartLight, targetLight, f)
    smoothSaturateOffset = lerpVal(transStartSaturate, targetSaturate, f)
    smoothLightMode = lerpVal(transStartLightMode, targetLightMode, f)
    if (raw >= 1) transitioning = false
  }

  gl.uniform2f(uResolution, w, h)
  gl.uniform1f(uTime, animTimeSec)
  gl.uniform4fv(uColor0, smoothColors[0])
  gl.uniform4fv(uColor1, smoothColors[1])
  gl.uniform4fv(uColor2, smoothColors[2])
  gl.uniform4fv(uColor3, smoothColors[3])
  gl.uniform4fv(uColor4, smoothColors[4])
  gl.uniform1f(uLightOffset, smoothLightOffset)
  gl.uniform1f(uSaturateOffset, smoothSaturateOffset)
  gl.uniform1f(uLightMode, smoothLightMode)

  gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
}

function shouldKeepAnimating(): boolean {
  return props.active && !document.hidden && (props.isPlaying || transitioning)
}

function scheduleNextFrame() {
  if (animFrame || !gl || !program || !shouldKeepAnimating()) return
  animFrame = requestAnimationFrame(tick)
}

function stopLoop() {
  if (animFrame) {
    cancelAnimationFrame(animFrame)
    animFrame = 0
  }
}

function tick(nowMs: number) {
  animFrame = 0
  if (!gl || !program || document.hidden) return

  const intervalMs = Math.max(16.6667, targetFrameIntervalMsForBackgroundMode(props.mode))
  if (lastClockMs === 0) {
    lastClockMs = nowMs
    lastDrawnMs = nowMs
    drawFrame(nowMs)
    scheduleNextFrame()
    return
  }

  if (nowMs - lastDrawnMs < intervalMs - 1) {
    scheduleNextFrame()
    return
  }

  const dtSec = Math.min(Math.max((nowMs - lastClockMs) / 1000, 0), 0.1)
  lastClockMs = nowMs
  lastDrawnMs = nowMs

  if (props.isPlaying) {
    animTimeSec += dtSec * ANIM_SPEED_RAD_PER_SEC
  }
  drawFrame(nowMs)
  scheduleNextFrame()
}

function initGL() {
  if (!canvas.value) return
  gl = canvas.value.getContext('webgl', {
    alpha: false,
    antialias: false,
    premultipliedAlpha: false,
    preserveDrawingBuffer: true,
  })
  if (!gl) {
    log.error('WebGL not supported')
    return
  }

  const vs = compileShader(gl, hyperBackgroundVertexShader, gl.VERTEX_SHADER)
  const fs = compileShader(gl, hyperBackgroundFragmentShader, gl.FRAGMENT_SHADER)
  if (!vs || !fs) return

  program = gl.createProgram()!
  gl.attachShader(program, vs)
  gl.attachShader(program, fs)
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    log.error('Program link error:', gl.getProgramInfoLog(program))
    gl.deleteShader(vs)
    gl.deleteShader(fs)
    gl.deleteProgram(program)
    program = null
    return
  }
  gl.detachShader(program, vs)
  gl.detachShader(program, fs)
  gl.deleteShader(vs)
  gl.deleteShader(fs)
  gl.useProgram(program)

  quadBuffer = gl.createBuffer()
  gl.bindBuffer(gl.ARRAY_BUFFER, quadBuffer)
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW)
  const aPos = gl.getAttribLocation(program, 'a_position')
  gl.enableVertexAttribArray(aPos)
  gl.vertexAttribPointer(aPos, 2, gl.FLOAT, false, 0, 0)

  uResolution = gl.getUniformLocation(program, 'u_resolution')
  uTime = gl.getUniformLocation(program, 'u_time')
  uColor0 = gl.getUniformLocation(program, 'u_color0')
  uColor1 = gl.getUniformLocation(program, 'u_color1')
  uColor2 = gl.getUniformLocation(program, 'u_color2')
  uColor3 = gl.getUniformLocation(program, 'u_color3')
  uColor4 = gl.getUniformLocation(program, 'u_color4')
  uLightOffset = gl.getUniformLocation(program, 'u_lightOffset')
  uSaturateOffset = gl.getUniformLocation(program, 'u_saturateOffset')
  uLightMode = gl.getUniformLocation(program, 'u_lightMode')

  for (let i = 0; i < 5; i++) {
    for (let j = 0; j < 4; j++) {
      smoothColors[i][j] = props.colors[i][j]
      targetColors[i][j] = props.colors[i][j]
    }
  }
  smoothLightOffset = props.lightOffset
  smoothSaturateOffset = props.saturateOffset
  smoothLightMode = props.lightMode ? 1 : 0
  targetLight = props.lightOffset
  targetSaturate = props.saturateOffset
  targetLightMode = smoothLightMode

  lastClockMs = 0
  lastDrawnMs = 0
  drawFrame(performance.now())
  scheduleNextFrame()
}

function handleVisibilityChange() {
  if (document.hidden) {
    stopLoop()
  } else if (gl && program) {
    lastClockMs = performance.now()
    lastDrawnMs = 0
    scheduleNextFrame()
  }
}

function handleResize() {
  if (gl && program) {
    drawFrame(performance.now())
  }
}

watch(
  () => [props.colors, props.lightOffset, props.saturateOffset, props.lightMode],
  () => {
    if (!gl || !program) return
    startTransitionIfNeeded(performance.now())
    lastClockMs = performance.now()
    if (!document.hidden) scheduleNextFrame()
  },
  { deep: true },
)

watch(
  () => [props.isPlaying, props.mode, props.active],
  () => {
    if (!gl || !program) return
    if (!props.active) {
      // 收起过渡期间保留最后一帧缓冲并立即停帧，避免 WebGL 与位移合成竞争导致闪跳
      stopLoop()
      return
    }
    lastClockMs = performance.now()
    lastDrawnMs = 0
    if (shouldKeepAnimating()) {
      scheduleNextFrame()
    } else {
      stopLoop()
      drawFrame(performance.now())
    }
  },
)

onMounted(() => {
  initGL()
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('resize', handleResize)
  stopLoop()
  if (gl) {
    if (quadBuffer) gl.deleteBuffer(quadBuffer)
    if (program) gl.deleteProgram(program)
    gl.getExtension('WEBGL_lose_context')?.loseContext()
  }
  quadBuffer = null
  program = null
  gl = null
})
</script>

<template>
  <canvas ref="canvas" class="hyper-bg" />
</template>

<style scoped>
.hyper-bg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 0;
  pointer-events: none;
}
</style>
