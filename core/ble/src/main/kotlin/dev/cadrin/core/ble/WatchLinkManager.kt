package dev.cadrin.core.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.CuratedStoreCatalog
import dev.cadrin.core.model.CuratedWatchApp
import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.LoaderSummary
import dev.cadrin.core.model.WatchError
import dev.cadrin.core.model.WatchErrorKind
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchIdentity
import dev.cadrin.core.model.WatchInputEvent
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.protocol.AppPackageInstaller
import dev.cadrin.core.protocol.AppSlotController
import dev.cadrin.core.protocol.ChannelSession
import dev.cadrin.core.protocol.InstallException
import dev.cadrin.core.protocol.LoaderInspector
import dev.cadrin.core.protocol.ProtocolException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class WatchLinkManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionHelper: BluetoothPermissionHelper,
    private val companionAssociation: WatchCompanionAssociation,
    private val repository: WatchRepository,
    private val rpcBridge: WatchRpcBridge,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _discoveredWatches = MutableStateFlow<List<WatchIdentity>>(emptyList())
    val discoveredWatches: StateFlow<List<WatchIdentity>> = _discoveredWatches.asStateFlow()

    private val _bluetoothEnabled = MutableStateFlow(readAdapterEnabled())
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

    private val _incomingWatchEvents = MutableSharedFlow<ByteArray>(extraBufferCapacity = 32)
    val incomingWatchEvents: SharedFlow<ByteArray> = _incomingWatchEvents.asSharedFlow()

    private val _lastPushedWristFrames = MutableStateFlow<List<String>>(emptyList())
    val lastPushedWristFrames: StateFlow<List<String>> = _lastPushedWristFrames.asStateFlow()

    private val _lastRpcEventSummary = MutableStateFlow<String?>(null)
    val lastRpcEventSummary: StateFlow<String?> = _lastRpcEventSummary.asStateFlow()

    @Volatile
    private var activeQueue: GattOperationQueue? = null

    @Volatile
    private var activeSession: ChannelSession? = null

    @Volatile
    private var lastConnectedDevice: BluetoothDevice? = null

    @Volatile
    private var activeScanCallback: ScanCallback? = null

    private val installInProgress = AtomicBoolean(false)

    private var scanTimeoutJob: Job? = null
    private var keepAliveJob: Job? = null
    private var eventPumpJob: Job? = null
    private var reconnectJob: Job? = null

    private val adapterReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            val enabled = state == BluetoothAdapter.STATE_ON
            _bluetoothEnabled.value = enabled
            if (!enabled) {
                val current = _connectionState.value
                if (current is ConnectionState.Connected && !current.isDemoMode) {
                    teardownTransport()
                    _connectionState.value = ConnectionState.Failed(
                        WatchError(WatchErrorKind.BLUETOOTH_OFF, "Bluetooth was turned off"),
                    )
                }
            } else {
                val device = lastConnectedDevice
                if (device != null && _connectionState.value is ConnectionState.Failed) {
                    scheduleReconnect(device)
                }
            }
        }
    }

    init {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(adapterReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(adapterReceiver, filter)
        }
    }

    fun refreshBluetoothState(): BluetoothPermissionState {
        val state = permissionHelper.currentState()
        _bluetoothEnabled.value = state.isBluetoothEnabled
        return state
    }

    fun autoConnectIfPaired() {
        if (_connectionState.value !is ConnectionState.Disconnected) return
        if (!permissionHelper.hasConnectPermission() || !readAdapterEnabled()) return
        scope.launch {
            if (_connectionState.value !is ConnectionState.Disconnected) return@launch
            val recentMac = repository.findMostRecentWatch()?.macAddress ?: return@launch
            android.util.Log.i(BLE_INSTALL_TAG, "Auto-reconnecting to paired watch $recentMac")
            connectToAddress(recentMac)
        }
    }

    @SuppressLint("MissingPermission")
    fun listBondedWatchCandidates(): List<WatchIdentity> {
        if (!permissionHelper.hasConnectPermission()) return emptyList()
        val adapter = bluetoothAdapter() ?: return emptyList()
        return runCatching {
            adapter.bondedDevices
                .orEmpty()
                // Dual-mode watches create separate BR/EDR and LE bonds — always skip classic-only entries
                .filter { it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC }
                .filter { WatchCompanionAssociation.matchesWatchName(it.name) }
                .map { device -> device.toIdentity(bonded = true) }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun startScan(durationMs: Long = 10_000L) {
        val permState = refreshBluetoothState()
        if (!permState.allRequiredGranted) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.PERMISSION_MISSING, "Bluetooth permissions are required to scan"),
            )
            return
        }
        if (!permState.isBluetoothEnabled) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.BLUETOOTH_OFF, "Turn on Bluetooth to find your watch"),
            )
            return
        }

        stopScan()
        val bonded = listBondedWatchCandidates()
        val seen = LinkedHashMap<String, WatchIdentity>()
        bonded.forEach { seen[it.idHash] = it }
        _discoveredWatches.value = seen.values.toList()
        _connectionState.value = ConnectionState.Scanning

        val scanner = bluetoothAdapter()?.bluetoothLeScanner
        if (scanner == null) {
            if (seen.isEmpty()) {
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.WATCH_NOT_FOUND, "BLE scanner unavailable"),
                )
            }
            return
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = result.scanRecord?.deviceName ?: device.name
                if (!WatchCompanionAssociation.matchesWatchName(name)) return
                val identity = WatchIdentity(
                    idHash = WatchRepository.hashAddress(device.address),
                    displayName = name ?: "CMF Watch",
                    hardwareModel = WatchHardwareModel.fromAdvertisedName(name),
                    macAddress = device.address,
                    isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                )
                if (seen.put(identity.idHash, identity) == null) {
                    _discoveredWatches.value = seen.values.toList()
                }
            }

            override fun onScanFailed(errorCode: Int) {
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.GATT_FAILURE, "BLE scan failed (code $errorCode)", errorCode),
                )
            }
        }
        activeScanCallback = callback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            scanner.startScan(emptyList(), settings, callback)
        }.onFailure { err ->
            activeScanCallback = null
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.GATT_FAILURE, err.message),
            )
            return
        }

        scanTimeoutJob = scope.launch {
            delay(durationMs)
            stopScan()
            if (_connectionState.value is ConnectionState.Scanning && _discoveredWatches.value.isEmpty()) {
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.WATCH_NOT_FOUND, "No watch found nearby. Keep the watch screen awake and retry."),
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        if (permissionHelper.hasScanPermission()) {
            runCatching { bluetoothAdapter()?.bluetoothLeScanner?.stopScan(cb) }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToAddress(macAddress: String) {
        if (!permissionHelper.hasConnectPermission()) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.PERMISSION_MISSING, "Bluetooth Connect permission required"),
            )
            return
        }
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.BLUETOOTH_OFF, "Turn on Bluetooth to connect"),
            )
            return
        }
        val device = runCatching { adapter.getRemoteDevice(macAddress) }.getOrNull()
        if (device == null) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.WATCH_NOT_FOUND, "Invalid Bluetooth device address"),
            )
            return
        }
        connectToDevice(device)
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(device: BluetoothDevice) {
        stopScan()
        reconnectJob?.cancel()
        reconnectJob = null
        scope.launch {
            connectInternal(device)
        }
    }

    /**
     * Enters a realistic simulated Watch Pro 2 link for testing, UI previewing,
     * and Google Play review without requiring physical watch hardware.
     */
    fun connectDemoMode() {
        stopScan()
        reconnectJob?.cancel()
        reconnectJob = null
        teardownTransport()
        scope.launch {
            val demoIdentity = WatchIdentity(
                idHash = DEMO_WATCH_ID_HASH,
                displayName = "Watch Pro 2 · Demo",
                hardwareModel = WatchHardwareModel.WATCH_PRO_2,
                macAddress = null,
                isBonded = true,
            )
            val demoLoader = LoaderSummary(
                stubVersion = 8L,
                abiMinor = 2,
                hardwareModel = WatchHardwareModel.WATCH_PRO_2,
                loaderCrc = 0x4A91F2C0L,
                apps = listOf(
                    InstalledAppSlot(slot = 0, packageName = "OpenCode", versionCode = 7L, imageCrc = 0x11AB04E2L),
                    InstalledAppSlot(slot = 1, packageName = "Vector Nav", versionCode = 121L, imageCrc = 0x22CD9011L),
                    InstalledAppSlot(slot = 2, packageName = "Raster Pong", versionCode = 105L, imageCrc = 0x33EF1098L),
                    InstalledAppSlot(slot = 3, packageName = "WhatsApp", versionCode = 111L, imageCrc = 0x44BA22C1L),
                ),
                totalAppSlots = 16,
            )
            _connectionState.value = ConnectionState.Handshaking(demoIdentity.displayName)
            delay(380L)
            repository.recordConnectedWatch(demoIdentity, demoLoader, isDemoMode = true)
            _connectionState.value = ConnectionState.Connected(
                watch = demoIdentity,
                loader = demoLoader,
                mtu = 247,
                rssi = -54,
                isDemoMode = true,
            )
        }
    }

    fun refreshLoader() {
        if (installInProgress.get()) {
            android.util.Log.d(BLE_INSTALL_TAG, "Skipping refreshLoader() while WP2A install is active")
            return
        }
        val initial = _connectionState.value as? ConnectionState.Connected ?: return
        if (initial.isDemoMode) return
        val session = activeSession ?: return
        val queue = activeQueue
        scope.launch {
            if (installInProgress.get()) return@launch
            runCatching {
                val updated = LoaderInspector.inspect(session) { msg ->
                    android.util.Log.w(BLE_INSTALL_TAG, msg)
                }
                val rssi = queue?.readRssi()
                val latest = _connectionState.value as? ConnectionState.Connected ?: return@launch
                if (activeSession !== session) return@launch
                if (updated != null) {
                    android.util.Log.i(
                        BLE_INSTALL_TAG,
                        "Refreshed loader: stub v${updated.stubVersion}, ${updated.apps.size}/${updated.totalAppSlots} slots -> ${updated.apps.joinToString { "${it.slot}:${it.packageName}" }}",
                    )
                }
                _connectionState.value = latest.copy(
                    loader = updated ?: latest.loader,
                    rssi = rssi ?: latest.rssi,
                )
            }.onFailure { err ->
                android.util.Log.w(BLE_INSTALL_TAG, "refreshLoader warning: ${err.message}")
            }
        }
    }

    suspend fun deleteAppSlots(slots: List<Int>): Boolean {
        val current = _connectionState.value as? ConnectionState.Connected ?: return false
        if (slots.isEmpty()) return true
        val targetSet = slots.toSet()

        if (current.isDemoMode) {
            val existingLoader = current.loader ?: return false
            val remaining = existingLoader.apps.filterNot { it.slot in targetSet }
            _connectionState.value = current.copy(loader = existingLoader.copy(apps = remaining))
            return true
        }

        val session = activeSession ?: return false
        return runCatching {
            for (slot in slots) {
                AppSlotController.deleteSlot(session, slot)
            }
            val refreshed = runCatching { LoaderInspector.inspect(session) }.getOrNull()
            val latest = _connectionState.value as? ConnectionState.Connected ?: current
            val fallback = latest.loader?.let { loader ->
                loader.copy(apps = loader.apps.filterNot { it.slot in targetSet })
            }
            _connectionState.value = latest.copy(loader = refreshed ?: fallback)
            true
        }.getOrDefault(false)
    }

    suspend fun uninstallPackage(packageName: String): Boolean {
        val current = _connectionState.value as? ConnectionState.Connected ?: return false
        val curated = CuratedStoreCatalog.findByPackage(packageName)
        val slots = current.loader?.apps
            ?.filter { slot ->
                slot.packageName.equals(packageName, ignoreCase = true) ||
                    (curated != null && curated.matchesPackage(slot.packageName))
            }
            ?.map { it.slot }
            .orEmpty()
        if (slots.isEmpty()) return false
        return deleteAppSlots(slots)
    }

    /**
     * Installs or updates a curated watch app slot while enforcing the 9.0 MB flash ceiling.
     * In Demo Mode, simulates chunked NAND transfer and updates [ConnectionState.Connected.loader]
     * so both Store and Control Room Storage Intelligence stay in sync.
     */
    suspend fun installCuratedApp(
        app: CuratedWatchApp,
        onProgress: (Float) -> Unit,
    ): InstallAppResult {
        val current = _connectionState.value as? ConnectionState.Connected
            ?: return InstallAppResult.Failed("Connect a watch or enter Demo Mode first.")

        val loader = current.loader
            ?: return InstallAppResult.Failed("Stock watch firmware detected — loader firmware is required for third-party app slots.")

        val breakdown = WatchStorageAnalyzer.analyze(current.watch.hardwareModel, loader)
        if (!CuratedStoreCatalog.canFitOnWatch(app, breakdown)) {
            return InstallAppResult.Failed(
                "Not enough watch flash (${WatchStorageAnalyzer.formatBytes(breakdown.freeBytes)} free) or slots (${breakdown.usedSlots}/${breakdown.totalSlots}).",
            )
        }

        val existing = loader.apps.firstOrNull { app.matchesPackage(it.packageName) }
        val usedSlotIndices = loader.apps.map { it.slot }.toSet()
        val targetSlot = existing?.slot
            ?: (0 until loader.totalAppSlots).firstOrNull { it !in usedSlotIndices }
            ?: return InstallAppResult.Failed("All ${loader.totalAppSlots} watch app slots are occupied.")

        if (current.isDemoMode) {
            onProgress(0.18f)
            delay(160L)
            onProgress(0.52f)
            delay(180L)
            onProgress(0.84f)
            delay(150L)

            val deterministicCrc = (app.packageName.hashCode().toLong() and 0x7FFF_FFFFL) or 0x1000_0000L
            val newSlot = InstalledAppSlot(
                slot = targetSlot,
                packageName = app.packageName,
                versionCode = app.versionCode,
                imageCrc = deterministicCrc,
            )
            val updatedApps = loader.apps
                .filterNot { it.slot == targetSlot || app.matchesPackage(it.packageName) }
                .plus(newSlot)
                .sortedBy { it.slot }

            _connectionState.value = current.copy(loader = loader.copy(apps = updatedApps))
            val syncFrame = "{\"t\":\"app\",\"op\":\"install\",\"pkg\":\"${app.packageName}\",\"slot\":$targetSlot}"
            _lastPushedWristFrames.value = listOf(syncFrame)
            onProgress(1f)
            return InstallAppResult.Installed(
                slot = targetSlot,
                note = "[INSTALLED · SLOT %02d]".format(targetSlot),
            )
        }

        val session = activeSession
            ?: return InstallAppResult.Failed("DISCONNECTED — BLE channel session is not active.")

        val assetPath = app.binaryAssetPath
        if (assetPath == null) {
            android.util.Log.w(BLE_INSTALL_TAG, "Blocked install for ${app.packageName}: missing .wp2app asset")
            return InstallAppResult.Failed(
                "NO_BINARY — ${app.name} is Coming Soon (no .wp2app binary built in assets/watch-apps/ yet).",
            )
        }

        val pkgBytes = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath).use { it.readBytes() }
            }
        }.getOrElse { err ->
            android.util.Log.e(BLE_INSTALL_TAG, "Failed reading asset $assetPath: ${err.message}", err)
            return InstallAppResult.Failed("ASSET_READ — Could not load $assetPath (${err.message ?: "I/O error"})")
        }

        if (!installInProgress.compareAndSet(false, true)) {
            return InstallAppResult.Failed("BUSY — Another watch install is already in progress.")
        }

        return try {
            android.util.Log.i(
                BLE_INSTALL_TAG,
                "Starting real WP2A install: app=${app.name} pkg=${app.packageName} asset=$assetPath bytes=${pkgBytes.size} mtu=${current.mtu} stub=${loader.stubVersion}",
            )
            // Replace any older alias package name (e.g. cadrin.sys.storage -> Flash Vault) in place
            val legacyAliasSlots = loader.apps.filter {
                app.matchesPackage(it.packageName) && !it.packageName.equals(app.packageName, ignoreCase = true)
            }
            for (legacy in legacyAliasSlots) {
                runCatching { AppSlotController.deleteSlot(session, legacy.slot) }
                    .onSuccess {
                        android.util.Log.i(BLE_INSTALL_TAG, "Cleared legacy alias slot ${legacy.slot} (${legacy.packageName}) before installing ${app.packageName}")
                    }
            }
            val installed = AppPackageInstaller.install(
                session = session,
                pkg = pkgBytes,
                onLog = { msg -> android.util.Log.i(BLE_INSTALL_TAG, msg) },
                onProgress = { pct -> onProgress((pct * 0.96f).coerceIn(0.02f, 0.96f)) },
            )
            delay(150L)
            val refreshed = runCatching { LoaderInspector.inspect(session) }
                .onFailure { err ->
                    android.util.Log.w(BLE_INSTALL_TAG, "Post-install loader refresh warning: ${err.message}")
                }
                .getOrNull()

            val resolvedLoader = refreshed ?: run {
                val newSlot = InstalledAppSlot(
                    slot = installed.slot,
                    packageName = installed.header.packageName,
                    versionCode = installed.header.versionCode,
                    imageCrc = installed.crc32,
                )
                loader.copy(
                    apps = loader.apps
                        .filterNot { it.slot == installed.slot || it.packageName == installed.header.packageName }
                        .plus(newSlot)
                        .sortedBy { it.slot },
                )
            }

            val latest = _connectionState.value as? ConnectionState.Connected ?: current
            _connectionState.value = latest.copy(loader = resolvedLoader)
            onProgress(1f)
            android.util.Log.i(
                BLE_INSTALL_TAG,
                "Install complete: ${installed.header.packageName} -> Slot %02d (${installed.transmittedBytes} B, ${installed.chunkCount} chunks)".format(
                    installed.slot,
                ),
            )
            InstallAppResult.Installed(
                slot = installed.slot,
                note = "[INSTALLED · SLOT %02d · ${installed.transmittedBytes / 1024}KB]".format(installed.slot),
            )
        } catch (e: InstallException) {
            android.util.Log.e(
                BLE_INSTALL_TAG,
                "Install failed [${e.errorCode}] status=${e.statusByte?.let { "0x%02X".format(it) } ?: "none"}: ${e.message}",
                e,
            )
            InstallAppResult.Failed(e.message ?: e.errorCode)
        } catch (e: ProtocolException) {
            android.util.Log.e(BLE_INSTALL_TAG, "Protocol failure during install: ${e.message}", e)
            InstallAppResult.Failed("PROTOCOL — ${e.message ?: "Watch refused command"}")
        } catch (e: GattException) {
            android.util.Log.e(BLE_INSTALL_TAG, "GATT failure during install (status=${e.status}): ${e.message}", e)
            InstallAppResult.Failed("GATT_${e.status ?: "ERR"} — ${e.message ?: "BLE write failed"}")
        } catch (err: Throwable) {
            android.util.Log.e(BLE_INSTALL_TAG, "Unexpected install error: ${err.message}", err)
            InstallAppResult.Failed("ERROR — ${err.message ?: "BLE transfer interrupted"}")
        } finally {
            installInProgress.set(false)
        }
    }

    /**
     * Returns the header image CRC32 of the bundled `watch-os/cadrin-loader.wp2app` so the UI
     * can automatically detect whether Cadrin Watch OS is already running on the linked watch.
     */
    fun bundledCadrinLoaderCrc(): Long? = runCatching {
        context.assets.open(CADRIN_LOADER_ASSET).use { stream ->
            val header = ByteArray(64)
            val read = stream.read(header)
            if (read == 64) LoaderInspector.parsePackageHeader(header)?.imageCrc else null
        }
    }.getOrNull()

    /**
     * Installs Cadrin's standalone Nothing OS watch launcher & runtime (`cadrin-loader.wp2app`,
     * `kind = 1`) directly into `LOADER_SLOT` (0xFF) over BLE, replacing the FMC launcher on-watch.
     */
    suspend fun installCadrinLoader(
        onProgress: (Float) -> Unit,
    ): InstallAppResult {
        val current = _connectionState.value as? ConnectionState.Connected
            ?: return InstallAppResult.Failed("Connect your CMF Watch first.")
        val loader = current.loader
            ?: return InstallAppResult.Failed("Watch loader stub not detected. Tap Refresh and retry.")

        val pkgBytes = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(CADRIN_LOADER_ASSET).use { it.readBytes() } }
        }.getOrElse { err ->
            return InstallAppResult.Failed("Could not read bundled Cadrin OS loader (${err.message ?: "I/O error"})")
        }
        val parsed = LoaderInspector.parsePackageHeader(pkgBytes)
            ?: return InstallAppResult.Failed("Bundled Cadrin OS loader header is invalid.")

        if (current.isDemoMode) {
            val steps = 8
            for (step in 1..steps) {
                delay(70L)
                onProgress(step / steps.toFloat())
            }
            _connectionState.value = current.copy(loader = loader.copy(loaderCrc = parsed.imageCrc))
            return InstallAppResult.Installed(
                slot = LoaderInspector.LOADER_SLOT,
                note = "Cadrin Watch OS v${parsed.versionCode} installed (Demo Mode)",
            )
        }

        val session = activeSession
            ?: return InstallAppResult.Failed("DISCONNECTED — BLE channel session is not active.")
        if (!installInProgress.compareAndSet(false, true)) {
            return InstallAppResult.Failed("BUSY — Another watch install is already in progress.")
        }

        return try {
            android.util.Log.i(
                BLE_INSTALL_TAG,
                "Installing Cadrin Watch OS loader (${pkgBytes.size} B, v${parsed.versionCode}, crc=0x%08X)".format(parsed.imageCrc),
            )
            val installed = AppPackageInstaller.install(
                session = session,
                pkg = pkgBytes,
                onLog = { msg -> android.util.Log.i(BLE_INSTALL_TAG, msg) },
                onProgress = { pct -> onProgress((pct * 0.96f).coerceIn(0.02f, 0.96f)) },
            )
            delay(200L)
            val refreshed = runCatching { LoaderInspector.inspect(session) }.getOrNull()
            val resolved = refreshed ?: loader.copy(loaderCrc = parsed.imageCrc)
            val latest = _connectionState.value as? ConnectionState.Connected ?: current
            _connectionState.value = latest.copy(loader = resolved)
            onProgress(1f)
            InstallAppResult.Installed(
                slot = installed.slot,
                note = "Cadrin Watch OS (${installed.transmittedBytes / 1024} KB) flashed — open Apps on your watch",
            )
        } catch (e: InstallException) {
            InstallAppResult.Failed(e.message ?: e.errorCode)
        } catch (e: ProtocolException) {
            InstallAppResult.Failed("PROTOCOL — ${e.message ?: "Watch refused command"}")
        } catch (e: GattException) {
            InstallAppResult.Failed("GATT_${e.status ?: "ERR"} — ${e.message ?: "BLE write failed"}")
        } catch (err: Throwable) {
            InstallAppResult.Failed("ERROR — ${err.message ?: "BLE transfer interrupted"}")
        } finally {
            installInProgress.set(false)
        }
    }

    fun sendMirrorInput(event: WatchInputEvent) {
        val current = _connectionState.value as? ConnectionState.Connected ?: return
        if (current.isDemoMode) return
        val session = activeSession ?: return
        scope.launch {
            runCatching { AppSlotController.sendMirrorInput(session, event) }
        }
    }

    /**
     * Sends compact ABI 1.1 (<= 128 B) watch-app frames over [ChannelSession.sendAppMessage],
     * distinguishing "not connected" from "connected, but no miniapp is open on the wrist".
     */
    suspend fun sendWatchAppFramesResult(frames: List<ByteArray>): WristPushResult {
        if (frames.isEmpty()) return WristPushResult.Delivered(0)
        val current = _connectionState.value as? ConnectionState.Connected
            ?: return WristPushResult.NotConnected
        val preview = frames.map { String(it, Charsets.UTF_8) }
        if (current.isDemoMode) {
            _lastPushedWristFrames.value = preview
            return WristPushResult.Delivered(frames.size)
        }
        val session = activeSession ?: return WristPushResult.NotConnected
        return try {
            for (frame in frames) {
                session.sendAppMessage(frame, maxRetryWindowMs = 2_500L)
            }
            _lastPushedWristFrames.value = preview
            android.util.Log.i("CadrinBle", "Delivered ${frames.size} frame(s) to ${current.watch.displayName}")
            WristPushResult.Delivered(frames.size)
        } catch (e: ProtocolException.NoRunningApp) {
            android.util.Log.i("CadrinBle", "Watch connected, no miniapp active on screen (${e.message})")
            WristPushResult.NoActiveWatchApp
        } catch (e: ProtocolException) {
            WristPushResult.Failed(e.message ?: "Watch refused frame")
        } catch (e: Throwable) {
            WristPushResult.Failed(e.message ?: "BLE send failed")
        }
    }

    /**
     * Sends compact ABI 1.1 (<= 128 B) watch-app frames over [ChannelSession.sendAppMessage].
     * In Demo Mode, records the exact encoded wire frames for verification and returns true.
     */
    suspend fun sendWatchAppFrames(frames: List<ByteArray>): Boolean =
        sendWatchAppFramesResult(frames) is WristPushResult.Delivered

    fun disconnect(userInitiated: Boolean = true) {
        stopScan()
        reconnectJob?.cancel()
        reconnectJob = null
        if (userInitiated) {
            lastConnectedDevice = null
        }
        teardownTransport()
        WatchLinkService.stop(context)
        _connectionState.value = ConnectionState.Disconnected
    }

    internal fun onCompanionDeviceAppeared(macAddress: String) {
        if (_connectionState.value is ConnectionState.Connected) return
        if (!permissionHelper.hasConnectPermission()) return
        connectToAddress(macAddress)
    }

    internal fun onCompanionDeviceDisappeared() {
        val current = _connectionState.value
        if (current is ConnectionState.Connected && !current.isDemoMode) {
            val device = lastConnectedDevice
            teardownTransport()
            if (device != null) {
                scheduleReconnect(device)
            } else {
                _connectionState.value = ConnectionState.Disconnected
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectInternal(device: BluetoothDevice) {
        connectMutex.withLock {
            if (!permissionHelper.hasConnectPermission()) {
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.PERMISSION_MISSING, "Bluetooth Connect permission missing"),
                )
                return@withLock
            }
            val watchName = device.name?.takeIf { it.isNotBlank() } ?: "CMF Watch"
            val idHash = WatchRepository.hashAddress(device.address)
            val identity = device.toIdentity(bonded = device.bondState == BluetoothDevice.BOND_BONDED)

            teardownTransport()
            lastConnectedDevice = device
            _connectionState.value = ConnectionState.Connecting(watchName)

            var lastError: Throwable? = null
            var queue: GattOperationQueue? = null
            var mtu = 23

            // Retry transient GATT 133 / 8 connection failures cleanly
            for (attempt in 1..2) {
                val candidate = GattOperationQueue(
                    context = context,
                    device = device,
                    onUnexpectedDisconnect = { _ -> handleUnexpectedDrop(device) },
                )
                try {
                    mtu = candidate.connectAndPrepare(requestedMtu = 247)
                    queue = candidate
                    break
                } catch (e: Throwable) {
                    candidate.close()
                    lastError = e
                    if (attempt < 2) delay(600L)
                }
            }

            if (queue == null) {
                val gattStatus = (lastError as? GattException)?.status
                _connectionState.value = ConnectionState.Failed(
                    WatchError(
                        kind = WatchErrorKind.GATT_FAILURE,
                        detail = lastError?.message ?: "Could not open GATT link",
                        gattStatus = gattStatus,
                    ),
                )
                return@withLock
            }

            activeQueue = queue
            _connectionState.value = ConnectionState.Handshaking(watchName)

            try {
                val transport = WatchBleTransport(queue)
                val cachedSecret = repository.readChannelSecret(idHash)
                val opened = try {
                    ChannelSession.open(transport, cachedSecretHex = cachedSecret, registerWithPing = true)
                } catch (firstErr: Throwable) {
                    if (cachedSecret != null) {
                        repository.clearChannelSecret(idHash)
                        ChannelSession.open(transport, cachedSecretHex = null, registerWithPing = true)
                    } else {
                        throw firstErr
                    }
                }

                repository.saveChannelSecret(idHash, opened.secretHex)
                activeSession = opened.session

                val loaderSummary = runCatching {
                    LoaderInspector.inspect(opened.session) { msg ->
                        android.util.Log.w(BLE_INSTALL_TAG, msg)
                    }
                }.onFailure { err ->
                    android.util.Log.w(BLE_INSTALL_TAG, "Loader inspection warning: ${err.message}")
                }.getOrNull()
                if (loaderSummary != null) {
                    android.util.Log.i(
                        BLE_INSTALL_TAG,
                        "Connected loader STUB v${loaderSummary.stubVersion} (${loaderSummary.apps.size}/${loaderSummary.totalAppSlots} slots): ${loaderSummary.apps.joinToString { "${it.slot}:${it.packageName}(v${it.versionCode})" }}",
                    )
                } else {
                    android.util.Log.i(BLE_INSTALL_TAG, "Connected watch reported stock firmware (no STUB loader reply)")
                }
                val rssi = queue.readRssi()
                val resolvedIdentity = if (loaderSummary != null) {
                    identity.copy(hardwareModel = loaderSummary.hardwareModel)
                } else {
                    identity
                }

                repository.recordConnectedWatch(resolvedIdentity, loaderSummary, isDemoMode = false)
                companionAssociation.startObservingPresenceIfSupported(device.address)

                _connectionState.value = ConnectionState.Connected(
                    watch = resolvedIdentity,
                    loader = loaderSummary,
                    mtu = mtu,
                    rssi = rssi,
                    isDemoMode = false,
                )

                WatchLinkService.start(context)
                startKeepAliveLoop(opened.session, queue)
                startWatchEventPump(opened.session)
            } catch (e: ProtocolException.Timeout) {
                teardownTransport()
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.HANDSHAKE_TIMEOUT, e.message),
                )
            } catch (e: ProtocolException.Refused) {
                teardownTransport()
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.HANDSHAKE_REFUSED, e.message),
                )
            } catch (e: Throwable) {
                teardownTransport()
                _connectionState.value = ConnectionState.Failed(
                    WatchError(WatchErrorKind.GATT_FAILURE, e.message),
                )
            }
        }
    }

    private fun startKeepAliveLoop(session: ChannelSession, queue: GattOperationQueue) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive) {
                delay(KEEP_ALIVE_INTERVAL_MS)
                val current = _connectionState.value as? ConnectionState.Connected ?: break
                if (current.isDemoMode) break
                if (installInProgress.get()) continue
                val alive = runCatching {
                    session.ping(timeoutMs = 5_000L)
                    val rssi = queue.readRssi()
                    if (rssi != null) {
                        _connectionState.value = current.copy(rssi = rssi)
                    }
                    true
                }.getOrDefault(false)
                if (!alive) {
                    lastConnectedDevice?.let { handleUnexpectedDrop(it) }
                    break
                }
            }
        }
    }

    private fun handleUnexpectedDrop(device: BluetoothDevice) {
        teardownTransport()
        if (!readAdapterEnabled()) {
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.BLUETOOTH_OFF, "Bluetooth is off"),
            )
            return
        }
        scheduleReconnect(device)
    }

    @SuppressLint("MissingPermission")
    private fun scheduleReconnect(device: BluetoothDevice) {
        if (reconnectJob?.isActive == true) return
        val watchName = if (permissionHelper.hasConnectPermission()) {
            device.name?.takeIf { it.isNotBlank() } ?: "CMF Watch"
        } else {
            "CMF Watch"
        }
        reconnectJob = scope.launch {
            val delaysSec = listOf(2, 4, 8, 16, 30)
            for ((idx, waitSec) in delaysSec.withIndex()) {
                val attempt = idx + 1
                _connectionState.value = ConnectionState.Reconnecting(
                    watchName = watchName,
                    attempt = attempt,
                    nextRetryInSeconds = waitSec,
                )
                delay(waitSec * 1_000L)
                if (!isActive || !readAdapterEnabled()) return@launch
                connectInternal(device)
                if (_connectionState.value is ConnectionState.Connected) return@launch
            }
            WatchLinkService.stop(context)
            _connectionState.value = ConnectionState.Failed(
                WatchError(WatchErrorKind.LINK_DROPPED, "Watch out of range after 5 reconnect attempts"),
            )
        }
    }

    private fun startWatchEventPump(session: ChannelSession) {
        eventPumpJob?.cancel()
        eventPumpJob = scope.launch {
            while (isActive && activeSession === session) {
                val packet = runCatching { session.receiveEvent(timeoutMs = 5_000L) }.getOrNull()
                if (packet != null && packet.payload.isNotEmpty()) {
                    _incomingWatchEvents.tryEmit(packet.payload)
                    if (rpcBridge.isRpcRequest(packet.payload)) {
                        val apps = (_connectionState.value as? ConnectionState.Connected)?.loader?.apps.orEmpty()
                        val pkg = apps.firstOrNull { it.slot == packet.slot }?.packageName ?: "slot.${packet.slot}"
                        val replies = rpcBridge.handle(pkg, packet.payload)
                        if (replies.isNotEmpty()) {
                            _lastRpcEventSummary.value = "$pkg · ${replies.size} reply frame(s)"
                            android.util.Log.i("CadrinRpc", "R1Q from $pkg (slot ${packet.slot}) -> ${replies.size} R1A frame(s)")
                            scope.launch {
                                if (activeSession === session) {
                                    runCatching {
                                        for (reply in replies) {
                                            session.sendAppMessage(reply, maxRetryWindowMs = 2_500L)
                                        }
                                    }.onFailure { err ->
                                        android.util.Log.w("CadrinRpc", "Failed to send R1A reply: ${err.message}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun teardownTransport() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        eventPumpJob?.cancel()
        eventPumpJob = null
        activeSession = null
        val q = activeQueue
        activeQueue = null
        q?.close()
    }

    private fun bluetoothAdapter(): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun readAdapterEnabled(): Boolean = bluetoothAdapter()?.isEnabled == true

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toIdentity(bonded: Boolean): WatchIdentity {
        val displayName = name?.takeIf { it.isNotBlank() } ?: "CMF Watch"
        return WatchIdentity(
            idHash = WatchRepository.hashAddress(address),
            displayName = displayName,
            hardwareModel = WatchHardwareModel.fromAdvertisedName(displayName),
            macAddress = address,
            isBonded = bonded,
        )
    }

    companion object {
        const val DEMO_WATCH_ID_HASH = "demo-watch-pro-2"
        private const val KEEP_ALIVE_INTERVAL_MS = 30_000L
        private const val BLE_INSTALL_TAG = "[BLE_INSTALL]"
        private const val CADRIN_LOADER_ASSET = "watch-os/cadrin-loader.wp2app"
    }
}
