# Free Music Audit — Native DSP, JNI & Analysis Persistence

**Repository:** https://github.com/ihimanshunayak/FreeMusic  
**Branch reviewed:** `main`  
**Review date:** 2026-11-30 (Asia/Kolkata)  
**Status:** Source review only; not a runtime validation or final certification.

## Scope reviewed

This continuation reviewed:

- Native DSP: `resampler.cpp`, `mel_spectrogram.cpp`, `vocal_spectrogram.cpp`
- JNI bridges: `analysis_jni.cpp`, `mel_jni.cpp`, `vocal_jni.cpp`
- Native build: `app/src/main/cpp/CMakeLists.txt`
- Kotlin analysis wrappers and inference: `MelSpectrogram.kt`, `TrackFeatures.kt`, `BeatTracker.kt`, `VocalTracker.kt`
- Decode pipeline: `AudioDecoder.kt`
- Analysis orchestration and persistence: `TrackAnalyzer.kt`, `AnalysisStore.kt`
- Relevant test-tree listings and selected audio pipeline tests

## Confirmed finding

### FMA-ANALYSIS-001 — Persistent analysis filename collision

**Severity:** Medium (data integrity; low-frequency trigger)  
**File:** `app/src/main/java/com/ihimanshunayak/freemusic/playback/smart/AnalysisStore.kt`  
**Location:** `fileNameFor(trackId)`

Current implementation:

```kotlin
private fun fileNameFor(trackId: String): String =
    "${trackId.hashCode().toUInt()}_${trackId.length}.json"
```

Java/Kotlin string hashes are not unique. For example, `"Aa"` and `"BB"` have the same `hashCode()` and the same length. They therefore map to the same persisted filename.

**Impact:** One track's stored analysis can overwrite or be returned for another track ID. This can cause incorrect BPM, beat grid, key, vocal activity, and mix cue data to be used for a different track.

**Recommended correction:** Use a collision-resistant digest of the complete UTF-8 track ID (for example SHA-256) as the filename. Keep the original track ID inside the serialized record and verify it on load, so even a digest collision or stale file cannot be silently accepted. Add a regression test using `"Aa"` and `"BB"`.

This is a confirmed code-level defect; no evidence was found that a real user's stored records have collided.



### FMA-ANALYSIS-002 — ONNX session can be closed while inference is running

**Severity:** Medium (analysis reliability / lifecycle race)  
**Files:** `BeatTracker.kt`, `VocalTracker.kt`, `TrackAnalyzer.kt`

Both trackers obtain an `OrtSession` from `session()`, then invoke `session.run(...)` outside the tracker lock. Their `release()` methods acquire the lock and close the same session, but inference does not hold that lock. `TrackAnalyzer.release()` calls `shutdownNow()` and immediately calls both tracker release methods; it does not wait for an in-flight decode or inference task to finish. Therefore a service teardown can close an ONNX session after a worker has obtained it but while `run()` is still using it.

**Impact:** In-flight analysis can fail during teardown; depending on ONNX Runtime's close/run concurrency guarantees and native implementation, this may surface as a failed inference or a native lifecycle fault. No runtime crash was demonstrated in this source review.

**Recommended correction:** Make session use and close mutually exclusive (e.g. hold the same lock across `session.run()` and close, or use an explicit in-flight reference count/serialized executor lifecycle). Also make `TrackAnalyzer.release()` stop accepting work and wait for the active worker to finish before closing model sessions, with a bounded timeout and cancellation path. Add a concurrency regression test that races inference against release.


### FMA-ANALYSIS-003 — Service shutdown does not cancel an active audio decode

**Severity:** Medium (resource/lifecycle; teardown can leave expensive background work running)  
**Files:** `TrackAnalyzer.kt`, `AudioDecoder.kt`

`TrackAnalyzer.release()` calls `executor.shutdownNow()`, which interrupts the executor's active worker. However, the active decode loop in `AudioDecoder.decodeRaw()` only checks its supplied `abort()` callback at the top of each iteration. The analyzer supplies `{ stopped }`, and `stopped` only reflects whether Listen Together is currently active; it does not inspect `Thread.currentThread().isInterrupted` or another shutdown/cancellation flag.

Consequently, if the service is released while a whole-track or region decode is in progress and the user is not in a party, the worker can continue polling MediaCodec and accumulating PCM after the executor has been shut down. The subsequent model stage can also be reached unless another state check happens to abort it. This is directly supported by the source control flow; the duration and user-visible impact depend on the media and device.

**Impact:** Unneeded CPU, memory and decoder-resource use can continue after playback-service teardown. It also increases exposure to the separately recorded ONNX session close/run race if the worker proceeds into inference after teardown.

**Recommended correction:** Give the analyzer an explicit lifecycle cancellation signal (or combine the party check with thread interruption) and check it in the decode loop and between analysis stages. In `release()`, stop accepting requests, signal cancellation, await worker termination with a bounded timeout, and only then close the ONNX sessions. Add a test that releases the analyzer during a deliberately blocked/long decode and verifies prompt exit and resource cleanup.

