package com.estemshan.game.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSettingsStore(var sound: Boolean = true) : SettingsStore {
  var writes = 0
  var suitOrder: HandSuitOrderPreset = HandSuitOrderPreset.STANDARD
  override var soundEnabled: Boolean
    get() = sound
    set(value) {
      sound = value
      writes++
    }
  override var suitOrderPreset: HandSuitOrderPreset
    get() = suitOrder
    set(value) {
      suitOrder = value
      writes++
    }
}

class SettingsViewModelTest {

  @Test
  fun defaultSoundIsOn() {
    val vm = SettingsViewModel(FakeSettingsStore(true))
    assertTrue(vm.soundEnabled.value)
  }

  @Test
  fun togglePersistsThroughStore() {
    val store = FakeSettingsStore(true)
    val vm = SettingsViewModel(store)
    vm.setSoundEnabled(false)
    assertEquals(false, vm.soundEnabled.value)
    assertEquals(1, store.writes)
    // A new VM over the same store restores the persisted value.
    val vm2 = SettingsViewModel(store)
    assertEquals(false, vm2.soundEnabled.value)
  }

  @Test
  fun suitOrderPresetPersistsThroughStore() {
    val store = FakeSettingsStore(true)
    val vm = SettingsViewModel(store)
    assertEquals(HandSuitOrderPreset.STANDARD, vm.suitOrderPreset.value)

    vm.setSuitOrderPreset(HandSuitOrderPreset.HEARTS_FIRST)

    assertEquals(HandSuitOrderPreset.HEARTS_FIRST, vm.suitOrderPreset.value)
    assertEquals(HandSuitOrderPreset.HEARTS_FIRST, store.suitOrderPreset)
    // A new VM over the same store restores the persisted preset.
    val vm2 = SettingsViewModel(store)
    assertEquals(HandSuitOrderPreset.HEARTS_FIRST, vm2.suitOrderPreset.value)
  }

  // Avatar-initials and label/uid display-contract tests live in
  // ProfileScreenTest / SettingsScreenTest; the truncated-uid helper they
  // used to cover was removed when the account row switched to the label.
}
