package ca.stefanm.ibus.lib.hardwareDrivers.ports

/**
 * CardputerZero `m5ioe1` GPIO-LED switches exposed under `/sys/class/leds/<sysfsName>/brightness`
 * (or `E39_LEDS_ROOT` in QEMU/tests; #148, `e39-rpi-yocto#35`).
 */
enum class ExpansionPortSwitch(
    val sysfsName: String,
    val label: String,
    val isAdvanced: Boolean = false,
) {
    GROVE_5V("grove_5v_out", "Grove 5V Power", isAdvanced = false),
    EXT_5V("ext_5v_out", "EXT Header 5V Power", isAdvanced = false),
    GROVE_FUN("grove_fun", "Grove Function Mode", isAdvanced = true),
    EXT_USB_GPIO_FUN("ext_usb_gpio_fun", "EXT USB/GPIO Mode", isAdvanced = true);

    companion object {
        fun fromSysfsName(raw: String?): ExpansionPortSwitch? =
            entries.firstOrNull { it.sysfsName.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

/** Snapshot of all expansion port switches and which ones exist on this system (#148). */
data class ExpansionPortsState(
    val switches: Map<ExpansionPortSwitch, Boolean> = emptyMap(),
    val available: Set<ExpansionPortSwitch> = emptySet(),
) {
    fun isAvailable(portSwitch: ExpansionPortSwitch): Boolean = portSwitch in available
    fun isEnabled(portSwitch: ExpansionPortSwitch): Boolean = switches[portSwitch] == true
}
