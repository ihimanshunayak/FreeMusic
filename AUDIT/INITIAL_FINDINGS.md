# Free Music Repository Audit

**Repository:** https://github.com/ihimanshunayak/FreeMusic  
**Branch reviewed:** `main`  
**Audit date:** 2026-11-29 (Asia/Kolkata)  
**Status:** In progress — this is not a final certification or a complete line-by-line audit.  
**Production source changes:** None made as part of this audit.

## Executive status

The repository tree currently contains 546 tracked files, including 403 Kotlin files, 10 Go files, 8 C++ files, 4 C++ headers and 1 Python file. File counts are inventory data, not evidence that every file has been reviewed.

The audit has so far concentrated on the Go Listen Together backend, its WebSocket hub and protocol, Android authentication/session storage, playback synchronization integration, app manifest, Gradle configuration and GitHub Actions workflows.

### Findings at this stage

| ID | Severity | Status | Area | Summary |
|---|---|---|---|---|
| AUD-001 | High | Confirmed from source | Backend / WebSocket lifecycle | Old socket cleanup can mark a member offline after a replacement socket has connected. |
| AUD-002 | High | Confirmed from workflow | Deployment / CI | Backend deployment health check targets the reserved `api.freemusic.example.com` example domain. |
| AUD-003 | Medium | Confirmed design limitation | Backend identity | Server accepts client-supplied user identity and does not verify Google identity. This is explicitly documented, but is not suitable as the trust model for account-level remote control. |
| AUD-004 | Medium | Confirmed missing control | Backend abuse protection | Party creation is IP-rate-limited; the public join endpoint has no corresponding IP-level rate limiter. |
| AUD-005 | Medium | Potential race | Backend / WebSocket lifecycle | A member can be removed after token authentication but before the upgraded socket is attached and marked connected. Needs a deterministic concurrency test. |
| AUD-006 | Low | Confirmed input-handling weakness | Backend / track metadata | Track metadata is truncated by byte count, which can split a multi-byte UTF-8 character. |
| AUD-007 | Medium | Verification pending | Android CI | Latest main-branch Android CI run failed; job logs were not retrievable through the available GitHub endpoint, so the root cause is unknown. |
| AUD-008 | Medium | Confirmed from source | Android credential storage | Listen Together party bearer token is stored in ordinary SharedPreferences and its file is not in the reviewed backup exclusions. |
| AUD-009 | Medium | Confirmed from manifest | Android App Links | Public invite deep-link intent filter is hard-coded to `freemusic.example.com`, a reserved example domain; production invite links will not match unless that is deliberately the real configured domain (which cannot be a normal production domain). |
| AUD-010 | Medium | License compliance review required | Native DSP licensing | Native analyzer files identify AGPL-3.0-or-later origin while repository root LICENSE is GPL-3.0; combined distribution obligations and corresponding license notices need explicit reconciliation. |
| AUD-011 | Medium | Parser hardening absent; exploitability platform-dependent | WebDAV XML parsing | PROPFIND XML is parsed with a default `DocumentBuilderFactory` and no explicit XXE/external-entity hardening or response-size cap. |
| AUD-012 | Medium | Confirmed missing response validation | Download integrity | YouTube range-download accepts any 2xx response rather than requiring a valid 206/Content-Range; a server ignoring Range can cause repeated leading bytes to be written into a file of plausible total length. |
| AUD-013 | Medium | Confirmed missing execution budget | Third-party JS modules | QuickJS modules have a stack-size cap but no visible execution deadline/instruction budget; a non-terminating module can occupy each engine slot and stall that module's work. |
| AUD-014 | Medium | Confirmed from CI workflow | Android CI / test coverage | Android workflow builds APK variants but never invokes unit-test or instrumentation-test Gradle tasks, despite a substantial test suite in the repository. |
| AUD-015 | Medium | Confirmed protocol/configuration behavior | WebDAV credential transport | WebDAV accepts plain HTTP URLs while sending Basic Authentication; credentials are only Base64-encoded and can be recovered by anyone observing the network. |
| AUD-016 | Medium | Confirmed fallback behavior; device-dependent exposure | Credential storage | When Android Keystore/EncryptedSharedPreferences is unavailable, credential storage silently falls back to ordinary SharedPreferences, including Google session cookies and service passwords. |
| AUD-017 | Medium | Confirmed concurrency flaw from source | Download metadata persistence | Concurrent download completions can persist an older snapshot after a newer one because StateFlow snapshots are captured before acquiring the persistence lock, potentially losing saved-download records after restart. |
| AUD-018 | Medium | Confirmed credential-forwarding path | WebDAV origin validation | A PROPFIND response can supply an external absolute collection URL; recursive listing follows it and attaches the configured Basic credentials without checking the destination origin. |
| AUD-019 | Low | Confirmed deterministic hash collision | Smart analysis cache | Analysis cache filenames use only Java String hash and length, so distinct equal-length track IDs can map to the same file and load another track's analysis. |
| AUD-020 | Low | Confirmed non-atomic asset installation | ONNX model loading | Beat and vocal model assets are copied directly to their final files; a process interruption can leave a non-empty truncated file that future launches treat as installed, preventing automatic repair. |

