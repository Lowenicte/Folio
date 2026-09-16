// SPDX-License-Identifier: Apache-2.0
// Small executable host for OpenJDK's public launcher ABI. No ART/JVM signal sharing.
#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <limits.h>
#include <unistd.h>
#include <android/api-level.h>
#include <malloc.h>
#include <stdint.h>

// The bundled desktop-derived JVM uses native pointers in ways incompatible with
// Android's tagged heap. Apply the NDK allocator compatibility option only inside
// this exec'ed OMR host, before loading any JRE libraries or creating VM threads.
// Do not strip pointers ourselves: bionic must update its allocator/check state.
static int configure_heap(void) {
#if defined(__aarch64__)
    int api = android_get_device_api_level();
    if (api >= 31) {
        int applied = mallopt(M_BIONIC_SET_HEAP_TAGGING_LEVEL, M_HEAP_TAGGING_LEVEL_NONE);
        if (applied != 1) {
            fputs("Folio OMR: allocator rejected heap-tag compatibility mode\n", stderr);
            return 78;
        }
        void *probe = malloc(16);
        if (!probe) {
            fputs("Folio OMR: cannot allocate heap compatibility probe\n", stderr);
            return 71;
        }
        int tagged = ((uintptr_t)probe >> 56) != 0;
        free(probe);
        fprintf(stderr, "FOLIO_BOOT stage=heap_compat api=%d applied=1 tagged=%d\n", api, tagged);
        if (tagged) {
            fputs("Folio OMR: allocator still returns tagged pointers\n", stderr);
            return 78;
        }
    } else {
        fprintf(stderr, "FOLIO_BOOT stage=heap_compat api=%d applied=0 reason=legacy_api\n", api);
    }
#else
    fputs("FOLIO_BOOT stage=heap_compat applied=0 reason=non_arm64\n", stderr);
#endif
    fflush(stderr);
    return 0;
}

typedef int (*launch_fn)(int, char **, int, const char **, int, const char **,
                         const char *, const char *, const char *, const char *,
                         jboolean, jboolean, jboolean, jint);

int main(int argc, char **argv) {
    fprintf(stderr, "FOLIO_BOOT pid=%ld page_size=%ld stage=launcher\n", (long)getpid(), sysconf(_SC_PAGESIZE));
    fflush(stderr);
    int heap_status = configure_heap();
    if (heap_status != 0) return heap_status;
    const char *home = getenv("JAVA_HOME");
    if (home == NULL || home[0] != '/') {
        fputs("Folio OMR: missing absolute JAVA_HOME\n", stderr);
        return 64;
    }
    char library[PATH_MAX];
    int n = snprintf(library, sizeof(library), "%s/lib/libjli.so", home);
    if (n < 0 || n >= (int)sizeof(library)) return 64;
    void *handle = dlopen(library, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) { fprintf(stderr, "Folio OMR: %s\n", dlerror()); return 69; }
    fputs("FOLIO_BOOT stage=jli_loaded\n", stderr);
    fflush(stderr);
    launch_fn launch = (launch_fn)dlsym(handle, "JLI_Launch");
    if (!launch) { fprintf(stderr, "Folio OMR: %s\n", dlerror()); return 69; }
    fputs("FOLIO_BOOT stage=jvm_start\n", stderr);
    fflush(stderr);
    return launch(argc, argv, 0, NULL, 0, NULL, "21.0.1", "21", argv[0],
                  "openjdk", JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);
}
