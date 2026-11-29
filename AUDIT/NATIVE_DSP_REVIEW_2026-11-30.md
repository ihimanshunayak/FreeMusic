# Free Music Audit — Native DSP/JNI Review

**Repository:** https://github.com/ihimanshunayak/FreeMusic  
**Branch reviewed:** `main`  
**Review date:** 2026-11-30 (Asia/Kolkata)  
**Status:** Source review only; not a runtime validation or final certification.

## Scope reviewed

This continuation reviewed the native audio-analysis boundary and its Kotlin callers:

- `native/analyzer/resampler.cpp`
- `native/analyzer/mel_spectrogram.cpp`
- `native/analyzer/vocal_spectrogram.cpp`
- `app/src/main/cpp/jni/analysis_jni.cpp`
- `app/src/main/cpp/jni/mel_jni.cpp`
- `app/src/main/cpp/jni/vocal_jni.cpp`
- `app/src/main/cpp/CMakeLists.txt`
- Kotlin wrappers `MelSpectrogram.kt`, `TrackFeatures.kt`, `BeatTracker.kt`, `VocalTracker.kt`
- `AudioDecoder.kt`

## Review observations

1. The JNI bridges are comparatively thin: they copy Java arrays into native vectors, call the relevant DSP routine, and copy results back. No native pointer is retained beyond the JNI call in the reviewed paths.
2. The mel front end checks the expected sample rate and short-input boundary before reflect-padding. Its output layout is frame-major and matches the documented Kotlin/ONNX contract.
3. The vocal front end validates the two-channel shape, equal channel lengths, expected sample rate, and short-input boundary. It writes channel/bin/frame order as documented by the Kotlin consumer.
4. The resampler rejects empty input and non-positive rates, uses a low-pass windowed-sinc kernel for downsampling, and normalizes edge windows. The public Kotlin guards also reject non-positive rates. Non-finite rate values are not explicitly rejected; the normal application call paths supply codec integer sample rates and fixed model rates, so this was recorded as a hardening/test consideration rather than a confirmed production defect.
5. The ONNX callers validate availability and model input window constraints and treat unavailable analysis as a non-fatal fallback. Session lifecycle is synchronized when changing inference thread configuration.
6. The native build explicitly requests 16 KiB maximum ELF load-segment page size. This source setting alone does not prove the final APK's packaged native libraries meet all 16 KiB page-size requirements; packaged artifact inspection and device/runtime verification remain outstanding.
7. The source comments document model-specific STFT conventions (window, normalization, padding, layout). This is useful, but source comments are not a substitute for golden-vector parity tests against the upstream Python/Torch reference implementation.

## New findings

No additional confirmed defect was added from this source-only pass.

## Required verification still outstanding

- Build all supported Android ABIs from a clean checkout and inspect the produced ELF program headers for 16 KiB alignment.
- Run native DSP golden-vector tests against the reference Python/Torch implementations for resampling, mel features, and vocal STFT, including edge lengths and silence.
- Exercise JNI with empty, minimum-length, malformed-rate, and large-but-valid inputs; verify pending JNI exceptions are handled and allocations fail safely.
- Run ONNX inference tests on representative mono/stereo, low-sample-rate, short-window, and maximum-window media on physical devices.
- Confirm the actual ONNX model input/output names and tensor shapes against the shipped model files, not only the wrapper assumptions.
- Add explicit `isFinite()` checks for rate and duration parameters at the Kotlin/native boundary as defensive hardening, then cover NaN and infinity in tests.

## Progress

**Audit progress: 63% completed (working estimate by reviewed areas, not file count).**  
**Remaining: 37%.**

The audit remains incomplete. No production source code was modified in this review.
