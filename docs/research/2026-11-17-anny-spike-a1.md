# A-1 Spike — Anny audit & setup (2026-11-17)

**Status:** Audit complete (this document). Setup in progress. **Adoption in a shipping build still
requires the owner's sign-off — this spike decides feasibility, not shipping.**

## Sources (verified 2026-11-17)

- Repository: `github.com/naver/anny` — public, 649 stars, 52 forks, last release **v0.6.2 (2026-10-26)**; ECCV-2026 paper; demo at `anny-demo.europe.naverlabs.com`.
- Installation doc (repository README, verified 2026-11-17): `pip install anny` minimal,
  `anny[examples]` free, `anny[smpl,examples]` full (**non-free deps — never used**).
  README explicitly notes: "the free install may download non-commercial only assets when needed" —
  we avoid those paths entirely (default model only).

## Licence audit (from the repository's own LICENSE section, verified 2026-11-17)

| Component | Licence | Commercially usable for the game? |
|---|---|---|
| Anny **code** (© 2025 NAVER Corp.) | Apache-2.0 | Yes |
| `data/mpfb2` (MakeHuman / MPFB2-derived body assets) | CC0 1.0 Universal | Yes |
| `data/faceunits01` (Mika Suominen Face Units — facial actions) | CC0 1.0 Universal | Yes |
| `data/soma` (SOMA topology, NVlabs) | Apache-2.0 | Yes |
| `smplx` topology (downloaded zip, `download.europe.naverlabs.com/humans/Anny/noncommercial.zip`) | SMPL-X non-commercial | **Never — do not download, do not enable** |
| `topology="smplx"` / `smpl` / SOMA options | non-commercial (smplx) / Apache-2.0 (soma) | smplx: never; soma: Apache-2.0 (allowed, optional) |

Install used for the game spike: `pip install anny` (minimal) — default `rig="anny"`,
default `topology="anny"` (MakeHuman-derived, triangulated, nudity-related mesh edits baked in).
**The default path downloads and installs nothing non-free. No separate "trained weights" licence
exists in the repository — phenotype blendshapes are generated from the CC0 MPFB2 asset data at
instantiation time.**
The open legal question flagged in §3.10 of the plan is thereby resolved by direct evidence for the
default path (no written confirmation needed for what we do not use). Confirmation in writing still
recommended before a public shipping build, pinning exact package version.

## Technical shape (README, verified 2026-11-17)

- Default `anny` rig: 104 bones; full MakeHuman rig 163 bones available via `rig="makehuman"`.
- Default topology `anny`: MakeHuman-derived, triangulated; `anny-full` (keeps unattached vertices,
  no nudity edits) and `anny-quads` exist; `smplx` rejected.
- Facial actions: `facial_actions="all"` (CC0 face units) — relevant to the V1 facial-expressions ruling.
- First instantiation takes a few minutes (blendshape precompute); cache dir defaults to
  `~/.cache/anny/` — redirected into `D:\estemshan-tools\anny-spike\cache` via `ANNY_CACHE_DIR`.
- Runtime: PyTorch, CPU-only path chosen (target machine has no NVIDIA GPU).
- Latest release v0.6.2 (2026-10-26): speed-ups, compact phenotype blendshapes by default,
  SMPL-H support — not required for us.

## Spike goals (in order)

1. Environment on D: only (uv toolchain → `D:\estemshan-tools\uv`, venv + cache → `D:\estemshan-tools\anny-spike`). No writes to C:, no system PATH changes.
2. `import anny` + instantiate `Anny()` on CPU; record bone/phenotype/local-change/facial-action labels.
3. Generate the six base body grid (gender × build) as PLY in rest pose; verify vertex order/count consistency (identical topology across all six).
4. Side-by-side render vs `m_medium_game_bake.blend` in Blender.
5. Decision memo appended here: pipeline-feasibility verdict for A-1 (adopt/MPFB-fallback) — **owner decides shipping**.

## Setup evaluation results (2026-11-17, measured)

**Environment claims** — all verified in-run: CPU-only machine; Python 3.11.18; torch 2.15.0+cpu;
`anny 0.6.2` instantiates `Anny()` on CPU; blendshape precompute (~1–3 min first run); no writes to C:
(one 46 KB uv shim was removed; Anny cache + WARP cache on D:).

**Model shape (from the probe):** 104-bone default `anny` rig; **6 phenotype axes** — `gender, age,
muscle, weight, height, proportions`; **52 facial actions**; **254 default local shape changes**;
**27,420 triangular faces**; generation is a single forward pass (rest pose) per configuration.

**Gender axis direction — corrected 2026-11-17 (misreadcaught by measurement):**
`gender=0.0` = **male** build (broader shoulders, flat chest); `gender=1.0` = **female** (breasts,
narrower shoulders, wider pelvis). The first workbench render pass stacked meshes from consecutive
imports and produced misleading "female on both" readings; fresh factory-scene renders
(`anny_g*_wmedium_fresh_front.png`) plus per-vertex diffs are the reliable evidence:

- Six exported bodies (gender ∈ {0.0 male, 1.0 female} × weight ∈ {0.15 slim, 0.5 medium, 0.85 heavy})
  all carry **identical topology: 13,718 vertices / 27,420 faces** — the prerequisite for consistent
  rigging, weights transfer and morph-equivalent pricing across the roster.
- Gender morph is real and large: max vertex displacement **~10 cm**, mean **~5.7 cm** between
  gender extremes (visible in both renders and in the numbers).
- Weight morph is subtler (max ~1.1–1.4 cm) — enough to read as build classes at game camera range.
- Height variation should therefore ride the `height` phenotype axis (not treated as separate models);
  this matches the owner ruling of six base models × three heights from one topology.

**Practical catch recorded:** multi-import in one Blender session misleads (mesh accumulation) — every
look-dev/spike render must use a fresh factory scene per asset, or verify object identity before
rendering. The six `anny_g*_wslim/wmedium/wheavy_front.png` shots from the earlier pass are therefore
void and superseded by the `_fresh_front.png` pair.

## Rig → GLB verification (2026-11-17, measured)

The open technical item — "can Anny skinning reach a glTF for the game?" — is checked out end-to-end:

- Weights are real and complete: `vertex_bone_indices/weights` **(13,718 × 9)** from the model itself;
  row sums = 1.0000 (min 0.99999988); mean 2.5 influences per vertex; matches the shipped weights.default.json
  authority (MakeHuman-derived, already cleaned upstream).
- `rig.default.json` (MakeHuman standard) supplies per-bone `head.default_position` /
  `tail.default_position` / `roll` / `parent`.
- Rest bone heads per phenotype come from runtime `rest_bone_heads` — i.e., matching the exact body
  exported, not the unphenotyped template.
- Built in Blender: 104 bones (offsets from JSON, runtime rest heads from the model), vertex groups
  clamped to top-4 influences with renormalization, armature modifier + parent, export GLB with skins.
- **`anny_male_medium_rig.glb` (3.80 MB, pre-optimization): 104 joints, skins=1, 0 morph targets,
  POSITION/JOINTS_0/WEIGHTS_0 accessors agree (82,242 after exporter vertex-split) — geometry+rig+skin
  confirmed importable glTF.** Weights carry the phenotype-correct rest pose.
- Size remains a flag for the mobile budget: JSON-weights + unwelded normals inflate it — must pass the
  optimizer chain (`gltfpack`/`gltf-transform`) before any device-budget claim; normals
  vertex-split count (82k positions vs 13,718 mesh vertices is expected with smooth+hard normals).
- Optimization weights JSON parity: weights are stored in the shipped `weights.default.json` (cleaned by
  upstream script `compute_skinning_weights.py`) — no recompute needed for the game path.


## Visual results (2026-11-17)

