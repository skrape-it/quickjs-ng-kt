#include "quickjs_kt.h"
#include <quickjs.h>
#include <stdlib.h>
#ifdef _WIN32
#include <windows.h>
uintptr_t qkt_thread(void) { return GetCurrentThreadId(); }
#else
#include <pthread.h>
#include <time.h>
uintptr_t qkt_thread(void) { return (uintptr_t)pthread_self(); }
#endif

struct QktRealm {
    JSRuntime *runtime;
    JSContext *context;
    const char *result;
    int length;
    uint64_t deadline;
};

static uint64_t now(void) {
#ifdef _WIN32
    return GetTickCount64() * 1000000;
#else
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000 + ts.tv_nsec;
#endif
}

static int interrupted(JSContext *ctx, void *owner) {
    return now() >= ((QktRealm *)owner)->deadline;
}

const char *qkt_version(void) { return JS_GetVersion(); }

void qkt_close(QktRealm *realm) {
    if (realm->result) JS_FreeCString(realm->context, realm->result);
    if (realm->context) JS_FreeContext(realm->context);
    if (realm->runtime) JS_FreeRuntime(realm->runtime);
    free(realm);
}

QktRealm *qkt_open(void) {
    QktRealm *realm = calloc(1, sizeof(*realm));
    if (!realm) return NULL;
    realm->runtime = JS_NewRuntime();
    if (!realm->runtime) goto fail;
    JS_SetMemoryLimit(realm->runtime, 64ul << 20);
    JS_SetMaxStackSize(realm->runtime, 512 << 10);
    realm->context = JS_NewContext(realm->runtime);
    if (!realm->context) goto fail;
    JS_SetInterruptHandler(realm->runtime, interrupted, realm);
    return realm;
fail:
    qkt_close(realm);
    return NULL;
}

const int8_t *qkt_result(QktRealm *realm) { return (const int8_t *)realm->result; }
int qkt_size(QktRealm *realm) { return realm->length; }

// The caller supplies a trailing zero outside length. Never accept bytecode as input.
int qkt_eval(QktRealm *realm, const int8_t *script, int length) {
    // A JVM virtual thread may resume on a different carrier between calls.
    JS_UpdateStackTop(realm->runtime);
    JSContext *ctx = realm->context;
    if (realm->result) JS_FreeCString(ctx, realm->result);
    realm->result = NULL;
    realm->length = 0;
    realm->deadline = now() + 500000000;
    JSValue value = JS_Eval(ctx, (const char *)script, length, "eval.js", JS_EVAL_TYPE_GLOBAL);
    int failed = JS_IsException(value);
    if (failed) value = JS_GetException(ctx);
    size_t size = 0;
    realm->result = JS_ToCStringLen(ctx, &size, value);
    JS_FreeValue(ctx, value);
    if (!realm->result) {
        JS_FreeValue(ctx, JS_GetException(ctx));
        return -1;
    }
    if (size > (4u << 20)) return -1;
    realm->length = (int)size;
    return failed ? -1 : 0;
}
