package com.estemshan.game.ui.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The production wiring between the session's mic callback and the handle
 * flow the view model collects: the exact seam where a copy-paste mistake
 * (updating a different flow than the exposed one) would silently kill the
 * waiting-room mic icons while every view-model test stayed green.
 */
class PeerMicFlowBridgeTest {

  @Test
  fun startsEmpty() {
    assertEquals(emptyMap<String, Boolean>(), PeerMicFlowBridge().flow.value)
  }

  @Test
  fun emissionsLandInTheExposedFlowAsCopies() {
    val bridge = PeerMicFlowBridge()
    val source = mutableMapOf<String, Boolean>("peer-a" to true)

    bridge.onMicStates(source)
    source["peer-a"] = false
    source["peer-b"] = true

    assertEquals(mapOf("peer-a" to true), bridge.flow.value)
  }

  @Test
  fun theExposedFlowInstanceNeverChangesAcrossEmissions() {
    val bridge = PeerMicFlowBridge()
    val exposed = bridge.flow

    bridge.onMicStates(mapOf("peer-a" to true))
    bridge.onMicStates(emptyMap())

    assertSame(exposed, bridge.flow)
    assertEquals(emptyMap<String, Boolean>(), bridge.flow.value)
  }
}
