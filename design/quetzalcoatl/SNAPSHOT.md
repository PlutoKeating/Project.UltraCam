# Quetzalcoatl snapshot provenance

This directory vendors the complete `Quetzalcoatl design system/` subtree from the pinned source revision. `SNAPSHOT.md` is UltraCam provenance metadata and is not part of the source tree.

## Source

| Field | Value |
| --- | --- |
| Repository | `PlutoKeating/profile-readme` |
| Subtree | `Quetzalcoatl design system/` |
| Source commit | `ef1c139d0d7900e5d175c230d04873ce36234e89` |
| Source tree | `e08476f2e00d3a63790d2c29d8abe52e56b11964` |
| Commit time | `2026-12-04T01:26:57+08:00` |
| Source entries | `25` including the `CLAUDE.md` symlink |
| Mapping revision | `1` |

The normalized manifest is the UTF-8 concatenation of Git mode, Git type, content SHA-256, decimal byte count, two spaces, relative POSIX path, and newline for every source entry in lexical order. The normalized archive concatenates Git mode, NUL, Git type, NUL, relative POSIX path, NUL, decimal byte count, NUL, and Git blob bytes in the same order. A symlink therefore contributes mode `120000` and its target text as blob bytes; it is never followed. `SNAPSHOT.md` is excluded from both values.

| Artifact | SHA-256 |
| --- | --- |
| Normalized manifest | `4e73e33d600cee217fce028eef0aa34c66ea5ef91cb1fe8fe83521e6480df436` |
| Normalized archive | `f69f9d3c2bc920b61f96ef2e23b4db731d11cacf00809a5ba78876f6e70c03d4` |

## Fonts

The source WOFF2 files remain part of the vendored design-system snapshot. Android uses separately converted TTF resources already stored under `core/ui/src/main/res/font/`; the two formats are recorded independently and are not expected to have identical bytes.

| Family | Weight | Format and repository-relative path | SHA-256 | License |
| --- | ---: | --- | --- | --- |
| JetBrains Mono | 400 | WOFF2 `fonts/jetbrains-mono-latin-400-normal.woff2` | `14425ba9c695763c1547f48a206b7aa60350a33ae23de09f0407877f3fcd89eb` | SIL OFL 1.1, `fonts/LICENSE-jetbrains-mono.txt` |
| JetBrains Mono | 500 | WOFF2 `fonts/jetbrains-mono-latin-500-normal.woff2` | `cb182feeed4d798ff6961d3c79f7026279448fca0676438aaecb21f3fc39553a` | SIL OFL 1.1, `fonts/LICENSE-jetbrains-mono.txt` |
| Sora | 400 | WOFF2 `fonts/sora-latin-400-normal.woff2` | `98141d7eaa6e9ee35e0827d279018cd33c3e59c6650541ec7de1c692efd93942` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |
| Sora | 500 | WOFF2 `fonts/sora-latin-500-normal.woff2` | `edd010ebf2f4940b52d8b98296a499c0a783d838e427fa301c67f80959c1f441` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |
| Sora | 600 | WOFF2 `fonts/sora-latin-600-normal.woff2` | `fa9ab76f30510ad92153c6d6d72d0508884b85e9f0148abdfa963231b2a4845a` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |
| JetBrains Mono | 400 | TTF `core/ui/src/main/res/font/jbmono_regular.ttf` | `ce55e8c081d5416f3cc44db4832a45e7361cc23890320c2740731f450b2432f5` | SIL OFL 1.1, `fonts/LICENSE-jetbrains-mono.txt` |
| JetBrains Mono | 500 | TTF `core/ui/src/main/res/font/jbmono_medium.ttf` | `897c9ac657679e0122b5966c43b8b15e057ac3194789c6c958b630aa1a737c68` | SIL OFL 1.1, `fonts/LICENSE-jetbrains-mono.txt` |
| Sora | 400 | TTF `core/ui/src/main/res/font/sora_regular.ttf` | `b26e1996f5cbc1817bdaea3426d9b7883bbf136b728521caa18705ac33b9930b` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |
| Sora | 500 | TTF `core/ui/src/main/res/font/sora_medium.ttf` | `b78619a7a0bf0e7b18189d4d4caea6befa1b7dd3dfe05bfffdf35e017f6a1584` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |
| Sora | 600 | TTF `core/ui/src/main/res/font/sora_semibold.ttf` | `601bf7dd63a8c90ab9711b45b71942a760b138147d4bd335e5d87d4c5982d428` | SIL OFL 1.1, `fonts/LICENSE-sora.txt` |

## Reproduction

Use a clean checkout at the source commit, verify the subtree tree ID, then replace this directory with the complete subtree. Do not merge files from a working tree. Recreate this provenance file and run:

```text
QZ_SOURCE_DIR=../profile-readme python3 tools/generate_qz_compose.py --verify-source
python3 tools/generate_qz_compose.py --verify-source ../profile-readme
python3 -m unittest tools.test_generate_qz_compose
python3 tools/generate_qz_compose.py --check
```
