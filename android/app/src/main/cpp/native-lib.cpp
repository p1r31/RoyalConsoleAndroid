/*
 * JNI bridge between the Android app and nodejs-mobile's libnode.so.
 *
 * Adapted from nodejs-mobile's Android test application (BSD-style license,
 * see docs/THIRD_PARTY_NOTICES.md). It builds the contiguous argv block Node
 * requires, exports the runtime environment and calls node::Start() on the
 * thread that invoked it (the thread blocks for the lifetime of the app).
 */
#include <jni.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <android/log.h>

namespace node {
extern int Start(int argc, char *argv[]);
}

static int pipe_stdout[2];
static int pipe_stderr[2];
static pthread_t thread_stdout;
static pthread_t thread_stderr;

static void *redirect_thread(void *arg) {
    int pipe = ((int *) arg)[0];
    int level = ((int *) arg)[1];
    char buf[10240];
    ssize_t n;
    while ((n = read(pipe, buf, sizeof(buf) - 1)) > 0) {
        if (n > 0 && buf[n - 1] == '\n') --n;
        buf[n] = 0;
        __android_log_write(level, "RoyalConsole/Node", buf);
    }
    return 0;
}

static int start_redirecting_stdout_stderr() {
    setvbuf(stdout, 0, _IOLBF, 0);
    pipe(pipe_stdout);
    dup2(pipe_stdout[1], STDOUT_FILENO);

    setvbuf(stderr, 0, _IOLBF, 0);
    pipe(pipe_stderr);
    dup2(pipe_stderr[1], STDERR_FILENO);

    static int a[2] = {0, ANDROID_LOG_INFO};
    a[0] = pipe_stdout[0];
    pthread_create(&thread_stdout, 0, redirect_thread, a);
    pthread_detach(thread_stdout);

    static int b[2] = {0, ANDROID_LOG_ERROR};
    b[0] = pipe_stderr[0];
    pthread_create(&thread_stderr, 0, redirect_thread, b);
    pthread_detach(thread_stderr);
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_ir_royalland_console_NodeRuntime_startNodeWithArguments(
        JNIEnv *env,
        jobject /* this */,
        jobjectArray arguments,
        jstring nodePath,
        jboolean redirectOutputToLogcat,
        jint bridgePort,
        jstring bridgeToken,
        jstring userDataDir,
        jstring cacheDir,
        jstring homeDir) {

    const char *node_path = env->GetStringUTFChars(nodePath, 0);
    setenv("NODE_PATH", node_path, 1);
    env->ReleaseStringUTFChars(nodePath, node_path);

    const char *user_data = env->GetStringUTFChars(userDataDir, 0);
    setenv("RC_USER_DATA", user_data, 1);
    env->ReleaseStringUTFChars(userDataDir, user_data);

    const char *cache_dir = env->GetStringUTFChars(cacheDir, 0);
    setenv("RC_CACHE_DIR", cache_dir, 1);
    setenv("TMPDIR", cache_dir, 1);
    env->ReleaseStringUTFChars(cacheDir, cache_dir);

    const char *home_dir = env->GetStringUTFChars(homeDir, 0);
    setenv("HOME", home_dir, 1);
    env->ReleaseStringUTFChars(homeDir, home_dir);

    char port_str[16];
    snprintf(port_str, sizeof(port_str), "%d", (int) bridgePort);
    setenv("RC_BRIDGE_PORT", port_str, 1);

    const char *bridge_token = env->GetStringUTFChars(bridgeToken, 0);
    setenv("RC_BRIDGE_TOKEN", bridge_token, 1);
    env->ReleaseStringUTFChars(bridgeToken, bridge_token);

    setenv("NODE_ENV", "production", 1);
    setenv("UV_THREADPOOL_SIZE", "4", 1);

    jsize argc = env->GetArrayLength(arguments);

    size_t total = 0;
    for (int i = 0; i < argc; i++) {
        auto js = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *s = env->GetStringUTFChars(js, 0);
        total += strlen(s) + 1;
        env->ReleaseStringUTFChars(js, s);
    }

    char *buffer = (char *) calloc(total, sizeof(char));
    char **argv = (char **) calloc((size_t) argc, sizeof(char *));
    char *cursor = buffer;

    for (int i = 0; i < argc; i++) {
        auto js = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *s = env->GetStringUTFChars(js, 0);
        size_t len = strlen(s);
        memcpy(cursor, s, len);
        cursor[len] = 0;
        argv[i] = cursor;
        cursor += len + 1;
        env->ReleaseStringUTFChars(js, s);
    }

    if (redirectOutputToLogcat == JNI_TRUE) {
        if (start_redirecting_stdout_stderr() != 0) {
            __android_log_write(ANDROID_LOG_ERROR, "RoyalConsole/Node",
                                "could not redirect stdout/stderr to logcat");
        }
    }

    int result = node::Start((int) argc, argv);
    free(argv);
    free(buffer);
    return (jint) result;
}
