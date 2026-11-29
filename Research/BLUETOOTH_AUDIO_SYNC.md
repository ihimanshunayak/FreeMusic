# Bluetooth Audio Sync — Research & Implementation Plan

**Project:** Free Music  
**Status:** Research/design only; no production code changed  
**Date:** 2026-11-29

## 1. Goal and scope

Add **Bluetooth Sync**: one Android phone running Free Music acts as Host; nearby phones running Free Music join as Receivers. The Host sends its app audio stream and playback timeline directly over Bluetooth. Each Receiver decodes and plays the stream through its own speaker or connected output.

Requirements:
- No cloud/server/backend room or internet dependency.
- One Host to multiple nearby Free Music phones (MVP starts with one Receiver).
- Play, pause, seek, track change and group stop controlled by Host.
- Receivers remain synchronized within measurable real-world limits.
- Separate from ordinary Bluetooth headphone routing and from the existing server-backed Listen Together feature.
- No chat UI; this is app-to-app audio sharing.

This is not ordinary A2DP routing. A second phone must run Free Music and act as an application-level receiver. Do not promise zero latency or perfect synchronization: radio scheduling, device buffers, audio hardware and Android background policies vary.

## 2. Technical feasibility and recommended transport

### MVP: Bluetooth Classic RFCOMM

Android exposes RFCOMM through BluetoothServerSocket and BluetoothSocket. RFCOMM is a connection-oriented byte stream (SPP-style) with server/client APIs and is suitable for continuous app-to-app data transfer. Use a framed protocol over its input/output streams.

**Recommendation:** RFCOMM for the first audio-data and control transport. Do not use BLE GATT as the continuous music payload pipe; GATT is better suited to discovery, small control messages and device state.

### BLE and LE Audio

BLE may later help with discovery/advertising and small control messages. Android 12+ requires runtime Nearby Devices permissions for scanning, advertising and connecting; older Android versions have legacy permission/location differences.

Android 13 introduced built-in LE Audio support, including documented synchronized sharing/broadcast use cases. However, support depends on phone hardware, Bluetooth stack, OS build and exposed capabilities. LE Audio broadcast/Auracast should be a future optional experiment after a device capability matrix and physical-device proof of concept—not an MVP dependency.

### Why not A2DP?

A2DP is conventional Bluetooth media routing to sinks such as headphones and speakers. A second Android phone is not universally exposed as a generic A2DP sink controllable by third-party apps. This feature needs an app-level receiver protocol, so RFCOMM is the controllable first route.

| Technology | Intended role | Decision |
|---|---|---|
| Bluetooth Classic RFCOMM | Continuous app-to-app byte stream | MVP audio + control |
| BLE GATT | Discovery and small messages | Optional later |
| LE Audio broadcast | Compatible LE Audio receivers | Future research |
| A2DP | Headphones/speakers | Not phone-to-phone app protocol |
| Internet/WebSocket | Remote server sync | Out of scope |
| Wi-Fi Direct | Higher-throughput local transport | Only if scope later permits |

## 3. Proposed architecture

    Host Free Music
       -> existing playback pipeline
       -> PCM frame tap
       -> Opus encoder
       -> packet framing / sequence numbers
       -> RFCOMM peer connections
       -> Receiver packet parser
       -> bounded jitter buffer
       -> Opus decoder
       -> Android AudioTrack / local speaker

Control and clock-sync messages travel over the same peer connection initially.

Core components (adapt names after repository inspection):
1. BluetoothSyncManager — feature lifecycle, Host/Receiver role and session state.
2. BluetoothDiscovery — nearby peer discovery and explicit join UX.
3. BluetoothHostServer — secure RFCOMM listener and accept loop.
4. BluetoothReceiverClient — connect and negotiate with Host.
5. BluetoothPeerConnection — per-peer read/write loops, heartbeat and disconnect handling.
6. SyncProtocol — versioned message schema and validation.
7. ClockSynchronizer — per-Receiver clock offset and RTT estimates.
8. AudioFrameEncoder / AudioFrameReceiver — audio frame encode/decode path.
9. JitterBuffer — bounded buffering and underrun handling.
10. SynchronizedAudioOutput — schedule decoded audio against shared timeline.
11. BluetoothSyncForegroundService — user-visible active session and persistent Stop notification.

Keep transport, clock, protocol and audio codec modules separate so each can be tested independently.

## 4. User workflow

### Host
1. From Now Playing, tap “Play on nearby phones” (working label).
2. Explain the feature and request Bluetooth permissions.
3. Tap “Create Bluetooth Group”.
4. Start secure RFCOMM server; display Host name and join/pair confirmation.
5. Nearby Receivers request to join; Host explicitly accepts.
6. Show connected Receiver list.
7. Send audio frames and timeline/control messages.
8. Host play/pause/seek/next/previous actions update Receivers.
9. Host can remove a Receiver or end the group.
10. Ending the session stops receivers and closes sockets.