## Detailed findings

### AUD-001 — Replacement WebSocket can be marked offline by stale cleanup

**Severity:** High  
**Status:** Confirmed from code path; runtime reproduction still required.

**Relevant files:**
- `backend/main.go`, `handleWebSocket` (approximately lines 742–812)
- `backend/hub/hub.go`, `Attach` and `Detach` (approximately lines 30–80)
- `backend/party/party.go`, `MarkConnected` (approximately lines 620–650)

**Observed behavior:**
1. A new WebSocket for an existing member is accepted.
2. `Hub.Attach` replaces the member's old socket and closes the previous socket.
3. The previous socket's read loop exits and executes its deferred cleanup.
4. The deferred cleanup calls `p.MarkConnected(member, false)` without checking whether that old socket is still the active socket for the member.
5. The new socket can therefore remain attached while the member record is marked disconnected.

`Hub.Detach` correctly checks socket identity before deleting the hub entry, but the party-member connected flag is updated unconditionally in the WebSocket handler. This creates inconsistent hub and party state.

**Impact:** UI may show a connected device as offline; disconnect grace and party lifecycle decisions may run against incorrect presence state.

**Recommended fix:** Make detach/connected-state transition conditional on the socket still being the current socket for that member. One option is a hub method that atomically reports whether the supplied SafeConn was removed as the current connection; only then should the handler mark that member disconnected. Add a reconnect test where the old connection is closed after the new connection attaches.

### AUD-002 — Deployment health check points to an example domain

**Severity:** High  
**Status:** Confirmed in committed workflow configuration.

**Relevant file:** `.github/workflows/deploy-backend.yml`, health-check step.

The deployment workflow calls:

`https://api.freemusic.example.com/healthz`

The `example.com` domain is reserved for documentation/examples. Unless this is intentionally overridden outside the workflow (it is a literal URL here), the health-check step will not verify the deployed Oracle VM service and will normally fail after deployment.

**Impact:** A successful deployment can be reported as failed because the workflow probes the wrong hostname. This also makes automated post-deployment verification unreliable.

**Recommended fix:** Replace the literal with a GitHub Actions variable/secret such as `BACKEND_HEALTHCHECK_URL`, or use the actual production API domain. Keep the health check tied to the same domain configured in Caddy and the Android app. Do not guess the production hostname.

### AUD-003 — Google account identity is asserted by the client, not verified by the server

**Severity:** Medium for current Listen Together; High if reused for account-level remote control.  
**Status:** Confirmed and explicitly documented as a design trade-off.

**Relevant files:**
- `backend/protocol/protocol.go`, `JoinRequest`
- `backend/main.go`, `handleCreateParty` and `handleJoinParty`
- `backend/README.md`, “Identity, and what it is worth”
- `app/src/main/java/com/ihimanshunayak/freemusic/data/listentogether/ListenTogether.kt`, `identity()`

The Android app derives a stable pseudonymous user ID from local account/profile identifiers. The server receives `userId`, `deviceId`, display name and avatar in the request, validates their shape, and issues a party token. It does not verify a Google ID token or independently prove that the submitted account belongs to the caller. The backend README explicitly acknowledges this.

**Impact:** A caller who can reach the join endpoint and knows a party code can submit another user's display identity. The membership token protects subsequent party actions, but does not prove the identity claim.

**Recommended fix before account-level remote control:** Add a separate backend authentication layer that validates Google-issued ID tokens (signature, issuer, audience, expiry and subject). Use the verified `sub` as the account identity. Do not send YouTube session cookies or SAPISID cookies to the custom backend.

### AUD-004 — Join endpoint lacks IP-level rate limiting

**Severity:** Medium  
**Status:** Confirmed from route implementation.

**Relevant file:** `backend/main.go`.

