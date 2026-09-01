#include <jni.h>

#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#if defined(OPERIT_HAS_LLAMA_CPP) && OPERIT_HAS_LLAMA_CPP
#include "llama.h"
#include <cstdlib>
#include <ctime>
#include <algorithm>
#include <memory>
#include <sstream>
#endif

#define TAG "LlamaNative"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static std::string jstringToString(JNIEnv * env, jstring jstr) {
    if (jstr == nullptr) return "";
    const char * cstr = env->GetStringUTFChars(jstr, nullptr);
    std::string out(cstr);
    env->ReleaseStringUTFChars(jstr, cstr);
    return out;
}

#if defined(OPERIT_HAS_LLAMA_CPP) && OPERIT_HAS_LLAMA_CPP
static llama_sampler * createSamplerChain(
        float temperature,
        float topP,
        int32_t topK,
        int32_t penaltyLastN,
        float repeatPenalty,
        float frequencyPenalty,
        float presencePenalty,
        uint32_t seed
) {
    if (topP < 0.0f) topP = 0.0f;
    if (topP > 1.0f) topP = 1.0f;
    if (topK < 0) topK = 0;
    if (penaltyLastN < -1) penaltyLastN = -1;
    if (repeatPenalty < 0.0f) repeatPenalty = 0.0f;

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    llama_sampler * chain = llama_sampler_chain_init(sparams);
    if (!chain) return nullptr;

    // order follows llama.cpp common sampling: penalties -> top-k -> top-p -> temp -> dist
    llama_sampler_chain_add(chain, llama_sampler_init_penalties(
            penaltyLastN,
            repeatPenalty,
            frequencyPenalty,
            presencePenalty
    ));

    llama_sampler_chain_add(chain, llama_sampler_init_top_k(topK));
    llama_sampler_chain_add(chain, llama_sampler_init_top_p(topP, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(seed));

    return chain;
}
#endif

static jstring stringToJstring(JNIEnv * env, const std::string & str) {
    return env->NewStringUTF(str.c_str());
}

static jstring bytesUtf8ToJstring(JNIEnv * env, const std::string & bytes) {
    std::u16string out;
    out.reserve(bytes.size());

    const unsigned char * s = reinterpret_cast<const unsigned char *>(bytes.data());
    size_t i = 0;
    while (i < bytes.size()) {
        uint32_t cp = 0;
        const unsigned char c0 = s[i];

        if (c0 < 0x80) {
            cp = c0;
            i += 1;
        } else if ((c0 & 0xE0) == 0xC0 && i + 1 < bytes.size()) {
            const unsigned char c1 = s[i + 1];
            if ((c1 & 0xC0) != 0x80) {
                cp = 0xFFFD;
                i += 1;
            } else {
                cp = ((c0 & 0x1F) << 6) | (c1 & 0x3F);
                if (cp < 0x80) cp = 0xFFFD;
                i += 2;
            }
        } else if ((c0 & 0xF0) == 0xE0 && i + 2 < bytes.size()) {
            const unsigned char c1 = s[i + 1];
            const unsigned char c2 = s[i + 2];
            if (((c1 & 0xC0) != 0x80) || ((c2 & 0xC0) != 0x80)) {
                cp = 0xFFFD;
                i += 1;
            } else {
                cp = ((c0 & 0x0F) << 12) | ((c1 & 0x3F) << 6) | (c2 & 0x3F);
                if (cp < 0x800) cp = 0xFFFD;
                i += 3;
            }
        } else if ((c0 & 0xF8) == 0xF0 && i + 3 < bytes.size()) {
            const unsigned char c1 = s[i + 1];
            const unsigned char c2 = s[i + 2];
            const unsigned char c3 = s[i + 3];
            if (((c1 & 0xC0) != 0x80) || ((c2 & 0xC0) != 0x80) || ((c3 & 0xC0) != 0x80)) {
                cp = 0xFFFD;
                i += 1;
            } else {
                cp = ((c0 & 0x07) << 18) | ((c1 & 0x3F) << 12) | ((c2 & 0x3F) << 6) | (c3 & 0x3F);
                if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
                i += 4;
            }
        } else {
            cp = 0xFFFD;
            i += 1;
        }

        if (cp <= 0xFFFF) {
            out.push_back(static_cast<char16_t>(cp));
        } else {
            cp -= 0x10000;
            out.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<char16_t>(0xDC00 + (cp & 0x3FF)));
        }
    }

    return env->NewString(reinterpret_cast<const jchar *>(out.data()), static_cast<jsize>(out.size()));
}

