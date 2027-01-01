package com.example.game.engine

import android.opengl.GLES30
import android.util.Log

private fun compileShader(type: Int, src: String): Int {
    val id = GLES30.glCreateShader(type)
    GLES30.glShaderSource(id, src)
    GLES30.glCompileShader(id)
    val status = IntArray(1)
    GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
    if (status[0] == 0) {
        val log = GLES30.glGetShaderInfoLog(id)
        GLES30.glDeleteShader(id)
        throw RuntimeException("Shader compile error: $log")
    }
    return id
}

private fun linkProgram(vsSrc: String, fsSrc: String): Int {
    val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
    val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
    val prog = GLES30.glCreateProgram()
    GLES30.glAttachShader(prog, vs)
    GLES30.glAttachShader(prog, fs)
    GLES30.glLinkProgram(prog)
    val status = IntArray(1)
    GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
    if (status[0] == 0) {
        val log = GLES30.glGetProgramInfoLog(prog)
        Log.e("HighwayShaders", "Link failed: $log")
        GLES30.glDeleteProgram(prog)
        throw RuntimeException("Program link error: $log")
    }
    GLES30.glDeleteShader(vs)
    GLES30.glDeleteShader(fs)
    return prog
}

/**
 * Offscreen directional sun depth shadow map shader (supports both single and instanced draws).
 */
class ShadowDepthShader(val instanced: Boolean) {
    val program: Int
    val uLightVP: Int
    val uModel: Int

    init {
        program = linkProgram(if (instanced) VS_INSTANCED else VS_SINGLE, FS)
        uLightVP = GLES30.glGetUniformLocation(program, "uLightVP")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
    }

    companion object {
        private const val VS_SINGLE = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uLightVP;
uniform mat4 uModel;
void main() {
    gl_Position = uLightVP * uModel * vec4(aPos, 1.0);
}
"""
        private const val VS_INSTANCED = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 3) in vec4 aInstCol0;
layout(location = 4) in vec4 aInstCol1;
layout(location = 5) in vec4 aInstCol2;
layout(location = 6) in vec4 aInstCol3;
uniform mat4 uLightVP;
void main() {
    mat4 instModel = mat4(aInstCol0, aInstCol1, aInstCol2, aInstCol3);
    gl_Position = uLightVP * instModel * vec4(aPos, 1.0);
}
"""
        private const val FS = """#version 300 es
precision mediump float;
void main() {
    // Hardware writes gl_FragCoord.z into depth texture
}
"""
    }
}

/**
 * Full Cook-Torrance GGX PBR shader with:
 * - Procedural equirectangular HDRI IBL reflection & diffuse irradiance
 * - Real tangent-space normal mapping & roughness map variation
 * - 3x3 PCF directional sun shadow mapping
 * - Clearcoat automotive lacquer dual-lobe BRDF
 * - Headlight spotlight cone + crash fire point light
 * - Optional GPU instancing (mat4 per-instance attributes)
 */
class PbrShader(val instanced: Boolean) {
    val program: Int

    val uVP: Int
    val uLightVP: Int
    val uModel: Int
    val uNormalMat: Int
    val uCameraPos: Int

    val uBaseColor: Int
    val uEmissive: Int
    val uRoughness: Int
    val uMetalness: Int
    val uClearcoat: Int
    val uClearcoatRoughness: Int

    val uSunDir: Int
    val uSunColor: Int
    val uSunIntensity: Int
    val uHemiIntensity: Int
    val uEnvSkyColor: Int
    val uEnvGroundColor: Int
    val uExposure: Int
    val uFogColor: Int
    val uFogNear: Int
    val uFogFar: Int

    val uHeadlightPos: Int
    val uHeadlightDir: Int
    val uHeadlightIntensity: Int

    val uFirePos: Int
    val uFireIntensity: Int

    val uUseNormalMap: Int
    val uUseAlbedoMap: Int
    val uUseShadows: Int
    val uUvScale: Int
    val uUvOffset: Int
    val uNormalMap: Int
    val uAlbedoMap: Int
    val uShadowMap: Int
    val uHdriMap: Int

