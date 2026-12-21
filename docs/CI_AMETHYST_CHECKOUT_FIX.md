# CI hotfix — Amethyst checkout revision

The failing Actions run completed Android SDK provisioning and the pinned ARM64 LWJGL 3.3.3 native build. It stopped in the subsequent Amethyst checkout step. The prior workflow supplied the abbreviated revision `9423d60` to `actions/checkout` and also asked that action to fetch every submodule in the same operation.

The upstream commit page identifies `9423d60` as the merge of PR #413; its source commit has the complete object id `7eea3d49dd1e1e0ac577e5606ab5d95f2e3f42fc`. AXIS now checks out that full 40-character immutable SHA. The checkout action no longer fetches submodules inline: a separate step synchronizes and initializes them with three bounded attempts and prints their state if initialization fails.

The packager, manifest verifier, Android runtime installer, project verifier and stack-lock metadata all require the exact full SHA. This prevents a short-prefix mismatch from silently passing. No AXIS HTML, CSS, JavaScript, launcher menu, or UI files are changed by this hotfix.

The local checks validate source wiring and workflow structure. The upstream Git fetch, Gradle/NDK native bridge compilation, APK assembly and device gameplay must still be confirmed by a new GitHub Actions run and a real Android device.