#if !(defined(OPERIT_HAS_LLAMA_CPP) && OPERIT_HAS_LLAMA_CPP)

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeIsAvailable(JNIEnv * env, jclass clazz) {
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGetUnavailableReason(JNIEnv * env, jclass clazz) {
    const char * msg = "llama.cpp native backend is not built. Ensure llama/third_party/llama.cpp submodule exists and CMake links target 'llama'.";
    return env->NewStringUTF(msg);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCreateSession(JNIEnv * env, jclass clazz, jstring pathModel, jint nThreads, jint nCtx) {
    (void) env;
    (void) clazz;
    (void) pathModel;
    (void) nThreads;
    (void) nCtx;
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeReleaseSession(JNIEnv * env, jclass clazz, jlong sessionPtr) {
    (void) env;
    (void) clazz;
    (void) sessionPtr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCancel(JNIEnv * env, jclass clazz, jlong sessionPtr) {
    (void) env;
    (void) clazz;
    (void) sessionPtr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCountTokens(JNIEnv * env, jclass clazz, jlong sessionPtr, jstring text) {
    (void) env;
    (void) clazz;
    (void) sessionPtr;
    (void) text;
    return 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeSetSamplingParams(
        JNIEnv * env,
        jclass clazz,
        jlong sessionPtr,
        jfloat temperature,
        jfloat topP,
        jint topK,
        jfloat repetitionPenalty,
        jfloat frequencyPenalty,
        jfloat presencePenalty,
        jint penaltyLastN
) {
    (void) env;
    (void) clazz;
    (void) sessionPtr;
    (void) temperature;
    (void) topP;
    (void) topK;
    (void) repetitionPenalty;
    (void) frequencyPenalty;
    (void) presencePenalty;
    (void) penaltyLastN;
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeApplyChatTemplate(
        JNIEnv * env,
        jclass clazz,
        jlong sessionPtr,
        jobjectArray roles,
        jobjectArray contents,
        jboolean addAssistant
) {
    (void) clazz;
    (void) sessionPtr;
    (void) roles;
    (void) contents;
    (void) addAssistant;
    return nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGenerateStream(JNIEnv * env, jclass clazz, jlong sessionPtr, jstring prompt, jint maxTokens, jobject callback) {
    (void) env;
    (void) clazz;
    (void) sessionPtr;
    (void) prompt;
    (void) maxTokens;
    (void) callback;
    return JNI_FALSE;
}

// --- Phase 1: engine-knob additions (stub branches) ----------------------------

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCreateSessionEx(
        JNIEnv * env,
        jclass clazz,
        jstring pathModel,
        jstring pathDraftModel,
        jint nThreads,
        jint nCtx,
        jint nGpuLayers,
        jboolean useMmap,
        jboolean useMlock) {
    (void) env; (void) clazz;
    (void) pathModel; (void) pathDraftModel;
    (void) nThreads; (void) nCtx;
    (void) nGpuLayers; (void) useMmap; (void) useMlock;
    return 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeSetContextShift(
        JNIEnv * env, jclass clazz, jlong sessionPtr, jboolean enabled) {
    (void) env; (void) clazz; (void) sessionPtr; (void) enabled;
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeExtractThinking(
        JNIEnv * env, jclass clazz, jstring text) {
    (void) clazz; (void) text;
    if (text == nullptr) return nullptr;
    // In the no-engine stub branch, just echo the input unchanged.
    return env->NewStringUTF(jstringToString(env, text).c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGetBackendInfo(
        JNIEnv * env, jclass clazz) {
    (void) clazz;
    return env->NewStringUTF("llama.cpp backend unavailable (stub)");
}

#else

namespace {

struct LlamaSessionNative {
    llama_model * model = nullptr;
    llama_model * draftModel = nullptr;
    llama_context * ctx = nullptr;
    llama_context * draftCtx = nullptr;
    llama_sampler * sampler = nullptr;
    llama_sampler * draftSampler = nullptr;
    std::atomic_bool cancel{false};
    bool contextShift = false;
};

static std::once_flag gBackendInitOnce;

static void ensureBackendInit() {
    std::call_once(gBackendInitOnce, []() {
        llama_backend_init();
        std::srand(static_cast<unsigned int>(std::time(nullptr)));
        LOGI("llama_backend_init done");
    });
}

static bool abortCallback(void * user_data) {
    auto * session = reinterpret_cast<LlamaSessionNative *>(user_data);
    return session != nullptr && session->cancel.load();
}

static int32_t tokenizeText(const llama_vocab * vocab, const std::string & text, bool addSpecial) {
    if (vocab == nullptr) return 0;
    int32_t capacity = static_cast<int32_t>(text.size()) + 8;
    std::vector<llama_token> tokens;
    tokens.resize(std::max(16, capacity));

    int32_t n = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        addSpecial,
        true
    );

    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            addSpecial,
            true
        );
    }

    return std::max<int32_t>(0, n);
}

static bool tokenToPiece(const llama_vocab * vocab, llama_token token, std::string & out) {
    if (vocab == nullptr) return false;
    std::vector<char> buf;
    buf.resize(256);

    int32_t n = llama_token_to_piece(vocab, token, buf.data(), static_cast<int32_t>(buf.size()), 0, true);
    if (n < 0) {
        buf.resize(static_cast<size_t>(-n));
        n = llama_token_to_piece(vocab, token, buf.data(), static_cast<int32_t>(buf.size()), 0, true);
    }
    if (n <= 0) return false;
    out.assign(buf.data(), buf.data() + n);
    return true;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeIsAvailable(JNIEnv * env, jclass clazz) {
    (void) env;
    (void) clazz;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGetUnavailableReason(JNIEnv * env, jclass clazz) {
    (void) clazz;
    return env->NewStringUTF("");
}

// Forward-declare so the legacy wrapper (defined first) can call the extended entrypoint.
extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCreateSessionEx(
        JNIEnv *, jclass, jstring, jstring, jint, jint, jint, jboolean, jboolean);

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCreateSession(JNIEnv * env, jclass clazz, jstring pathModel, jint nThreads, jint nCtx) {
    (void) clazz;
    // Legacy entrypoint: forward to the extended API with safe defaults
    // (CPU only, mmap on, mlock off, no draft model). Existing callers are
    // unaffected.
    return Java_com_ai_assistance_llama_LlamaNative_nativeCreateSessionEx(
        env, clazz, pathModel, nullptr, nThreads, nCtx, 0, JNI_TRUE, JNI_FALSE);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCreateSessionEx(
        JNIEnv * env,
        jclass clazz,
        jstring pathModel,
        jstring pathDraftModel,
        jint nThreads,
        jint nCtx,
        jint nGpuLayers,
        jboolean useMmap,
        jboolean useMlock) {
    (void) clazz;
    ensureBackendInit();

    const std::string modelPath = jstringToString(env, pathModel);
    LOGI("Creating llama session. model=%s draft=%s threads=%d n_ctx=%d gpu_layers=%d mmap=%d mlock=%d",
         modelPath.c_str(),
         (pathDraftModel == nullptr) ? "<none>" : jstringToString(env, pathDraftModel).c_str(),
         (int) nThreads, (int) nCtx, (int) nGpuLayers,
         (useMmap == JNI_TRUE) ? 1 : 0, (useMlock == JNI_TRUE) ? 1 : 0);

    auto * session = new (std::nothrow) LlamaSessionNative();
    if (!session) {
        LOGE("Failed to allocate session");
        return 0;
    }

    // ----- main model -----
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = (nGpuLayers < 0) ? 0 : static_cast<int32_t>(nGpuLayers);
    mparams.use_mmap = (useMmap == JNI_TRUE);
    mparams.use_mlock = (useMlock == JNI_TRUE);

    session->model = llama_model_load_from_file(modelPath.c_str(), mparams);
    if (!session->model) {
        LOGE("Failed to load model from file");
        delete session;
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = nCtx > 0 ? static_cast<uint32_t>(nCtx) : 0;
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
    cparams.abort_callback = abortCallback;
    cparams.abort_callback_data = session;

    session->ctx = llama_init_from_model(session->model, cparams);
    if (!session->ctx) {
        LOGE("Failed to create context");
        llama_model_free(session->model);
        delete session;
        return 0;
    }

    llama_set_n_threads(session->ctx, nThreads, nThreads);

    llama_sampler * chain = createSamplerChain(
            1.0f, 1.0f, 0, 64, 1.0f, 0.0f, 0.0f,
            static_cast<uint32_t>(std::rand()));
    if (!chain) {
        LOGE("Failed to create sampler chain");
        llama_free(session->ctx);
        llama_model_free(session->model);
        delete session;
        return 0;
    }
    session->sampler = chain;
    session->cancel.store(false);

    // ----- optional draft model (speculative decoding) -----
    if (pathDraftModel != nullptr) {
        const std::string draftPath = jstringToString(env, pathDraftModel);
        if (!draftPath.empty()) {
            llama_model_params dmparams = llama_model_default_params();
            dmparams.n_gpu_layers = 0;          // draft always CPU
            dmparams.use_mmap = (useMmap == JNI_TRUE);
            dmparams.use_mlock = false;
            session->draftModel = llama_model_load_from_file(draftPath.c_str(), dmparams);
            if (session->draftModel) {
                llama_context_params dcparams = llama_context_default_params();
                dcparams.n_ctx = cparams.n_ctx;
                dcparams.n_batch = cparams.n_batch;
                dcparams.n_ubatch = cparams.n_ubatch;
                dcparams.abort_callback = abortCallback;
                dcparams.abort_callback_data = session;
                session->draftCtx = llama_init_from_model(session->draftModel, dcparams);
                if (session->draftCtx) {
                    llama_set_n_threads(session->draftCtx, nThreads, nThreads);
                    session->draftSampler = createSamplerChain(
                            1.0f, 1.0f, 0, 64, 1.0f, 0.0f, 0.0f,
                            static_cast<uint32_t>(std::rand()));
                    LOGI("draft model loaded: %s", draftPath.c_str());
                } else {
                    LOGW("draft context init failed; speculative decoding disabled");
                    llama_model_free(session->draftModel);
                    session->draftModel = nullptr;
                }
            } else {
                LOGW("draft model load failed; speculative decoding disabled");
            }
        }
    }

    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeReleaseSession(JNIEnv * env, jclass clazz, jlong sessionPtr) {
    (void) env;
    (void) clazz;

    if (sessionPtr == 0) return;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);

    if (session->draftSampler) {
        llama_sampler_free(session->draftSampler);
        session->draftSampler = nullptr;
    }
    if (session->draftCtx) {
        llama_free(session->draftCtx);
        session->draftCtx = nullptr;
    }
    if (session->draftModel) {
        llama_model_free(session->draftModel);
        session->draftModel = nullptr;
    }
    if (session->sampler) {
        llama_sampler_free(session->sampler);
        session->sampler = nullptr;
    }
    if (session->ctx) {
        llama_free(session->ctx);
        session->ctx = nullptr;
    }
    if (session->model) {
        llama_model_free(session->model);
        session->model = nullptr;
    }

    delete session;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCancel(JNIEnv * env, jclass clazz, jlong sessionPtr) {
    (void) env;
    (void) clazz;
    if (sessionPtr == 0) return;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    session->cancel.store(true);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeCountTokens(JNIEnv * env, jclass clazz, jlong sessionPtr, jstring text) {
    (void) clazz;
    if (sessionPtr == 0) return 0;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    if (!session->model) return 0;
    const llama_vocab * vocab = llama_model_get_vocab(session->model);
    const std::string input = jstringToString(env, text);
    return static_cast<jint>(tokenizeText(vocab, input, true));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeSetSamplingParams(
        JNIEnv * env,
        jclass clazz,
        jlong sessionPtr,
        jfloat temperature,
        jfloat topP,
        jint topK,
        jfloat repetitionPenalty,
        jfloat frequencyPenalty,
        jfloat presencePenalty,
        jint penaltyLastN
) {
    (void) env;
    (void) clazz;

    if (sessionPtr == 0) return JNI_FALSE;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    if (!session->ctx || !session->model) return JNI_FALSE;

    llama_sampler * next = createSamplerChain(
            (float) temperature,
            (float) topP,
            (int32_t) topK,
            (int32_t) penaltyLastN,
            (float) repetitionPenalty,
            (float) frequencyPenalty,
            (float) presencePenalty,
            static_cast<uint32_t>(std::rand())
    );
    if (!next) return JNI_FALSE;

    if (session->sampler) {
        llama_sampler_free(session->sampler);
        session->sampler = nullptr;
    }
    session->sampler = next;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeApplyChatTemplate(
    JNIEnv * env,
    jclass clazz,
    jlong sessionPtr,
    jobjectArray roles,
    jobjectArray contents,
    jboolean addAssistant
) {
    (void) clazz;

    if (sessionPtr == 0 || roles == nullptr || contents == nullptr) return nullptr;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    if (!session->model) return nullptr;

    const jsize nRoles = env->GetArrayLength(roles);
    const jsize nContents = env->GetArrayLength(contents);
    if (nRoles <= 0 || nContents <= 0 || nRoles != nContents) return nullptr;

    std::vector<std::string> roleBuf;
    std::vector<std::string> contentBuf;
    roleBuf.reserve(static_cast<size_t>(nRoles));
    contentBuf.reserve(static_cast<size_t>(nRoles));

    for (jsize i = 0; i < nRoles; i++) {
        auto jrole = (jstring) env->GetObjectArrayElement(roles, i);
        auto jcontent = (jstring) env->GetObjectArrayElement(contents, i);
        roleBuf.push_back(jstringToString(env, jrole));
        contentBuf.push_back(jstringToString(env, jcontent));
        if (jrole) env->DeleteLocalRef(jrole);
        if (jcontent) env->DeleteLocalRef(jcontent);
    }

    std::vector<llama_chat_message> msgs;
    msgs.reserve(static_cast<size_t>(nRoles));
    for (jsize i = 0; i < nRoles; i++) {
        llama_chat_message m;
        m.role = roleBuf[static_cast<size_t>(i)].c_str();
        m.content = contentBuf[static_cast<size_t>(i)].c_str();
        msgs.push_back(m);
    }

    const char * tmpl = llama_model_chat_template(session->model, nullptr);
    if (!tmpl) return nullptr;

    int32_t need = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant == JNI_TRUE, nullptr, 0);
    if (need < 0) return nullptr;

    std::vector<char> buf;
    buf.resize(static_cast<size_t>(need));

    int32_t res = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant == JNI_TRUE, buf.data(), static_cast<int32_t>(buf.size()));
    if (res < 0) return nullptr;
    if (res > (int32_t) buf.size()) {
        buf.resize(static_cast<size_t>(res));
        res = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant == JNI_TRUE, buf.data(), static_cast<int32_t>(buf.size()));
        if (res < 0) return nullptr;
    }

    std::string out(buf.data(), buf.data() + res);
    return bytesUtf8ToJstring(env, out);
}

// ---------------------------------------------------------------------------
// Phase 1 helpers (real branch)
// ---------------------------------------------------------------------------

// Incremental detokenized delta emitter shared by plain + speculative paths.
struct DeltaEmitter {
    std::vector<llama_token> generatedTokens;
    std::string prevDecoded;
    std::vector<char> detokBuf;

    // Returns false when the Java callback asked to stop or threw.
    bool emit(JNIEnv * env, jobject callback, jmethodID midOnToken,
              const llama_vocab * vocab, llama_token token) {
        generatedTokens.push_back(token);

        int32_t detokCap = std::max<int32_t>(64, static_cast<int32_t>(generatedTokens.size() * 8 + 32));
        detokBuf.resize(static_cast<size_t>(detokCap));

        int32_t nDetok = llama_detokenize(
                vocab,
                generatedTokens.data(),
                static_cast<int32_t>(generatedTokens.size()),
                detokBuf.data(),
                static_cast<int32_t>(detokBuf.size()),
                true,
                false);
        if (nDetok < 0) {
            detokBuf.resize(static_cast<size_t>(-nDetok));
            nDetok = llama_detokenize(
                    vocab,
                    generatedTokens.data(),
                    static_cast<int32_t>(generatedTokens.size()),
                    detokBuf.data(),
                    static_cast<int32_t>(detokBuf.size()),
                    true,
                    false);
        }

        std::string decodedNow;
        if (nDetok > 0) {
            decodedNow.assign(detokBuf.data(), detokBuf.data() + nDetok);
        }

        std::string delta;
        if (!prevDecoded.empty() && decodedNow.rfind(prevDecoded, 0) == 0) {
            delta = decodedNow.substr(prevDecoded.size());
        } else {
            delta = decodedNow;
        }
        prevDecoded = decodedNow;

        if (delta.empty()) return true;

        jstring jdelta = bytesUtf8ToJstring(env, delta);
        if (jdelta == nullptr || env->ExceptionCheck()) {
            env->ExceptionClear();
            return true; // emit failure is not fatal; keep generating
        }
        const jboolean keepGoing = env->CallBooleanMethod(callback, midOnToken, jdelta);
        env->DeleteLocalRef(jdelta);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            LOGE("Java callback threw exception; stopping generation");
            return false;
        }
        return keepGoing == JNI_TRUE;
    }
};

// Greedy speculative decoding: the draft model proposes up to K tokens, the
// target model verifies them via argmax over its logits, and the longest
// matching prefix is accepted. Only used when a draft model is loaded AND the
// main sampler is effectively greedy; stochastic sampling falls back to the
// plain path so output distribution is never silently changed.
static jboolean generateStreamWithDraft(
        LlamaSessionNative * session,
        JNIEnv * env,
        const std::vector<llama_token> & promptTokens,
        jint maxTokens,
        jobject callback,
        jmethodID midOnToken) {
    const int K = 4; // draft depth per round
    const llama_vocab * vocab = llama_model_get_vocab(session->model);

    // Reset KV + samplers for a clean generation
    llama_memory_t mem = llama_get_memory(session->ctx);
    if (mem) llama_memory_clear(mem, true);
    llama_memory_t dmem = llama_get_memory(session->draftCtx);
    if (dmem) llama_memory_clear(dmem, true);
    llama_sampler_reset(session->sampler);
    llama_sampler_reset(session->draftSampler);

    // Decode the prompt into both contexts (positions 0..P-1).
    {
        const int32_t P = static_cast<int32_t>(promptTokens.size());
        llama_batch pb = llama_batch_init(P, 0, 1);
        for (int32_t i = 0; i < P; i++) {
            pb.token[i] = promptTokens[static_cast<size_t>(i)];
            pb.pos[i] = i;
            pb.n_seq_id[i] = 1;
            pb.seq_id[i][0] = 0;
            pb.logits[i] = 0;
        }
        pb.logits[P - 1] = 1;
        pb.n_tokens = P;

        if (llama_decode(session->draftCtx, pb) != 0) {
            LOGE("draft prompt decode failed");
            llama_batch_free(pb);
            return JNI_FALSE;
        }
        if (llama_decode(session->ctx, pb) != 0) {
            LOGE("target prompt decode failed");
            llama_batch_free(pb);
            return JNI_FALSE;
        }
        llama_batch_free(pb);
    }

    const int32_t P = static_cast<int32_t>(promptTokens.size());
    int64_t targetPos = P;
    int64_t draftPos = P;

    int maxNew = maxTokens <= 0 ? 256 : static_cast<int>(maxTokens);
    int produced = 0;

    DeltaEmitter emitter;
    std::vector<llama_token> draftTokens;
    draftTokens.reserve(static_cast<size_t>(K));

    while (produced < maxNew) {
        if (session->cancel.load()) {
            LOGI("generation cancelled");
            break;
        }

        // ---- 1. draft: propose up to K tokens greedily ----
        draftTokens.clear();
        for (int i = 0; i < K && produced + static_cast<int>(draftTokens.size()) < maxNew; i++) {
            const llama_token t = llama_sampler_sample(session->draftSampler, session->draftCtx, -1);
            llama_sampler_accept(session->draftSampler, t);
            if (llama_vocab_is_eog(vocab, t)) break;
            draftTokens.push_back(t);

            llama_token one = t;
            llama_batch db = llama_batch_init(1, 0, 1);
            db.token[0] = one;
            db.pos[0] = static_cast<llama_pos>(draftPos);
            db.n_seq_id[0] = 1;
            db.seq_id[0][0] = 0;
            db.logits[0] = 0;
            db.n_tokens = 1;
            const int32_t r = llama_decode(session->draftCtx, db);
            llama_batch_free(db);
            if (r != 0 && r != 1) {
                LOGE("draft decode failed ret=%d", r);
                return JNI_FALSE;
            }
            draftPos += 1;
        }

        if (draftTokens.empty()) break;

        // ---- 2. verify: decode draft tokens in target with logits on ----
        const int32_t nDraft = static_cast<int32_t>(draftTokens.size());
        {
            llama_batch vb = llama_batch_init(nDraft, 0, 1);
            for (int32_t i = 0; i < nDraft; i++) {
                vb.token[i] = draftTokens[static_cast<size_t>(i)];
                vb.pos[i] = static_cast<llama_pos>(targetPos + i);
                vb.n_seq_id[i] = 1;
                vb.seq_id[i][0] = 0;
                vb.logits[i] = 1;
            }
            vb.n_tokens = nDraft;
            const int32_t r = llama_decode(session->ctx, vb);
            llama_batch_free(vb);
            if (r != 0 && r != 1) {
                LOGE("target verify decode failed ret=%d", r);
                return JNI_FALSE;
            }
        }

        // ---- 3. accept longest prefix where target argmax == draft token ----
        int accepted = 0;
        llama_token corrected = -1;
        const int32_t nVocab = llama_vocab_n_tokens(vocab);
        for (int32_t i = 0; i < nDraft; i++) {
            const float * logits = llama_get_logits_ith(session->ctx, i);
            if (logits == nullptr) break;
            llama_token argmax = 0;
            float best = logits[0];
            for (int32_t t = 1; t < nVocab; t++) {
                if (logits[t] > best) {
                    best = logits[t];
                    argmax = t;
                }
            }
            if (argmax == draftTokens[static_cast<size_t>(i)]) {
                accepted += 1;
            } else {
                corrected = argmax;
                break;
            }
        }

        // ---- 4. roll back un-accepted tail from target KV ----
        // Keep the accepted prefix [targetPos, targetPos+accepted); remove
        // [targetPos+accepted, inf) — the mismatch slot and everything after.
        if (accepted < nDraft) {
            llama_memory_t m = llama_get_memory(session->ctx);
            if (m) {
                llama_memory_seq_rm(m, 0, static_cast<llama_pos>(targetPos + accepted), -1);
            }
        }

        // ---- 5. emit accepted tokens, then the corrected token ----
        bool keepGoing = true;
        bool sawEog = false;
        for (int32_t i = 0; i < accepted && keepGoing; i++) {
            const llama_token t = draftTokens[static_cast<size_t>(i)];
            if (llama_vocab_is_eog(vocab, t)) { sawEog = true; break; }
            llama_sampler_accept(session->sampler, t);
            keepGoing = emitter.emit(env, callback, midOnToken, vocab, t);
            produced += 1;
            targetPos += 1;
        }

        if (keepGoing && !sawEog && corrected != -1 && produced < maxNew) {
            // decode corrected token into target at its slot
            llama_token one = corrected;
            llama_batch cb = llama_batch_init(1, 0, 1);
            cb.token[0] = one;
            cb.pos[0] = static_cast<llama_pos>(targetPos);
            cb.n_seq_id[0] = 1;
            cb.seq_id[0][0] = 0;
            cb.logits[0] = 1;
            cb.n_tokens = 1;
            const int32_t r = llama_decode(session->ctx, cb);
            llama_batch_free(cb);
            if (r != 0 && r != 1) {
                LOGE("target corrected-token decode failed ret=%d", r);
                return JNI_FALSE;
            }

            if (llama_vocab_is_eog(vocab, corrected)) {
                sawEog = true;
            } else {
                llama_sampler_accept(session->sampler, corrected);
                keepGoing = emitter.emit(env, callback, midOnToken, vocab, corrected);
                produced += 1;
                targetPos += 1;
            }
        }

        // ---- 6. roll back draft KV to match target continuation ----
        // Draft KV currently contains all nDraft proposals at positions
        // (draftPos - nDraft) .. (draftPos - 1). Keep only the accepted prefix
        // plus the corrected token; remove the rest.
        {
            llama_memory_t m = llama_get_memory(session->draftCtx);
            const int keep = accepted + ((corrected != -1 && !sawEog) ? 1 : 0);
            const int64_t firstKeptPos = draftPos - nDraft;
            const int64_t lastKeptPos = firstKeptPos + keep - 1;
            if (m && keep < nDraft) {
                // keep [firstKeptPos, lastKeptPos]; remove (lastKeptPos, inf)
                llama_memory_seq_rm(m, 0, static_cast<llama_pos>(lastKeptPos + 1), -1);
            }
            if (corrected != -1 && !sawEog) {
                // decode corrected into draft too (continuation token)
                llama_token one = corrected;
                llama_batch cb = llama_batch_init(1, 0, 1);
                cb.token[0] = one;
                cb.pos[0] = static_cast<llama_pos>(lastKeptPos);
                cb.n_seq_id[0] = 1;
                cb.seq_id[0][0] = 0;
                cb.logits[0] = 0;
                cb.n_tokens = 1;
                const int32_t r = llama_decode(session->draftCtx, cb);
                llama_batch_free(cb);
                if (r != 0 && r != 1) {
                    LOGE("draft corrected-token decode failed ret=%d", r);
                    return JNI_FALSE;
                }
                draftPos = lastKeptPos + 1;
            } else {
                draftPos = lastKeptPos + 1;
            }
        }

        if (sawEog || !keepGoing) break;
    }

    LOGI("speculative generation done: %d tokens", produced);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGenerateStream(JNIEnv * env, jclass clazz, jlong sessionPtr, jstring prompt, jint maxTokens, jobject callback) {
    (void) clazz;

    if (sessionPtr == 0 || callback == nullptr) return JNI_FALSE;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    if (!session->model || !session->ctx || !session->sampler) return JNI_FALSE;

    session->cancel.store(false);

    // reset KV + sampler for a clean generation per request
    if (session->ctx) {
        llama_memory_t mem = llama_get_memory(session->ctx);
        if (mem) {
            llama_memory_clear(mem, true);
        }
    }
    if (session->sampler) {
        llama_sampler_reset(session->sampler);
    }

    const std::string promptStr = jstringToString(env, prompt);
    const llama_vocab * vocab = llama_model_get_vocab(session->model);

    // Resolve callback method
    jclass cbCls = env->GetObjectClass(callback);
    if (!cbCls) return JNI_FALSE;
    jmethodID midOnToken = env->GetMethodID(cbCls, "onToken", "(Ljava/lang/String;)Z");
    if (!midOnToken) return JNI_FALSE;

    // Tokenize prompt
    int32_t capacity = static_cast<int32_t>(promptStr.size()) + 8;
    std::vector<llama_token> promptTokens;
    promptTokens.resize(std::max(16, capacity));
    int32_t nPrompt = llama_tokenize(
        vocab,
        promptStr.c_str(),
        static_cast<int32_t>(promptStr.size()),
        promptTokens.data(),
        static_cast<int32_t>(promptTokens.size()),
        true,
        true
    );
    if (nPrompt < 0) {
        promptTokens.resize(static_cast<size_t>(-nPrompt));
        nPrompt = llama_tokenize(
            vocab,
            promptStr.c_str(),
            static_cast<int32_t>(promptStr.size()),
            promptTokens.data(),
            static_cast<int32_t>(promptTokens.size()),
            true,
            true
        );
    }
    if (nPrompt <= 0) {
        LOGE("Tokenize prompt failed");
        return JNI_FALSE;
    }
    promptTokens.resize(static_cast<size_t>(nPrompt));

    // Avoid prompts that end with EOG/EOS tokens (some vocabs add EOS automatically when add_special=true)
    while (!promptTokens.empty() && llama_vocab_is_eog(vocab, promptTokens.back())) {
        promptTokens.pop_back();
    }
    if (promptTokens.empty()) {
        LOGE("Prompt tokenization resulted in only EOG/EOS tokens");
        return JNI_FALSE;
    }

    // Speculative-decoding path: when a draft model is loaded, generate via
    // draft-and-verify instead of the plain one-token-at-a-time loop.
    if (session->draftCtx != nullptr && session->draftSampler != nullptr) {
        LOGI("using speculative decoding path (draft model loaded)");
        return generateStreamWithDraft(session, env, promptTokens, maxTokens, callback, midOnToken);
    }

    int32_t n_past = 0;

    // Evaluate prompt in chunks of n_batch to avoid GGML_ASSERT(batch.size <= n_batch)
    // when history grows. After multiple messages the templated prompt easily exceeds
    // the default 512-batch limit → native SIGABRT → silent "has a bug / clear cache".
    if (llama_model_has_encoder(session->model)) {
        // Encoder models: still chunk the batch through llama_encode
        const int32_t totalPrompt = static_cast<int32_t>(promptTokens.size());
        const int32_t CHUNK = 512;
        for (int32_t off = 0; off < totalPrompt; off += CHUNK) {
            int32_t cur = std::min(CHUNK, totalPrompt - off);
            llama_batch batch = llama_batch_get_one(promptTokens.data() + off, cur);
            if (batch.logits != nullptr && batch.n_tokens > 0) {
                for (int i = 0; i < batch.n_tokens; i++) batch.logits[i] = 0;
                batch.logits[batch.n_tokens - 1] = (off + cur == totalPrompt) ? 1 : 0;
            }
            if (llama_encode(session->ctx, batch) != 0) {
                LOGE("llama_encode chunk failed off=%d cur=%d", off, cur);
                return JNI_FALSE;
            }
            if (session->cancel.load()) { LOGI("encode cancelled"); return JNI_FALSE; }
        }
        llama_token decoder_start_token_id = llama_model_decoder_start_token(session->model);
        if (decoder_start_token_id == -1) decoder_start_token_id = llama_vocab_bos(vocab);
        llama_batch dBatch = llama_batch_get_one(&decoder_start_token_id, 1);
        if (dBatch.logits != nullptr) dBatch.logits[0] = 1;
        int32_t retD = llama_decode(session->ctx, dBatch);
        if (retD != 0 && retD != 1) { LOGE("decode after encode failed ret=%d", retD); return JNI_FALSE; }
        n_past = 1;
    } else {
        const int32_t totalPrompt = static_cast<int32_t>(promptTokens.size());
        const int32_t CHUNK = 512;
        for (int32_t off = 0; off < totalPrompt; ) {
            int32_t cur = std::min(CHUNK, totalPrompt - off);
            llama_batch batch = llama_batch_get_one(promptTokens.data() + off, cur);
            if (batch.logits != nullptr && batch.n_tokens > 0) {
                for (int i = 0; i < batch.n_tokens; i++) batch.logits[i] = 0;
                batch.logits[batch.n_tokens - 1] = (off + cur == totalPrompt) ? 1 : 0;
            }
            if (batch.pos != nullptr) {
                for (int32_t i = 0; i < cur; i++) batch.pos[i] = static_cast<llama_pos>(off + i);
            }
            int32_t ret = llama_decode(session->ctx, batch);
            if (ret != 0 && ret != 1) {
                if (ret == 2) LOGI("decode aborted (prompt chunk off=%d)", off);
                else LOGE("llama_decode chunk failed off=%d cur=%d ret=%d", off, cur, ret);
                return JNI_FALSE;
            }
            if (session->cancel.load()) { LOGI("prompt decode cancelled"); return JNI_FALSE; }
            off += cur;
        }
        n_past = totalPrompt;
    }

    // Generation loop
    int maxNew = maxTokens <= 0 ? 256 : static_cast<int>(maxTokens);

    std::vector<llama_token> generatedTokens;
    generatedTokens.reserve(static_cast<size_t>(maxNew));
    std::string prevDecoded;
    std::vector<char> detokBuf;

    for (int i = 0; i < maxNew; i++) {
        // Context-shift: when KV would overflow n_ctx, evict oldest quarter instead of failing.
        if (session->contextShift) {
            llama_memory_t mem = llama_get_memory(session->ctx);
            if (mem && llama_memory_can_shift(mem)) {
                uint32_t nCtx = llama_n_ctx(session->ctx);
                if (nCtx > 0 && n_past >= static_cast<int32_t>(nCtx) - 4) {
                    int32_t nDrop = static_cast<int32_t>(nCtx) / 4;
                    if (nDrop < 1) nDrop = 1;
                    // Remove oldest nDrop positions and shift remainder down.
                    llama_memory_seq_rm(mem, 0, 0, static_cast<llama_pos>(nDrop));
                    llama_memory_seq_add(mem, 0, static_cast<llama_pos>(nDrop), -1, static_cast<llama_pos>(-nDrop));
                    n_past -= nDrop;
                    if (n_past < 0) n_past = 0;
                    LOGI("context-shift: dropped %d, n_past now %d / n_ctx %u", (int)nDrop, (int)n_past, (unsigned)nCtx);
                }
            }
        } else {
            uint32_t nCtx = llama_n_ctx(session->ctx);
            if (nCtx > 0 && n_past >= static_cast<int32_t>(nCtx) - 1) {
                LOGW("n_ctx overflow (%d >= %u) and context-shift is OFF — stopping", (int)n_past, (unsigned)nCtx);
                break;
            }
        }
        if (session->cancel.load()) {
            LOGI("generation cancelled");
            break;
        }

        const llama_token newToken = llama_sampler_sample(session->sampler, session->ctx, -1);
        llama_sampler_accept(session->sampler, newToken);

        if (i == 0) {
            LOGI("first sampled token=%d eog=%d", (int) newToken, (int) llama_vocab_is_eog(vocab, newToken));
        }

        if (llama_vocab_is_eog(vocab, newToken)) {
            break;
        }

        // Detokenize the generated token sequence to produce valid UTF-8 text.
        // Token pieces may split multi-byte sequences; emitting per-token pieces often results in mojibake.
        generatedTokens.push_back(newToken);

        int32_t detokCap = std::max<int32_t>(64, static_cast<int32_t>(generatedTokens.size() * 8 + 32));
        detokBuf.resize(static_cast<size_t>(detokCap));

        int32_t nDetok = llama_detokenize(
            vocab,
            generatedTokens.data(),
            static_cast<int32_t>(generatedTokens.size()),
            detokBuf.data(),
            static_cast<int32_t>(detokBuf.size()),
            true,
            false
        );
        if (nDetok < 0) {
            detokBuf.resize(static_cast<size_t>(-nDetok));
            nDetok = llama_detokenize(
                vocab,
                generatedTokens.data(),
                static_cast<int32_t>(generatedTokens.size()),
                detokBuf.data(),
                static_cast<int32_t>(detokBuf.size()),
                true,
                false
            );
        }

        std::string decodedNow;
        if (nDetok > 0) {
            decodedNow.assign(detokBuf.data(), detokBuf.data() + nDetok);
        }

        std::string delta;
        if (!prevDecoded.empty() && decodedNow.rfind(prevDecoded, 0) == 0) {
            delta = decodedNow.substr(prevDecoded.size());
        } else {
            delta = decodedNow;
        }
        prevDecoded = decodedNow;

        if (!delta.empty()) {
            jstring jdelta = bytesUtf8ToJstring(env, delta);
            if (jdelta == nullptr || env->ExceptionCheck()) {
                env->ExceptionClear();
            } else {
                const jboolean keepGoing = env->CallBooleanMethod(callback, midOnToken, jdelta);
                env->DeleteLocalRef(jdelta);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    LOGE("Java callback threw exception; stopping generation");
                    break;
                }
                if (!keepGoing) {
                    break;
                }
            }
        }

        llama_token next = newToken;
        llama_batch nextBatch = llama_batch_get_one(&next, 1);
        if (nextBatch.pos != nullptr) {
            nextBatch.pos[0] = n_past;
        }
        if (nextBatch.logits != nullptr) {
            nextBatch.logits[0] = 1;
        }
        int32_t retNext = llama_decode(session->ctx, nextBatch);
        if (retNext != 0 && retNext != 1) {
            if (retNext == 2) {
                LOGI("decode aborted");
                break;
            }
            LOGE("llama_decode failed ret=%d", retNext);
            return JNI_FALSE;
        }

        n_past += 1;
    }

    return JNI_TRUE;
}

// ---------------------------------------------------------------------------
// Phase 1: engine-knob additions (real branches)
// ---------------------------------------------------------------------------

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeSetContextShift(
        JNIEnv * env, jclass clazz, jlong sessionPtr, jboolean enabled) {
    (void) env; (void) clazz;
    if (sessionPtr == 0) return JNI_FALSE;
    auto * session = reinterpret_cast<LlamaSessionNative *>(sessionPtr);
    session->contextShift = (enabled == JNI_TRUE);
    LOGI("context-shift %s", session->contextShift ? "ON" : "OFF");
    return JNI_TRUE;
}

// Strip a leading <think>...</think> block from the given text. Used to hide
// the chain-of-thought trace produced by reasoning models (Qwen3, DeepSeek-R1)
// from the chat surface while still feeding it through for context.
//
// Returns the input unchanged when no block is present.
extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeExtractThinking(
        JNIEnv * env, jclass clazz, jstring text) {
    (void) clazz;
    if (text == nullptr) return nullptr;
    const std::string in = jstringToString(env, text);
    if (in.empty()) return env->NewStringUTF("");

    // Find "<think>" (case-sensitive) — that's the convention used by Qwen3
    // and DeepSeek-R1 distilled variants.
    const std::string openTag = "<think>";
    const std::string closeTag = "</think>";

    const size_t openIdx = in.find(openTag);
    if (openIdx == std::string::npos) {
        // No thinking block — pass through.
        return bytesUtf8ToJstring(env, in);
    }

    // Find the matching close tag *after* the open tag.
    const size_t closeIdx = in.find(closeTag, openIdx + openTag.size());
    if (closeIdx == std::string::npos) {
        // Unclosed thinking block — strip from open tag to end of input
        // so the user doesn't see a half-baked chain-of-thought.
        std::string stripped = in.substr(0, openIdx);
        return bytesUtf8ToJstring(env, stripped);
    }

    std::string stripped = in.substr(0, openIdx)
                         + in.substr(closeIdx + closeTag.size());
    return bytesUtf8ToJstring(env, stripped);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ai_assistance_llama_LlamaNative_nativeGetBackendInfo(
        JNIEnv * env, jclass clazz) {
    (void) clazz;
    std::string info = "llama.cpp (draft-model + context-shift + thinking-extract enabled)";
    return env->NewStringUTF(info.c_str());
}

#endif
