#include <jni.h>

extern "C" jint JNI_CreateJavaVM(JavaVM**, void**, void*) {
    return JNI_ERR;
}
