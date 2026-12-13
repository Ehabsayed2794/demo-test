package com.estemshan.services.voice

/**
 * Pure mic-state core extracted so the behaviors the waiting room depends on
 * are provable on the JVM (no WebRTC, no Firebase):
 *
 * - [MicStateSnapshot] is the per-seat reducer behind
 *   `RtdbVoiceSignaling.observeMicStates`: one leaf event per uid in, one
 *   immutable snapshot out. It builds every snapshot through
 *   [VoiceSignalingPaths.parseMicPeers], so the production path and the
 *   tested parser are the same code.
 * - [RemoteTrackMuteController] owns the local mute-all flag and every
 *   remote track's enabled state. It structurally cannot touch the local
 *   track: no engine or local-track reference exists here.
 * - [observePeerMicStates] is the init wiring from a session to the
 *   signaling seam, with the snapshot-copy guarantee in one place.
 */
internal class MicStateSnapshot {

  private val raw = LinkedHashMap<String, Any?>()

  /**
   * Record [micOn] for [uid] (null = absent/gone) and return the new
   * immutable snapshot. Entries the parser rejects never appear.
   */
  @Synchronized
  fun put(uid: String, micOn: Boolean?): Map<String, Boolean> {
    raw[uid] = mapOf<String, Any?>(VoiceSignalingPaths.MIC_ON_CHILD to micOn)
    return VoiceSignalingPaths.parseMicPeers(raw.toMap())
  }

  /** Drop [uid] (cancelled/errored read) and return the new snapshot. */
  @Synchronized
  fun remove(uid: String): Map<String, Boolean> {
    raw.remove(uid)
    return VoiceSignalingPaths.parseMicPeers(raw.toMap())
  }
}

/**
 * Local output mute for remote tracks on THIS device only. A newly arrived
 * track immediately gets the current flag; toggling reapplies to every
 * stored track; one failing track never blocks the others.
 */
internal class RemoteTrackMuteController {

  fun interface TrackControl {
    fun setEnabled(enabled: Boolean)
  }

  private val tracks = java.util.concurrent.ConcurrentHashMap<String, TrackControl>()

  @Volatile
  var muteAllActive: Boolean = false
    private set

  /** Store [control] for [peerUid] and apply the current flag to it now. */
  fun put(peerUid: String, control: TrackControl) {
    tracks[peerUid] = control
    runCatching { control.setEnabled(!muteAllActive) }
  }

  fun setMuteAllActive(active: Boolean) {
    muteAllActive = active
    tracks.values.forEach { control ->
      runCatching { control.setEnabled(!active) }
    }
  }

  fun clear() {
    tracks.clear()
  }
}

/**
 * Observe peer mic states for a session: nothing to observe with no peers,
 * otherwise one signaling observation whose every emission is copied before
 * it reaches [onMicStates], so a signaling implementation can never mutate
 * a map the UI layer already holds.
 */
internal fun observePeerMicStates(
  signaling: DirectVoiceSignalingPort,
  roomId: String,
  peers: List<String>,
  onMicStates: (Map<String, Boolean>) -> Unit,
): AutoCloseable {
  if (peers.isEmpty()) return AutoCloseable { }
  return signaling.observeMicStates(roomId, peers) { states ->
    onMicStates(states.toMap())
  }
}
