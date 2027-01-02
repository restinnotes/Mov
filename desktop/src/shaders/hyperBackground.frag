precision highp float;

uniform vec2 u_resolution;
uniform float u_time;
uniform vec4 u_color0;
uniform vec4 u_color1;
uniform vec4 u_color2;
uniform vec4 u_color3;
uniform vec4 u_color4;
uniform float u_lightOffset;
uniform float u_saturateOffset;
uniform float u_lightMode;

vec3 rgb2hsv(vec3 c) {
  vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

vec3 hsv2rgb(vec3 c) {
  vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
  vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
  return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

float gradientNoise(vec2 xy) {
  return fract(52.9829189 * fract(dot(xy, vec2(0.06711056, 0.00583715))));
}

float blobWeight(vec2 p, vec2 center, vec2 radii) {
  vec2 d = (p - center) / max(radii, vec2(0.08, 0.08));
  float distSq = dot(d, d);
  return exp(-distSq * 1.45);
}

void main() {
  vec2 safeRes = max(u_resolution, vec2(1.0, 1.0));
  vec2 vUv = gl_FragCoord.xy / safeRes;
  float aspect = safeRes.x / safeRes.y;
  vec2 p = vec2((vUv.x - 0.5) * aspect + 0.5, vUv.y);

  // 丝绸流动扭曲（对齐 Android NowPlayingHyperBackdrop.kt，不含音频律动）
  float flowAmp = 0.055;
  vec2 warp = vec2(
    sin(p.y * 3.1 + u_time * 0.72) * cos(p.x * 2.2 - u_time * 0.48),
    cos(p.x * 2.9 - u_time * 0.64) * sin(p.y * 2.4 + u_time * 0.52)
  );
  vec2 wp = p + warp * flowAmp;

  // 4 团不同李萨如轨道的光云，在深邃底色 u_color3 上拉开明暗层次
  vec2 c0Pos = vec2(0.46 + 0.22 * sin(u_time * 0.55), 0.54 + 0.18 * cos(u_time * 0.43));
  vec2 c1Pos = vec2(0.22 + 0.28 * cos(u_time * 0.68 + 1.1), 0.68 + 0.22 * sin(u_time * 0.51 + 0.4));
  vec2 c2Pos = vec2(0.78 + 0.24 * sin(u_time * 0.61 + 2.4), 0.72 + 0.20 * cos(u_time * 0.49 + 1.7));
  vec2 c4Pos = vec2(0.55 + 0.30 * cos(u_time * 0.47 + 3.8), 0.24 + 0.18 * sin(u_time * 0.63 + 2.1));

  float w0 = blobWeight(wp, c0Pos, vec2(0.58, 0.52)) * 0.78;
  float w1 = blobWeight(wp, c1Pos, vec2(0.46, 0.44)) * 0.72;
  float w2 = blobWeight(wp, c2Pos, vec2(0.48, 0.42)) * 0.64;
  float w4 = blobWeight(wp, c4Pos, vec2(0.54, 0.44)) * 0.62;

  // 暗色通道：深邃基底 + 逐层柔和滤色/混色，保留色彩纯度与纵深
  vec3 darkRgb = u_color3.rgb * 0.90;
  darkRgb = mix(darkRgb, u_color0.rgb, clamp(w0 * 0.82, 0.0, 0.88));
  darkRgb = mix(darkRgb, u_color4.rgb, clamp(w4 * 0.72, 0.0, 0.80));
  vec3 glow1 = u_color1.rgb * clamp(w1 * 0.58, 0.0, 1.0);
  vec3 glow2 = u_color2.rgb * clamp(w2 * 0.50, 0.0, 1.0);
  darkRgb = 1.0 - (1.0 - darkRgb) * (1.0 - glow1 * 0.78);
  darkRgb = 1.0 - (1.0 - darkRgb) * (1.0 - glow2 * 0.68);

  // 比例饱和度控制：黑白封面 u_saturateOffset == 0 且 hsv.y ~ 0，绝不凭空注入红/粉色偏
  vec3 darkHsv = rgb2hsv(clamp(darkRgb, 0.0, 1.0));
  if (u_saturateOffset > 0.001 && darkHsv.y > 0.03) {
    float satScale = 1.0 + u_saturateOffset * 0.35;
    float satLimit = mix(0.68, 0.84, smoothstep(0.28, 0.72, darkHsv.z));
    darkHsv.y = clamp(min(darkHsv.y * satScale, satLimit), 0.0, 1.0);
  }
  darkHsv.z = clamp(darkHsv.z * 0.96 + u_lightOffset * 0.4, 0.0, 0.88);
  darkRgb = hsv2rgb(darkHsv);

  // 柔和暗角与上下压暗，保证专辑封面与控件清晰突出
  float topBottomShade = mix(0.62, 1.04, smoothstep(0.06, 0.78, vUv.y));
  float edgeDist = length((vUv - vec2(0.5, 0.54)) * vec2(1.15, 1.0));
  float vignette = mix(1.04, 0.76, smoothstep(0.32, 0.92, edgeDist));
  darkRgb *= topBottomShade * vignette;

  // 浅色通道：温润纸感基底 + 水彩丝绸晕染，无暗角压黑，保证深色文字通透易读
  vec3 lightRgb = u_color3.rgb;
  lightRgb = mix(lightRgb, u_color0.rgb, clamp(w0 * 0.52, 0.0, 0.62));
  lightRgb = mix(lightRgb, u_color4.rgb, clamp(w4 * 0.44, 0.0, 0.54));
  lightRgb = mix(lightRgb, u_color1.rgb, clamp(w1 * 0.46, 0.0, 0.56));
  lightRgb = mix(lightRgb, u_color2.rgb, clamp(w2 * 0.40, 0.0, 0.48));
  vec3 lightHsv = rgb2hsv(clamp(lightRgb, 0.0, 1.0));
  if (u_saturateOffset > 0.001 && lightHsv.y > 0.025) {
    lightHsv.y = clamp(min(lightHsv.y * (1.0 + u_saturateOffset * 0.25), 0.36), 0.0, 1.0);
  }
  lightHsv.z = clamp(max(lightHsv.z, 0.87) + u_lightOffset * 0.25, 0.86, 0.975);
  lightRgb = hsv2rgb(lightHsv);
  float lightEdgeVeil = smoothstep(0.28, 0.95, edgeDist) * 0.16 + (1.0 - smoothstep(0.08, 0.75, vUv.y)) * 0.10;
  lightRgb = mix(lightRgb, vec3(0.969, 0.953, 0.929), clamp(lightEdgeVeil, 0.0, 0.28));

  vec3 rgb = mix(darkRgb, lightRgb, clamp(u_lightMode, 0.0, 1.0));

  // 轻微抖动去色带
  float dither = (gradientNoise(gl_FragCoord.xy) - 0.5) * (4.0 / 255.0);
  rgb = clamp(rgb + dither, 0.0, 1.0);
  gl_FragColor = vec4(rgb, 1.0);
}
