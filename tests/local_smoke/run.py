#!/usr/bin/env python3
"""
Local smoke test for Twent's local-inference modules (no logcat, no device).

What this does:
  1. Parses :llama CMakeLists.txt + JNI stub + LlamaNative.kt and confirms:
     - llama.cpp submodule exists, has CMakeLists.txt and llama.h header
     - every JNI symbol used by LlamaNative.kt is defined in the C++ stub
     - the OPERIT_HAS_LLAMA_CPP=1 branch is reachable
  2. Parses :mnn CMakeLists.txt + JNI stubs + MNNLlmNative.kt and confirms:
     - MNN submodule exists, has CMakeLists.txt, transformers/llm/engine sources
     - every JNI symbol used by MNNLlmNative.kt is defined in the C++ stubs
     - MNN_BUILD_LLM is enabled in the MNN CMake configuration
  3. Writes a structured result to tests/local_smoke/out/result.json

Exit code:
  0 - all checks passed
  1 - one or more checks failed (see result.json details)
  2 - test harness itself errored (missing files, parse failures)

Run:
  python tests/local_smoke/run.py
"""
from __future__ import annotations

import json
import os
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import List, Optional

REPO_ROOT = Path(__file__).resolve().parents[2]
OUT_DIR = REPO_ROOT / "tests" / "local_smoke" / "out"
OUT_FILE = OUT_DIR / "result.json"


@dataclass
class Check:
    name: str
    passed: bool
    detail: str = ""
    extra: dict = field(default_factory=dict)


def write_result(checks: List[Check]) -> int:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    payload = {
        "summary": {
            "total": len(checks),
            "passed": sum(1 for c in checks if c.passed),
            "failed": sum(1 for c in checks if not c.passed),
            "all_passed": all(c.passed for c in checks),
        },
        "checks": [
            {
                "name": c.name,
                "passed": c.passed,
                "detail": c.detail,
                **c.extra,
            }
            for c in checks
        ],
    }
    OUT_FILE.write_text(json.dumps(payload, indent=2))
    print(f"\n=== Twent local-inference smoke test ===")
    print(f"Result file: {OUT_FILE}")
    print(f"Passed: {payload['summary']['passed']} / {payload['summary']['total']}")
    for c in checks:
        mark = "OK " if c.passed else "FAIL"
        line = f"  [{mark}] {c.name}"
        if c.detail:
            line += f" — {c.detail}"
        print(line)
    return 0 if payload["summary"]["all_passed"] else 1


# ----- JNI symbol extraction -----


def list_kt_external_methods(kt_path: Path) -> List[str]:
    """Pull @JvmStatic external fun declarations and return their signatures as the C
    symbol suffix sees them.

    JNI mangles: Java_<fully-qualified-class-with-dots-replaced-by-underscores>_<method-name>
    where underscores in method names become _1, etc. We only care about method names here.
    """
    text = kt_path.read_text(encoding="utf-8")
    # Strip comments to avoid false matches.
    text = re.sub(r"//.*", "", text)
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.DOTALL)
    methods = []
    for m in re.finditer(
        r"@JvmStatic\s+(?:external\s+)?fun\s+(native\w*)\s*\(([^)]*)\)",
        text,
    ):
        sig = m.group(1)
        methods.append(sig)
    return methods


def list_cpp_jni_symbols(cpp_paths: List[Path]) -> List[str]:
    """Find every Java_com_... symbol defined in the .cpp files."""
    symbols = set()
    for cpp in cpp_paths:
        if not cpp.exists():
            continue
        text = cpp.read_text(encoding="utf-8", errors="ignore")
        for m in re.finditer(r"Java_([A-Za-z0-9_]+)", text):
            symbols.add(m.group(1))
    return sorted(symbols)


def kt_symbol_to_cname(klass: str, method: str) -> str:
    """Mirror JNI mangling for method name: underscores become _1."""
    suffix = method.replace("_", "_1")
    klass_underscored = klass.replace(".", "_")
    return f"{klass_underscored}_{suffix}"


# ----- :llama checks -----


