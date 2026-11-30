#include <jni.h>
#include <algorithm>
#include <memory>
#include <string>
#include <vector>
#include "whisper.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_emergencysafety_VoiceRecognitionComparison_transcribe(
        JNIEnv *env, jobject, jstring model_path, jshortArray audio, jint threads) {
    const char *path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) return nullptr;

    auto settings = whisper_context_default_params();
    settings.use_gpu = false;
    auto *raw = whisper_init_from_file_with_params(path, settings);
    env->ReleaseStringUTFChars(model_path, path);
    std::unique_ptr<whisper_context, decltype(&whisper_free)> context(raw, whisper_free);
    if (!context) return nullptr;

    const auto length = env->GetArrayLength(audio);
    std::vector<jshort> pcm(length);
    env->GetShortArrayRegion(audio, 0, length, pcm.data());
    if (env->ExceptionCheck()) return nullptr;
    std::vector<float> samples(length);
    std::transform(pcm.begin(), pcm.end(), samples.begin(), [](jshort sample) { return sample / 32768.0f; });

    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "tr";
    params.n_threads = threads;
    params.no_context = true;
    params.no_timestamps = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    if (whisper_full(context.get(), params, samples.data(), length) != 0) return nullptr;

    std::string text;
    for (int i = 0; i < whisper_full_n_segments(context.get()); ++i) {
        text += whisper_full_get_segment_text(context.get(), i);
    }
    auto result = env->NewByteArray(static_cast<jsize>(text.size()));
    if (result && !text.empty()) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()),
                                reinterpret_cast<const jbyte *>(text.data()));
    }
    return result;
}
