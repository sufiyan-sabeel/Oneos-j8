# AndVM: build, dependencies, and whether CI can produce an APK

## 1. There is nothing to build

The AndVM repository contains one 8-byte README and one commit. There is:

- no Gradle/Maven/CMake file,
- no `build.gradle`, no `settings.gradle`, no wrapper,
- no `AndroidManifest.xml`,
- no native sources, no `jni/`, no `CMakeLists.txt`,
- no CI workflow,
- no `LICENSE`.

The single commit is "Create README.md". The tag `Android` points at that same
commit, so checking out the tag gives you the README and nothing else.

```
$ git log --oneline --all
405d920 Create README.md
$ git ls-tree -r --name-only HEAD
README.md
$ wc -c README.md
8
```

**Conclusion: AndVM cannot be built from source, by GitHub Actions or by
anything else.** There is no source, and there is no declared build system to
reproduce.

## 2. What the shipped binary implies about a build

For the record — since the project might publish sources later — these are the
dependencies a build of the shipped 0.0.11 artifact would need, inferred from
what is inside it:

| Component | Evidence in the APK |
|---|---|
| Android app, Kotlin/Java, R8-minified | 1 × `classes.dex` (8.3 MB), obfuscated names `La/a/a/a/D;` |
| Jetpack/AndroidX, Kotlin stdlib | `libandroidx.graphics.path.so`, `kotlin/` entries, `DebugProbesKt.bin` |
| Image loaders | `libimagepipeline.so`, `libnative-filters.so`, `libnative-imagetranscoder.so` (Fresco family) |
| MMKV | `libmmkv.so` |
| Conscrypt, zstd | `libconscrypt_jni.so`, `libzstd-jni-1.5.7-16.so`, `libspake2.so` |
| NDK / C++ native runtime | 102 `.so` files, `libc++` symbols, `libcxx_hash_compat` |
| Graphics | gfxstream, ANGLE (GLES1/2/EGL), Vulkan (ranchu) |
| Filesystems | in-process EROFS (`mkfs`/`fsck`/`dump`/`reader`), ext4 reader |
| Payload codecs | `libandvm_payload_xz`, `libandvm_payload_bzip2`, `libandvm_rom_lz4` |
| Compile target | `compileSdkVersion 37`, `minSdkVersion 29`, `targetSdkVersion 37`, ABI `arm64-v8a` |

A reproducible build of that would need: JDK 17+, Android SDK platform 37,
NDK with arm64 toolchain, the gfxstream/ANGLE sources, AOSP `libbinder`/`libui`/
`libnativewindow` sources per API level, EROFS tools, and the per-API HIDL
stubs. None of it is published.

## 3. The license question — this is the blocker for CI

Neither repository declares a license:

```
$ gh api repos/AndVM-Dev/AndVM -q '.license'
(null)
$ gh api repos/AndVM-Dev/ROM -q '.license'
(null)
```

Under copyright default, **no license means all rights reserved**. There is no
grant to:

- redistribute the APK (including re-hosting it in your own Releases),
- repackage or re-sign it,
- create derivative works,
- reverse-engineer it for the purpose of building a competing implementation
  from its code.

The brief says "preserve the upstream license and attribution". There is no
license to preserve — which is a stronger restriction, not a weaker one.

### What this rules out

| Idea | Status |
|---|---|
| Fork the repo and add a GitHub Actions workflow that builds the APK | **impossible** — no source |
| Download the official APK in CI and republish it as your artifact | **not licensed** — redistribution without a grant |
| Decompile the APK and rebuild it, 32-bit | **not licensed**, and technically enormous |
| Ship the APK unmodified inside your own project | **not licensed** |
| Link to the official release page | **fine** — linking is not redistribution |
| Write your own docs describing its architecture | **fine** — see `ANDVM_SOURCE_AUDIT.md` |
| Build your own diagnostic and publish *that* | **fine** — this repository already does |

## 4. What CI *can* legitimately do here

The repository already has a working pipeline that produces a real, signed APK
of **our own** app. It can be extended, without touching AndVM's rights:

| Task | Feasible in GitHub Actions | Notes |
|---|---|---|
| Build `OneOS-J8-Diagnostic` | **yes, already working** | `.github/workflows/build-j8-apk.yml` |
| Build an AndVM APK | **no** | no source, no license |
| Verify a user-supplied AndVM APK | **yes** | `scripts/verify_apk.sh` works on any APK; useful to check `minSdk`, ABIs and signature before installing |
| Record AndVM's ABI/SDK facts in CI | **yes** | a small job could fetch the public release metadata and assert `native-code: arm64-v8a` |
| Publish a compatibility report | **yes** | this document set |

### A legitimate, useful workflow addition

If you want CI to keep watch on AndVM's stated requirements, the honest shape is
a scheduled job that reads the **public release metadata** (package name,
`minSdk`, ABI list) and opens an issue if a 32-bit build ever appears. That is
reading public facts, not redistributing the binary. It is not implemented here,
because the answer today is unambiguous and a monitor for an event that has not
been announced would be noise.

## 5. If AndVM ever publishes source

Then the questions become answerable in this order, and the answers would not
change the J8 verdict unless the ABI changes:

1. Is a `LICENSE` present and permissive enough to build and redistribute?
2. Does the build produce an `armeabi-v7a` variant?
3. Does it ship or accept a 32-bit guest image?
4. Does the guest engine work without binderfs?

Only if all four are yes would a J8 build be worth attempting. Today, item 1 is
no and items 2–4 are unanswered by the project.