### Receiver
1. Tap “Join Bluetooth Group”.
2. Request permissions only when required.
3. Discover nearby Free Music Hosts.
4. Select Host and confirm joining.
5. Connect; negotiate protocol/codec; synchronize clocks.
6. Buffer frames, then start at the agreed future timestamp.
7. Periodically report buffer health and drift.
8. On disconnect, pause or use a short, explicit reconnect policy; never silently continue indefinitely out of sync.
9. Allow Receiver to leave at any time.

UI states: Not connected, Searching, Host found, Join pending, Connecting, Synchronizing, Buffering, Playing in sync, Reconnecting, Connection lost, Host ended, Unsupported device, Permission denied.

## 5. Audio transport

Host path: Free Music playback pipeline → decoded PCM frames → Opus encoder → framed RFCOMM stream.

Receiver path: RFCOMM → parser → jitter buffer → Opus decoder → AudioTrack.

The exact integration point must be identified by tracing the current Media3/ExoPlayer playback and audio-sink path. Do not capture the device's entire system output. Share only audio from Free Music's own playback pipeline that the app is authorized and technically able to provide.

### Codec

Evaluate Opus first, subject to dependency, native-build, ABI, license and maintenance review. It is designed for real-time audio and is substantially more bandwidth-efficient than raw PCM. Test 96–160 kbit/s stereo as starting values, with lower bitrate or mono fallback based on real-device measurements. These are experiment values, not guaranteed Bluetooth throughput.

Raw 44.1 kHz, 16-bit stereo PCM requires about 1.411 Mbit/s before transport overhead, so it should not be the default.

### Frame rules
- Test 10 ms and 20 ms audio frames.
- Include stream/session ID, monotonically increasing sequence number and media presentation timestamp.
- RFCOMM is a byte stream: one read is not one message. Implement explicit framing and exact-length reads.
- Enforce maximum frame size and bounded queues/buffers.
- Handle missing/corrupt frames with concealment or controlled silence; do not block playback.
- Keep encoding, socket I/O and decoding off the UI thread.

### Rights and capture boundary

Android playback capture is constrained by user consent, permissions, audio usage and capture policy. Do not assume arbitrary third-party app audio can be captured. Do not bypass DRM, access controls, provider terms or copyright restrictions. A local Bluetooth transport does not change content rights.

## 6. Synchronization design

Host is the single timeline authority. Do not tell each Receiver to “play now” when a command arrives; packet arrival times differ.

### Clock estimation

Use a four-timestamp ping/pong:
- Receiver sends at local time t0.
- Host receives at t1 and replies at t2.
- Receiver receives at t3.

RTT = (t3 - t0) - (t2 - t1)

Host-minus-Receiver clock offset = ((t1 - t0) + (t2 - t3)) / 2

Collect multiple samples, prefer low-RTT samples, smooth the estimate and periodically resample. Use a monotonic clock for playback scheduling, not wall-clock time.

### Shared state

Host state should contain:
- Session and stream IDs.
- Playback state and media position.
- Host monotonic timestamp at which that position is valid.
- Playback speed.
- Codec, sample rate and channel configuration.
- Scheduled start timestamp for start/resume.

Each Receiver maps Host time to its local clock using the estimated offset and computes the target playhead.

### Start/resume protocol

1. Host selects a future start time; test 500–1000 ms initially.
2. Host sends PREPARE with stream metadata and target timestamp.
3. Receivers allocate decoder/buffer and reply READY.
4. Host sends COMMIT_START with the common timestamp.
5. Receivers schedule local output for that timestamp.
6. Host sends frames early enough to fill the jitter buffer.

A late Receiver should join at a later safe sync point rather than delaying the whole group.

### Drift correction

Compare Receiver playhead with Host-predicted playhead:
- Small drift: bounded, subtle resampling/rate correction.
- Medium drift: controlled time-stretch or small correction at a safe boundary.
- Large drift: rebuffer and resynchronize at a future timestamp.

Avoid repeated hard seeks; they cause audible artifacts. Record drift, correction magnitude and underruns.

### Initial targets to validate (not promises)

| Metric | Initial target |
|---|---:|
| Audible Host/Receiver start skew | ≤100 ms on tested devices |
| Steady-state drift | ≤50 ms where hardware/link permit |
| Join-to-playing | ≤5 seconds on stable link |
| MVP Receiver count | 1, then 2 after testing |
| Soak test | 30 minutes without runaway latency |

Actual results must be measured across models, Android versions, distance, interference and battery states.

## 7. Bluetooth permissions, security and lifecycle

