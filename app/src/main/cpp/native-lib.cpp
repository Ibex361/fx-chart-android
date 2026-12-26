// Starts the embedded Node runtime. Based on nodejs-mobile's own Android test harness.
// One Node per process: node::Start can run only once, so the engine lives in its own process (:engine) and a
// restart means killing that process (see EngineService).
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <string>
#include <vector>

namespace node {
extern int Start(int argc, char *argv[]);
}

static const char *TAG = "FxNode";

static int pipe_out[2], pipe_err[2];

static void *pump(void *arg) {
    int fd = *static_cast<int *>(arg);
    int prio = (fd == pipe_out[0]) ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR;
    std::string line;
    char buf[4096];
    ssize_t n;
    while ((n = read(fd, buf, sizeof buf)) > 0) {
        for (ssize_t i = 0; i < n; i++) {
            if (buf[i] == '\n') {
                __android_log_write(prio, TAG, line.c_str());
                line.clear();
            } else {
                line += buf[i];
            }
        }
        if (line.size() > 8192) {  // a very long line without a break: flush it
            __android_log_write(prio, TAG, line.c_str());
            line.clear();
        }
    }
    return nullptr;
}

static bool redirect_output() {
    setvbuf(stdout, nullptr, _IONBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    if (pipe(pipe_out) != 0 || pipe(pipe_err) != 0) return false;
    dup2(pipe_out[1], STDOUT_FILENO);
    dup2(pipe_err[1], STDERR_FILENO);
    pthread_t t1, t2;
    if (pthread_create(&t1, nullptr, pump, &pipe_out[0]) != 0) return false;
    pthread_detach(t1);
    if (pthread_create(&t2, nullptr, pump, &pipe_err[0]) != 0) return false;
    pthread_detach(t2);
    return true;
}

static std::string to_std(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

// Kotlin: class NodeBridge { external fun start(args: Array<String>, envPairs: Array<String>, workDir: String): Int }
extern "C" JNIEXPORT jint JNICALL
Java_io_github_ibex361_zigzag_NodeBridge_start(JNIEnv *env, jobject /*this*/, jobjectArray jargs,
                                        jobjectArray jenv, jstring jdir) {
    // Environment first: NODE_OPTIONS, TMPDIR and the like are read while Node boots.
    jsize nenv = env->GetArrayLength(jenv);
    for (jsize i = 0; i < nenv; i++) {
        std::string kv = to_std(env, (jstring) env->GetObjectArrayElement(jenv, i));
        size_t eq = kv.find('=');
        if (eq == std::string::npos || eq == 0) continue;
        setenv(kv.substr(0, eq).c_str(), kv.substr(eq + 1).c_str(), 1);
    }

    // The runtime inherits the app's cwd, which is "/" on Android.
    std::string dir = to_std(env, jdir);
    if (chdir(dir.c_str()) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "chdir(%s) failed", dir.c_str());
    }

    if (!redirect_output()) {
        __android_log_write(ANDROID_LOG_ERROR, TAG, "could not route stdout/stderr to logcat");
    }

    // libuv wants argv in one contiguous block. It is never freed: Node keeps pointing into it.
    jsize argc = env->GetArrayLength(jargs);
    std::vector<std::string> args;
    size_t total = 0;
    for (jsize i = 0; i < argc; i++) {
        args.push_back(to_std(env, (jstring) env->GetObjectArrayElement(jargs, i)));
        total += args.back().size() + 1;
    }
    char *block = static_cast<char *>(calloc(total + 1, 1));
    char **argv = static_cast<char **>(calloc(argc + 1, sizeof(char *)));
    char *p = block;
    for (jsize i = 0; i < argc; i++) {
        memcpy(p, args[i].c_str(), args[i].size() + 1);
        argv[i] = p;
        p += args[i].size() + 1;
    }
    return node::Start(argc, argv);
}