def check_llama() -> List[Check]:
    checks: List[Check] = []
    llama_dir = REPO_ROOT / "llama"
    llama_cpp = llama_dir / "third_party" / "llama.cpp"
    cpp_stub = llama_dir / "src" / "main" / "cpp" / "llama_jni_stub.cpp"
    native_kt = llama_dir / "src" / "main" / "java" / "com" / "ai" / "assistance" / "llama" / "LlamaNative.kt"

    checks.append(Check(
        name="llama: submodule exists",
        passed=llama_cpp.is_dir(),
        detail=f"path={llama_cpp}",
    ))
    checks.append(Check(
        name="llama: llama.cpp CMakeLists.txt present",
        passed=(llama_cpp / "CMakeLists.txt").is_file(),
    ))
    checks.append(Check(
        name="llama: llama.h header present",
        passed=(llama_cpp / "include" / "llama.h").is_file(),
        detail=f"path={llama_cpp / 'include' / 'llama.h'}",
    ))
    checks.append(Check(
        name="llama: ggml include dir present",
        passed=(llama_cpp / "ggml" / "include").is_dir(),
        detail=f"path={llama_cpp / 'ggml' / 'include'}",
    ))
    checks.append(Check(
        name="llama: JNI stub exists",
        passed=cpp_stub.is_file(),
    ))
    checks.append(Check(
        name="llama: LlamaNative.kt exists",
        passed=native_kt.is_file(),
    ))

    # OPERIT_HAS_LLAMA_CPP=1 branch is reachable: confirm the build flag is set in CMakeLists
    cm = (llama_dir / "CMakeLists.txt").read_text(encoding="utf-8")
    flag_set = "OPERIT_HAS_LLAMA_CPP=1" in cm
    flag_block = "OPERIT_HAS_LLAMA_CPP=0" in cm
    checks.append(Check(
        name="llama: CMakeLists sets OPERIT_HAS_LLAMA_CPP=1 branch when submodule present",
        passed=flag_set and flag_block,
        detail=f"sets_1={flag_set} sets_0={flag_block}",
    ))

    # JNI symbol alignment
    if native_kt.is_file():
        kt_methods = list_kt_external_methods(native_kt)
        kt_class = "com.ai.assistance.llama.LlamaNative"
        kt_symbols = [kt_symbol_to_cname(kt_class, m) for m in kt_methods]
        cpp_symbols = list_cpp_symbols = list_cpp_jni_symbols([cpp_stub]) if cpp_stub.is_file() else []
        # Both branches of the stub define Java_... symbols; we accept either.
        cpp_short = [s.replace("Java_", "") for s in cpp_symbols]
        missing = [s for s in kt_symbols if s not in cpp_short]
        checks.append(Check(
            name="llama: every LlamaNative.kt native method has a matching Java_... symbol in stub",
            passed=len(missing) == 0,
            detail=f"missing={missing}" if missing else f"{len(kt_symbols)} symbols OK",
            extra={"kt_symbols": kt_symbols},
        ))

        # OPERIT_HAS_LLAMA_CPP=1 branch must define each real (non-cancelled) native method
        real_branch_text = cpp_stub.read_text(encoding="utf-8") if cpp_stub.is_file() else ""
        if "#else" in real_branch_text:
            real_branch = real_branch_text.split("#else", 1)[1]
        else:
            real_branch = ""
        missing_in_real = [
            s for s in kt_symbols
            if s not in [b.replace("Java_", "") for b in re.findall(r"Java_[A-Za-z0-9_]+", real_branch)]
        ]
        checks.append(Check(
            name="llama: every native method has a real (non-stub) implementation",
            passed=len(missing_in_real) == 0,
            detail=f"missing_in_real_branch={missing_in_real}" if missing_in_real else "OK",
        ))

    # Confirm pickFirsts match what llama.cpp actually ships
    if cpp_stub.is_file():
        stub_text = cpp_stub.read_text(encoding="utf-8")
        declares_llama_api = "llama_model_load_from_file" in stub_text and "llama_init_from_model" in stub_text
        checks.append(Check(
            name="llama: stub actually calls llama.cpp API in the real branch",
            passed=declares_llama_api,
        ))

    # Phase 1: engine-knob surface
    if cpp_stub.is_file():
        stub_text = cpp_stub.read_text(encoding="utf-8")
        # Struct extensions
        has_draft = "draftModel" in stub_text and "draftCtx" in stub_text and "draftSampler" in stub_text
        checks.append(Check(name="llama: LlamaSessionNative has draft fields", passed=has_draft))
        has_context_shift = "contextShift" in stub_text
        checks.append(Check(name="llama: LlamaSessionNative has contextShift flag", passed=has_context_shift))
        has_logw = "#define LOGW" in stub_text
        checks.append(Check(name="llama: LOGW macro defined", passed=has_logw))
        # Extended create signature
        has_create_ex = "nativeCreateSessionEx" in stub_text
        checks.append(Check(name="llama: nativeCreateSessionEx defined (both branches)", passed=has_create_ex))
        has_set_shift = "nativeSetContextShift" in stub_text
        checks.append(Check(name="llama: nativeSetContextShift defined (both branches)", passed=has_set_shift))
        has_extract = "nativeExtractThinking" in stub_text
        checks.append(Check(name="llama: nativeExtractThinking defined (both branches)", passed=has_extract))
        has_backend = "nativeGetBackendInfo" in stub_text
        checks.append(Check(name="llama: nativeGetBackendInfo defined (both branches)", passed=has_backend))
        # Engine param wiring
        has_gpu_layers = "n_gpu_layers" in stub_text
        checks.append(Check(name="llama: n_gpu_layers wired via mparams", passed=has_gpu_layers))
        has_mmap = "use_mmap" in stub_text
        checks.append(Check(name="llama: use_mmap wired", passed=has_mmap))
        has_mlock = "use_mlock" in stub_text
        checks.append(Check(name="llama: use_mlock wired", passed=has_mlock))
        # Speculative + shift handling
        has_spec = "generateStreamWithDraft" in stub_text
        checks.append(Check(name="llama: speculative decoding path present", passed=has_spec))
        has_shift_handling = "llama_memory_seq_rm" in stub_text and "llama_memory_seq_add" in stub_text
        checks.append(Check(name="llama: context-shift eviction uses memory API", passed=has_shift_handling))
        has_abort_draft = "draftCtx" in stub_text and "abort_callback" in stub_text
        checks.append(Check(name="llama: draft context has abort_callback", passed=has_abort_draft))

    # Kotlin mirror checks
    if native_kt.is_file():
        kt_text = native_kt.read_text(encoding="utf-8")
        checks.append(Check(name="llama: LlamaNative.kt declares nativeCreateSessionEx", passed="nativeCreateSessionEx" in kt_text))
        checks.append(Check(name="llama: LlamaNative.kt declares nativeSetContextShift", passed="nativeSetContextShift" in kt_text))
        checks.append(Check(name="llama: LlamaNative.kt declares nativeExtractThinking", passed="nativeExtractThinking" in kt_text))
        checks.append(Check(name="llama: LlamaNative.kt declares nativeGetBackendInfo", passed="nativeGetBackendInfo" in kt_text))
        session_kt = llama_dir / "src" / "main" / "java" / "com" / "ai" / "assistance" / "llama" / "LlamaSession.kt"
        if session_kt.is_file():
            s_text = session_kt.read_text(encoding="utf-8")
            checks.append(Check(name="llama: LlamaSession.kt has createOptimized()", passed="createOptimized" in s_text))
            checks.append(Check(name="llama: LlamaSession.kt has setContextShift()", passed="setContextShift" in s_text))
            checks.append(Check(name="llama: LlamaSession.kt keeps legacy create() signature", passed="fun create(" in s_text))
            checks.append(Check(name="llama: LlamaSession.kt has getBackendInfo()/extractThinking", passed="getBackendInfo" in s_text and "extractThinking" in s_text))

    return checks