The repository currently targets SDK 36 and already declares BLUETOOTH_CONNECT for an output-picker use case. The feature may also need:
- BLUETOOTH_SCAN for discovery.
- BLUETOOTH_ADVERTISE if Host advertises itself.
- BLUETOOTH_CONNECT for connecting/communicating.
- Legacy BLUETOOTH / BLUETOOTH_ADMIN capped at API 30, as applicable.
- Runtime permission handling and graceful denial states.

Do not add permissions blindly. Confirm the chosen discovery flow first. If scan results are not used to derive location, follow Android's neverForLocation guidance where applicable and test its filtering implications.

Security:
- Prefer system-mediated pairing/companion-device flow where appropriate; otherwise use explicit discovery and secure RFCOMM.
- Use a stable app-specific service UUID.
- Never trust device name or MAC address as identity.
- Require explicit join confirmation.
- Negotiate a fresh random session token and bind it to the connection/session.
- Reject stale sessions, malformed lengths, unsupported protocol versions and replayed controls.
- Never log long-lived secrets.
- Limit peers, packet sizes, queue depth and connection attempts.
- Close sockets/resources immediately on leave/end.

Use an appropriate foreground service for an active user-visible media-sharing session, with a persistent notification and Stop action. Verify service type declarations and target-SDK restrictions. Do not rely on an Activity or an unbounded coroutine to keep the connection alive.

## 8. Protocol v1 proposal

Use a versioned binary envelope for audio; JSON can help debug early control messages.

Envelope fields: magic, protocolVersion, messageType, flags, payloadLength, sessionId, sequence, payload.

Because RFCOMM is a stream, parser must read a fixed header, validate payloadLength against a strict maximum, then read exactly that payload.

Control messages:
- HELLO / HELLO_ACK — protocol/app version and codec capabilities.
- JOIN_REQUEST / JOIN_ACCEPT / JOIN_REJECT.
- PING / PONG.
- PREPARE_STREAM / READY / START.
- PAUSE / SEEK / STOP / TRACK_CHANGED.
- HEARTBEAT / BUFFER_REPORT.
- LEAVE / ERROR.

Audio messages carry sequence, presentation timestamp, duration/sample count, codec flags and encoded payload. Validate all fields before enqueueing.

## 9. Failure behavior

| Failure | Expected behavior |
|---|---|
| Bluetooth disabled | Explain and offer system enable flow |
| Permission denied | Disable feature gracefully; no crash |
| Host disappears | Pause Receiver and show Host lost |
| One Receiver disconnects | Remove only that Receiver |
| Buffer underrun | Conceal/drop safely, report and rebuffer |
| Clock estimate poor | Delay start or mark unsynchronized |
| Codec unsupported | Negotiate fallback or reject clearly |
| Track changes | New stream ID and prepare/commit |
| Mid-song join | Buffer and join at scheduled current position |
| Process killed | End cleanly; no phantom peer |
| Malformed packet | Reject connection and log sanitized diagnostic |
| Capacity reached | Reject new join with clear message |

## 10. Phased implementation plan

### Phase 0 — Repository investigation (before coding)
1. Trace source resolver → Media3/ExoPlayer → audio sink.
2. Find a safe decoded-PCM tap point that does not break normal playback.
3. Check custom AudioProcessor/audio-sink extension options.
4. Inspect foreground media service and notification lifecycle.
5. Inspect dependencies, minSdk 26 compatibility and native C++ build.
6. Record baseline CPU, memory, battery and audio latency.
7. Review codec dependency licenses and ABI/build maintenance.

Deliverable: note with exact integration classes/files and test devices.

### Phase 1 — Bluetooth proof of concept (no audio)
1. Isolated Bluetooth module.
2. Secure RFCOMM Host server and one Receiver client.
3. HELLO, PING/PONG and HEARTBEAT.
4. Test screen for connection state, RTT and clock offset.
5. Test disconnect, reconnect, permission denial and Bluetooth-off.

Exit: two physical phones exchange versioned messages for 30 minutes.

### Phase 2 — One-way audio prototype
1. Add Opus after dependency/license review.
2. Stream generated test audio, not copyrighted source content.
3. Implement framing, bounded queue and jitter buffer.
4. Decode and play via AudioTrack.
5. Measure bitrate, CPU, underruns, battery and quality.

Exit: one Host streams test audio to one Receiver for 30 minutes without unbounded latency.

### Phase 3 — Synchronization
1. Clock-offset estimation and scheduled start.
2. Play, pause, resume, seek and stop.
3. Drift telemetry and bounded correction.
4. Latency tests across distance/interference.

Exit: meet or document Section 6 targets on a defined device matrix.

