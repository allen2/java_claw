#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <unistd.h>
#include <sys/wait.h>
#include <sys/types.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <signal.h>

/* JNI 包名路径（对应 com.claw.sandbox.NativeSandbox） */
#define JNI_FUNC Java_com_claw_sandbox_NativeSandbox_execute

/* 读取管道内容到动态分配的字符串，调用方负责 free() */
static char* read_pipe(int fd) {
    size_t capacity = 4096;
    size_t len = 0;
    char* buf = (char*)malloc(capacity);
    if (!buf) return strdup("");

    ssize_t n;
    char tmp[1024];
    while ((n = read(fd, tmp, sizeof(tmp))) > 0) {
        if (len + (size_t)n >= capacity) {
            capacity = capacity * 2 + (size_t)n;
            char* newbuf = (char*)realloc(buf, capacity);
            if (!newbuf) { free(buf); return strdup(""); }
            buf = newbuf;
        }
        memcpy(buf + len, tmp, (size_t)n);
        len += (size_t)n;
    }
    buf[len] = '\0';
    return buf;
}

/*
 * JNI 入口：在隔离 namespace 中执行 shell 命令
 * 参数：
 *   command   - shell 命令字符串（/bin/bash -c <command>）
 *   mode      - 0=NONE, 1=NETWORK_ONLY, 2=FULL
 *   timeoutMs - 超时毫秒
 * 返回：SandboxResult 对象（exitCode, stdout, stderr）
 */
JNIEXPORT jobject JNICALL JNI_FUNC(
        JNIEnv* env, jclass cls,
        jstring jCommand, jint mode, jlong timeoutMs) {

    /* 获取工具类和构造器 */
    jclass resultClass = (*env)->FindClass(env, "com/claw/sandbox/SandboxResult");
    jmethodID constructor = (*env)->GetMethodID(env, resultClass, "<init>",
        "(ILjava/lang/String;Ljava/lang/String;)V");

    const char* command = (*env)->GetStringUTFChars(env, jCommand, NULL);

    /* 创建 stdout/stderr 管道 */
    int stdout_pipe[2], stderr_pipe[2];
    if (pipe(stdout_pipe) != 0 || pipe(stderr_pipe) != 0) {
        (*env)->ReleaseStringUTFChars(env, jCommand, command);
        jstring emptyStr = (*env)->NewStringUTF(env, "");
        jstring errStr = (*env)->NewStringUTF(env, "pipe() 创建失败");
        return (*env)->NewObject(env, resultClass, constructor, (jint)1, emptyStr, errStr);
    }

    /* 执行 unshare namespace 隔离 */
    if (mode >= 2) {
        /* FULL 模式：user + net + ipc + mount namespace */
        int flags = CLONE_NEWUSER | CLONE_NEWNET | CLONE_NEWIPC | CLONE_NEWNS;
        if (unshare(flags) != 0) {
            /* unshare 失败（可能在容器内），继续不隔离执行 */
            fprintf(stderr, "unshare 失败: %s，降级执行\n", strerror(errno));
        }
    } else if (mode == 1) {
        /* NETWORK_ONLY 模式：仅隔离网络 */
        if (unshare(CLONE_NEWNET) != 0) {
            fprintf(stderr, "unshare(NEWNET) 失败: %s，降级执行\n", strerror(errno));
        }
    }

    /* fork 子进程执行命令 */
    pid_t pid = fork();
    if (pid < 0) {
        (*env)->ReleaseStringUTFChars(env, jCommand, command);
        jstring emptyStr = (*env)->NewStringUTF(env, "");
        jstring errStr = (*env)->NewStringUTF(env, "fork() 失败");
        return (*env)->NewObject(env, resultClass, constructor, (jint)1, emptyStr, errStr);
    }

    if (pid == 0) {
        /* 子进程：重定向 stdout/stderr 到管道 */
        close(stdout_pipe[0]);
        close(stderr_pipe[0]);
        dup2(stdout_pipe[1], STDOUT_FILENO);
        dup2(stderr_pipe[1], STDERR_FILENO);
        close(stdout_pipe[1]);
        close(stderr_pipe[1]);

        /* execve 执行命令 */
        char* const argv[] = {"/bin/bash", "-c", (char*)command, NULL};
        execv("/bin/bash", argv);
        /* execve 失败 */
        fprintf(stderr, "execv 失败: %s\n", strerror(errno));
        _exit(127);
    }

    /* 父进程：关闭写端，读取输出 */
    close(stdout_pipe[1]);
    close(stderr_pipe[1]);
    (*env)->ReleaseStringUTFChars(env, jCommand, command);

    char* stdout_data = read_pipe(stdout_pipe[0]);
    char* stderr_data = read_pipe(stderr_pipe[0]);
    close(stdout_pipe[0]);
    close(stderr_pipe[0]);

    /* 等待子进程，支持超时 */
    int status = 0;
    int exit_code = 0;
    long timeout_secs = (long)(timeoutMs / 1000);
    if (timeout_secs <= 0) timeout_secs = 30;

    /* 设置 alarm 超时 SIGKILL */
    alarm((unsigned int)timeout_secs);
    pid_t result = waitpid(pid, &status, 0);
    alarm(0); /* 取消 alarm */

    if (result == -1) {
        /* waitpid 失败（可能超时被 alarm 中断） */
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        exit_code = -1;
    } else if (WIFEXITED(status)) {
        exit_code = WEXITSTATUS(status);
    } else if (WIFSIGNALED(status)) {
        exit_code = -WTERMSIG(status);
    }

    /* 构建 Java SandboxResult 对象 */
    jstring jStdout = (*env)->NewStringUTF(env, stdout_data ? stdout_data : "");
    jstring jStderr = (*env)->NewStringUTF(env, stderr_data ? stderr_data : "");
    free(stdout_data);
    free(stderr_data);

    return (*env)->NewObject(env, resultClass, constructor,
        (jint)exit_code, jStdout, jStderr);
}