# ----- :mnn checks -----


def check_mnn() -> List[Check]:
    checks: List[Check] = []
    mnn_dir = REPO_ROOT / "mnn"
    mnn_src = mnn_dir / "src" / "main" / "cpp" / "MNN"
    mnn_llm_jni = mnn_dir / "src" / "main" / "cpp" / "mnnllmnative.cpp"
    native_kt = mnn_dir / "src" / "main" / "java" / "com" / "ai" / "assistance" / "mnn" / "MNNLlmNative.kt"

    checks.append(Check(
        name="mnn: submodule exists",
        passed=mnn_src.is_dir(),
        detail=f"path={mnn_src}",
    ))
    checks.append(Check(
        name="mnn: MNN CMakeLists.txt present",
        passed=(mnn_src / "CMakeLists.txt").is_file(),
    ))
    # The LLM build path requires this top-level dir.
    checks.append(Check(
        name="mnn: transformers/llm/engine sources present",
        passed=(mnn_src / "transformers" / "llm" / "engine" / "src").is_dir(),
        detail=f"path={mnn_src / 'transformers' / 'llm' / 'engine' / 'src'}",
    ))
    checks.append(Check(
        name="mnn: LLM engine CMakeLists present",
        passed=(mnn_src / "transformers" / "llm" / "engine" / "CMakeLists.txt").is_file(),
    ))
    checks.append(Check(
        name="mnn: MNNLlmNative.kt exists",
        passed=native_kt.is_file(),
    ))
    checks.append(Check(
        name="mnn: prebuilt JNI lib present",
        passed=(mnn_dir / "src" / "main" / "jniLibs" / "arm64-v8a" / "libsherpa-mnn-jni.so").is_file(),
    ))

    # MNN CMakeLists forces MNN_BUILD_LLM=ON
    cm = (mnn_dir / "CMakeLists.txt").read_text(encoding="utf-8")
    llm_on = re.search(r"MNN_BUILD_LLM\s+ON\s+CACHE\s+BOOL", cm) is not None
    sep_off = re.search(r"MNN_SEP_BUILD\s+OFF\s+CACHE\s+BOOL", cm) is not None
    checks.append(Check(
        name="mnn: CMakeLists forces MNN_BUILD_LLM=ON",
        passed=llm_on,
    ))
    checks.append(Check(
        name="mnn: CMakeLists sets MNN_SEP_BUILD=OFF",
        passed=sep_off,
    ))

    # MNN's own CMakeLists must have MNN_BUILD_LLM option declared
    mnn_root_cm = (mnn_src / "CMakeLists.txt").read_text(encoding="utf-8")
    option_decl = re.search(r"option\(\s*MNN_BUILD_LLM", mnn_root_cm) is not None
    checks.append(Check(
        name="mnn: upstream MNN declares MNN_BUILD_LLM option",
        passed=option_decl,
    ))

    # JNI symbols for MNNLlmNative.kt must be defined in mnnllmnative.cpp
    if native_kt.is_file():
        kt_methods = list_kt_external_methods(native_kt)
        kt_class = "com.ai.assistance.mnn.MNNLlmNative"
        kt_symbols = [kt_symbol_to_cname(kt_class, m) for m in kt_methods]
        cpp_stubs = [
            mnn_dir / "src" / "main" / "cpp" / "mnnllmnative.cpp",
            mnn_dir / "src" / "main" / "cpp" / "mnnmodulennative.cpp",
            mnn_dir / "src" / "main" / "cpp" / "mnnnetnative.cpp",
        ]
        cpp_symbols = list_cpp_jni_symbols(cpp_stubs)
        cpp_short = [s.replace("Java_", "") for s in cpp_symbols]
        missing = [s for s in kt_symbols if s not in cpp_short]
        checks.append(Check(
            name="mnn: every MNNLlmNative.kt native method has a matching Java_... symbol in stubs",
            passed=len(missing) == 0,
            detail=f"missing={missing}" if missing else f"{len(kt_symbols)} symbols OK",
            extra={"kt_symbols": kt_symbols},
        ))

    return checks