The `POST /api/parties` handler calls `createLimiter.Allow(clientIP(r))`. The `POST /api/parties/{code}/join` handler does not use a comparable limiter. Join requests are validated and require a valid party code, but repeated guesses are not throttled at the REST route level.

**Impact:** Repeated code-guessing and request flooding can consume CPU and generate unnecessary party lookups. Six-character codes provide entropy, but do not remove the need for abuse controls.

**Recommended fix:** Add a separate join-attempt limiter keyed by trusted client IP and, where useful, normalized party code. Return HTTP 429 with a stable error code. Ensure proxy trust configuration is correct before relying on forwarded client IP headers.

### AUD-005 — Race window between WebSocket authentication and connection registration

**Severity:** Medium  
**Status:** Potential; needs a deterministic test.

**Relevant file:** `backend/main.go`, `handleWebSocket`.

The handler authenticates a member under the party lock, releases the lock, performs the WebSocket upgrade, then reacquires the lock to mark the previously returned `*Member` connected. It does not verify that the member is still present in `p.Members` or that the token remains current. In parallel, `applyControl` operates on the retained member pointer and does not re-check membership. A concrete interleaving is: (1) handshake authenticates; (2) host kicks the member, `p.Remove` deletes it and `hubInst.CloseMember` finds no socket yet; (3) handshake finishes, marks the deleted member connected and attaches the socket; (4) the socket can continue to submit controls. The same registration gap can occur around explicit leave.

**Impact:** A kicked/removed member can regain an active socket after removal and, while host-only control is disabled, continue controlling party playback/queue despite no longer appearing in the party member map. This is an authorization/lifecycle defect, not merely a presence inconsistency.

**Recommended fix:** After upgrade, reacquire the party lock and verify by member ID that the exact member is still present and its token still matches before marking connected or attaching the socket. Prefer a single serialized registration/removal protocol so kick/leave cannot race the attach. If validation fails, close the new socket. Add deterministic tests using a controllable upgrader/handshake barrier for kick and leave races; also make `applyControl` reject members no longer registered.

### AUD-006 — Track metadata truncation can split UTF-8 characters

**Severity:** Low  
**Status:** Confirmed input-handling weakness.

**Relevant file:** `backend/party/party.go`, `TrackFromWire`.

The code truncates video IDs, titles, artists and thumbnail URLs using byte slicing such as `title[:300]`. Go string length and slicing operate on bytes. A multi-byte UTF-8 character at the truncation boundary can be split, leaving invalid UTF-8 in the string.

**Impact:** Some non-English song titles or artist names may be corrupted when serialized or displayed.

**Recommended fix:** Truncate at valid UTF-8 rune boundaries (or use a helper that preserves valid UTF-8) and add tests with Hindi, emoji and other multi-byte strings at the exact boundary.

### AUD-007 — Latest Android CI failure root cause not yet known

**Severity:** Medium operational blocker  
**Status:** Failure confirmed; root cause unverified.

