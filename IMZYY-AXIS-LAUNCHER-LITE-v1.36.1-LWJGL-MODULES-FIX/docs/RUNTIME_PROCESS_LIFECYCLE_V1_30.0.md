# AXIS game runtime process lifecycle — v1.30.0

## Foreground notification

- Notification title and Android notification-channel name: `LAUNCHER BY IMZYY`.
- Notification text reports preparation, the selected Minecraft version/PID, or shutdown.
- The notification includes a `Hentikan game` action.
- Android 13+ notification permission is requested when the user starts a game. Denial does not itself block launch; Android may hide the foreground notification from the notification drawer while retaining the foreground-service indication in system task management.
- Android 14+ declares `specialUse` and `FOREGROUND_SERVICE_SPECIAL_USE` with a manifest subtype describing the user-started local game runtime. Distribution through Google Play would also require the corresponding Play Console foreground-service declaration/review.

## Process lifecycle

1. A user starts Minecraft from the visible AXIS interface.
2. AXIS marks the runtime session active and starts `AxisGameRuntimeService` as a foreground service before asynchronous game preflight begins.
3. The child JVM process is prepared through `/system/bin/linker64`. A close-on-exec pipe reports `chdir`, `dup2`, or `execve` errors to the parent synchronously.
4. When the native launcher confirms successful `execve`, AXIS records the child PID in the foreground service and updates the notification.
5. The process monitor waits for the exact child PID using `waitpid`. On exit it reads the game log, stops the notification service and cleans the input queue/socket.
6. Destroying/recreating `MainActivity` does not detach the native input host or stop the child while the foreground service is active. Backend cleanup is deferred until the monitored process exits.
7. The notification action records a stop request. If the game PID exists, AXIS sends SIGTERM and schedules a five-second SIGKILL fallback. The process registry stores the session ID with each PID, so the fallback only targets the same child session and is cancelled when `waitpid` cleanup removes that session. If stop is requested during preflight, the launch path checks the stored request before spawning; a stop request that races with the spawn is applied as soon as the PID is reported.

## Limits and honest guarantees

- The service protects the game from ordinary Activity destruction and gives Android a visible foreground workload. If the owning Android app process dies, the child has `PR_SET_PDEATHSIG` set to SIGKILL to prevent a detached main JVM. It cannot prevent a user force-stop, device shutdown, process crash, OEM task-killer policy or operating-system resource termination.
- The foreground service and child-process monitor are in the same Android app process. The separate JVM remains a child process; this change does not migrate it into the service process or connect its window to Minecraft GLFW.
- A successful `execve` handshake proves that the requested executable was entered, not that the JVM initialized successfully or Minecraft reached its title screen. The process monitor's exit code and `latest.log` remain the runtime evidence.
- The stop action and grace-to-force escalation are implemented in source and covered by contract checks. Physical Android notification display, background survival, stop timing, and OEM-specific behavior still require device testing.