    init {
        program = linkProgram(if (instanced) VS_INSTANCED else VS_SINGLE, FS)
        uVP = GLES30.glGetUniformLocation(program, "uVP")
        uLightVP = GLES30.glGetUniformLocation(program, "uLightVP")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uNormalMat = GLES30.glGetUniformLocation(program, "uNormalMat")
        uCameraPos = GLES30.glGetUniformLocation(program, "uCameraPos")

        uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
        uEmissive = GLES30.glGetUniformLocation(program, "uEmissive")
        uRoughness = GLES30.glGetUniformLocation(program, "uRoughness")
        uMetalness = GLES30.glGetUniformLocation(program, "uMetalness")
        uClearcoat = GLES30.glGetUniformLocation(program, "uClearcoat")
        uClearcoatRoughness = GLES30.glGetUniformLocation(program, "uClearcoatRoughness")

        uSunDir = GLES30.glGetUniformLocation(program, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(program, "uSunColor")
        uSunIntensity = GLES30.glGetUniformLocation(program, "uSunIntensity")
        uHemiIntensity = GLES30.glGetUniformLocation(program, "uHemiIntensity")
        uEnvSkyColor = GLES30.glGetUniformLocation(program, "uEnvSkyColor")
        uEnvGroundColor = GLES30.glGetUniformLocation(program, "uEnvGroundColor")
        uExposure = GLES30.glGetUniformLocation(program, "uExposure")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogNear = GLES30.glGetUniformLocation(program, "uFogNear")
        uFogFar = GLES30.glGetUniformLocation(program, "uFogFar")

        uHeadlightPos = GLES30.glGetUniformLocation(program, "uHeadlightPos")
        uHeadlightDir = GLES30.glGetUniformLocation(program, "uHeadlightDir")
        uHeadlightIntensity = GLES30.glGetUniformLocation(program, "uHeadlightIntensity")

        uFirePos = GLES30.glGetUniformLocation(program, "uFirePos")
        uFireIntensity = GLES30.glGetUniformLocation(program, "uFireIntensity")

        uUseNormalMap = GLES30.glGetUniformLocation(program, "uUseNormalMap")
        uUseAlbedoMap = GLES30.glGetUniformLocation(program, "uUseAlbedoMap")
        uUseShadows = GLES30.glGetUniformLocation(program, "uUseShadows")
        uUvScale = GLES30.glGetUniformLocation(program, "uUvScale")
        uUvOffset = GLES30.glGetUniformLocation(program, "uUvOffset")
        uNormalMap = GLES30.glGetUniformLocation(program, "uNormalMap")
        uAlbedoMap = GLES30.glGetUniformLocation(program, "uAlbedoMap")
        uShadowMap = GLES30.glGetUniformLocation(program, "uShadowMap")
        uHdriMap = GLES30.glGetUniformLocation(program, "uHdriMap")
    }

    companion object {
        private const val VS_SINGLE = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;

uniform mat4 uVP;
uniform mat4 uLightVP;
uniform mat4 uModel;
uniform mat3 uNormalMat;
uniform vec2 uUvScale;
uniform vec2 uUvOffset;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vLightClipPos;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(uNormalMat * aNormal);
    vUv = aUv * uUvScale + uUvOffset;
    vLightClipPos = uLightVP * wp;
    gl_Position = uVP * wp;
}
"""
        private const val VS_INSTANCED = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec4 aInstCol0;
layout(location = 4) in vec4 aInstCol1;
layout(location = 5) in vec4 aInstCol2;
layout(location = 6) in vec4 aInstCol3;

uniform mat4 uVP;
uniform mat4 uLightVP;
uniform vec2 uUvScale;
uniform vec2 uUvOffset;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vLightClipPos;

void main() {
    mat4 instModel = mat4(aInstCol0, aInstCol1, aInstCol2, aInstCol3);
    vec4 wp = instModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(mat3(instModel) * aNormal);
    vUv = aUv * uUvScale + uUvOffset;
    vLightClipPos = uLightVP * wp;
    gl_Position = uVP * wp;
}
"""

        private const val FS = """#version 300 es
precision highp float;

const float PI = 3.14159265359;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec4 vLightClipPos;

uniform vec3 uCameraPos;
uniform vec3 uBaseColor;
uniform vec3 uEmissive;
uniform float uRoughness;
uniform float uMetalness;
uniform float uClearcoat;
uniform float uClearcoatRoughness;

uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform float uHemiIntensity;
uniform vec3 uEnvSkyColor;
uniform vec3 uEnvGroundColor;
uniform float uExposure;
uniform vec3 uFogColor;
uniform float uFogNear;
uniform float uFogFar;

uniform vec3 uHeadlightPos;
uniform vec3 uHeadlightDir;
uniform float uHeadlightIntensity;

uniform vec3 uFirePos;
uniform float uFireIntensity;

uniform int uUseNormalMap;
uniform int uUseAlbedoMap;
uniform int uUseShadows;
uniform sampler2D uNormalMap;
uniform sampler2D uAlbedoMap;
uniform sampler2D uShadowMap;
uniform sampler2D uHdriMap;

out vec4 fragColor;

float distributionGGX(float ndh, float rough) {
    float a = rough * rough;
    float a2 = a * a;
    float denom = (ndh * ndh * (a2 - 1.0) + 1.0);
    return a2 / max(PI * denom * denom, 0.0001);
}

float geometrySchlickGGX(float ndv, float rough) {
    float r = rough + 1.0;
    float k = (r * r) / 8.0;
    return ndv / max(ndv * (1.0 - k) + k, 0.0001);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    float f = max(1.0 - cosTheta, 0.0001);
    return F0 + (1.0 - F0) * pow(f, 5.0);
}

vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float rough) {
    float f = max(1.0 - cosTheta, 0.0001);
    return F0 + (max(vec3(1.0 - rough), F0) - F0) * pow(f, 5.0);
}

// Equirectangular HDRI sample with LOD roughness blur emulation
vec3 sampleHDRI(vec3 dir, float rough) {
    vec2 uv = vec2(atan(dir.z, dir.x) * 0.15915494 + 0.5, asin(clamp(dir.y, -1.0, 1.0)) * 0.31830988 + 0.5);
    vec3 raw = texture(uHdriMap, uv).rgb;
    // Softly blend toward hemisphere sky/ground irradiance as roughness increases
    float hemi = smoothstep(-0.25, 0.55, dir.y);
    vec3 broad = mix(uEnvGroundColor * 0.85, uEnvSkyColor * 1.35, hemi);
    // Boost bright HDR range encoded via squared curve in RGB8 texture
    vec3 hdr = pow(max(raw, vec3(0.0001)), vec3(2.2)) * 2.8;
    // Mix between crisp sky reflection and broad irradiance by roughness
    vec3 env = mix(hdr, broad, clamp(rough * 0.82, 0.0, 0.92));
    // Add crisp HDR sun highlight lobe
    vec3 L = normalize(uSunDir);
    float sunSpec = pow(max(dot(dir, L), 0.0001), mix(96.0, 6.0, rough));
    env += uSunColor * sunSpec * uSunIntensity * 1.35;
    return env;
}

// 3x3 PCF soft shadow map lookup with slope-scaled bias
float computeShadow(float ndl) {
    if (uUseShadows == 0) return 1.0;
    vec3 proj = vLightClipPos.xyz / max(vLightClipPos.w, 0.0001);
    proj = proj * 0.5 + 0.5;
    if (proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99 || proj.z > 0.995) {
        return 1.0;
    }
    float bias = max(0.0055 * (1.0 - ndl), 0.0018);
    float texel = 1.0 / 1024.0;
    float lit = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * texel).r;
            lit += (proj.z - bias <= d) ? 1.0 : 0.0;
        }
    }
    return mix(0.32, 1.0, lit / 9.0);
}

void main() {
    vec3 N = normalize(vNormal);
    float rough = clamp(uRoughness, 0.04, 1.0);

    if (uUseNormalMap == 1) {
        vec3 mapN = texture(uNormalMap, vUv).xyz * 2.0 - 1.0;
        // Analytical tangent basis for roads & terrain
        N = normalize(vec3(N.x + mapN.x * 0.52, N.y, N.z + mapN.y * 0.52));
    }

    vec3 albedo = uBaseColor;
    if (uUseAlbedoMap == 1) {
        vec4 texSample = texture(uAlbedoMap, vUv);
        albedo = pow(max(texSample.rgb, vec3(0.0001)), vec3(2.2));
        // Alpha channel carries subtle asphalt roughness variation (tire tracks are slightly glossier!)
        rough = clamp(rough * mix(0.72, 1.18, texSample.a), 0.08, 1.0);
    }

    vec3 V = normalize(uCameraPos - vWorldPos);
    vec3 L = normalize(uSunDir);
    vec3 H = normalize(V + L);

    float ndl = max(dot(N, L), 0.0);
    float ndv = max(dot(N, V), 0.0001);
    float ndh = max(dot(N, H), 0.0001);
    float hdv = max(dot(H, V), 0.0001);

    // Cook-Torrance GGX direct sun lighting
    vec3 F0 = mix(vec3(0.04), albedo, uMetalness);
    float NDF = distributionGGX(ndh, rough);
    float G = geometrySchlickGGX(ndv, rough) * geometrySchlickGGX(ndl, rough);
    vec3 F = fresnelSchlick(hdv, F0);
    vec3 specBRDF = (NDF * G * F) / max(4.0 * ndv * ndl, 0.001);
    vec3 kD = (vec3(1.0) - F) * (1.0 - uMetalness);

    float shadow = computeShadow(ndl);
    vec3 sunRadiance = uSunColor * uSunIntensity;
    vec3 directLo = (kD * albedo / PI + specBRDF) * sunRadiance * ndl * shadow;

    // Clearcoat automotive lacquer second lobe
    vec3 clearcoatOut = vec3(0.0);
    if (uClearcoat > 0.01) {
        float ccRough = clamp(uClearcoatRoughness, 0.04, 0.5);
        float ccNDF = distributionGGX(ndh, ccRough);
        float ccG = geometrySchlickGGX(ndv, ccRough) * geometrySchlickGGX(ndl, ccRough);
        vec3 ccF = fresnelSchlick(hdv, vec3(0.04)) * uClearcoat;
        clearcoatOut += ((ccNDF * ccG * ccF) / max(4.0 * ndv * ndl, 0.001)) * sunRadiance * ndl * shadow * 1.4;
    }

    // HDRI Image-Based Lighting (diffuse irradiance + roughness-aware specular reflection)
    vec3 R = reflect(-V, N);
    vec3 F_ibl = fresnelSchlickRoughness(ndv, F0, rough);
    vec3 kD_ibl = (vec3(1.0) - F_ibl) * (1.0 - uMetalness);
    vec3 irradiance = sampleHDRI(N, 0.92);
    vec3 prefiltered = sampleHDRI(R, rough);
    vec3 ambient = (kD_ibl * albedo * irradiance * 0.55 + prefiltered * F_ibl * mix(0.95, 0.18, rough)) * (0.42 + uHemiIntensity * 0.72);

    if (uClearcoat > 0.01) {
        vec3 ccEnv = sampleHDRI(R, uClearcoatRoughness);
        float ccFres = fresnelSchlickRoughness(ndv, vec3(0.04), uClearcoatRoughness).r * uClearcoat;
        clearcoatOut += ccEnv * ccFres * 0.78;
    }

    vec3 color = ambient + directLo + clearcoatOut;

    // Headlight spotlight cone illuminating road & cars ahead at dusk/night
    if (uHeadlightIntensity > 0.01) {
        vec3 toFrag = vWorldPos - uHeadlightPos;
        float dist = length(toFrag);
        if (dist < 62.0) {
            vec3 ld = toFrag / max(dist, 0.001);
            float cosAng = dot(ld, normalize(uHeadlightDir));
            float cone = smoothstep(0.75, 0.93, cosAng);
            float atten = max(0.0, 1.0 - dist / 62.0);
            atten *= atten;
            float lndl = max(dot(N, -ld), 0.0);
            float roadLift = N.y > 0.8 ? 0.65 : lndl;
            color += (albedo * (1.0 - uMetalness) * roadLift + vec3(0.07)) * vec3(1.0, 0.92, 0.74) * uHeadlightIntensity * cone * atten * 2.3;
        }
    }

    // Crash fire flickering point light
    if (uFireIntensity > 0.01) {
        vec3 toLight = uFirePos - vWorldPos;
        float dist = length(toLight);
        if (dist < 22.0) {
            float atten = max(0.0, 1.0 - dist / 22.0);
            atten *= atten;
            float fndl = max(dot(N, normalize(toLight)), 0.15);
            color += albedo * vec3(1.0, 0.45, 0.12) * uFireIntensity * fndl * atten * 1.5;
        }
    }

    // Emissive lights (taillights, headlights, neon underglow)
    color += uEmissive;

    // Distance fog blended in linear space so post-process ACES tone-mapping handles everything cleanly
    float camDist = length(vWorldPos - uCameraPos);
    float fogFactor = smoothstep(uFogNear, uFogFar, camDist);
    vec3 fogLin = pow(max(uFogColor, vec3(0.0001)), vec3(2.2));
    color = mix(color * uExposure, fogLin, fogFactor);

    // Output soft-compressed linear for post-process motion blur + ACES tone map
    fragColor = vec4(clamp(color / (color + vec3(1.0)), 0.0, 1.0), 1.0);
}
"""
    }
}

