#include <jni.h>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>
#include <android/log.h>
#include <cstdint>
#include <cstring>
#include <limits>
#include <memory>
#include <sstream>
#include <string>
#include <vector>

#define LOG_TAG "WaraqaMnn"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
struct MnnHandle {
    std::unique_ptr<MNN::Interpreter> net;
    MNN::Session* session = nullptr;
    int actualBackend = MNN_FORWARD_CPU;
};

MNN::ScheduleConfig buildConfig(int forwardType, int numThreads, bool lowPrecision) {
    MNN::ScheduleConfig cfg;
    cfg.type = static_cast<MNNForwardType>(forwardType);
    cfg.backupType = MNN_FORWARD_CPU;
    if (forwardType == MNN_FORWARD_CPU) {
        cfg.numThread = numThreads > 0 ? numThreads : 4;
    } else {
        cfg.mode = MNN_GPU_TUNING_FAST | MNN_GPU_MEMORY_BUFFER;
    }
    auto* backend = new MNN::BackendConfig();
    backend->power = MNN::BackendConfig::Power_Normal;
    backend->memory = MNN::BackendConfig::Memory_Normal;
    backend->precision = lowPrecision ? MNN::BackendConfig::Precision_Low : MNN::BackendConfig::Precision_Normal;
    cfg.backendConfig = backend;
    return cfg;
}

MNN::Session* openWithFallback(MNN::Interpreter* net, int reqType, int threads, bool lowPrec, int& actualOut) {
    MNN::ScheduleConfig cfg = buildConfig(reqType, threads, lowPrec);
    MNN::Session* sess = net->createSession(cfg);
    delete cfg.backendConfig;
    if (sess != nullptr) {
        actualOut = reqType;
        return sess;
    }
    if (reqType == MNN_FORWARD_CPU) return nullptr;
    MNN::ScheduleConfig cpuCfg = buildConfig(MNN_FORWARD_CPU, threads, lowPrec);
    sess = net->createSession(cpuCfg);
    delete cpuCfg.backendConfig;
    actualOut = MNN_FORWARD_CPU;
    return sess;
}

halide_type_t mapTypeCode(int code) {
    if (code == 1) return halide_type_of<int32_t>();
    if (code == 2) return halide_type_of<uint8_t>();
    return halide_type_of<float>();
}

int toDtypeCode(halide_type_t type) {
    if (type.code == halide_type_int) return 1;
    if (type.code == halide_type_uint) return 2;
    return 0;
}

size_t dtypeByteSize(int dtypeCode) {
    return dtypeCode == 2 ? 1u : 4u;
}

bool checkedTensorBytes(const std::vector<int>& dims, int dtypeCode, size_t& outBytes) {
    size_t count = 1;
    for (int d : dims) {
        if (d < 0) return false;
        size_t ud = static_cast<size_t>(d);
        if (ud != 0 && count > (std::numeric_limits<size_t>::max() / ud)) return false;
        count *= ud;
    }
    size_t elemSize = dtypeByteSize(dtypeCode);
    if (count > (std::numeric_limits<size_t>::max() / elemSize)) return false;
    outBytes = count * elemSize;
    return true;
}

std::string toStdString(JNIEnv* env, jstring value) {
    if (!value) return "";
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return out;
}

std::vector<int> toIntVec(JNIEnv* env, jintArray arr) {
    if (!arr) return {};
    jsize len = env->GetArrayLength(arr);
    if (len <= 0) return {};
    std::vector<int> out(static_cast<size_t>(len));
    env->GetIntArrayRegion(arr, 0, len, reinterpret_cast<jint*>(out.data()));
    return out;
}

MnnHandle* asHandle(jlong ptr) {
    return reinterpret_cast<MnnHandle*>(ptr);
}

bool hasActiveSession(MnnHandle* h) {
    return h != nullptr && h->net != nullptr && h->session != nullptr;
}

