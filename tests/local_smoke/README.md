# Local smoke test for local-inference modules

This is a **host-side** (no device, no logcat, no Android) smoke test that validates the
build graph for `:llama` and `:mnn` before you push to CI. It runs in <1 second and
exits non-zero on any pre-compile breakage.

## Why it exists

The previous attempts at wiring local inference into Twent failed because of:

- Empty submodules (`llama/third_party/llama.cpp`, `mnn/src/main/cpp/MNN`) — CMake hit
  the no-op stub branch.
- JNI symbol drift between the Kotlin `external fun` declarations and the C++ `Java_…`
  stubs.
- Missing source trees (e.g. MNN LLM engine at a non-obvious path).

This test catches all three before CI does.

## What it checks (21 checks)

### :llama

- Submodule exists, has `CMakeLists.txt`, `include/llama.h`, `ggml/include/`
- JNI stub file present, `LlamaNative.kt` present
- `CMakeLists.txt` sets `OPERIT_HAS_LLAMA_CPP=1` branch when submodule is present
- Every `external fun` in `LlamaNative.kt` has a matching `Java_…` symbol in the C++ stub
- Every method has a **real** (non-stub) implementation in the `#else` branch
- The stub actually calls llama.cpp API (`llama_model_load_from_file`, `llama_init_from_model`)

### :mnn

- Submodule exists, has `CMakeLists.txt`
- `transformers/llm/engine/src/` present (MNN's LLM source lives at this top-level path, not under `source/`)
- `transformers/llm/engine/CMakeLists.txt` present
- `MNNLlmNative.kt` present, prebuilt `libsherpa-mnn-jni.so` present
- `:mnn/CMakeLists.txt` forces `MNN_BUILD_LLM=ON` and `MNN_SEP_BUILD=OFF`
- Upstream MNN declares the `MNN_BUILD_LLM` option
- Every `external fun` in `MNNLlmNative.kt` has a matching `Java_…` symbol in the 3 JNI stubs

### :app decoupling

- App module does not reference the unreachable `OperitNightlyRelease` submodule

## How to run

```bash
python tests/local_smoke/run.py
echo $?   # 0 = all checks passed
```

Results are also written to `tests/local_smoke/out/result.json`.

## What this is NOT

- Not a unit test of the inference engine itself. The real engine test is `assembleRelease`
  in CI.
- Not a substitute for `git submodule update --init` — run that first if you just cloned.
- Not part of the Gradle build. It's a Python script that runs in your dev environment.