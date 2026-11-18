package dev.balearic.shell;

// Runs inside the Shizuku-spawned process with shell (adb) privileges.
interface IShellService {
    void destroy() = 16777114; // Shizuku reserved transaction id

    // Runs `sh -c cmd`. stdout (and stderr when mergeStderr) is streamed into `output`,
    // which the service closes when the process exits. `stdin` may be null.
    // Returns the exit code, or -999 on timeout.
    int exec(String cmd, in ParcelFileDescriptor stdin, in ParcelFileDescriptor output,
             boolean mergeStderr, long timeoutMs) = 1;
}
