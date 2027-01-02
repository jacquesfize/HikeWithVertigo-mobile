package io.github.jacquesfize.hikewithvertigo.render

/*
 * highp everywhere: with mediump, contour lines and long distances break up on many phones.
 * Colours are mixed and lit as light (linear), like Three.js does, then turned back for the screen.
 */

private const val COMMON = """
vec3 toLight(vec3 c) { return pow(c, vec3(2.2)); }
vec3 toScreen(vec3 c) { return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); }
"""

private const val LIGHT = """
// Sun from the south-west and high: the default view looks north, so visible slopes stay bright.
// The sky takes the rest, balanced so that level ground gets exactly 1 and keeps the colour of the map.
vec3 light(vec3 normal, float relief) {
  float sun = max(0.0, dot(normal, vec3(-0.5, 0.70710678, 0.5)));
  vec3 below = vec3(0.651, 0.716, 0.745);
  vec3 sky = mix(below, vec3(1.0), 0.5 + 0.5 * normal.y);
  return sun * relief + sky * (1.0 - relief * 0.70710678);
}
"""

/** Pulls a point towards the camera by a share of its distance, in depth only, so that it is not half buried in the slope behind it. */
private const val PULL = """
float pull(float depth) {
  float farDepth = -uProjection[2][2];
  return farDepth + (depth - farDepth) / 0.992;
}
"""

internal const val TERRAIN_VERTEX = """
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec4 aNormal;
uniform mat4 uView;
uniform mat4 uProjection;
uniform vec2 uSize;
out vec3 vGround;
out vec3 vNormal;
out vec2 vUv;
out float vAway;
void main() {
  vGround = aPosition;
  vNormal = aNormal.xyz;
  // Row 0 of the picture is the north edge, where z is smallest
  vUv = aPosition.xz / uSize + 0.5;
  vec4 seen = uView * vec4(aPosition, 1.0);
  vAway = -seen.z;
  gl_Position = uProjection * seen;
}
"""

/** Variants: MAP (picture draped), CLOSE (a sharper one over it), GRAIN (fine detail up close), CUT (area left out), WALL (sides of the block). */
internal const val TERRAIN_FRAGMENT = """$COMMON$LIGHT
in vec3 vGround;
in vec3 vNormal;
in vec2 vUv;
in float vAway;
uniform sampler2D uMap;
uniform vec4 uHole;
uniform vec2 uHeights;
uniform float uRelief;
uniform float uContours;
uniform vec3 uMist;
uniform vec2 uFog;
out vec4 color;

#ifdef CLOSE
uniform vec2 uSize;
uniform sampler2D uSharp;
/** North-west corner and size, in the metres of the mesh. */
uniform vec4 uSharpArea;

/** Brightness around a place, over about 20 m. [size]: metres covered by the picture. */
float brightness(sampler2D picture, vec2 at, float size) {
  return dot(toLight(textureLod(picture, at, log2(20.0 * float(textureSize(picture, 0).x) / size)).rgb), vec3(0.2126, 0.7152, 0.0722));
}
#endif
#ifdef GRAIN
uniform sampler2D uGrain;
/** From the metres of the mesh to those of the world, or the grain would jump from one block to the next. */
uniform vec3 uWorld;

// Invented, so kept faint: it only keeps the photo from looking blurred at one's feet, and says nothing of the real ground.
// Seen from the three sides, as a picture laid from above is drawn out on cliffs.
float grain(vec3 normal) {
  vec3 at = (vGround + uWorld) / $GRAIN_SIZE.0;
  vec3 side = normal * normal;
  side *= side;
  side /= side.x + side.y + side.z;
  float fine = side.y * texture(uGrain, at.xz).r + side.x * texture(uGrain, at.zy).r + side.z * texture(uGrain, at.xy).r;
  // Stronger here and weaker there, over a longer way: the same picture again and again would show
  float strength = 0.5 + texture(uGrain, at.xz / 11.0).r;
  return 1.0 + 0.65 * (fine - 0.5) * strength * (1.0 - smoothstep(20.0, 70.0, vAway));
}
#endif

// Drawn from the height of each pixel: the lines keep the same width at any distance and need no geometry.
// Where they would touch each other, on cliffs or far away, they fade out rather than fill the slope.
float contourLine(float level, float width) {
  float perPixel = length(vec2(dFdx(level), dFdy(level)));
  // A lake lying exactly on a line would be filled
  if (perPixel < 1e-5) return 0.0;
  float away = abs(fract(level - 0.5) - 0.5) / perPixel;
  float line = 1.0 - smoothstep(width * 0.5 - 0.5, width * 0.5 + 0.5, away);
  return line * (1.0 - smoothstep(0.12, 0.3, perPixel * width));
}

vec3 heightColor(float ratio) {
  vec3 a = toLight(vec3(0.663, 0.769, 0.706));
  vec3 b = toLight(vec3(0.812, 0.863, 0.816));
  vec3 c = toLight(vec3(0.914, 0.933, 0.922));
  vec3 d = toLight(vec3(0.969, 0.984, 0.988));
  float t = clamp(ratio, 0.0, 1.0) * 3.0;
  return t < 1.0 ? mix(a, b, t) : t < 2.0 ? mix(b, c, t - 1.0) : mix(c, d, t - 2.0);
}

void main() {
#ifdef WALL
  vec3 lit = mix(toLight(vec3(0.561, 0.655, 0.690)), toLight(vec3(0.788, 0.851, 0.878)), vNormal.x);
#else
  // Before any discard: derivatives are undefined after it
  float level = vGround.y / 10.0;
  float line = uContours > 0.0 ? max(0.65 * contourLine(level, uContours), 0.9 * contourLine(level / 5.0, uContours * 2.0)) : 0.0;
  vec3 ink = vec3(0.13, 0.05, 0.015);
#ifdef MAP
  vec3 ground = toLight(texture(uMap, vUv).rgb);
#ifdef CLOSE
  vec2 sharpAt = (vGround.xz - uSharpArea.xy) / uSharpArea.zw;
  vec2 rim = min(sharpAt, 1.0 - sharpAt);
  // The close plan of IGN has no hillshading: it takes the light and shade of the map below, or it would show as a white square
  float shade = clamp(brightness(uMap, vUv, uSize.x) / max(brightness(uSharp, sharpAt, uSharpArea.z), 0.01), 0.3, 1.5);
  ground = mix(ground, toLight(texture(uSharp, sharpAt).rgb) * shade, smoothstep(0.0, 0.12, min(rim.x, rim.y)));
#endif
#ifdef GRAIN
  ground *= grain(normalize(vNormal));
#endif
  // Light lines over dark forests; a blurred copy of the map keeps each line in one colour
  float around = dot(toLight(texture(uMap, vUv, 5.0).rgb), vec3(0.2126, 0.7152, 0.0722));
  ink = mix(vec3(0.9, 0.82, 0.66), ink, smoothstep(0.08, 0.14, around));
#else
  vec3 ground = heightColor((vGround.y - uHeights.x) * uHeights.y);
#endif
#ifdef CUT
  if (all(greaterThan(vGround.xz, uHole.xy)) && all(lessThan(vGround.xz, uHole.zw))) discard;
#endif
  ground = mix(ground, ink, line);
  vec3 lit = ground * light(normalize(vNormal), uRelief);
#endif
  color = vec4(mix(toScreen(lit), uMist, smoothstep(uFog.x, uFog.y, vAway)), 1.0);
}
"""