This is a confirmed cancellation-path defect by source inspection; no device-level resource leak or crash was reproduced.

## Other observations

1. The JNI bridges are comparatively thin: they copy Java arrays into native vectors, call the relevant DSP routine, and copy results back. No native pointer is retained beyond the JNI call in the reviewed paths.
2. The mel front end checks the expected sample rate and short-input boundary before reflect-padding. Its output layout is frame-major and matches the documented Kotlin/ONNX contract.
3. The vocal front end validates the two-channel shape, equal channel lengths, expected sample rate, and short-input boundary. It writes channel/bin/frame order as documented by the Kotlin consumer.
4. The resampler rejects empty input and non-positive rates, uses a low-pass windowed-sinc kernel for downsampling, and normalizes edge windows. Non-finite rate values are not explicitly rejected; record as defensive hardening, not a confirmed production defect.
5. The ONNX callers validate availability and model input window constraints and treat unavailable analysis as a non-fatal fallback. Session lifecycle is synchronized when changing inference thread configuration.
6. The native build explicitly requests 16 KiB maximum ELF load-segment page size. This source setting alone does not prove the final APK's packaged native libraries meet all 16 KiB page-size requirements.
7. `AudioDecoder` reads decoded output as signed 16-bit PCM. The reviewed code does not branch on `MediaFormat.KEY_PCM_ENCODING` after output-format changes. Verify this against the supported Android decoder/device matrix; if any supported decoder emits PCM float or another encoding, the current short-buffer interpretation would decode samples incorrectly. This is a verification risk, not yet a confirmed defect.
8. Test-tree inspection found broad application and audio-pipeline unit tests, but no dedicated `playback/smart` test package for `AnalysisStore`, `AudioDecoder`, `TrackAnalyzer`, `BeatTracker`, or the native spectrogram wrappers in the inspected paths. Add focused tests for persistence identity, decoder output formats, cancellation, and DSP boundary conditions.


## Additional review: crossfade execution and transition planning

Reviewed `CrossfadeController.kt` transition arming, standby preparation, role handoff, queue append reconciliation, fade progression, interruption/bail, finish/retire paths, plus `TransitionPlanner.kt` standard fallback, smart mix anchors, incoming cue selection, adaptive overlap, tempo matching, and aligned transition-start calculations.

**No additional confirmed defect was added from this pass.** In particular, the inspected code:
- keeps the standby muted while arming and bails if it cannot become ready before the arm deadline;
- reconciles pure queue appends before the role swap;
- truncates the outgoing player's remaining queue after handoff to avoid it independently advancing into the incoming song;
- resets the incoming player's playback rate and both player volumes when the transition finishes;
- bounds the planned overlap and uses explicit fallback when usable analysis is absent.

These are source-level observations, not proof of audible correctness. The following still need automated or device validation: delayed/failed buffering, rapid seeks and queue edits around handoff, short incoming tracks, repeat/shuffle changes, audio-focus loss, and player errors on either side of the role swap.

## Required verification still outstanding

- Fix FMA-ANALYSIS-001 with SHA-256 naming plus stored-ID verification and a regression test.
- Build all supported Android ABIs from a clean checkout and inspect produced ELF program headers and APK packaging for 16 KiB alignment.
- Run native DSP golden-vector tests against the reference Python/Torch implementations for resampling, mel features, and vocal STFT, including edge lengths and silence.
- Exercise JNI with empty, minimum-length, malformed-rate, and large-but-valid inputs; verify pending JNI exceptions are handled and allocations fail safely.
- Verify decoder PCM encoding from `MediaFormat.KEY_PCM_ENCODING` on supported codecs; add explicit handling or fail safely for unsupported formats.
- Run ONNX inference tests on representative mono/stereo, low-sample-rate, short-window, and maximum-window media on physical devices.
- Confirm actual ONNX model input/output names and tensor shapes against the shipped model files.
- Add explicit finite-value validation for sample rate and duration at Kotlin/native boundaries and test NaN/infinity.

## Progress

**Audit progress re-baselined: 12% completed (conservative repository-scope estimate).**  
**Remaining: 88%.**

The audit remains incomplete. No production source code was modified in this review.

## Audit coverage re-baseline (2026-11-30)

A recursive Git tree inventory of the `main` branch returned **546 tracked files** (tree response not truncated): 490 under `app/`, 22 under `backend/`, 9 under `native/`, with the remainder in build configuration, CI, documentation, assets, and audit records. The previous 60%/72% figures overstated repository-wide coverage because they reflected progress within selected review areas, not the full repository. They are superseded by a conservative **12% completed / 88% pending** working estimate until a file-by-file module ledger is populated. This is not a percentage of files mechanically read; it is a scope-coverage estimate. The existing findings remain source-level findings and are not runtime-verified.
