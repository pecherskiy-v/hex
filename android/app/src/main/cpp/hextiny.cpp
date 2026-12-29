#include <jni.h>
#include <android/log.h>

#include <pthread.h>
#include <sched.h>
#include <sys/prctl.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdarg>
#include <cstdio>
#include <string>
#include <vector>

#include "tinyasr.h"

// TinyASR (Settings › Dictation › Model on the phone): Telegram's streaming recognizer through the tinyasr crate's
// C API (crates/tinyasr/include/tinyasr.h, kept as upstream publishes it). app/build.gradle.kts builds the crate with
// cargo as a static library for this target before CMake configures, and links it here, into a library of its own,
// loaded only when that model is chosen. One model serves a live session (the words while the person speaks) and a
// whole recording (the file API) at once: tinyasr.h lets several threads use the same models, so Kotlin keeps the
// model under a count of its users and frees it when the last lets go, never under a session.

// The dictation the person discarded (✕, or Home's Cancel), by MicCapture's job number, as in hexspeech.cpp: the
// transcription looks after each piece tinyasr_file_next decoded, so a discarded dictation ends there.
static std::atomic<jlong> abandoned{0};

// prctl, for the Rust standard library the crate is built on and nothing else. std names the threads it starts through
// prctl(PR_SET_NAME) (std::thread::Builder::name, which tinyasr gives its helper threads), and check-imports.cmake refuses
// a prctl import: a keyboard's process carries no call that could set a ptracer on itself or turn itself dumpable. The
// linker redirects every reference to this function instead (CMakeLists.txt links hextiny with -Wl,--wrap=prctl), so no
// reference to the real one remains in libhextiny.so. A thread name goes through Bionic's pthread_setname_np for the
// calling thread — the same system call by the public way, cut to the 15 bytes Android allows a name, as the kernel
// would cut it — and anything else is refused as the kernel would refuse it to this process: EPERM. std asks for nothing
// else, and only a debug build of it looks at the answer.
extern "C" __attribute__((visibility("hidden"))) int __wrap_prctl(int option, ...) {
    if (option == PR_SET_NAME) {
        va_list args;
        va_start(args, option);
        const char *name = va_arg(args, const char *);
        va_end(args);
        char shortName[16];
        std::snprintf(shortName, sizeof shortName, "%s", name ? name : "");
        pthread_setname_np(pthread_self(), shortName);
        return 0;
    }
    errno = EPERM;
    return -1;
}