void* resolveDirectBuffer(JNIEnv* env, jobject buf, jint byteLen, const std::vector<int>& dims, int dtypeCode) {
    void* raw = env->GetDirectBufferAddress(buf);
    jlong cap = env->GetDirectBufferCapacity(buf);
    size_t requiredBytes = 0;
    if (!raw || byteLen < 0 || cap < static_cast<jlong>(byteLen)) return nullptr;
    if (!checkedTensorBytes(dims, dtypeCode, requiredBytes) || static_cast<size_t>(byteLen) < requiredBytes) {
        return nullptr;
    }
    return raw;
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeOpen(
    JNIEnv* env, jclass, jstring modelPath, jint forwardType, jint numThreads, jboolean lowPrec) {
    if (!modelPath) return 0L;
    std::string path = toStdString(env, modelPath);
    if (path.empty()) return 0L;
    std::unique_ptr<MNN::Interpreter> net(MNN::Interpreter::createFromFile(path.c_str()));
    if (!net) return 0L;
    int actualBackend = MNN_FORWARD_CPU;
    MNN::Session* sess = openWithFallback(net.get(), forwardType, numThreads, lowPrec == JNI_TRUE, actualBackend);
    if (!sess) return 0L;
    auto* handle = new MnnHandle{std::move(net), sess, actualBackend};
    return reinterpret_cast<jlong>(handle);
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeActualBackend(JNIEnv*, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    return h ? h->actualBackend : -1;
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeGetInputsJson(JNIEnv* env, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    if (!h || !h->net || !h->session) return env->NewStringUTF("[]");
    std::ostringstream os;
    os << "[";
    bool first = true;
    for (const auto& entry : h->net->getSessionInputAll(h->session)) {
        if (!first) os << ",";
        first = false;
        const auto* t = entry.second;
        int code = toDtypeCode(t->getType());
        const char* typeName = code == 1 ? "tensor(int32)" : (code == 2 ? "tensor(uint8)" : "tensor(float)");
        os << "{\"name\":\"" << entry.first << "\",\"shape\":[";
        auto dims = t->shape();
        for (size_t i = 0; i < dims.size(); ++i) os << (i ? "," : "") << dims[i];
        os << "],\"type\":\"" << typeName << "\"}";
    }
    os << "]";
    return env->NewStringUTF(os.str().c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativePrepareInput(
    JNIEnv* env, jclass, jlong ptr, jstring name, jintArray shapeArr) {
    auto* h = asHandle(ptr);
    if (!h || !h->net || !h->session || !name || !shapeArr) return;
    std::string key = toStdString(env, name);
    MNN::Tensor* inp = h->net->getSessionInput(h->session, key.c_str());
    if (inp) h->net->resizeTensor(inp, toIntVec(env, shapeArr));
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeResizeSession(JNIEnv*, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    if (h && h->net && h->session) h->net->resizeSession(h->session);
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeCopyInput(
    JNIEnv* env, jclass, jlong ptr, jstring name, jintArray shapeArr, jint dtypeCode, jobject buf, jint byteLen) {
    auto* h = asHandle(ptr);
    if (!hasActiveSession(h) || !name || !shapeArr || !buf) return -1;
    std::string key = toStdString(env, name);
    MNN::Tensor* inp = h->net->getSessionInput(h->session, key.c_str());
    auto dims = toIntVec(env, shapeArr);
    void* raw = resolveDirectBuffer(env, buf, byteLen, dims, dtypeCode);
    if (!inp || !raw) return -2;
    std::unique_ptr<MNN::Tensor> host(MNN::Tensor::create(dims, mapTypeCode(dtypeCode), raw, MNN::Tensor::CAFFE));
    if (!host) return -3;
    return inp->copyFromHostTensor(host.get()) ? 0 : -4;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeRun(JNIEnv*, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    if (!h || !h->net || !h->session) return -1;
    return static_cast<jint>(h->net->runSession(h->session));
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeGetOutputNames(JNIEnv* env, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    jclass strCls = env->FindClass("java/lang/String");
    if (!h || !h->net || !h->session) return env->NewObjectArray(0, strCls, nullptr);
    const auto& outputs = h->net->getSessionOutputAll(h->session);
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(outputs.size()), strCls, nullptr);
    jsize idx = 0;
    for (const auto& entry : outputs) {
        env->SetObjectArrayElement(arr, idx++, env->NewStringUTF(entry.first.c_str()));
    }
    return arr;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeGetOutputMeta(JNIEnv* env, jclass, jlong ptr, jstring name) {
    auto* h = asHandle(ptr);
    if (!h || !h->net || !h->session || !name) return nullptr;
    MNN::Tensor* out = h->net->getSessionOutput(h->session, toStdString(env, name).c_str());
    if (!out) return nullptr;
    auto dims = out->shape();
    std::vector<jint> meta(dims.size() + 2);
    meta[0] = toDtypeCode(out->getType());
    meta[1] = static_cast<jint>(dims.size());
    for (size_t i = 0; i < dims.size(); ++i) meta[i + 2] = dims[i];
    jintArray res = env->NewIntArray(static_cast<jsize>(meta.size()));
    env->SetIntArrayRegion(res, 0, static_cast<jsize>(meta.size()), meta.data());
    return res;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeCopyOutput(
    JNIEnv* env, jclass, jlong ptr, jstring name, jobject buf, jint byteLen) {
    auto* h = asHandle(ptr);
    if (!hasActiveSession(h) || !name || !buf) return -1;
    MNN::Tensor* out = h->net->getSessionOutput(h->session, toStdString(env, name).c_str());
    if (!out) return -2;
    auto dims = out->shape();
    void* raw = resolveDirectBuffer(env, buf, byteLen, dims, toDtypeCode(out->getType()));
    if (!raw) return -2;
    std::unique_ptr<MNN::Tensor> host(MNN::Tensor::create(dims, out->getType(), raw, MNN::Tensor::CAFFE));
    if (!host) return -3;
    return out->copyToHostTensor(host.get()) ? 0 : -4;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_ahanafy41_waraqa_bridge_MnnNativeLib_nativeClose(JNIEnv*, jclass, jlong ptr) {
    auto* h = asHandle(ptr);
    if (!h) return;
    if (h->session && h->net) h->net->releaseSession(h->session);
    delete h;
}