**Workflow:** [Android CI run 87](https://github.com/ihimanshunayak/FreeMusic/actions/runs/46294506358)  
**Commit:** `30420f2cc8327eb7ddece6e64b1d4232d406ca64`

The run on `main` completed with `build-prod-release` failed and `build-dev-debug` skipped, as expected from the workflow's branch conditions. The job log download endpoint returned a 404/BlobNotFound response. Therefore the exact failing step and cause cannot responsibly be stated yet.

**Recommended next step:** Retrieve the job logs directly from GitHub Actions UI or a fresh API log download, then classify the failure. Do not assume it is an Android source-code compile error.

## Reviewed architecture and controls

### Backend

- Go HTTP server uses explicit REST routes and Gorilla WebSocket.
- REST JSON bodies are size-limited and reject trailing JSON values.
- WebSocket frames have a configured maximum size and per-member frame/control token buckets.
- Party mutations are generally protected by the party mutex.
- WebSocket writes are serialized per connection by `hub.SafeConn`.
- Party tokens are compared using constant-time comparison.
- Party codes are generated using `crypto/rand`.
- Party and queue sizes have configured bounds.
- Party state is held in process memory; it is not durable across process restart and the README correctly calls out the single-instance constraint.
- Browser origins are allowlisted; native clients without an Origin header are intentionally supported. This is not equivalent to user authentication.

### Android authentication and storage

- YouTube session cookies and Discord token are stored through `EncryptedPrefs`.
- Encrypted and plaintext fallback preference files are excluded from Android cloud backup and device transfer rules.
- The encrypted-preference implementation deliberately falls back to plaintext preferences if Android Keystore encryption is unavailable. This is a documented compatibility fallback but weakens at-rest protection on affected devices. Consider a user-visible security state and avoid silently storing long-lived credentials in plaintext where possible.
- Account sessions are serialized as JSON in the encrypted preference store. A deeper lifecycle review of account switching, logout, migration and WebView cookie isolation remains pending.

### Playback

- `PlaybackService` owns the Media3 playback lifecycle and party synchronization is bound from the service rather than the UI.
- `PartySync` separates outbound user intents from inbound reconciliation to reduce echo loops.
- PlaybackService is a very large source file (about 382 KB); it needs dedicated function-by-function review and focused tests. This audit has not yet completed that review.
- Bluetooth audio routing and the separate Bluetooth Audio Sync research plan are not the same feature as account-level remote control.

### Android manifest and build

- App targets SDK 36, compiles against SDK 37, and supports API 26+.
- Manifest declares foreground media playback and data-sync service permissions, media audio access, notification permission, Bluetooth connect, and APK install request permission.
- `usesCleartextTraffic=false` is set.
- Release build enables R8 minification and uses a custom stripped NewPipeExtractor jar to avoid duplicate class definitions; this is a complex build customization and should have reproducible clean-checkout CI coverage.
- The Android CI workflow uses a custom Android SDK 37.0 to 37 directory/metadata shim. This is fragile and should be revalidated when AGP/SDK tooling changes.
- The Android workflow runs the selected Gradle assemble task but does not run the full unit-test suite in the shown workflow. Backend CI separately runs `go vet ./...` and `go test ./...` when backend paths change.

## Verification limitations

This review was performed by reading repository files and GitHub metadata. No local checkout, Android emulator, physical device, Go race detector, Gradle build, or runtime penetration test was run in this environment. Therefore:
- Source-level findings are identified as such.
- Potential races require reproduction/tests.
- The CI failure cause is unknown until logs are obtained.
- No claim is made that all 544 files or all 403 Kotlin files have been reviewed.

## Remaining audit plan

1. Complete Android auth/account lifecycle review, including WebView cookie capture, account switching, sign-out, session migration and secure storage.
2. Review PlaybackService in logical sections: player creation, stream resolution, crossfade, queue, recovery, foreground lifecycle, media session and shutdown.
3. Review all playback/audio pipeline classes and JNI/C++ boundary, including buffer ownership, threading, native error handling and 16 KB page alignment.
4. Review download/offline library, source/add-on execution sandbox, local file providers (SMB/WebDAV), lyrics, scrobbling and external integrations.
5. Review all Kotlin unit and instrumentation tests for coverage gaps and flaky assumptions.
6. Inspect all remaining build scripts, dependency versions, ProGuard rules, backup rules, exported components and release signing path.
7. Obtain Android CI logs and verify deployment workflow against the actual production domain.
8. Run Go tests including `go test -race ./...`, static analysis, clean Gradle builds and available device tests when a reproducible build environment is available.
9. Update this report with file-level findings and a final residual-risk statement.



### AUD-008 — Listen Together bearer token is stored in ordinary SharedPreferences

**Severity:** Medium  
**Status:** Confirmed from source.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/data/listentogether/ListenTogether.kt`, `init()` and membership persistence.

The feature initializes its preferences with `context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)`, where `PREFS` is `freemusic_listen_together`. The same store persists `KEY_TOKEN` (`party_token`) after create/join. This is not the EncryptedSharedPreferences store used by `AuthStore`. The backup exclusion XML files reviewed exclude `freemusic_auth*` and `freemusic_sources*`, but do not exclude `freemusic_listen_together`.

**Impact:** The party bearer token is held in plaintext within app-private preferences and is not covered by the existing explicit backup exclusions. A party token grants member-level party access until invalidated/expired. This is a narrower credential than the Google session cookie, but it should still be protected.

**Recommended fix:** Store party membership credentials in the existing encrypted preference facility (or a dedicated encrypted store). Also exclude the preference file from both cloud backup and device transfer. Review whether the party code needs persistence at all, and rotate/invalidate the token on sign-out/account change where appropriate.



### AUD-009 — Public invite App Link is hard-coded to a reserved example domain

**Severity:** Medium  
**Status:** Confirmed from manifest; production impact depends on intended invite domain.

**Relevant file:** `app/src/main/AndroidManifest.xml`, public Listen Together invite intent filter.

The invite filter is configured for `https://freemusic.example.com/invite/......`. The `example.com` domain is reserved for documentation and examples. Unless the application intentionally uses a non-production test domain in this manifest, invite links generated on the actual production domain will not match this Android App Link filter.