/** Coloured triangles: models, and the band of the trail (variant FLAT, unlit and a little transparent). */
internal const val COLOR_VERTEX = """
layout(location = 0) in vec3 aPosition;
/** The last number is the colour, stored like the normal as a share of 32767. */
layout(location = 1) in vec4 aNormal;
uniform mat4 uView;
uniform mat4 uProjection;
uniform vec3 uColors[6];
#ifdef PLACED
uniform mat3 uNormals;
#endif
out vec3 vNormal;
out float vAway;
flat out vec3 vColor;
$PULL
void main() {
#ifdef PLACED
  vNormal = uNormals * aNormal.xyz;
#else
  vNormal = aNormal.xyz;
#endif
  vColor = uColors[int(aNormal.w * 32767.0 + 0.5)];
  vec4 seen = uView * vec4(aPosition, 1.0);
  vAway = -seen.z;
  gl_Position = uProjection * seen;
#ifdef FLAT
  gl_Position.z = pull(gl_Position.z / gl_Position.w) * gl_Position.w;
#endif
}
"""

internal const val COLOR_FRAGMENT = """$COMMON$LIGHT
in vec3 vNormal;
in float vAway;
flat in vec3 vColor;
uniform float uRelief;
uniform vec3 uMist;
uniform vec2 uFog;
out vec4 color;
void main() {
#ifdef FLAT
  vec3 seen = vColor;
  float alpha = 0.85;
#else
  vec3 seen = toScreen(toLight(vColor) * light(normalize(vNormal), uRelief));
  float alpha = 1.0;
#endif
  color = vec4(mix(seen, uMist, smoothstep(uFog.x, uFog.y, vAway)) * alpha, alpha);
}
"""

/** Many copies of one shape, each with its own place, size and turn. Goes with COLOR_FRAGMENT. */
internal const val PLANT_VERTEX = """
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec4 aNormal;
layout(location = 2) in vec3 aPlace;
/** Height, width, turn. */
layout(location = 3) in vec3 aSize;
uniform mat4 uView;
uniform mat4 uProjection;
uniform vec3 uColors[6];
uniform float uGrowth;
out vec3 vNormal;
out float vAway;
flat out vec3 vColor;
void main() {
  float c = cos(aSize.z);
  float s = sin(aSize.z);
  mat3 turn = mat3(c, 0.0, -s, 0.0, 1.0, 0.0, s, 0.0, c);
  vec3 size = aSize.yxy;
  vNormal = turn * (aNormal.xyz / size);
  // No two trees have quite the same colour
  vColor = uColors[int(aNormal.w * 32767.0 + 0.5)] * (0.88 + 0.24 * fract(aSize.z * 7.13));
  vec4 seen = uView * vec4(aPlace + turn * (aPosition * size) * uGrowth, 1.0);
  vAway = -seen.z;
  gl_Position = uProjection * seen;
}
"""