// JNI's modified UTF-8 differs from UTF-8 only in a NUL and in supplementary characters; paths, language codes and the
// person's terms are none of those, and tinyasr reads the result as UTF-8 either way.
static std::string utf8(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

static jbyteArray bytes(JNIEnv *env, const std::string &text) {
    auto result = env->NewByteArray(static_cast<jsize>(text.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_ly_anoma_hex_speech_TinyAsr_version(JNIEnv *, jobject) { return static_cast<jint>(tinyasr_version()); }

extern "C" JNIEXPORT jlong JNICALL
Java_ly_anoma_hex_speech_TinyAsr_load(JNIEnv *env, jobject, jstring asr, jstring vad, jint threads) {
    try {
        const std::string asrPath = utf8(env, asr), vadPath = utf8(env, vad);
        if (asrPath.empty() || vadPath.empty()) return 0;
        char err[256] = {0};
        const auto started = std::chrono::steady_clock::now();
        // Both files read straight from disk (the .tzf one tensor at a time), so no raw copy of the archive sits in
        // memory beside the packed model.
        tinyasr_models *models = tinyasr_load_file(asrPath.c_str(), vadPath.c_str(), err, sizeof err);
        if (!models) {
            // tinyasr's own sentence about a file (a bad magic, another version): never a word it heard.
            __android_log_print(ANDROID_LOG_WARN, "HexSpeech", "TinyASR didn't load: %s", err);
            return 0;
        }
        // Right after the load, while no session or file of the models runs (tinyasr.h). The extra threads start on
        // the first parallel step, from the thread that makes it, and inherit its affinity: Kotlin pins its own worker
        // threads to the big cores first ([TinyAsrModel.pinned]).
        const int n = std::clamp<int>(threads, 1, 4);
        tinyasr_set_threads(models, static_cast<uint32_t>(n));
        const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - started).count();
        __android_log_print(ANDROID_LOG_INFO, "HexSpeech", "TinyASR loaded in %lld ms, %d threads, %u languages, chunk %u ms",
                            static_cast<long long>(ms), n, tinyasr_lang_count(models), tinyasr_chunk_ms(models));
        return reinterpret_cast<jlong>(models);
    } catch (...) {
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_free(JNIEnv *, jobject, jlong handle) {
    try { tinyasr_free(reinterpret_cast<tinyasr_models *>(handle)); } catch (...) {}
}

// Context biasing: the person's terms as the title source (the highest priority), a line per term, so the engine
// keeps the rare ones and drops what it already knows (tinyasr_session_set_context, tinyasr_file_set_context).
static const char *contextText(const std::string &context) { return context.empty() ? nullptr : context.c_str(); }

extern "C" JNIEXPORT jlong JNICALL
Java_ly_anoma_hex_speech_TinyAsr_sessionNew(JNIEnv *env, jobject, jlong handle, jstring lang, jstring context) {
    try {
        auto models = reinterpret_cast<tinyasr_models *>(handle);
        if (!models) return 0;
        const std::string language = utf8(env, lang), terms = utf8(env, context);
        char err[256] = {0};
        // The library's own clock (the std build measures), the default beam, no low-CPU saving.
        tinyasr_session *session = tinyasr_session_new(models, language.c_str(), nullptr, 0, 0, err, sizeof err);
        if (!session) {
            __android_log_print(ANDROID_LOG_WARN, "HexSpeech", "TinyASR session in %s refused: %s", language.c_str(), err);
            return 0;
        }
        if (const char *vocabulary = contextText(terms))
            tinyasr_session_set_context(session, vocabulary, nullptr, nullptr, 0.f);
        return reinterpret_cast<jlong>(session);
    } catch (...) {
        return 0;
    }
}

// [count] samples as floats in [-1, 1], read a page at a time so no sample array is pinned whole.
static bool floats(JNIEnv *env, jshortArray samples, jint at, jint count, std::vector<float> &out) {
    jshort page[2048];
    for (int i = 0; i < count; i += 2048) {
        const int n = std::min(2048, count - i);
        env->GetShortArrayRegion(samples, at + i, n, page);
        if (env->ExceptionCheck()) return false;
        for (int j = 0; j < n; ++j) out[i + j] = page[j] / 32768.0f;
    }
    return true;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ly_anoma_hex_speech_TinyAsr_sessionPush(JNIEnv *env, jobject, jlong session, jshortArray samples, jint count) {
    try {
        auto s = reinterpret_cast<tinyasr_session *>(session);
        if (!s || !samples || count < 1 || count > env->GetArrayLength(samples)) return nullptr;
        std::vector<float> pcm(count);
        if (!floats(env, samples, 0, count, pcm)) return nullptr;
        // The events (tinyasr.h's JSON array) are the session's own buffer until its next call: copied here.
        const char *events = tinyasr_session_push(s, pcm.data(), static_cast<size_t>(count));
        return events ? bytes(env, events) : nullptr;
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ly_anoma_hex_speech_TinyAsr_sessionFinish(JNIEnv *env, jobject, jlong session) {
    try {
        auto s = reinterpret_cast<tinyasr_session *>(session);
        if (!s) return nullptr;
        const char *events = tinyasr_session_finish(s);
        return events ? bytes(env, events) : nullptr;
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_sessionFree(JNIEnv *, jobject, jlong session) {
    try { tinyasr_session_free(reinterpret_cast<tinyasr_session *>(session)); } catch (...) {}
}

// A decoded piece's words (a JSON array) on a line of their own, in order; Kotlin joins them.
static void append(std::string &out, const char *piece) {
    if (!out.empty()) out += '\n';
    out += piece;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ly_anoma_hex_speech_TinyAsr_transcribe(JNIEnv *env, jobject, jlong handle, jstring lang, jshortArray samples, jint count,
                                             jstring context, jlong job) {
    try {
        auto models = reinterpret_cast<tinyasr_models *>(handle);
        if (!models || !samples || count < 1 || count > env->GetArrayLength(samples)) return nullptr;
        const std::string language = utf8(env, lang), terms = utf8(env, context);
        char err[256] = {0};
        tinyasr_file *file = tinyasr_file_new(models, language.c_str(), 0, err, sizeof err);
        if (!file) {
            __android_log_print(ANDROID_LOG_WARN, "HexSpeech", "TinyASR file in %s refused: %s", language.c_str(), err);
            return nullptr;
        }
        if (const char *vocabulary = contextText(terms))
            tinyasr_file_set_context(file, vocabulary, nullptr, nullptr, 0.f);
        const auto started = std::chrono::steady_clock::now();
        // Five seconds at a time: the engine's sliding window stays small, and what is decoded goes out between
        // pushes, where a discard (✕) is heard before the next piece.
        constexpr int CHUNK = 16000 * 5;
        std::vector<jshort> page(std::min<int>(CHUNK, count));
        std::vector<float> pcm(std::min<int>(CHUNK, count));
        std::string text;
        bool stopped = false;
        for (int at = 0; at < count && !stopped; at += CHUNK) {
            const int n = std::min<int>(CHUNK, count - at);
            env->GetShortArrayRegion(samples, at, n, page.data());
            if (env->ExceptionCheck()) { tinyasr_file_free(file); return nullptr; }
            for (int i = 0; i < n; ++i) pcm[i] = page[i] / 32768.0f;
            tinyasr_file_push(file, pcm.data(), static_cast<size_t>(n));
            while (const char *piece = tinyasr_file_next(file)) {
                append(text, piece);
                if (abandoned.load() == job) { stopped = true; break; }
            }
        }
        if (!stopped) {
            tinyasr_file_finish(file);
            while (const char *piece = tinyasr_file_next(file)) {
                append(text, piece);
                if (abandoned.load() == job) { stopped = true; break; }
            }
        }
        tinyasr_file_free(file);
        const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - started).count();
        // The outcome and the numbers, never the words.
        __android_log_print(ANDROID_LOG_INFO, "HexSpeech", "TinyASR %s %d samples in %lld ms",
                            stopped ? "abandoned after" : "transcribed", count, static_cast<long long>(ms));
        return stopped ? nullptr : bytes(env, text);
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_abort(JNIEnv *, jobject, jlong job) { abandoned.store(job); }

// A bit per core in [set].
static jlong core_bits(const cpu_set_t &set) {
    jlong bits = 0;
    for (int core = 0; core < 64 && core < CPU_SETSIZE; ++core) if (CPU_ISSET(core, &set)) bits |= static_cast<jlong>(1) << core;
    return bits;
}

// Keeps the calling thread to the cores [mask] names (tinyasr.h's Android recipe: the extra threads it starts inherit
// them): the mask the thread had before, to put back with unpin, or -1 when nothing was pinned — the main thread,
// which is never touched, a mask with no usable core, or a kernel that refused. As hexspeech.cpp does, the cores asked
// for are whichever of them this thread may run on now.
extern "C" JNIEXPORT jlong JNICALL
Java_ly_anoma_hex_speech_TinyAsr_pin(JNIEnv *, jobject, jlong mask) {
    try {
        if (mask <= 0 || gettid() == getpid()) return -1;
        cpu_set_t allowed;
        if (sched_getaffinity(0, sizeof(allowed), &allowed) != 0) return -1;
        const jlong wanted = mask & core_bits(allowed);
        if (wanted == 0) return -1;
        cpu_set_t set;
        CPU_ZERO(&set);
        for (int core = 0; core < 64 && core < CPU_SETSIZE; ++core) if (wanted & (static_cast<jlong>(1) << core)) CPU_SET(core, &set);
        if (sched_setaffinity(0, sizeof(set), &set) != 0) return -1;
        return core_bits(allowed);
    } catch (...) {
        return -1;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_ly_anoma_hex_speech_TinyAsr_unpin(JNIEnv *, jobject, jlong previous) {
    try {
        if (previous <= 0) return;
        cpu_set_t set;
        CPU_ZERO(&set);
        for (int core = 0; core < 64 && core < CPU_SETSIZE; ++core) if (previous & (static_cast<jlong>(1) << core)) CPU_SET(core, &set);
        sched_setaffinity(0, sizeof(set), &set);
    } catch (...) {}
}