**Impact:** Tapping a real production invite may open a browser or another handler instead of Free Music. The filter also declares `autoVerify=true`, which requires a matching Digital Asset Links association for the configured host and signing certificate.

**Recommended fix:** Confirm the canonical invite host used by the backend and invite generator. Replace the placeholder with that exact HTTPS host and publish `/.well-known/assetlinks.json` for the production signing certificate. Add an Android App Links verification test for the release package.

### AUD-010 — AGPL native code and GPL repository license need an explicit distribution-compliance check

**Severity:** Medium (legal/compliance risk, not a confirmed infringement finding)  
**Status:** Confirmed license declarations; full distribution compliance not yet assessed.

**Relevant files:**
- `LICENSE` (repository root; GNU GPL version 3)
- `native/analyzer/audio_analysis.cpp`
- `native/analyzer/resampler.cpp`
- `native/analyzer/mel_spectrogram.cpp`
- `native/analyzer/vocal_spectrogram.cpp`
- `app/src/main/cpp/jni/analysis_jni.cpp`
- `app/src/main/cpp/jni/mel_jni.cpp`
- `app/src/main/cpp/jni/vocal_jni.cpp`

The native analyzer/JNI file headers identify Orchard-derived code under AGPL version 3 or later and explicitly state that the files remain governed by AGPLv3 as part of the combined work. The repository root license file is GPLv3. AGPLv3 and GPLv3 have a specific compatibility mechanism, but the combined-work licensing, source-offer obligations, notices and network-interaction requirements must be reflected correctly in the distributed app and repository.

**Impact:** A mismatch between the repository's top-level license presentation and the actual terms applying to the combined native component can create incomplete or misleading notices and distribution obligations.

**Recommended fix:** Maintain an explicit third-party license/NOTICE inventory, include the applicable AGPLv3 text, identify modified Orchard-derived files and upstream copyright, and have the release distribution process reviewed for GPL/AGPL source and notice obligations. This finding is a compliance review item, not a conclusion that the current distribution is unlawful.



### AUD-011 — WebDAV XML parser lacks explicit XXE hardening and response-size limits

**Severity:** Medium  
**Status:** Confirmed hardening gap in source; exploitability depends on the Android XML parser implementation and runtime configuration.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/data/webdav/WebDavClient.kt`, `propfind` and `parseMultistatus`.

**Observed behavior:**
- A WebDAV server's PROPFIND response is read using `response.body?.string()`, with no explicit maximum response size.
- `parseMultistatus` creates a default `DocumentBuilderFactory` and enables namespace awareness only.
- The code does not explicitly disable DOCTYPE declarations, external general/parameter entities, external DTD loading, XInclude, or external schema access.

**Impact:** A malicious or compromised WebDAV endpoint could potentially exploit external-entity resolution to make the app attempt local-file or network resource access, depending on the XML parser's platform defaults. A very large multistatus response can also cause avoidable memory pressure before parsing. This is a hardening finding; I have not demonstrated a working XXE exploit on an Android device.

**Recommended fix:** Configure secure XML parser features explicitly (fail closed if critical protections cannot be applied), disable external entity and DTD resolution, install an entity resolver that rejects external resources, and enforce a bounded response body before parsing. Add tests containing a DOCTYPE/external entity and oversized XML input; verify they are rejected without resolving external resources.




### AUD-012 — Range downloader does not validate partial-content responses

**Severity:** Medium  
**Status:** Confirmed missing response validation in source; reproduction against a range-ignoring server remains pending.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/download/Downloader.kt`, `fetch` and `open`.

**Observed behavior:** The downloader sends a `Range: bytes=start-end` request, but accepts every HTTP status in `200..299`. It does not require HTTP 206, nor validate that `Content-Range` starts at the requested offset and covers the requested byte interval. It reads at most the requested chunk length from each response and then advances the output position.

**Impact:** If the upstream server ignores Range and responds with HTTP 200 containing the whole file, each iteration can write the beginning of the file into the next output segment. The final byte count can still reach the advertised total, so a corrupted file may appear to have completed successfully. This is especially relevant to a chunked downloader because the code itself documents that non-range servers can return the full file.

