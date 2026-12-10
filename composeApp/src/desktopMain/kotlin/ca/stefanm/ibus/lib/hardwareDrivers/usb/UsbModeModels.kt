package ca.stefanm.ibus.lib.hardwareDrivers.usb

/** CardputerZero USB-C port operating mode (#144, `e39-rpi-yocto#31`). */
enum class UsbPortMode(
    val wireToken: String,
    val label: String,
    val chipLabel: String?,
) {
    HOST("host", "USB Host", null),
    GADGET_ETHERNET("gadget-ethernet", "USB Device (Ethernet / SSH)", "ETH"),
    GADGET_STORAGE("gadget-storage", "USB Device (Mass Storage)", "USB");

    companion object {
        fun fromWireToken(raw: String?): UsbPortMode? = when (raw?.trim()?.lowercase()) {
            "host" -> HOST
            "gadget-ethernet", "ethernet", "gadget_ethernet" -> GADGET_ETHERNET
            "gadget-storage", "storage", "gadget_storage" -> GADGET_STORAGE
            else -> null
        }
    }
}

/** Snapshot of USB-C mode state parsed from `/var/lib/e39rpi-usb-mode/state` or simulated (#144). */
data class UsbModeStatus(
    val mode: UsbPortMode = UsbPortMode.HOST,
    val usb0Ip: String? = null,
    val vbus5vEnabled: Boolean = true,
    val simulated: Boolean = false,
    val busy: Boolean = false,
    val lastError: String? = null,
) {
    val isGadget: Boolean get() = mode != UsbPortMode.HOST

    companion object {
        fun parseStateFile(text: String): UsbModeStatus {
            val map = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
                .associate { line ->
                    val idx = line.indexOf('=')
                    line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                }
            val mode = UsbPortMode.fromWireToken(map["mode"]) ?: UsbPortMode.HOST
            val ip = map["usb0_ip"]?.takeIf { it.isNotBlank() }
            val vbus = map["vbus_5v"]?.let { it == "1" || it.equals("true", ignoreCase = true) }
                ?: (mode == UsbPortMode.HOST)
            val sim = map["simulated"]?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: false
            return UsbModeStatus(
                mode = mode,
                usb0Ip = ip,
                vbus5vEnabled = vbus,
                simulated = sim,
            )
        }
    }
}
