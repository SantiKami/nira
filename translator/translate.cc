// The English to Thai translator, inside the phone. The engine is slimt (GPL-2.0-or-later), the model is Mozilla's (MPL-2.0).
#include <algorithm>
#include <memory>
#include <string>
#include <thread>
#include <vector>

#include "slimt/Frontend.hh"
#include "slimt/Model.hh"
#include "slimt/Response.hh"

namespace {
struct Translator {
  std::shared_ptr<slimt::Model> model;
  slimt::Async service;

  explicit Translator(const std::string &dir)
      : model(std::make_shared<slimt::Model>(
            // The numbers are in the model's own description, which the engine doesn't read.
            slimt::Model::Config{.encoder_layers = 6, .decoder_layers = 4, .feed_forward_depth = 2, .num_heads = 8},
            slimt::Package<std::string>{.model = dir + "/model", .vocabulary = dir + "/vocab", .shortlist = dir + "/lex"})),
        // Thai needs more pieces than English: with the usual 1.5 long sentences could be cut off.
        service(slimt::Config{.cache_size = 0, .workers = std::clamp(std::thread::hardware_concurrency() / 2, 1U, 4U), .tgt_length_limit_factor = 3.0F}) {}

  std::vector<std::string> run(std::vector<std::string> lines) {
    std::vector<std::string> out;
    std::vector<slimt::Handle> waiting;
    for (auto &l : lines) waiting.push_back(service.translate(model, std::move(l), slimt::Options{}));
    for (auto &h : waiting) out.push_back(h.future().get().target.text);
    return out;
  }
};
}  // namespace

#ifdef TRY_IT
#include <chrono>
#include <iostream>
int main(int, char **argv) {
  auto t = std::chrono::steady_clock::now();
  auto ms = [&] { return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t).count(); };
  Translator tr(argv[1]);
  std::cerr << "ready " << ms() << " ms\n";
  std::vector<std::string> lines;
  for (std::string l; std::getline(std::cin, l);) lines.push_back(l);
  for (auto &l : tr.run(lines)) std::cout << l << "\n";
  std::cerr << lines.size() << " lines, " << ms() << " ms\n";
}
#else
#include <jni.h>

extern "C" JNIEXPORT jlong JNICALL Java_app_nira_browser_download_Translator_open(JNIEnv *env, jobject, jstring dir) {
  const char *d = env->GetStringUTFChars(dir, nullptr);
  std::string path(d);
  env->ReleaseStringUTFChars(dir, d);
  return reinterpret_cast<jlong>(new Translator(path));
}

extern "C" JNIEXPORT void JNICALL Java_app_nira_browser_download_Translator_close(JNIEnv *, jobject, jlong handle) {
  delete reinterpret_cast<Translator *>(handle);
}

// Bytes rather than Java strings: JNI's own UTF-8 isn't the real one.
extern "C" JNIEXPORT jobjectArray JNICALL Java_app_nira_browser_download_Translator_run(JNIEnv *env, jobject, jlong handle, jobjectArray lines) {
  std::vector<std::string> in;
  const jsize n = env->GetArrayLength(lines);
  for (jsize i = 0; i < n; i++) {
    auto line = static_cast<jbyteArray>(env->GetObjectArrayElement(lines, i));
    std::string s(env->GetArrayLength(line), '\0');
    env->GetByteArrayRegion(line, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte *>(s.data()));
    env->DeleteLocalRef(line);
    in.push_back(std::move(s));
  }
  auto out = reinterpret_cast<Translator *>(handle)->run(std::move(in));
  jobjectArray result = env->NewObjectArray(static_cast<jsize>(out.size()), env->FindClass("[B"), nullptr);
  for (size_t i = 0; i < out.size(); i++) {
    jbyteArray line = env->NewByteArray(static_cast<jsize>(out[i].size()));
    env->SetByteArrayRegion(line, 0, static_cast<jsize>(out[i].size()), reinterpret_cast<const jbyte *>(out[i].data()));
    env->SetObjectArrayElement(result, static_cast<jsize>(i), line);
    env->DeleteLocalRef(line);
  }
  return result;
}
#endif