**Recommended fix:** For nonzero offsets, require HTTP 206 and validate `Content-Range` against the requested start/end and known total. Reject a 200 response rather than appending it. Add a MockWebServer regression test that deliberately ignores Range and assert that the download fails without committing a completed file.

### AUD-013 — Third-party QuickJS modules have no visible execution deadline

**Severity:** Medium  
**Status:** Confirmed missing timeout/budget in the reviewed executor path; practical impact depends on module trust and runtime scheduling.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/data/sources/module/QuickJsExecutor.kt`, `newEngine`, `callOn`, and per-module engine pool.

**Observed behavior:** Module JavaScript is downloaded and evaluated in QuickJS. The executor sets `maxStackSize`, but the reviewed execution path does not set a CPU deadline, instruction budget, or cancellation/interrupt handler for synchronous JavaScript execution. Each module can occupy up to `ENGINES_PER_MODULE` interpreter instances. Network fetches have OkHttp timeouts, but those do not bound pure JavaScript loops.

**Impact:** A buggy or malicious module containing a non-terminating synchronous loop can hold an interpreter indefinitely. Repeated calls can consume all three engine slots for that module, leaving its searches/stream resolution waiting. This is primarily an availability/isolation concern; the reviewed QuickJS bridge does not expose Android filesystem APIs directly.

**Recommended fix:** Apply a hard execution-time budget supported by the QuickJS binding, interrupt/cancel evaluation when the budget expires, discard the interrupted engine rather than returning it to the pool, and test an infinite-loop module. Consider trust/permission boundaries for user-configured module sources.




### AUD-014 — Android CI does not execute the repository's automated tests

**Severity:** Medium  
**Status:** Confirmed from workflow configuration.

**Relevant files:**
- `.github/workflows/android.yml`
- `app/src/test/`
- `app/src/androidTest/`

**Observed behavior:** The Android workflow runs `assembleDevDebug` on non-main refs and `assembleProdRelease` on `main`. It uploads APK artifacts, but neither job invokes `test`, `testDevDebugUnitTest`, `testProdReleaseUnitTest`, `connectedCheck`, or an instrumentation-test task. The current repository tree contains 80 Kotlin unit-test files and 2 instrumentation-test files; their presence does not mean they are being executed in CI.

**Impact:** Regressions covered by existing tests can merge without CI detecting them. Build success verifies compilation/packaging, not behavioral correctness. The lack of a test gate is particularly material for playback, downloads, audio output, source modules, and Listen Together.

**Recommended fix:** Add a CI test job that runs the appropriate unit-test variant(s), publishes JUnit XML test results even on failure, and runs instrumentation tests on an emulator where practical. Keep release packaging as a separate gate and make the required test job a dependency of release artifact creation.




### AUD-015 — WebDAV permits Basic Authentication over unencrypted HTTP

**Severity:** Medium  
**Status:** Confirmed from source.

**Relevant files:**
- `app/src/main/java/com/ihimanshunayak/freemusic/data/webdav/WebDavConfig.kt`, `normalizeUrl` and `isConfigured`
- `app/src/main/java/com/ihimanshunayak/freemusic/data/webdav/WebDavClient.kt`, `propfindRequest`, `putFile`, and related authenticated requests
- `app/src/main/java/com/ihimanshunayak/freemusic/data/Http.kt`, WebDAV Authorization interceptor

**Observed behavior:** WebDAV configuration accepts both `http://` and `https://`. The client constructs an HTTP Basic Authorization value from `username:password` and attaches it to requests for the configured host. Basic Authentication is Base64 encoding, not encryption.

**Impact:** When a user configures an HTTP WebDAV endpoint, the username/password can be recovered by anyone able to observe or intercept that network traffic. This can expose the remote music library and any other data protected by the same credentials. This is especially risky on public or shared Wi-Fi; a private trusted LAN reduces but does not eliminate the risk.

**Recommended fix:** Default to HTTPS and require it for non-local destinations. If HTTP is intentionally supported for trusted local servers, show a clear insecure-connection warning and require explicit acknowledgement. Do not silently downgrade an HTTPS configuration after redirects; verify redirect handling and ensure credentials are never forwarded to a different host.

### AUD-016 — Credential encryption can silently degrade to plaintext preferences

**Severity:** Medium  
**Status:** Confirmed fallback behavior; actual exposure depends on device Keystore availability.

**Relevant files:**
- `app/src/main/java/com/ihimanshunayak/freemusic/auth/EncryptedPrefs.kt`
- `app/src/main/java/com/ihimanshunayak/freemusic/auth/AuthStore.kt`