### Phase 4 — Integrate Free Music playback
1. Connect PCM tap to actual playback pipeline.
2. Handle source changes, crossfade, Automix, playback speed and seek.
3. Preserve ordinary local playback when Sync is off.
4. Define supported/unsupported source types, local files and offline behavior.
5. Confirm terms/rights per source.

Exit: supported tracks play on Host and Receiver without regressions.

### Phase 5 — Multi-receiver UX
1. Scale from one to two Receivers, then test more.
2. Measure Host CPU, encoding and Bluetooth throughput.
3. Add peer list, join approval, remove peer and group stop.
4. Test mixed Android versions/OEMs.
5. Publish a tested maximum peer count.

### Phase 6 — Release hardening
- Unit tests for protocol parser, clock math, state machine and jitter buffer.
- Physical-device instrumentation tests.
- Fuzz malformed lengths and message ordering.
- Background, screen-off, battery saver and process-death tests.
- Privacy disclosure, session notification and feature flag/kill switch.
- Document known limitations and supported device matrix.

## 11. Test matrix and telemetry

Test Android 8/9 where dependencies allow, 10/11 legacy permission path, 12/13 Nearby Devices permissions, and 14/15/16+; test Samsung, Pixel, Xiaomi/Redmi and OnePlus devices. Test same-model and mixed-model pairs, one/two Receivers, screen on/off, background, battery saver, calls, Bluetooth toggles, 1/5/10 m and obstructed conditions. Run 30-minute and 2-hour soak tests. Exercise seek, track change, crossfade and Automix.

Record RSSI where available, RTT, clock offset, estimated skew, bitrate, buffer depth, underruns, reconnects, CPU, memory and battery drain.

## 12. Risks and limitations

1. Bluetooth throughput varies by phone, distance, interference and concurrent radio use.
2. OEM discovery, connection concurrency and background behavior differ.
3. Multiple Receivers increase Host load; start with one.
4. PCM integration is the hardest part; it must not break Media3, crossfade or gapless playback.
5. Socket timestamps cannot perfectly predict acoustic output latency; measure end-to-end skew.
6. Phone speakers and hardware have different output latency.
7. LE Audio is not universal.
8. Encoding/transmission may materially affect battery and thermals.
9. Content rights and source-provider terms still apply.

## 13. MVP definition

- One Host + one Receiver.
- Free Music installed on both phones.
- Secure RFCOMM.
- Opus test stream first, then app playback.
- Play, pause, seek and stop.
- Clock sync and bounded jitter buffer.
- Foreground notification while sharing.
- No chat, cloud or server dependency.
- No promise of unlimited receivers or zero latency.

Expand only after one-to-one passes physical-device tests.

## 14. Suggested package layout

Adapt to actual project conventions after inspection; do not create these files blindly.

    app/src/main/java/com/ihimanshunayak/freemusic/
      connectivity/bluetoothsync/
        BluetoothSyncManager.kt
        BluetoothDiscovery.kt
        BluetoothHostServer.kt
        BluetoothReceiverClient.kt
        BluetoothPeerConnection.kt
        SyncProtocol.kt
        ClockSynchronizer.kt
        SyncSessionState.kt
        AudioFrameEncoder.kt
        AudioFrameReceiver.kt
        JitterBuffer.kt
        SynchronizedAudioOutput.kt
        BluetoothSyncForegroundService.kt
        model/
          SyncMessage.kt
          PeerInfo.kt
          StreamFormat.kt

## 15. Official technical references

1. Android Bluetooth overview — https://developer.android.com/develop/connectivity/bluetooth
2. Bluetooth permissions — https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
3. Bluetooth setup — https://developer.android.com/develop/connectivity/bluetooth/setup
4. BluetoothSocket / RFCOMM — https://developer.android.com/reference/android/bluetooth/BluetoothSocket
5. BluetoothServerSocket — https://developer.android.com/reference/android/bluetooth/BluetoothServerSocket
6. Bluetooth LE Audio — https://developer.android.com/develop/connectivity/bluetooth/ble-audio/overview
7. Android audio routing — https://developer.android.com/media/routing
8. AOSP combined audio routing — https://source.android.com/docs/core/audio/combined-audio-routing
9. Playback capture limitations — https://developer.android.com/media/platform/av-capture
10. Opus — https://opus-codec.org/
11. Opus RFC 6716 — https://www.rfc-editor.org/rfc/rfc6716

## 16. Engineering recommendation

Build this as a peer-to-peer Bluetooth audio streaming and synchronization system—not Bluetooth chat and not a server-backed party. Start with RFCOMM + Opus + Host clock + scheduled playback. Prove the transport and sync on two physical Android phones before integrating Free Music's playback engine. Treat LE Audio/Auracast as separate future research.

**No production code has been changed by this document.** Next task: Phase 0, inspect the actual playback pipeline and identify the correct PCM integration point.
