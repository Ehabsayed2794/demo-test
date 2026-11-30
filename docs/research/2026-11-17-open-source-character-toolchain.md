# Open-source leverage for the 3D character pipeline

- **Date:** 2026-11-17
- **Status:** RESEARCH ONLY. Nothing here is adopted, installed for production, or approved
  for spend. Star counts are GitHub's own numbers on 2026-11-17; licences were read from each
  repository's own `LICENSE` file, not from memory.
- **3D-character update 2026-11-30:** the **3D character system** is **deferred to product
  Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; this research
  feeds Version 2 planning and is not V1 scope. Original retained.
- **Question:** is there an open-source project, add-on or toolkit that materially improves the
  quality of the Estemshan character pipeline (six bodies × three heights, semi-realistic,
  clothing, animation, Android rendering)?
- **Short answer:** yes, at three layers — **body generation (Anny)**, **garment authoring
  (MakeClothes)** and **asset QA (glTF-Validator / gltf-transform / gltfpack / KTX)**. None of
  them replaces art direction or the six-body sculpting work. Two obvious candidates
  (SMPL/SMPL-X and AI virtual try-on) are **licence traps** and are rejected.

## 1. Candidate table

| Project | Stars | Licence (from repo) | Layer | Verdict |
|---|---:|---|---|---|
| [`naver/anny`](https://github.com/naver/anny) | 649 | Apache-2.0 code; MPFB2-derived data CC0; SOMA-X Apache-2.0; **SMPL-X topology non-commercial** | Parametric body generator (PyTorch) | **Evaluate first** (A-1) |
| [`makehumancommunity/mpfb2`](https://github.com/makehumancommunity/mpfb2) | 711 | GPLv3 code; bundled assets CC0; **output explicitly unrestricted** | Body generator inside Blender | **Adopt** (already in D6.20) |
| [`makehumancommunity/makehuman`](https://github.com/makehumancommunity/makehuman) | 1,656 | AGPL-3.0 app; CC0 assets; output unrestricted | Standalone body generator | Approved fallback; less active (last push 2024) |
| [`makehumancommunity/community-plugins-makeclothes`](https://github.com/makehumancommunity/community-plugins-makeclothes) | 38 | MIT | Garment authoring/fitting for MakeHuman topology | **Evaluate** (A-2) |
| [`Arminando/GameRig`](https://github.com/Arminando/GameRig) | 355 | GPL-2.0 | Game-ready auto-rigging on top of Rigify | **Evaluate** (A-2) |
| [`cgtinker/BlendArMocap`](https://github.com/cgtinker/BlendArMocap) | 1,098 | GPL-3.0 | Webcam mocap → Rigify, inside Blender | **Evaluate** (A-3) |
| [`freemocap/freemocap`](https://github.com/freemocap/freemocap) | 10,827 | AGPL-3.0 | Multi-camera free mocap | **Evaluate** (A-3), AGPL caution |
| [`KhronosGroup/glTF-Blender-IO`](https://github.com/KhronosGroup/glTF-Blender-IO) | 1,682 | Apache-2.0 | Official Blender glTF importer/exporter | **Adopt** (offline) |
| [`KhronosGroup/glTF-Validator`](https://github.com/KhronosGroup/glTF-Validator) | 482 | Apache-2.0 | Validates glTF/GLB conformance | **Adopt** (QA gate) |
| [`donmccurdy/gltf-transform`](https://github.com/donmccurdy/gltf-transform) | 2,085 | MIT | glTF optimisation/inspection (Node) | **Adopt** (offline) |
| [`zeux/meshoptimizer`](https://github.com/zeux/meshoptimizer) (incl. `gltfpack`) | 8,871 | MIT | Mesh compression, vertex cache, simplification | **Adopt** (offline) |
| [`KhronosGroup/KTX-Software`](https://github.com/KhronosGroup/KTX-Software) | 1,404 | Apache-2.0 (repo also carries BSD-style components) | KTX2/ASTC texture tooling | **Adopt** (offline) |
| [`google/filament`](https://github.com/google/filament) | 20,753 | Apache-2.0 | Android PBR renderer | **Proposed runtime** (T-2) |
| [`sceneview/sceneview`](https://github.com/sceneview/sceneview) | 1,376 | Apache-2.0 | Compose wrapper over Filament | **Fallback for T-2** |
| [`OliverJPost/HumGen3D`](https://github.com/OliverJPost/HumGen3D) | 147 | GPL-3.0 code, **paid asset packs** | Human Generator add-on | **Rejected** — not a free path |
| SMPL / SMPL-X / Meshcapade | — | **Non-commercial / research** | Body model | **Rejected** — licence incompatible with a commercial game |
| AI virtual try-on (e.g. `selfitcamera/Outfit-Anyone-in-the-Wild`, `isantesteban/vto-garment-collisions`) | 269 / 134 | Apache-2.0 and NOASSERTION / non-commercial mixes | Garment retargeting research | **Rejected** — research grade, no production rig, licence traps |

## 2. The findings that matter

### 2.1 Anny is the most interesting find — and the most dangerous

`naver/anny` is a **free, Apache-2.0, parametric human body model** (v0.6.2, 2026-10-26) built on
MakeHuman's mesh heritage. It exposes:

- **phenotype parameters in [0,1]** — build, height, muscle, age, proportions;
- **local shape changes** in [-1,1] — targeted body edits;
- **facial action blendshapes** — a ready expression set;
- **pose parameters per bone**, with an `anny` rig and a **163-bone MakeHuman-compatible rig**;
- export via `trimesh` (PLY/OBJ/GLB).

**Why it matters for us:** it can generate **18 bodies (6 archetypes × 3 heights) with identical
topology and identical vertex order from one script**. That is exactly the property the plan needs
for morph-target garment fitting and for baking height variants without hand-matching meshes.

**Why it is dangerous:**

1. The README states the **free install may download non-commercial-only assets**. Using the
   default install without auditing what was pulled is a licensing landmine.
2. The **SMPL-X ("smplx") topology is explicitly non-commercial**.
3. The licence text covers the **code** (Apache-2.0) and the **data** (CC0), but does **not**
   separately state the licence of the trained **weights**. Treat that as an open legal question
   until confirmed in writing.

**Verdict:** evaluate as an **offline body generator**, with a pinned, audited asset set and the
SMPL-X path never enabled. Do not put it in the app; it is a Python/PyTorch authoring tool.

### 2.2 MPFB2 is the safe baseline

`makehumancommunity/mpfb2` (711★) is GPLv3 for **code**, **CC0** for the bundled assets, and its
licence explicitly says output is the user's own:

> "It is the opinion of the MakeHuman team that no output from MPFB contains any trace of program
> logic … As the assets have been released under CC0, there is no limitation on what you can do
> with this combined output."

That is the cleanest licence position of any body tool reviewed. It stays the baseline even if
Anny wins on automation.

### 2.3 MakeClothes is the garment-fitting missing piece

`community-plugins-makeclothes` (MIT, still maintained — last push 2026-11-11) is the tool for
authoring clothing **against the MakeHuman topology** and transferring weights. It is a better
starting point than hand-skinning every garment, and it is compatible with both MPFB2 and Anny's
MakeHuman-derived mesh.

It does **not** solve height variation by itself — that is still the T-1 bake-and-validate work.
But it removes a large part of the "does the shirt deform correctly" problem.

### 2.4 Rigging: Rigify is enough; GameRig makes it game-shaped

Rigify ships with Blender (GPL) and is already available. `Arminando/GameRig` (GPL-2.0, 355★)
builds **game-oriented rigs and metarigs on top of Rigify**, which is closer to what a mobile game
needs than Rigify's film-shaped default controls. It is a convenience, not a new dependency in the
app.

`Auto-Rig Pro` is the polished option but is **paid** — not approved.

### 2.5 Animation: free mocap exists, quality is the catch

- **Mixamo** (already approved) is the fastest source of idle/walk/social clips.
- **BlendArMocap** (GPL-3.0, 1,098★) uses MediaPipe + a webcam to drive a Rigify rig in Blender.
  Good for **reference motion**, not for final dances.
- **FreeMoCap** (AGPL-3.0, 10,827★) is a real multi-camera pipeline. **AGPL applies to the
  software, not to the mocap data it produces** — internal use to bake clips is acceptable. Do not
  ship a modified FreeMoCap binary without publishing its source.

**Reality:** mocap gets you a first pass. A dance still needs a cleanup pass by an animator, and
signature/recognisable routines remain off-limits (§3.5 of the plan).

### 2.6 Asset QA is where the biggest quality win is

The pipeline can gate every asset automatically with free tools:

| Step | Tool | What it catches |
|---|---|---|
| Export | `glTF-Blender-IO` | Wrong scale, missing skin, broken materials |
| Validate | `glTF-Validator` | Spec violations that crash or degrade on device |
| Optimise | `gltf-transform` | Redundant nodes, oversized textures, unused data |
| Compress | `gltfpack` | Vertex cache, mesh size, animation compression |
| Texture | `KTX-Software` | ASTC/KTX2, mip chains, colour space |
| Profile | RenderDoc / AGI | Draw calls, overdraw, shader cost on device |

This is the difference between "it looked fine in Blender" and "it runs on a 3 GB phone".

### 2.7 Runtime: Filament direct, SceneView as the cheaper integration

`google/filament` (Apache-2.0) remains the recommended renderer. `sceneview/sceneview`
(Apache-2.0) is a **Compose-native wrapper over Filament** — if T-2 shows that wiring Filament's
surface/engine lifecycle into Compose is the expensive part, SceneView may cut that cost. It is a
fallback, not the default, because it adds a layer we do not control.

## 3. Licence traps found

| Trap | Why it matters |
|---|---|
| **SMPL / SMPL-X / Meshcapade** | Research/non-commercial licence. A commercial game cannot ship it. |
| **Anny `smplx` topology** | Explicitly non-commercial. Never enable it. |
| **Anny's "free install" asset downloads** | May pull non-commercial assets. Pin and audit what is downloaded. |
| **Anny weights licence** | Not separately stated. Get written clarification before shipping output. |
| **HumGen3D / Human Generator** | Code is open, **asset packs are paid**. Not a free path. |
| **AI virtual try-on repos** | Mostly research, mixed/non-commercial licences, no production rig or LODs. |
| **GPL/AGPL tools** | Fine to use **offline to produce assets**; the assets are not GPL. The obligation appears if we **distribute the tool itself**. We ship no Blender add-on. |
| **Mixamo** | Royalty-free in-project use; **no standalone redistribution** of clips. |

## 4. Recommended evaluation order

| # | Spike | Question | Pass condition |
|---|---|---|---|
| **A-1** | Anny vs MPFB2 body generation | Can Anny produce 6 archetypes × 3 heights with identical topology, clean UVs and a game-compatible rig? | 18 meshes, same vertex count/order, height within ±2 cm of target, no non-commercial asset in the chain |
| **A-2** | MakeClothes + GameRig | Does a garment authored once fit all 18 configs, and does the rig survive export? | One shirt + one jacket pass the Appendix C fit gate on 18 configs |
| **A-3** | FreeMoCap / BlendArMocap | Can a usable dance/emote be produced without a paid mocap stage? | One 10-second clip cleaned to shippable quality in ≤ 2 days |
| **A-4** | QA chain | Do the four tools run offline and catch real defects? | A deliberately broken GLB is rejected with a readable reason |
| **A-5** | SceneView vs raw Filament | Which integrates into the existing Compose app with less risk? | Both render the same character; one is chosen on measured cost |

## 5. What none of this solves

- **Art direction.** No repository decides what "semi-realistic, PUBG-comparable" means for this
  game. That still needs the measurable bars in §3.8 and an owner review.
- **The six sculpts.** Parametric models give a base; the semi-realistic silhouette, faces and
  clothing still need sculpting and texturing.
- **Garment quality across 18 configurations.** MakeClothes helps; the T-1/A-2 validation is still
  the hard part.
- **The cap, resale, billing and 2D avatar pipeline.** These are product/backend work, not asset
  tooling.

## 6. Sources

All links fetched 2026-11-17:

- https://github.com/naver/anny — README, `LICENSE`
- https://github.com/makehumancommunity/mpfb2 — `LICENSE.md`, `LICENSE.ASSETS.md`
- https://github.com/makehumancommunity/makehuman
- https://github.com/makehumancommunity/community-plugins-makeclothes
- https://github.com/Arminando/GameRig
- https://github.com/cgtinker/BlendArMocap
- https://github.com/freemocap/freemocap
- https://github.com/KhronosGroup/glTF-Blender-IO
- https://github.com/KhronosGroup/glTF-Validator
- https://github.com/donmccurdy/gltf-transform
- https://github.com/zeux/meshoptimizer
- https://github.com/KhronosGroup/KTX-Software
- https://github.com/google/filament
- https://github.com/sceneview/sceneview
- https://github.com/OliverJPost/HumGen3D
