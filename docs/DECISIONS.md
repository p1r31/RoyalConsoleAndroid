# Decisions

Short log of the choices made while fixing the Android port. Each entry: what,
why, alternative considered.

1. **No public skills installed.** The host has no plugin marketplace commands
   available to this agent, so the bundled `methodology-*` and
   `minimal-code-guard` skills were used instead (see the fix kit's
   `public-skills-installer` §5).
2. **Bridge token instead of a Unix socket.** The loopback TCP bridge stays
   (Node and Java already speak it) and gains a 32-byte per-launch token, a
   3 s handshake timeout, a 1 MiB frame cap and a single accepted connection.
   An abstract Unix socket with peer-UID checking was considered; it would also
   require changes on both sides for the same threat model, so the token was
   chosen first.
3. **`addJavascriptInterface` kept, origin locked.** Replacing it with
   `addWebMessageListener` is a stretch goal; the interface is only injected for
   `https://appassets.androidplatform.net`, every other host is blocked, and
   popups/mixed content are disabled.
4. **Node cannot be restarted in-process.** Recovery is a process restart:
   fail pending bridge calls, show a Restart dialog, schedule the activity with
   `AlarmManager`, then `Process.killProcess`.
5. **Safe storage not Keystore-wrapped.** The AES key stays in app-private
   storage (mode 0600) because wrapping it in the Android Keystore needs a
   synchronous bridge call from the shim's `safeStorage` API. Documented in
   ADAPTATIONS A-07; not claimed as hardware-backed.
6. **R8/minify left off.** The Kotlin code is small and the JNI/JS-interface
   surface is reflection-sensitive; shrinking would save little and risk the
   bridge. Revisit only with a full device test suite.
7. **Uncompressed native libs kept.** `useLegacyPackaging=false` makes the APK
   ~97 MB but allows direct mapping from the APK (needed for 16 KB alignment of
   our library). Compressing libs was rejected for that reason.
8. **Assets generated at build time.** `android/app/src/main/assets/` and
   `jniLibs/` are git-ignored; `sync-assets.sh` runs `npm ci --omit=dev` from
   the lockfile, copies only runtime files, prunes tests/docs and writes
   `rc-version.json` + `rc-assets.sha256`.
9. **Emulator not usable here.** No KVM and a 4 GB memory cgroup: API 24, 26,
   30 and 35 images (x86_64 and arm64) were all killed during boot. Results are
   labelled HARNESS/STATIC/UNVERIFIED accordingly; the CI workflow provides an
   emulator job for the user's fork.
10. **Upstream PR not opened.** It requires the user's confirmation.
