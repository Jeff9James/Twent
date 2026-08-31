# Bundled local LLM starter

Phase 2 placeholder: store a ~200MB Q4_K_M GGUF here as `starter.gguf` and
first-run onboarding will copy it to `TwentPaths.downloadsDir()/models/llama/`
if no local model exists. Until then, the curated catalogue + HF download
flow handles provisioning.

To bundle a real starter, drop the GGUF file beside this README and add
`assets/models/local_llm/starter.gguf` to the release packaging.
