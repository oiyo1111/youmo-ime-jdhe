#define _GNU_SOURCE
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <sched.h>
#include "tinyasr.h"

static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (!f) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    }
    if (big > 0) sched_setaffinity(0, sizeof(set), &set);
    return big;
}

JNIEXPORT jlong JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeLoad(
    JNIEnv *env, jclass clazz, jstring asrPath, jstring vadPath, jobjectArray errOut) {
    (void)clazz;
    const char *asr = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    if (!m) {
        if (errOut && (*env)->GetArrayLength(env, errOut) > 0)
            (*env)->SetObjectArrayElement(env, errOut, 0, (*env)->NewStringUTF(env, err));
        return 0;
    }
    int big = pin_to_big_cores();
    tinyasr_set_threads(m, big > 0 ? (uint32_t)big : 2);
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeFree(JNIEnv *env, jclass clazz, jlong ptr) {
    (void)env; (void)clazz;
    if (ptr) tinyasr_free((tinyasr_models *)(intptr_t)ptr);
}

JNIEXPORT jlong JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeSessionNew(
    JNIEnv *env, jclass clazz, jlong modelPtr, jstring langStr, jobjectArray errOut) {
    (void)clazz;
    tinyasr_models *m = (tinyasr_models *)(intptr_t)modelPtr;
    if (!m) return 0;
    const char *lang = (*env)->GetStringUTFChars(env, langStr, NULL);
    char err[512] = {0};
    tinyasr_session *s = tinyasr_session_new(m, lang, NULL, 0, 0, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, langStr, lang);
    if (!s) {
        if (errOut && (*env)->GetArrayLength(env, errOut) > 0)
            (*env)->SetObjectArrayElement(env, errOut, 0, (*env)->NewStringUTF(env, err));
        return 0;
    }
    return (jlong)(intptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeSessionPush(
    JNIEnv *env, jclass clazz, jlong sessionPtr, jfloatArray pcmArr) {
    (void)clazz;
    tinyasr_session *s = (tinyasr_session *)(intptr_t)sessionPtr;
    if (!s || !pcmArr) return (*env)->NewStringUTF(env, "[]");
    jsize n = (*env)->GetArrayLength(env, pcmArr);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, pcmArr, NULL);
    const char *json = tinyasr_session_push(s, pcm, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcmArr, pcm, JNI_ABORT);
    return (*env)->NewStringUTF(env, json ? json : "[]");
}

JNIEXPORT jstring JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeSessionFinish(
    JNIEnv *env, jclass clazz, jlong sessionPtr) {
    (void)clazz;
    tinyasr_session *s = (tinyasr_session *)(intptr_t)sessionPtr;
    if (!s) return (*env)->NewStringUTF(env, "[]");
    const char *json = tinyasr_session_finish(s);
    return (*env)->NewStringUTF(env, json ? json : "[]");
}

JNIEXPORT void JNICALL
Java_org_fcitx_fcitx5_android_input_voice_TinyAsrNative_nativeSessionFree(JNIEnv *env, jclass clazz, jlong sessionPtr) {
    (void)env; (void)clazz;
    if (sessionPtr) tinyasr_session_free((tinyasr_session *)(intptr_t)sessionPtr);
}