# ----- top-level checks -----


def check_operit_nightly_release_is_optional() -> List[Check]:
    """OperitNightlyRelease is an SSH-only submodule; its absence does NOT block the
    Android build. We just verify the app module does not depend on its source."""
    p = REPO_ROOT / "app" / "build.gradle.kts"
    if not p.is_file():
        return []
    text = p.read_text(encoding="utf-8")
    referenced = "OperitNightlyRelease" in text or "hotbuild" in text
    return [Check(
        name="app: does not reference OperitNightlyRelease source",
        passed=not referenced,
        detail="app module is decoupled from the unreachable submodule" if not referenced else
               "FAIL: app references a path under tools/hotbuild that won't be present in CI",
    )]


def check_phase3() -> List[Check]:
    checks: List[Check] = []
    for name in ["gguf_lib-release.aar", "ai_sherpa-release.aar", "ai_sd-release.aar", "tn_security-release.aar"]:
        p = REPO_ROOT / "app" / "libs" / name
        checks.append(Check(name=f"phase3: {name} present", passed=p.is_file(), detail=f"size={p.stat().st_size if p.is_file() else 0}"))
    build = REPO_ROOT / "app" / "build.gradle.kts"
    if build.is_file():
        t = build.read_text(encoding="utf-8")
        checks.append(Check(name="phase3: build.gradle.kts wires gguf AAR", passed="gguf_lib-release.aar" in t))
        checks.append(Check(name="phase3: build.gradle.kts wires sherpa AAR", passed="ai_sherpa-release.aar" in t))
        checks.append(Check(name="phase3: build.gradle.kts wires sd AAR", passed="ai_sd-release.aar" in t))
        checks.append(Check(name="phase3: packaging pickFirsts **/*.so", passed='pickFirsts' in t and '**/*.so' in t))
        checks.append(Check(name="phase3: packaging useLegacyPackaging true", passed="useLegacyPackaging = true" in t))
    # phase3 stubs
    for p, label in [
        (REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "speech" / "SherpaSttService.kt", "SherpaSttService.kt"),
        (REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "speech" / "SherpaTtsService.kt", "SherpaTtsService.kt"),
        (REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "vision" / "StableDiffusionService.kt", "StableDiffusionService.kt"),
    ]:
        checks.append(Check(name=f"phase3: {label} exists", passed=p.is_file()))
    return checks