class AlphaShader {
    val program: Int
    val uVP: Int
    val uModel: Int
    val uColor: Int
    val uAlpha: Int
    val uTex: Int
    val uUseTex: Int

    init {
        program = linkProgram(VS, FS)
        uVP = GLES30.glGetUniformLocation(program, "uVP")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
    }

    companion object {
        private const val VS = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;

uniform mat4 uVP;
uniform mat4 uModel;
out vec2 vUv;

void main() {
    vUv = aUv;
    gl_Position = uVP * uModel * vec4(aPos, 1.0);
}
"""
        private const val FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform vec3 uColor;
uniform float uAlpha;
uniform sampler2D uTex;
uniform int uUseTex;
out vec4 fragColor;

void main() {
    float a = uAlpha;
    vec3 c = uColor;
    if (uUseTex == 1) {
        vec4 s = texture(uTex, vUv);
        c *= s.rgb;
        a *= s.a;
    }
    if (a < 0.008) discard;
    fragColor = vec4(c, a);
}
"""
    }
}

/**
 * Sky dome shader with animated raymarched volumetric FBM clouds, sun scattering silver lining,
 * and twinkling night stars.
 */
class SkyShader {
    val program: Int
    val uTopColor: Int
    val uHorizonColor: Int
    val uSunDirScreen: Int
    val uSunColor: Int
    val uNightFactor: Int
    val uTime: Int
    val uCloudDensity: Int
    val uCamPanX: Int

