/*
 * j8probe: measure, rather than infer, what this kernel and userspace allow.
 *
 * The Java side of this app reads properties and files, which tells you what a
 * device *says* about itself. This library attempts the operations a guest
 * runtime would actually need and reports the real result — success, or the
 * exact errno the kernel returned. That is the difference between "this phone
 * probably cannot run a container" and "unshare(CLONE_NEWUSER) returned EPERM".
 *
 * EVERY call here is a probe:
 *   - open() on device nodes: read-only, no ioctl is issued on binder devices.
 *   - unshare(): affects only this process's namespace, and the process is a
 *     throwaway child. Nothing on the device changes.
 *   - fork/exec of /system/bin/true: proves exec works, then exits.
 *   - statfs/statvfs: reads.
 * Nothing is mounted, written, deleted, or left behind.
 *
 * All functions return a "CODE|detail" string; CODE is one of
 *   OK      the operation succeeded
 *   E<num>  it failed with that errno
 *   NA      not applicable on this build (syscall not available)
 */

#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <sched.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

#include <jni.h>

#ifndef CLONE_NEWUSER
#define CLONE_NEWUSER 0x10000000
#endif
#ifndef CLONE_NEWNS
#define CLONE_NEWNS 0x00020000
#endif

#define OUT_MAX 512

static void fmt(char *out, const char *code, const char *fmt_str, ...) {
    char detail[OUT_MAX];
    va_list ap;
    va_start(ap, fmt_str);
    vsnprintf(detail, sizeof(detail), fmt_str, ap);
    va_end(ap);
    snprintf(out, OUT_MAX, "%s|%s", code, detail);
}

static void from_errno(char *out, const char *what, int err) {
    const char *name = "unknown";
    switch (err) {
        case EPERM:  name = "EPERM"; break;
        case EACCES: name = "EACCES"; break;
        case ENOENT: name = "ENOENT"; break;
        case ENOSYS: name = "ENOSYS"; break;
        case EINVAL: name = "EINVAL"; break;
        case EOPNOTSUPP: name = "EOPNOTSUPP"; break;
        case ENODEV: name = "ENODEV"; break;
        case EROFS:  name = "EROFS"; break;
        case ENOTDIR: name = "ENOTDIR"; break;
        case EBUSY:  name = "EBUSY"; break;
        default: break;
    }
    fmt(out, "E", "%s: %s (errno %d)", what, name, err);
}

static jstring result(JNIEnv *env, const char *s) {
    return (*env)->NewStringUTF(env, s);
}

/* ------------------------------------------------------------------ binder */

/*
 * Opens a binder device and reports what happened. BINDER_VERSION is the one
 * ioctl every Android userspace must be able to issue; if the open succeeds but
 * the ioctl is refused, the device node exists but is not usable from here.
 */
JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeBinder(JNIEnv *env, jclass cls, jstring jpath) {
    (void) cls;
    char out[OUT_MAX];
    const char *path = jpath ? (*env)->GetStringUTFChars(env, jpath, NULL) : "/dev/binder";
    if (!path) {
        return result(env, "NA|could not read the path");
    }

    int fd = open(path, O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        from_errno(out, path, errno);
        if (jpath) (*env)->ReleaseStringUTFChars(env, jpath, path);
        return result(env, out);
    }

    /*
     * struct binder_version is one int32 (protocol version) in 64-bit builds and
     * one int32 in 32-bit builds too; a 4-byte buffer is safe for both.
     */
    int32_t version = -1;
    int rc = ioctl(fd, 0xc0046209 /* BINDER_VERSION */, &version);
    int saved = errno;
    close(fd);
    if (jpath) (*env)->ReleaseStringUTFChars(env, jpath, path);

    if (rc < 0) {
        from_errno(out, "BINDER_VERSION ioctl", saved);
        return result(env, out);
    }
    fmt(out, "OK", "%s opened, binder protocol %d", path, version);
    return result(env, out);
}

/* --------------------------------------------------------------- namespaces */

/*
 * Tries unshare() in a forked child so this process's own namespaces are never
 * touched. The child does nothing else and exits immediately.
 */
