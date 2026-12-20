#include <jni.h>
#include "zstd.h"

JNIEXPORT jbyteArray JNICALL Java_org_megamix_launcher_ShaderCache_decode(
        JNIEnv *env, jclass type, jbyteArray input, jint size) {
    (void)type;
    jbyteArray output = (*env)->NewByteArray(env, size);
    if (!output) return NULL;
    jbyte *src = (*env)->GetByteArrayElements(env, input, NULL);
    if (!src) return NULL;
    jbyte *dst = (*env)->GetByteArrayElements(env, output, NULL);
    if (!dst) {
        (*env)->ReleaseByteArrayElements(env, input, src, JNI_ABORT);
        return NULL;
    }
    size_t written = ZSTD_decompress(dst, size, src, (*env)->GetArrayLength(env, input));
    (*env)->ReleaseByteArrayElements(env, input, src, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, output, dst, written == (size_t)size ? 0 : JNI_ABORT);
    if (written != (size_t)size) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/io/IOException"), "Damaged compressed shader.");
        return NULL;
    }
    return output;
}
