#include "planner.cpp"
#include <jni.h>
#include <sys/auxv.h>
#include <asm/hwcap.h>
#include <mutex>

// Called off the main thread. Serialize all operations on the cached context.
static mutex guard;
static unique_ptr<Planner> active;
static once_flag init;
using Clock = chrono::steady_clock;
static Clock::time_point deadline;
static bool timedOut(void *) { return Clock::now() > deadline; }
static string bytes(JNIEnv *env, jbyteArray data) {
    string s(env->GetArrayLength(data), 0);
    env->GetByteArrayRegion(data,0,s.size(),reinterpret_cast<jbyte *>(s.data()));
    return s;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_quicknotes_pocket_NativePlanner_supported(JNIEnv *, jobject) {
    return (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_quicknotes_pocket_NativePlanner_infer(JNIEnv *env, jobject, jbyteArray file,
                                              jbyteArray text, jint threads) {
    lock_guard<mutex> lock(guard);
    try {
        call_once(init, [] { llama_backend_init(); });
        deadline = Clock::now() + chrono::seconds(25);
        if (!active) {
            active = make_unique<Planner>(bytes(env,file).c_str(),threads);
            llama_set_abort_callback(active->ctx.get(),timedOut,nullptr);
        }
        if (env->GetArrayLength(text)==0) return env->NewByteArray(0); // prepare fixed prompt only
        auto result = active->plan(bytes(env,text));
        auto out = env->NewByteArray(result.size());
        if(out) env->SetByteArrayRegion(out,0,result.size(),reinterpret_cast<const jbyte *>(result.data()));
        return out;
    } catch (...) {
        active.reset();
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_org_quicknotes_pocket_NativePlanner_release(JNIEnv *, jobject) {
    lock_guard<mutex> lock(guard);
    active.reset();
}