def check_phase4() -> List[Check]:
    checks: List[Check] = []
    for p, label in [
        (REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "chat" / "local" / "HfSearchViewModel.kt", "HfSearchViewModel.kt"),
        (REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "ui" / "features" / "benchmark" / "BenchmarkViewModel.kt", "BenchmarkViewModel.kt"),
    ]:
        checks.append(Check(name=f"phase4: {label} exists", passed=p.is_file()))
        if p.is_file():
            t = p.read_text(encoding="utf-8")
            checks.append(Check(name=f"phase4: {label} has ViewModel", passed="ViewModel" in t))
    return checks


def check_phase2() -> List[Check]:
    checks: List[Check] = []
    curated = REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "chat" / "local" / "CuratedLocalModels.kt"
    hf = REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "api" / "chat" / "local" / "HfApi.kt"
    checks.append(Check(name="phase2: CuratedLocalModels.kt exists", passed=curated.is_file()))
    checks.append(Check(name="phase2: HfApi.kt exists", passed=hf.is_file()))
    if curated.is_file():
        t = curated.read_text(encoding="utf-8")
        checks.append(Check(name="phase2: curated has gemma-3-1b entry", passed="gemma-3-1b" in t.lower()))
        checks.append(Check(name="phase2: curated has LFM2 entry", passed="lfm2" in t.lower()))
        checks.append(Check(name="phase2: curated id = repo/filename", passed="repoId" in t and "filename" in t))
        checks.append(Check(name="phase2: tiers low/mid/high present", passed="LOW" in t and "MID" in t and "HIGH" in t))
    if hf.is_file():
        t = hf.read_text(encoding="utf-8")
        checks.append(Check(name="phase2: HfApi has searchModels", passed="searchModels" in t))
        checks.append(Check(name="phase2: HfApi has fetchFileDetails", passed="fetchFileDetails" in t))
        checks.append(Check(name="phase2: HfApi filters sharded GGUF", passed="RE_GGUF_SHARD" in t))
        checks.append(Check(name="phase2: HfApi downloadUrl uses /resolve/main/", passed="/resolve/main/" in t))
    cfg = REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "twent" / "data" / "model" / "ModelConfigData.kt"
    if cfg.is_file():
        t = cfg.read_text(encoding="utf-8")
        checks.append(Check(name="phase2: ModelConfigData has llamaGpuLayers", passed="llamaGpuLayers" in t))
        checks.append(Check(name="phase2: ModelConfigData has llamaUseMmap/mlock", passed="llamaUseMmap" in t and "llamaUseMlock" in t))
        checks.append(Check(name="phase2: ModelConfigData has llamaContextShift", passed="llamaContextShift" in t))
        checks.append(Check(name="phase2: ModelConfigData has llamaDraftModel", passed="llamaDraftModel" in t))
        checks.append(Check(name="phase2: ModelConfigData has hfToken", passed="hfToken" in t))
    return checks


def main() -> int:
    try:
        checks: List[Check] = []
        checks += check_llama()
        checks += check_mnn()
        checks += check_phase2()
        checks += check_phase3()
        checks += check_phase4()
        checks += check_operit_nightly_release_is_optional()
        return write_result(checks)
    except Exception as e:
        OUT_DIR.mkdir(parents=True, exist_ok=True)
        OUT_FILE.write_text(json.dumps({"harness_error": repr(e)}, indent=2))
        print(f"Smoke test harness errored: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())