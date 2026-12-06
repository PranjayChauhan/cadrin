package dev.cadrin.core.model

enum class PhoneAiProvider(
    val displayName: String,
    val shortCode: String,
    val packageName: String,
    val tagline: String,
    val setupHint: String,
) {
    GEMINI(
        displayName = "Gemini",
        shortCode = "GEM",
        packageName = "com.google.android.apps.bard",
        tagline = "Fast multimodal assistant with Android voice integration",
        setupHint = "Open Gemini once and enable voice replies so wrist prompts return concise answers.",
    ),
    CHATGPT(
        displayName = "ChatGPT",
        shortCode = "GPT",
        packageName = "com.openai.chatgpt",
        tagline = "Voice and chat companion for quick wrist follow-ups",
        setupHint = "Sign in to ChatGPT and enable Voice Mode for instant wrist-to-phone handoff.",
    ),
    CLAUDE(
        displayName = "Claude",
        shortCode = "CLD",
        packageName = "com.anthropic.claude",
        tagline = "Focused reasoning assistant for concise summaries",
        setupHint = "Open Claude once to confirm your workspace before routing wrist prompts.",
    ),
}

data class PhoneAiAppStatus(
    val provider: PhoneAiProvider,
    val installed: Boolean,
    val versionName: String? = null,
    val configuredForWrist: Boolean = false,
)

enum class AiTurnState {
    IDLE,
    LISTENING,
    THINKING,
    STREAMING,
    DONE,
    ERROR,
}

data class WristAiTurn(
    val id: String,
    val prompt: String,
    val fullReply: String,
    val visibleReply: String,
    val providerLabel: String,
    val state: AiTurnState,
    val pushedToWatch: Boolean = false,
    val frameCount: Int = 0,
    val maxFrameBytes: Int = 0,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)

enum class BridgeConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    SIMULATOR,
    ERROR,
}

enum class BridgeAgentStatus(val wireValue: String, val label: String) {
    IDLE("idle", "IDLE"),
    RUNNING("running", "RUNNING"),
    DONE("done", "DONE"),
    ERROR("error", "ERROR");

    companion object {
        fun fromWire(value: String?): BridgeAgentStatus =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: IDLE
    }
}

data class AgentApprovalItem(
    val permissionId: String,
    val sessionId: String,
    val tool: String,
    val summary: String,
    val createdAtSec: Double = 0.0,
    val busy: Boolean = false,
)

data class AgentResultItem(
    val resultId: String,
    val prompt: String,
    val text: String,
    val sessionId: String?,
    val status: String,
    val createdAtSec: Double = 0.0,
)

data class BridgeSnapshot(
    val bridgeOk: Boolean = false,
    val agentOk: Boolean = false,
    val agentStatus: BridgeAgentStatus = BridgeAgentStatus.IDLE,
    val statusMessage: String = "Ready",
    val activeSessionId: String? = null,
    val sseConnected: Boolean = false,
    val watchTransport: String = "cadrin-ble",
    val pendingPermissions: List<AgentApprovalItem> = emptyList(),
    val streamingResult: AgentResultItem? = null,
    val latestResult: AgentResultItem? = null,
    val history: List<AgentResultItem> = emptyList(),
)

data class BridgeHealth(
    val bridgeOk: Boolean,
    val agentOk: Boolean,
    val sseConnected: Boolean,
    val watchTransport: String,
    val pendingPermissions: Int,
)