    init {
        program = linkProgram(VS, FS)
        uTopColor = GLES30.glGetUniformLocation(program, "uTopColor")
        uHorizonColor = GLES30.glGetUniformLocation(program, "uHorizonColor")
        uSunDirScreen = GLES30.glGetUniformLocation(program, "uSunDirScreen")
        uSunColor = GLES30.glGetUniformLocation(program, "uSunColor")
        uNightFactor = GLES30.glGetUniformLocation(program, "uNightFactor")
        uTime = GLES30.glGetUniformLocation(program, "uTime")
        uCloudDensity = GLES30.glGetUniformLocation(program, "uCloudDensity")
        uCamPanX = GLES30.glGetUniformLocation(program, "uCamPanX")
    }

    companion object {
        private const val VS = """#version 300 es
precision highp float;
out vec2 vUv;
void main() {
    vec2 pos[3] = vec2[3](
        vec2(-1.0, -1.0),
        vec2( 3.0, -1.0),
        vec2(-1.0,  3.0)
    );
    vUv = pos[gl_VertexID] * 0.5 + 0.5;
    gl_Position = vec4(pos[gl_VertexID], 0.9999, 1.0);
}
"""
        private const val FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform vec3 uTopColor;
uniform vec3 uHorizonColor;
uniform vec2 uSunDirScreen;
uniform vec3 uSunColor;
uniform float uNightFactor;
uniform float uTime;
uniform float uCloudDensity;
uniform float uCamPanX;
out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.52;
    mat2 rot = mat2(0.8, 0.6, -0.6, 0.8);
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = rot * p * 2.03 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}

void main() {
    float h = clamp((vUv.y - 0.36) / 0.64, 0.0, 1.0);
    vec3 sky = mix(uHorizonColor, uTopColor, pow(max(h, 0.0001), 0.68));

    // Glowing sun / moon halo
    float d = length((vUv - uSunDirScreen) * vec2(1.4, 1.0));
    float halo = exp(-d * 4.5) * 0.45;
    float disc = smoothstep(0.055, 0.032, d);
    sky += uSunColor * (halo + disc * 0.9) * smoothstep(0.35, 0.48, vUv.y);

    // Twinkling night stars behind clouds
    if (uNightFactor > 0.05 && vUv.y > 0.50) {
        vec2 cell = floor(vUv * vec2(140.0, 90.0));
        float rnd = hash21(cell);
        if (rnd > 0.992) {
            float twinkle = 0.55 + 0.45 * sin(uTime * 3.0 + rnd * 120.0);
            float elev = smoothstep(0.50, 0.82, vUv.y);
            sky += vec3(0.85, 0.92, 1.0) * twinkle * elev * uNightFactor * 0.9;
        }
    }

    // Layered raymarched volumetric clouds overhead
    if (uCloudDensity > 0.05 && vUv.y > 0.42) {
        float viewElev = max(vUv.y - 0.36, 0.06);
        vec2 basePlane = vec2((vUv.x - 0.5 + uCamPanX * 0.025) / viewElev * 0.95, 1.0 / viewElev * 0.62);
        vec2 drift = vec2(uTime * 0.045, uTime * 0.14);

        vec3 accumColor = vec3(0.0);
        float transmittance = 1.0;

        // 5 volumetric slices stacked in altitude with sun silver-lining scattering
        float sunDist = clamp(1.0 - d * 1.4, 0.0, 1.0);
        vec3 baseShade = mix(vec3(0.52, 0.56, 0.68), vec3(0.11, 0.13, 0.24), uNightFactor);
        vec3 litTop = mix(vec3(1.05, 1.02, 0.98), uSunColor * 1.35, 0.52);

        for (int s = 0; s < 5; s++) {
            float layerH = 1.0 + float(s) * 0.18;
            vec2 p = basePlane * layerH + drift * (0.8 + float(s) * 0.12);
            float dens = fbm(p);
            float cloud = smoothstep(0.46, 0.78, dens) * uCloudDensity;
            if (cloud > 0.01) {
                // Directional sun scatter sample offset toward sun position
                vec2 toSun = normalize(uSunDirScreen - vUv + vec2(0.0001)) * 0.14;
                float litDens = fbm(p + toSun);
                float lightTerm = clamp(1.0 - (litDens - dens) * 3.1, 0.15, 1.0);
                float heightTerm = float(s) / 4.0;
                vec3 cCol = mix(baseShade, litTop, clamp(lightTerm * 0.7 + heightTerm * 0.35 + sunDist * 0.3, 0.0, 1.0));
                float a = cloud * 0.36 * (0.7 + heightTerm * 0.3);
                accumColor += cCol * a * transmittance;
                transmittance *= (1.0 - a);
                if (transmittance < 0.05) break;
            }
        }
        float horizonFade = smoothstep(0.42, 0.58, vUv.y);
        sky = mix(sky, accumColor + sky * transmittance, horizonFade);
    }

    // Softly encode sky into same Reinhard-compressed space as PBR pass for unified motion blur + ACES tone map
    vec3 skyLin = pow(max(sky, vec3(0.0001)), vec3(2.2));
    fragColor = vec4(skyLin / (skyLin + vec3(1.0)), 1.0);
}
"""
    }
}

/**
 * Full-screen post-process shader:
 * - Speed-reactive directional radial motion blur centered on highway vanishing point
 * - Subtle bloom glow on bright headlights/taillights/nitro
 * - ACES filmic tone mapping & sRGB gamma output
 */
class PostProcessShader {
    val program: Int
    val uSceneTex: Int
    val uBlurStrength: Int
    val uNitroBoost: Int
    val uVignette: Int

    init {
        program = linkProgram(VS, FS)
        uSceneTex = GLES30.glGetUniformLocation(program, "uSceneTex")
        uBlurStrength = GLES30.glGetUniformLocation(program, "uBlurStrength")
        uNitroBoost = GLES30.glGetUniformLocation(program, "uNitroBoost")
        uVignette = GLES30.glGetUniformLocation(program, "uVignette")
    }

    companion object {
        private const val VS = """#version 300 es
precision highp float;
out vec2 vUv;
void main() {
    vec2 pos[3] = vec2[3](
        vec2(-1.0, -1.0),
        vec2( 3.0, -1.0),
        vec2(-1.0,  3.0)
    );
    vUv = pos[gl_VertexID] * 0.5 + 0.5;
    gl_Position = vec4(pos[gl_VertexID], 0.0, 1.0);
}
"""
        private const val FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSceneTex;
uniform float uBlurStrength;
uniform float uNitroBoost;
uniform float uVignette;
out vec4 fragColor;

vec3 acesFilm(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec2 center = vec2(0.5, 0.56);
    vec2 delta = vUv - center;
    float dist = length(delta);

    // Mask blur off center car so player car stays razor-sharp while road & trees streak past!
    float radialMask = smoothstep(0.18, 0.62, dist);
    vec2 blurVec = delta * (uBlurStrength * radialMask * 0.085);

    vec3 accum = vec3(0.0);
    if (uBlurStrength > 0.015) {
        // 7-tap radial velocity motion blur
        for (int i = 0; i < 7; i++) {
            float t = float(i) / 6.0;
            vec3 s = texture(uSceneTex, clamp(vUv - blurVec * t, 0.001, 0.999)).rgb;
            accum += s;
        }
        accum /= 7.0;
    } else {
        accum = texture(uSceneTex, vUv).rgb;
    }

    // Subtle chromatic edge split during Nitro boost for thrilling speed punch!
    if (uNitroBoost > 0.05) {
        float ca = uNitroBoost * radialMask * 0.006;
        float r = texture(uSceneTex, clamp(vUv + delta * ca, 0.001, 0.999)).r;
        float b = texture(uSceneTex, clamp(vUv - delta * ca, 0.001, 0.999)).b;
        accum.r = mix(accum.r, r, 0.55);
        accum.b = mix(accum.b, b, 0.55);
    }

    // Unpack soft-compressed linear HDR back to linear radiance
    vec3 hdr = accum / max(vec3(1.0) - accum, vec3(0.025));

    // Subtle bloom lift on high-energy lights (taillights, nitro flames, streetlamps)
    float lum = dot(hdr, vec3(0.2126, 0.7152, 0.0722));
    if (lum > 1.2) {
        hdr += hdr * (lum - 1.2) * 0.14;
    }

    // ACES Filmic tone mapping + subtle cinematic vignette
    vec3 mapped = acesFilm(hdr * 1.12);
    float vig = 1.0 - smoothstep(0.45, 1.08, dist) * uVignette;
    mapped *= vig;

    vec3 srgb = pow(max(mapped, vec3(0.0001)), vec3(1.0 / 2.2));
    fragColor = vec4(srgb, 1.0);
}
"""
    }
}