**Observed behavior:** If creating EncryptedSharedPreferences fails for a reason other than the specifically detected stale-keyset case, `EncryptedPrefs.resolve` logs a warning and returns ordinary `SharedPreferences`. If recreating an encrypted store after a stale keyset also fails, it again returns ordinary preferences. `AuthStore` uses this store for Google session cookies, Discord bearer tokens, WebDAV passwords, and SMB passwords.

**Impact:** On affected devices, sensitive credentials may be persisted without encryption at rest. The fallback preserves app availability, but it changes the security guarantee while the application continues to behave as though it has a secure credential store. The code does log a warning; it does not expose a user-facing warning or a policy that prevents storing high-value credentials in plaintext.

**Recommended fix:** Make the storage security state explicit (encrypted, degraded, or unavailable). For high-value credentials, prefer refusing persistence or requiring explicit user acknowledgement over silent plaintext storage. If compatibility requires the fallback, clearly disclose the reduced protection, avoid logging sensitive exception details, and add tests for both fallback branches and migration recovery.




### AUD-017 — Concurrent download completions can overwrite newer saved metadata

**Severity:** Medium  
**Status:** Confirmed race from source; deterministic runtime test still required.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/download/Downloads.kt`, `record`.

**Observed behavior:** `record` obtains `savedMap` and `metaMap` by calling `MutableStateFlow.updateAndGet` before entering `synchronized(recordLock)`. The lock serializes the SharedPreferences writes, but it does not serialize the snapshot creation with those writes.

A valid interleaving is:
1. Download A updates the in-memory map and captures snapshot A.
2. Download B updates the map and captures the newer snapshot A+B.
3. B acquires `recordLock` first and persists A+B.
4. A then acquires the lock and persists its older snapshot A.

The in-memory StateFlow can still contain A+B while the persisted preferences contain only A. The same ordering issue applies to the metadata snapshot.

**Impact:** With the four concurrent download workers, a track can appear downloaded during the current process but disappear from the app's saved-download registry after restart. The audio file itself may remain on disk, but its ID/metadata mapping can be lost.

**Recommended fix:** Move both StateFlow transformations and the corresponding persistence into the same `recordLock` critical section, or use a single serialized persistence actor that always reads the latest state at write time. Add a concurrency regression test with barriers/latches that forces the older snapshot to persist last, then recreate the store and assert that every completed download remains registered.



### AUD-018 — WebDAV PROPFIND can redirect credentialed crawling to an external host

**Severity:** Medium  
**Status:** Confirmed from source; live credential-capture reproduction not run.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/data/webdav/WebDavClient.kt`, `resolveHref`, `parseMultistatus`, `listLibrary`, and `propfindRequest`.

**Observed behavior:** `resolveHref` intentionally preserves an absolute `http(s)` href unchanged, including a URL whose host differs from the configured WebDAV server. `listLibrary` accepts collection entries from that parsed response and queues them for recursive traversal. Every recursive request is built by `propfindRequest`, which attaches the configured Basic Authorization header without checking that the target host is still the configured host. The existing `WebDavTest` even verifies that an absolute href on `other.example.com` is preserved, but does not test credential isolation during recursive traversal.

**Impact:** A malicious or compromised WebDAV endpoint can return an external collection URL in its multistatus response. The app can then issue a PROPFIND request to that third-party host with the user's configured WebDAV username/password. This is a credential-forwarding risk distinct from the HTTP-vs-HTTPS issue in AUD-015; it can occur even when the configured server uses HTTPS.

**Recommended fix:** Before following any href, require the resolved URL's scheme, host, and effective port to match the configured origin. Reject external collection and file URLs (or treat them as inert entries that are never fetched). Centralize authenticated request construction so every request enforces the same origin check. Add a MockWebServer regression test with an external absolute collection href and assert that no credentialed request is sent to the external server.


### AUD-019 — Analysis cache filenames can collide for distinct track IDs

**Severity:** Low  
**Status:** Confirmed deterministic collision in source; user-visible wrong-analysis reproduction pending.

**Relevant file:** `app/src/main/java/com/ihimanshunayak/freemusic/playback/smart/AnalysisStore.kt`, `fileNameFor`.

**Observed behavior:** Cache filenames are derived only from `trackId.hashCode()` and `trackId.length`. Java/Kotlin string hashes are not collision-resistant. Distinct equal-length strings such as `"Aa"` and `"BB"` have the same hash; prepending the same prefix preserves the collision. Both IDs therefore map to the same JSON file.