/** Shapes already placed on the screen. */
internal const val OVERLAY_VERTEX = """
layout(location = 0) in vec2 aPosition;
void main() { gl_Position = vec4(aPosition, 0.0, 1.0); }
"""

internal const val OVERLAY_FRAGMENT = """
uniform vec4 uColor;
out vec4 color;
void main() { color = uColor; }
"""

/** Each instance is one piece of line; its four corners are computed here, so the width is in pixels. */
internal const val LINE_VERTEX = """
layout(location = 0) in vec3 aFrom;
layout(location = 1) in vec3 aTo;
uniform mat4 uView;
uniform mat4 uProjection;
uniform vec2 uViewport;
uniform float uWidth;
uniform float uNear;
out vec2 vAt;
flat out float vLength;
$PULL
void main() {
  vec3 a = (uView * vec4(aFrom, 1.0)).xyz;
  vec3 b = (uView * vec4(aTo, 1.0)).xyz;
  float limit = -uNear;
  if (a.z > limit && b.z > limit) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
    vAt = vec2(0.0);
    vLength = 0.0;
    return;
  }
  // Cut at the camera: behind it, projected points come out on the wrong side
  if (a.z > limit) a = mix(b, a, (limit - b.z) / (a.z - b.z));
  if (b.z > limit) b = mix(a, b, (limit - a.z) / (b.z - a.z));
  vec4 ca = uProjection * vec4(a, 1.0);
  vec4 cb = uProjection * vec4(b, 1.0);
  vec2 pa = ca.xy / ca.w * uViewport * 0.5;
  vec2 pb = cb.xy / cb.w * uViewport * 0.5;
  float size = distance(pa, pb);
  vec2 along = size > 1e-3 ? (pb - pa) / size : vec2(1.0, 0.0);
  float atEnd = float(gl_VertexID & 1);
  float side = float(gl_VertexID >> 1) * 2.0 - 1.0;
  // Room for the round ends and for a soft border
  float reach = uWidth * 0.5 + 0.5;
  vec2 p = mix(pa, pb, atEnd) + along * (atEnd * 2.0 - 1.0) * reach + vec2(-along.y, along.x) * side * reach;
  vAt = vec2(atEnd * size + (atEnd * 2.0 - 1.0) * reach, side * reach);
  vLength = size;
  // Already divided by w, so that vAt varies evenly across the screen
  gl_Position = vec4(p / (uViewport * 0.5), pull(mix(ca.z / ca.w, cb.z / cb.w, atEnd)), 1.0);
}
"""

internal const val LINE_FRAGMENT = """
in vec2 vAt;
flat in float vLength;
uniform float uWidth;
uniform vec4 uColor;
/** 1 for lines that must not mix with themselves: a hard border, as each pixel is painted once. */
uniform float uOnce;
out vec4 color;
void main() {
  float past = max(max(-vAt.x, vAt.x - vLength), 0.0);
  float away = length(vec2(past, vAt.y));
  float cover = clamp(uWidth * 0.5 + 0.5 - away, 0.0, 1.0);
  if (uOnce > 0.5) cover = step(0.5, cover);
  if (cover <= 0.0) discard;
  float alpha = uColor.a * cover;
  color = vec4(uColor.rgb * alpha, alpha);
}
"""

/** A flat picture of constant size, standing at a point of the world. */
internal const val SPRITE_VERTEX = """
uniform mat4 uView;
uniform mat4 uProjection;
uniform vec2 uViewport;
uniform vec3 uPosition;
/** Pixels: size, then centre relative to the point, y upwards. */
uniform vec4 uBox;
uniform float uTurn;
out vec2 vUv;
$PULL
void main() {
  vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
  vUv = vec2(corner.x, 1.0 - corner.y);
  vec2 p = (corner - 0.5) * uBox.xy;
  p = vec2(p.x * cos(uTurn) - p.y * sin(uTurn), p.x * sin(uTurn) + p.y * cos(uTurn)) + uBox.zw;
  vec4 c = uProjection * uView * vec4(uPosition, 1.0);
  gl_Position = vec4((c.xy / c.w + p / (uViewport * 0.5)) * c.w, pull(c.z / c.w) * c.w, c.w);
}
"""

internal const val SPRITE_FRAGMENT = """
in vec2 vUv;
uniform sampler2D uPicture;
uniform float uAlpha;
out vec4 color;
void main() {
  color = texture(uPicture, vUv) * uAlpha;
  // Trees leave what is painted here alone: that must not include the empty corners
  if (color.a < 0.02) discard;
}
"""