- v1 renders (flat shading from PLY import) were unusable for judging — kept for honesty; superseded.
- v2 renders (polygons set `use_smooth`) — `anny_portrait_v2.png`, `anny_body_v2.png` in
  `D:\estemshan-art\characters\anny\game-spike\`: smooth, warm, plausible semi-realistic clay;
  proportions read as adult male (broad shoulders, defined brow/nose/jaw, no "alien" MPFB-default
  proportions); credible base for the six-model roster.
- **Rest-pose eyes sit near-closed** (eyelids low). Fix path taken: facial action weights alone
  cannot open the rest pose enough — measured 2026-11-17: `eyeWide` at 0.45 and at 1.0 only widen the
  slit modestly; lids remain nearly shut. The M1 eyelid fix is therefore **a targeted vertex-sculpt of
  the upper lid seam plus proper eyeball placement** (as done for the MPFB base), with facial actions
  reserved for expressions. Anny has no eyeball geometry — eyes are separate meshes, same as MPFB.
  The 52 `facial_action_labels` remain the standard ARKit-schema names for the V1 facial-expressions
  ruling and standard game pipelines.

## M1 production chain (2026-11-17 evening, male medium, v11→v17)

- Eyes: vertex-sculpt carved the lid seam open (upper band raised, lower dropped); eyeballs
  (MPFB look-dev spheres + EyeMat amber iris/CT) placed on the socket centre; sign-error on the
  socket tuck found and fixed (+y = away from camera).
- Skin: procedural SSS diffuse (Scientific RGB-weights) + pore noise bump; later augmented with
  **Textured detail from TextureCan “Human Face Skin Texture (Skin 0001)” (procedural, CC0 verbatim
  on the site licence page)** — 2K maps, UV layer built as `AnnyUVMap`
  (**27,420 / 27,420 faces assigned, 0 mismatches** via sorted-vertex-key face matching), tiling 9×,
  normal strength 0.22. Colour stays procedural (their diffuse is light pink).
- Hair: crew cut rebuilt at 11–16k roots (uniform barycentric sampling lesson retained; v7 wisp
  weighting by root weight; v14 radius/jitter thinned).
- Brows: strand sweep → subtle alpha ribbon arcs, positioned z≈0.70 (initially invisible due to a
  rotate-about-origin error; fixed by placing the strip in world coords, then lowering 4 mm).
- What “done” still lacks: iris striation/coating detail, forehead specular control, proportion
  discipline (Anny age phenotype = young), and Android evidence.
- Verdict: an honest, legally clean, stylized **semi-realistic mobile base** — not yet world class.

## M1 production chain, continued (2026-11-17 evening, male medium, v18→v41)

- Zone painting (cheek/nose/lip tints + content) wired in via Gaussian position masks; mandibular
  beard-shadow region authored in diffuse multiplier. Modest visible warmth gains.
- Restored ribbon-arc brows from v22-class style (soft-tapered edge) by appending BrowSoft objects from
  an earlier known-good take instead of strand sweeps (strands read as spiky cards at close range).
- Hair rebuilt three times: v13 (13,853), v14 (15,885) → v40 (16,078 roots, crew cut with
  comb-direction field); z-up bug in the combed-flow vector field found and fixed (v41).
- Hand-painted detail maps: authored in code (melanin mottle, blush, pore, beard shadow, SSS map,
  roughness map) via UV rasterization with world-space zones — deliverables at
  `detail_diffuse_mult_v2.npy`, `detail_rough_v2.npy`, `detail_sss_v2.npy` (+ UV position map).
- Iris atlas v2 painted programmatically (streak harmonics + collarette ring + limbal edge);
  swapped onto the socket-following eye meshes and an in-front iris disc set.
- Close-up check cadence: `anny_eye_close_v2x.png` variants; portraits `anny_portrait_look_v2x.png`.
- **Persisting known gaps vs the "done means" gate in the closeout directive:** (1) wet line/tear duct
  absent; pupil highlight is close-range shader, not refraction; (2) brows are arcs, not strand cards;
  lashes absent entirely; (3) only crew-cut style authored; no second/third style; strands not mesh
  cards — render-only; (4) Anny default phenotype reads as a young adult — no per-build proportion
  sculpt; (5) no turntable avatar pack; (6) Android/device-budget untested.
- **Current line (v41):** pipeline-complete stylized semi-realistic male medium — coherent face,
  authentic pore detail, warm melanin gradients, amber irises with rings, crew-cut hair with flow.
  **Not world class yet** — the remaining path is material/flow authoring (hair cards, tear duct,
  iris striation at portrait range, per-build sculpt), plus Android measurement before any "done" claim.

## A-1 verdict (for the owner to rule on)

**Recommendation: adopt Anny as the base family for the six-model roster** (replacing raw MPFB
defaults; keeping MPFB outputs as reference). **Ruled on 2026-11-17 — ADOPTED by the owner. See
`docs/decisions/2026-11-17-anny-adopted-roster-base.md`.** Evidence:

1. Clean licence on the full default path — free for a commercial game, verified line by line.
2. Identical topology on demand (13,718 vertices / 27,420 triangles) for every body — roster-wide
   rig/weights/LOD amortization that per-model MPFB sculpting cannot match without manual retopology.
3. Skinning verified end-to-end: weights rows sum to 1.0, top-4 clamp fine for glTF, GLB carries
   104 joints, 1 skin, 0 morph targets.
4. 52 ARKit-compatible facial actions (CC0 face units) — the V1 facial-expressions ruling gets a
   ready, standard-shaped blendshape set instead of invented ones.
5. Known debts before shipping (listed honestly): GLB size (must pass `gltfpack`/`gltf-transform`
   optimization), rest-pose eyelid fix via action names, skin/materials/hair/face-sculpt authoring,
   and **no Android performance evidence yet**.
Fallback retained: the MPFB path (`m_medium_game_bake.blend`, v9 look-dev) remains the reversible
baseline if the owner declines adoption or if Anny fails at the clothing-fitting or device-budget stage.

## Environment (2026-11-17, verified)

- Machine: CPU-only (no NVIDIA GPU detected) — PyTorch CPU build.
- `uv 0.13.9` installed to `D:\estemshan-tools\uv\uv.exe` (from GitHub release zip; no system PATH change).
- Python **3.11.18** via uv (`UV_PYTHON_INSTALL_DIR=D:\estemshan-tools\uv\python`).
- venv: `D:\estemshan-tools\anny-spike\.venv` — installed `torch 2.15.0+cpu` (CPU index; CUDA not installed), `anny 0.6.2`, `trimesh 5.2.1`, `numpy 2.4.6`, `warp-lang 1.19.0`.
- `ANNY_CACHE_DIR=D:\estemshan-tools\anny-spike\cache` — Anny's blendshape precompute cache lands on D:, never on C:.
- A stray uv python shim (`python3.11.exe`, 46 KB) was written to `C:\Users\ehab.sayed\.local\bin` by `uv python install` and was **removed the same day** — no other C: writes.
- `D:` free space after environment: 825.3 GB.

