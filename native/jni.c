#include <jni.h>
#include "quickjs_kt.h"

#define API(method) Java_it_skrape_quickjs_Jni_##method

JNIEXPORT jstring JNICALL API(version)(JNIEnv *env, jobject self) {
    return (*env)->NewStringUTF(env, qkt_version());
}

JNIEXPORT jlong JNICALL API(open)(JNIEnv *env, jobject self) {
    return (jlong)(intptr_t)qkt_open();
}

JNIEXPORT void JNICALL API(close)(JNIEnv *env, jobject self, jlong address) {
    qkt_close((QktRealm *)(intptr_t)address);
}

// Standard UTF-8 bytes preserve supplementary characters and embedded NULs.
JNIEXPORT jint JNICALL API(eval)(JNIEnv *env, jobject self, jlong address, jbyteArray source) {
    jsize size = (*env)->GetArrayLength(env, source);
    if (!size) return -1;
    jbyte *bytes = (*env)->GetByteArrayElements(env, source, NULL);
    if (!bytes) return -1;
    int status = bytes[size - 1] ? -1 : qkt_eval((QktRealm *)(intptr_t)address, bytes, size - 1);
    (*env)->ReleaseByteArrayElements(env, source, bytes, JNI_ABORT);
    return status;
}

JNIEXPORT jbyteArray JNICALL API(result)(JNIEnv *env, jobject self, jlong address) {
    QktRealm *realm = (QktRealm *)(intptr_t)address;
    int size = qkt_size(realm);
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result && size) (*env)->SetByteArrayRegion(env, result, 0, size, qkt_result(realm));
    return result;
}
