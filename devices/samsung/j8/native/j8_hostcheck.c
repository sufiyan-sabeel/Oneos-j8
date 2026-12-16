/*
 * j8_hostcheck: report whether this Android userspace can host a OneOS guest.
 *
 * The upstream helpers (zygote_exec, socket_exec, ...) are all built for
 * aarch64 only. This one is deliberately built for BOTH armv7 and arm64 so the
 * same source can answer the question on the J8 and on a supported phone.
 *
 * It prints:
 *   wordsize    4 on a 32-bit userspace, 8 on a 64-bit one
 *   abi         the userspace ABI this binary was compiled for
 *   /system/lib64 present or absent
 *   app_process64 present or absent
 *   verdict     HOSTABLE or BLOCKED, against the two gates that matter
 *
 * Read-only: it opens directories and prints. Nothing is written.
 *
 * Build (see build.sh):
 *   armv7a-linux-androideabi29-clang -static -O2 -o j8_hostcheck-arm j8_hostcheck.c
 *   aarch64-linux-android29-clang   -static -O2 -o j8_hostcheck-arm64 j8_hostcheck.c
 *
 * On a normal Linux host the same file compiles and runs, which is how it is
 * tested in CI without a phone.
 */

#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <sys/stat.h>

static int exists(const char *path) {
    struct stat st;
    return stat(path, &st) == 0;
}

static const char *abi_name(void) {
#if defined(__aarch64__)
    return "arm64-v8a";
#elif defined(__arm__)
    return "armeabi-v7a";
#elif defined(__x86_64__)
    return "x86_64 (host build)";
#elif defined(__i386__)
    return "x86 (host build)";
#else
    return "unknown";
#endif
}

int main(void) {
    int blocked = 0;

    printf("j8_hostcheck\n");
    printf("  wordsize              %zu\n", sizeof(void *));
    printf("  abi                   %s\n", abi_name());

    int lib64 = exists("/system/lib64");
    int ap64 = exists("/system/bin/app_process64");
    printf("  /system/lib64         %s\n", lib64 ? "present" : "ABSENT");
    printf("  app_process64         %s\n", ap64 ? "present" : "ABSENT");

    /* A 32-bit userspace cannot exec the guest's 64-bit zygote, and OneOS
     * never starts a 32-bit guest zygote (guest_props.sh:2327). */
    if (sizeof(void *) < 8) {
        printf("  gate: 64-bit userspace   BLOCKED (this process is 32-bit)\n");
        blocked++;
    } else {
        printf("  gate: 64-bit userspace   ok\n");
    }
    if (!lib64) {
        printf("  gate: /system/lib64      BLOCKED (guest staging binds host lib64)\n");
        blocked++;
    } else {
        printf("  gate: /system/lib64      ok\n");
    }
    if (!ap64) {
        printf("  gate: app_process64      BLOCKED (zygote_exec has nothing to exec)\n");
        blocked++;
    } else {
        printf("  gate: app_process64      ok\n");
    }

    printf("  verdict               %s\n", blocked ? "BLOCKED" : "HOSTABLE");
    printf("  note                  HOSTABLE means the bitness gates pass; the guest image,\n");
    printf("                        root manager and SDK equality are checked elsewhere.\n");
    return blocked ? 2 : 0;
}
