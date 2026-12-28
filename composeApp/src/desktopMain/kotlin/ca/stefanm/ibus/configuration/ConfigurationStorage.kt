package ca.stefanm.ibus.configuration

import ca.stefanm.ibus.car.platform.ConfigurablePlatform
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.bluetoothPairing.ui.CurrentDeviceViewer
import ca.stefanm.ibus.gui.menu.navigator.WindowManager
import ca.stefanm.ibus.lib.logging.Logger
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.ConfigSpec
import com.uchuhimo.konf.Item
import com.uchuhimo.konf.source.hocon
import com.uchuhimo.konf.source.hocon.toHocon
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.apache.commons.io.FileSystem
import org.apache.commons.io.FilenameUtils
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Provider

//https://github.com/russhwolf/multiplatform-settings

/**
 * Sets [item] to [value] in the HOCON [file] as it is now (re-read), keeping
 * the values other programs wrote there since this process read it.
 */
internal fun setOnFile(file: File, spec: ConfigSpec, item: Item<*>, value: Any?) {
    Config { addSpec(spec) }.from.hocon.file(file, optional = true)
        .apply { rawSet(item, value) }
        .toHocon.toFile(file)
}

@ApplicationScope
class ConfigurationStorage @Inject constructor(
    private val configurablePlatform: ConfigurablePlatform,
    private val logger : Logger
) {

    private val TAG = "ConfigurationStorage"

    companion object {
//        val homeFolder = System.getProperty("user.home")
//        val e39BaseFolder = File(homeFolder, ".e39")
        /** /var/lib/e39, or E39_CONFIG_DIR (e.g. a scratch folder for UI tests). */
        val e39BaseFolder = File(System.getenv("E39_CONFIG_DIR")?.takeIf { it.isNotBlank() } ?: "/var/lib/e39")

        /**
         * Root folder for ephemeral app caches (`{immich, matrix, mail}`):
         * `$E39_CACHE_DIR` → `$XDG_CACHE_HOME/e39` → `<user.home>/.cache/e39` → `/var/cache/e39`.
         */
        val e39CacheFolder: File = resolveCacheFolder()

        internal fun resolveCacheFolder(
            env: (String) -> String? = System::getenv,
            userHome: String? = System.getProperty("user.home"),
        ): File {
            env("E39_CACHE_DIR")?.trim()?.takeIf { it.isNotEmpty() }?.let { return File(it) }
            env("XDG_CACHE_HOME")?.trim()?.takeIf { it.isNotEmpty() }?.let { return File(it, "e39") }
            userHome?.trim()?.takeIf { it.isNotEmpty() }?.let { return File(File(it, ".cache"), "e39") }
            return File("/var/cache/e39")
        }

        /** Deterministic lowercase SHA-256 hex digest for cache keys (no regex filename sanitization). */
        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { "%02x".format(it) }
        }

        /**
         * Derives a safe single-segment filename using Apache Commons IO (`FilenameUtils` +
         * `FileSystem.toLegalFileName`) with zero regexes, falling back to [fallback] for
         * blank or dot-only names.
         */
        fun toLegalFileName(raw: String, fallback: String): String {
            val candidate = FilenameUtils.getName(raw.trim())
                .ifBlank { FilenameUtils.getName(fallback.trim()) }
                .ifBlank { "file" }
            val legal = FileSystem.getCurrent().toLegalFileName(candidate, '_').trim()
            return if (legal.isEmpty() || legal.all { it == '.' }) {
                val safeFallback = FileSystem.getCurrent()
                    .toLegalFileName(FilenameUtils.getName(fallback.trim()), '_')
                    .trim()
                if (safeFallback.isEmpty() || safeFallback.all { it == '.' }) "file" else safeFallback
            } else {
                legal
            }
        }
    }

    val configFile = File(e39BaseFolder, "config.conf")
    private val versionFile = File(e39BaseFolder, "version.conf")

    val config = Config { addSpec(E39Config) }
        .from.hocon.file(configFile, optional = true)

    val versionConfig = Config { addSpec(HmiVersion) }
        .from.hocon.file(versionFile, optional = true)

    init {
        if (!configFile.exists()) {
            config.toHocon.toFile(configFile)
        }
        config.afterSet { item, value ->
            logger.d(TAG, "Setting ${item.name} to $value")
            config.toHocon.toFile(configFile)
        }

        if (!versionFile.exists()) {
            versionConfig.toHocon.toFile(versionFile)
        }

        versionConfig.afterSet { item, value ->
            logger.d(TAG, "Setting ${item.name} to $value")
            // Others write this file too, also while the HMI runs: the
            // device's map installer (mapVersion) and the deploy tools
            // (hmiHash). Set the one item on the file as it is now rather
            // than writing back this copy from start-up over their values.
            setOnFile(versionFile, HmiVersion, item, value)
        }
    }

    /** version.conf as it is on disk now (versionConfig is as of start-up). */
    fun versionFileNow(): Config = Config { addSpec(HmiVersion) }
        .from.hocon.file(versionFile, optional = true)

    fun saveConfigAsFile(filename : String) {
        config.toHocon.toFile(File(e39BaseFolder, filename))
    }

    fun setBMBTPairedPhone(
        currentDevice: CurrentDeviceViewer.CurrentDevice
    ) {
        config[E39Config.CarPlatformConfigSpec._pairedPhone] = currentDevice.let {
            CarPlatformConfiguration.PairedPhone(
                friendlyName = it.alias,
                macAddress = it.address
                    .split(':')
                    .map { octet -> octet.toInt(16) }
            )
        }

        configurablePlatform.onNewDeviceConfiguration(
            E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(
                config
            )
        )

        configurablePlatform.run()
    }

    fun clearBMBTPairedPhone() {
        config[E39Config.CarPlatformConfigSpec._pairedPhone] = null
        configurablePlatform.onNewDeviceConfiguration(
            E39Config.CarPlatformConfigSpec.toCarPlatformConfiguration(
                config
            )
        )
    }

    fun setServiceGroupsOnStartup(
        groupNames : List<String>
    ) {
        logger.d("configurationStorage", "Saving groups to run on startup: $groupNames")
        config[E39Config.CarPlatformConfigSpec._listOfServiceGroupsOnStartup] = groupNames
    }

    fun setBrightnessCompensation(tint : Float) {
        config[E39Config.WindowManagerConfig.brightnessCompensation] = tint
    }

    fun setBluetoothAudioRole(role : String) {
        config[E39Config.AudioConfig.bluetoothRole] = role
    }

    fun fwVersionAsFlow() : Flow<String> {

        val sharedFlow = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 20, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        val handler = versionConfig.afterSet { item, value ->
                sharedFlow.tryEmit(versionConfig[HmiVersion.fwHash])
        }

        return sharedFlow.onStart {
            sharedFlow.tryEmit(versionConfig[HmiVersion.fwHash])
        }.onCompletion { handler.cancel() }
    }
}