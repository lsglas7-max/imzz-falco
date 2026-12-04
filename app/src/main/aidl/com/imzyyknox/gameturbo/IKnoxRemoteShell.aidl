package com.imzyyknox.gameturbo;

/** Narrow IPC bridge: receives argv arrays, never a shell command string. */
interface IKnoxRemoteShell {
    String[] execute(in String[] command, long timeoutMs) = 1;
    void destroy() = 16777114;
}
