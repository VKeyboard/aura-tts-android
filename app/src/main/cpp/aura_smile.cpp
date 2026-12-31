#include <jni.h>
#include <cstdlib>
#include <cstring>
#include "smileapi/SMILEapi.h"

static char *asChars(JNIEnv *env, jstring value) {
    if (value == nullptr) {
        return nullptr;
    }
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return nullptr;
    }
    char *copy = strdup(chars);
    env->ReleaseStringUTFChars(value, chars);
    return copy;
}

extern "C" {

/** Runs one openSMILE configuration on one wav file, writing the result to a csv file. 0 on success. */
JNIEXPORT jint JNICALL
Java_org_pbt_fasih_AuraSmile_run(JNIEnv *env, jclass clazz, jstring configPath, jstring wavPath, jstring csvPath) {
    char *config = asChars(env, configPath);
    char *wav = asChars(env, wavPath);
    char *csv = asChars(env, csvPath);
    if (config == nullptr || wav == nullptr || csv == nullptr) {
        free(config);
        free(wav);
        free(csv);
        return -1;
    }
    smileobj_t *smile = smile_new();
    if (smile == nullptr) {
        free(config);
        free(wav);
        free(csv);
        return -2;
    }
    smileopt_t options[3];
    options[0].name = "-I";
    options[0].value = wav;
    options[1].name = "-O";
    options[1].value = csv;
    options[2].name = "-l";
    options[2].value = "0";
    smileres_t result = smile_initialize(smile, config, 3, options, 1, 0, 0, nullptr);
    if (result == SMILE_SUCCESS) {
        result = smile_run(smile);
    }
    smile_free(smile);
    free(config);
    free(wav);
    free(csv);
    return (jint) result;
}

}
