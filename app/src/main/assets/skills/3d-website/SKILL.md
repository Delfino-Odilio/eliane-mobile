---
name: 3d-website
description: "Build a website with real-time 3D (Three.js): a hero scene, a product you can turn, scroll-driven camera moves, particles or a small interactive world. Use when the user asks for a 3D site, a 3D landing page, WebGL, Three.js, a model viewer or anything that should feel three-dimensional in the browser."
---

# 3D website

Make it work first on a phone: this app previews pages on the phone itself, and most visitors are on phones.

## Setup

- One folder per site: `index.html`, `main.js`, `style.css`, `assets/`. No build step unless the user asks for one.
- Load Three.js as an ES module through an import map with a pinned version:

```html
<script type="importmap">
{ "imports": {
  "three": "https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js",
  "three/addons/": "https://cdn.jsdelivr.net/npm/three@0.170.0/examples/jsm/"
} }
</script>
<script type="module" src="main.js"></script>
```

- `renderer.setPixelRatio(Math.min(devicePixelRatio, 2))`, `antialias: true`, `outputColorSpace = SRGBColorSpace`, tone mapping `ACESFilmicToneMapping`.
- Resize with a `ResizeObserver` on the canvas container, not only `window.resize`.
- Run the loop with `renderer.setAnimationLoop`; stop rendering when the tab is hidden or the canvas is off screen (`IntersectionObserver`).

## Making it look good

- Light: an `HemisphereLight` or a small `RoomEnvironment` through `PMREMGenerator` for reflections, plus one key `DirectionalLight` with soft shadows (`PCFSoftShadowMap`, shadow map 1024 on phones).
- Materials: `MeshStandardMaterial` / `MeshPhysicalMaterial` with real roughness and metalness values; avoid flat `MeshBasicMaterial` except for glow-less UI bits.
- Camera: a narrow field of view (30–40°) looks more premium than 75°. Ease the camera toward its target every frame (`position.lerp(target, 1 - Math.exp(-dt * 6))`) instead of jumping.
- Models: glTF/GLB with `GLTFLoader` and `DRACOLoader` (draco from the same CDN version). Keep a model under ~5 MB; show a progress state while it loads.
- Scroll scenes: map `scrollY / (scrollHeight - innerHeight)` to a 0..1 progress and drive the camera and objects from it; smooth it with the same exponential ease. Keep the HTML text in normal flow above a `position: fixed` canvas.
- Pointer: tilt the scene a few degrees toward the pointer or finger; never more than ~8°.
- Text on top of 3D: real HTML, not textures, so it stays sharp and selectable.

## Performance budget (phone)

- Under ~100k triangles and ~50 draw calls; merge or instance repeated meshes (`InstancedMesh`).
- Textures ≤ 2048 px, compressed where possible (KTX2 with `KTX2Loader`).
- Post-processing only when it earns its cost (bloom on a phone halves the frame rate); prefer baked lighting.
- Dispose geometries, materials and textures you remove.
- `prefers-reduced-motion: reduce` → no auto camera moves, the scene stays still until touched.

## Before you finish

- Open the page in the app's preview and check: it renders, the first frame shows in under ~2 s, it scrolls smoothly, nothing overflows at 360 px width.
- Provide a fallback text or image if WebGL is unavailable (`renderer` creation throws).
- Tell the user in one line where the files are and how to open them.
