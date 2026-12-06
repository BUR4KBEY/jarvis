package dev.burakbey.jarvis.shizuku;

import android.os.ParcelFileDescriptor;
import dev.burakbey.jarvis.shizuku.ExecResult;

// Runs in the Shizuku user service process as the shell user (uid 2000).
interface IShellService {
    // Shizuku calls this when the service is unbound with remove = true.
    void destroy() = 16777114;

    // Output streams are capped to 8 KB each (head + tail).
    ExecResult exec(String cmd, long timeoutMs) = 1;

    // Uncapped stdout as a pipe (screencap PNGs, UI dumps); a binder reply is limited to 1 MB.
    // stderr is discarded; the command is killed after timeoutMs, which closes the pipe.
    ParcelFileDescriptor execStream(String cmd, long timeoutMs) = 2;
}
