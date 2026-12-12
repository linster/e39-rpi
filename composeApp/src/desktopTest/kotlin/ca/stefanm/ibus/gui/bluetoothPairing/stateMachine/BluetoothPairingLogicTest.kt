package ca.stefanm.ibus.gui.bluetoothPairing.stateMachine

import ca.stefanm.ibus.lib.logging.SilentLogger
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class BluetoothPairingLogicTest {

    private class FakeBluetoothDevice(
        override var isPaired: Boolean = false,
        override var isTrusted: Boolean = false,
        override var isConnected: Boolean = false,
        private val onPair: (FakeBluetoothDevice) -> Unit = { it.isPaired = true },
        private val onConnect: (FakeBluetoothDevice) -> Unit = { it.isConnected = true },
        private val onDisconnect: (FakeBluetoothDevice) -> Unit = { it.isConnected = false },
    ) : BluetoothDeviceOps {
        val calls = mutableListOf<String>()

        override fun pair() {
            calls += "pair"
            onPair(this)
        }

        override fun connect() {
            calls += "connect"
            onConnect(this)
        }

        override fun disconnect() {
            calls += "disconnect"
            onDisconnect(this)
        }
    }

    @Test
    fun justWorksSpeakerIsPairedTrustedAndConnected() {
        val speaker = FakeBluetoothDevice(isPaired = false, isTrusted = false, isConnected = false)

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("pair", "connect"), speaker.calls)
        assertTrue(speaker.isPaired)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }

    @Test
    fun freshPairStillCallsConnectWhenBluezHoldsPairingAclOpen() {
        // BlueZ keeps Connected=true on the temporary pairing ACL right when Pair() returns,
        // before any A2DP profile is connected. We must still call connect() so profiles come up.
        val speaker = FakeBluetoothDevice(
            isPaired = false,
            isTrusted = false,
            isConnected = false,
            onPair = {
                it.isPaired = true
                it.isConnected = true
            },
        )

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("pair", "connect"), speaker.calls)
        assertTrue(speaker.isPaired)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }

    @Test
    fun alreadyPairedUntrustedConnectedSpeakerDoesNotRePairOrDisconnect() {
        val speaker = FakeBluetoothDevice(
            isPaired = true,
            isTrusted = false,
            isConnected = true,
            onPair = { throw DBusExecutionException("Page Timeout") },
        )

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(emptyList<String>(), speaker.calls)
        assertTrue(speaker.isPaired)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }

    @Test
    fun alreadyPairedDisconnectedSpeakerSkipsPairTrustsAndConnects() {
        val speaker = FakeBluetoothDevice(
            isPaired = true,
            isTrusted = false,
            isConnected = false,
            onPair = { throw DBusExecutionException("Page Timeout") },
        )

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("connect"), speaker.calls)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }

    @Test
    fun failedPairOnUnpairedDeviceDisconnectsAndDoesNotTrustOrConnect() {
        val speaker = FakeBluetoothDevice(
            isPaired = false,
            isTrusted = false,
            isConnected = false,
            onPair = { throw DBusExecutionException("Authentication Failed") },
        )

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("pair", "disconnect"), speaker.calls)
        assertFalse(speaker.isPaired)
        assertFalse(speaker.isTrusted)
        assertFalse(speaker.isConnected)
    }

    @Test
    fun failedConnectAfterPairKeepsDevicePairedAndTrusted() {
        val speaker = FakeBluetoothDevice(
            isPaired = false,
            isTrusted = false,
            isConnected = false,
            onConnect = { throw DBusExecutionException("br-connection-create-socket") },
        )

        pairAndConnectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("pair", "connect"), speaker.calls)
        assertTrue(speaker.isPaired)
        assertTrue(speaker.isTrusted)
        assertFalse(speaker.isConnected)
    }

    @Test
    fun connectBluetoothDeviceSkipsRedundantConnectWhenAlreadyConnected() {
        val speaker = FakeBluetoothDevice(
            isPaired = true,
            isTrusted = false,
            isConnected = true,
            onConnect = { throw DBusExecutionException("le-connection-abort-by-local") },
        )

        connectBluetoothDevice(speaker, SilentLogger)

        assertEquals(emptyList<String>(), speaker.calls)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }

    @Test
    fun connectBluetoothDeviceTrustsAndConnectsPairedDisconnectedSpeaker() {
        val speaker = FakeBluetoothDevice(isPaired = true, isTrusted = false, isConnected = false)

        connectBluetoothDevice(speaker, SilentLogger)

        assertEquals(listOf("connect"), speaker.calls)
        assertTrue(speaker.isTrusted)
        assertTrue(speaker.isConnected)
    }
}