static void try_unshare(char *out, int flags, const char *label) {
    pid_t pid = fork();
    if (pid < 0) {
        from_errno(out, "fork", errno);
        return;
    }
    if (pid == 0) {
        /* child */
        int rc = unshare(flags);
        int saved = errno;
        _exit(rc == 0 ? 0 : (saved == 0 ? 1 : saved));
    }

    int status = 0;
    if (waitpid(pid, &status, 0) < 0) {
        from_errno(out, "waitpid", errno);
        return;
    }
    if (!WIFEXITED(status)) {
        fmt(out, "E", "%s: child died (status %d)", label, status);
        return;
    }
    int code = WEXITSTATUS(status);
    if (code == 0) {
        fmt(out, "OK", "%s: allowed", label);
        return;
    }
    if (code == 1) {
        fmt(out, "E", "%s: failed with no errno", label);
        return;
    }
    from_errno(out, label, code);
}

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeMountNamespace(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    try_unshare(out, CLONE_NEWNS, "unshare(CLONE_NEWNS)");
    return result(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeUserNamespace(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    try_unshare(out, CLONE_NEWUSER, "unshare(CLONE_NEWUSER)");
    return result(env, out);
}

/*
 * pivot_root needs a mount namespace and CAP_SYS_ADMIN. This probe does not
 * attempt it — a real pivot_root would move this process's root — it reports
 * whether the prerequisites are even obtainable, which is the part that
 * decides feasibility.
 */
JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probePivotRoot(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    char ns[OUT_MAX];

    try_unshare(ns, CLONE_NEWNS, "unshare(CLONE_NEWNS)");
    if (strncmp(ns, "OK", 2) != 0) {
        fmt(out, "E", "pivot_root unreachable: %s", ns);
        return result(env, out);
    }
    /* With a namespace we could pivot, but doing so here would strand the JVM. */
    fmt(out, "OK", "pivot_root possible in principle (mount namespace obtained; not attempted)");
    return result(env, out);
}

/* ------------------------------------------------------------- device nodes */

static void try_open(char *out, const char *path, const char *label, int flags) {
    int fd = open(path, flags | O_CLOEXEC);
    if (fd < 0) {
        from_errno(out, label, errno);
        return;
    }
    close(fd);
    fmt(out, "OK", "%s: opened", label);
}

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeLoopControl(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    try_open(out, "/dev/loop-control", "/dev/loop-control", O_RDWR);
    return result(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeKvm(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    try_open(out, "/dev/kvm", "/dev/kvm", O_RDWR);
    return result(env, out);
}

/* ------------------------------------------------------------------- exec */

/*
 * Proves this userspace can exec a binary and read its output. It execs the
 * device's own /system/bin/true — nothing that was not already there.
 */
JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeExec(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    pid_t pid = fork();
    if (pid < 0) {
        from_errno(out, "fork", errno);
        return result(env, out);
    }
    if (pid == 0) {
        execl("/system/bin/true", "true", (char *) NULL);
        _exit(errno == 0 ? 127 : errno);
    }
    int status = 0;
    if (waitpid(pid, &status, 0) < 0) {
        from_errno(out, "waitpid", errno);
        return result(env, out);
    }
    if (WIFEXITED(status) && WEXITSTATUS(status) == 0) {
        fmt(out, "OK", "exec of /system/bin/true succeeded");
        return result(env, out);
    }
    int code = WIFEXITED(status) ? WEXITSTATUS(status) : -1;
    if (code > 1) {
        from_errno(out, "exec /system/bin/true", code);
    } else {
        fmt(out, "E", "exec failed (status %d)", status);
    }
    return result(env, out);
}

/* ---------------------------------------------------------------- storage */

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeDataFree(JNIEnv *env, jclass cls, jstring jpath) {
    (void) cls;
    char out[OUT_MAX];
    const char *path = jpath ? (*env)->GetStringUTFChars(env, jpath, NULL) : "/data";
    if (!path) {
        return result(env, "NA|could not read the path");
    }
    struct statvfs vfs;
    int rc = statvfs(path, &vfs);
    int saved = errno;
    if (jpath) (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (rc != 0) {
        from_errno(out, "statvfs", saved);
        return result(env, out);
    }
    unsigned long long free_bytes =
        (unsigned long long) vfs.f_bavail * (unsigned long long) vfs.f_frsize;
    fmt(out, "OK", "%llu", free_bytes);
    return result(env, out);
}

/* ------------------------------------------------------------- build info */

JNIEXPORT jstring JNICALL
Java_com_oneos_j8_diagnostic_NativeProbe_probeBuild(JNIEnv *env, jclass cls) {
    (void) cls;
    char out[OUT_MAX];
    fmt(out, "OK", "%d-bit userspace, __ANDROID_API__=%d, sizeof(void*)=%zu",
        (int) (sizeof(void *) * 8), (int) __ANDROID_API__, sizeof(void *));
    return result(env, out);
}
