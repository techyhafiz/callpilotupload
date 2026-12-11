/*
 * Adapted from ShizuCallRecorder (https://github.com/kitsumed/ShizuCallRecorder),
 * Copyright (C) 2026-present kitsumed (Med), GPL-3.0-or-later with Section 7 additional terms.
 * Modified for Phonexa (2026-11-11): reduced to the recording calls (log callback, app-op and role granting removed).
 */
package com.callpilot.phone.recorder;

import android.os.ParcelFileDescriptor;

interface IShellService {
    /**
     * Starts the scrcpy-server audio capture pipeline in the shell process.
     * Returns the read end of the audio pipe, or null on failure.
     */
    ParcelFileDescriptor startRecording(String audioSource, String audioCodec, int audioBitRate, String serverPath) = 1;

    /** Stops the capture pipeline and releases its resources. */
    void stopRecording() = 2;

    /** Returns true if AudioManager reports PSTN call audio interception is supported. */
    boolean isCallAudioInterceptable() = 3;

    /** Starts the full-duplex AI call audio bridge on the given abstract socket name. */
    boolean startAiCallBridge(String socketName) = 4;

    /** Stops the full-duplex AI call audio bridge and restores microphone mute state. */
    void stopAiCallBridge() = 5;

    /** Flushes queued TX uplink audio immediately (~3 ms) for caller barge-in. */
    void flushAiTxAudio() = 6;

    /** Mutes or unmutes the physical handset microphone via IAudioService. */
    void setPhysicalMicMuted(boolean muted) = 7;

    /** Called by Shizuku to destroy the user service. Must terminate the shell process. */
    void destroy() = 16777114;
}
