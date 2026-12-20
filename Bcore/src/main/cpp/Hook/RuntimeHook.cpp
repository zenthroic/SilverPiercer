



#include "RuntimeHook.h"
#import "JniHook/JniHook.h"
#include "BoxCore.h"

HOOK_JNI(jstring, nativeLoad, JNIEnv *env, jobject obj, jstring name, jobject class_loader) {
    if (name == nullptr) {
        ALOGE("nativeLoad: null library name, passing through");
        return orig_nativeLoad(env, obj, name, class_loader);
    }
    const char *nameC = env->GetStringUTFChars(name, JNI_FALSE);
    if (nameC == nullptr) {
        ALOGE("nativeLoad: GetStringUTFChars failed (OOM?)");
        return orig_nativeLoad(env, obj, name, class_loader);
    }
    ALOGD("nativeLoad: %s", nameC);
    jstring result = orig_nativeLoad(env, obj, name, class_loader);
    env->ReleaseStringUTFChars(name, nameC);
    return result;
}

HOOK_JNI(jstring, nativeLoad2, JNIEnv *env, jobject obj, jstring name, jobject class_loader,
         jobject caller) {
    if (name == nullptr) {
        ALOGE("nativeLoad2: null library name, passing through");
        return orig_nativeLoad2(env, obj, name, class_loader, caller);
    }
    const char *nameC = env->GetStringUTFChars(name, JNI_FALSE);
    if (nameC == nullptr) {
        ALOGE("nativeLoad2: GetStringUTFChars failed (OOM?)");
        return orig_nativeLoad2(env, obj, name, class_loader, caller);
    }
    ALOGD("nativeLoad: %s", nameC);
    jstring result = orig_nativeLoad2(env, obj, name, class_loader, caller);
    env->ReleaseStringUTFChars(name, nameC);
    return result;
}

void RuntimeHook::init(JNIEnv *env) {
    const char *className = "java/lang/Runtime";
    if (BoxCore::getApiLevel() >= __ANDROID_API_Q__) {
        JniHook::HookJniFun(env, className, "nativeLoad",
                            "(Ljava/lang/String;Ljava/lang/ClassLoader;Ljava/lang/Class;)Ljava/lang/String;",
                            (void *) new_nativeLoad2,
                            (void **) (&orig_nativeLoad2), true);
    } else {
        JniHook::HookJniFun(env, className, "nativeLoad",
                            "(Ljava/lang/String;Ljava/lang/ClassLoader;)Ljava/lang/String;",
                            (void *) new_nativeLoad,
                            (void **) (&orig_nativeLoad), true);
    }
}