**Impact:** If two distinct track IDs collide, saving one analysis overwrites the other's cache entry. A later load for either ID can deserialize the other track's tempo, beat grid, cue points, and vocal data, then label the result with the requested track ID. This can lead to incorrect transition planning and can persist across app restarts. The collision is uncommon with arbitrary IDs but is straightforward to construct and should not be treated as cryptographic identity.

**Recommended fix:** Use a collision-resistant digest (for example SHA-256 over the UTF-8 track ID) as the filename, or store and verify the original track ID inside the serialized record before accepting a cache hit. Add a test using two distinct IDs with the same Java hash and length; assert that their files and loaded analyses remain independent.


### AUD-020 — Interrupted ONNX model copy can leave a permanently unusable model file

**Severity:** Low  
**Status:** Confirmed non-atomic file-installation path; interruption/relaunch reproduction pending.

**Relevant files:**
- `app/src/main/java/com/ihimanshunayak/freemusic/playback/smart/BeatTracker.kt`, `session`
- `app/src/main/java/com/ihimanshunayak/freemusic/playback/smart/VocalTracker.kt`, `session`

**Observed behavior:** Both model loaders copy their packaged ONNX asset directly into the final `filesDir` path using `file.outputStream().use { input.copyTo(it) }`. The copy is skipped whenever the destination exists and has nonzero length. The ONNX session is then created from that destination file. Unlike the analysis cache's temp-file-and-rename strategy, model installation does not stage to a temporary file, verify the copied length/checksum, or atomically rename a completed copy.

**Impact:** If the process is killed or storage fails after some bytes have been written, the destination can remain non-empty but truncated. On the next launch the existence/length check treats it as installed, and ONNX session creation fails. Since the partial file remains non-empty, subsequent attempts skip copying the packaged asset again. The affected feature can therefore remain unavailable across launches until the bad file is removed or replaced. Playback itself is designed to degrade when analysis is unavailable; this is not evidence of audio playback failure.

**Recommended fix:** Copy each model to a uniquely named temporary file, flush/close it, validate expected asset length and preferably a packaged checksum, then atomically rename it over the destination. On session-creation failure, quarantine/delete the invalid installed copy so the next attempt can reinstall it. Add a test with a deliberately truncated non-empty destination and verify recovery.


**Audit progress re-baselined:** 14% completed (conservative repository-scope estimate); 86% pending. Do not treat this document as a completed audit or production security sign-off.


## Audit coverage re-baseline (2026-11-30)

A recursive Git tree inventory of the `main` branch returned **546 tracked files** (tree response not truncated): 490 under `app/`, 22 under `backend/`, 9 under `native/`, with the remainder in build configuration, CI, documentation, assets, and audit records. The previous 60%/72% figures overstated repository-wide coverage because they reflected progress within selected review areas, not the full repository. They are superseded by a conservative **14% completed / 86% pending** working estimate until a file-by-file module ledger is populated. This is not a percentage of files mechanically read; it is a scope-coverage estimate. The existing findings remain source-level findings and are not runtime-verified.


### Backend review update (2026-11-30)

The backend review has now covered the 22-file backend inventory at source level: HTTP routes and handlers, WebSocket frame handling, party/hub/protocol/configuration code, tests, deployment scripts, systemd units, Caddy configuration, Render blueprint, README and the live-party probe. This is source inspection only; Go tests, `go vet`, race detector, deployment execution and live-server probes were not run in this session.

- **AUD-005 is upgraded from potential Medium to confirmed High** based on the handshake/removal interleaving described above. It needs a deterministic regression test and runtime reproduction, but the authorization gap is directly visible in the control flow.
- **AUD-004 is reconfirmed:** party creation has an IP limiter; the public join handler has none. It remains a Medium abuse-control gap.
- The party token check uses constant-time comparison; WebSocket frame and control token buckets exist; request bodies and WebSocket frames are bounded; CORS/origin checks and proxy trust are configurable. These are positive controls, not proof of overall backend security.
- Deployment review noted that `freemusic-keepalive.service` deliberately runs a continuously spinning shell loop with a 50% CPU quota and idle scheduling to influence Oracle free-tier reclaim heuristics. This is an operational/hosting-policy risk requiring explicit review against the provider's current terms and VM performance expectations; it is not being classified as a code vulnerability without that verification.
- `backend/tools/jam_probe.py` is a manual live-server probe and was not executed. Its default URL is a placeholder, so an explicit target server is required.
