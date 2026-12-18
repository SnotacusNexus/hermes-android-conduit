package app.hermesconduit

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hermesconduit.data.ConnectionStore
import app.hermesconduit.model.ArtifactItem
import app.hermesconduit.model.ArtifactPin
import app.hermesconduit.model.BotChatLookupRow
import app.hermesconduit.model.BotChatResolution
import app.hermesconduit.model.BotDetails
import app.hermesconduit.model.BotDirectoryPolicy
import app.hermesconduit.model.BotHolds
import app.hermesconduit.model.BotPluginState
import app.hermesconduit.model.BotProfile
import app.hermesconduit.model.BotSlug
import app.hermesconduit.model.BotStatus
import app.hermesconduit.model.BotWorkSettings
import app.hermesconduit.model.BotWorkSnapshot
import app.hermesconduit.model.BOT_CHAT_TITLE
import app.hermesconduit.model.botReplyingLabel
import app.hermesconduit.model.botStatusFrom
import app.hermesconduit.model.isBotChatTitleCollision
import app.hermesconduit.model.isMissingMethodError
import app.hermesconduit.model.isShapeRefusal
import app.hermesconduit.model.parseBotChatLookup
import app.hermesconduit.model.parseBotDetails
import app.hermesconduit.model.parseBotRoster
import app.hermesconduit.model.resolveBotChat
import app.hermesconduit.model.CardAction
import app.hermesconduit.model.ChatDoneMark
import app.hermesconduit.model.ChatKanbanTask
import app.hermesconduit.model.ChatLiveWork
import app.hermesconduit.model.ChatMessage
import app.hermesconduit.model.ContextBaseline
import app.hermesconduit.model.KanbanEstimate
import app.hermesconduit.model.KanbanLiveEvent
import app.hermesconduit.model.KanbanWorkerLog
import app.hermesconduit.model.Feed
import app.hermesconduit.model.FeedListener
import app.hermesconduit.model.FeedReport
import app.hermesconduit.model.GitBranches
import app.hermesconduit.model.GitDiff
import app.hermesconduit.model.GitLog
import app.hermesconduit.model.GitStatus
import app.hermesconduit.model.GroupCapabilities
import app.hermesconduit.model.GroupDriverStatus
import app.hermesconduit.model.GroupEvent
import app.hermesconduit.model.GroupPendingApproval
import app.hermesconduit.model.GroupRoom
import app.hermesconduit.model.GroupRoomContext
import app.hermesconduit.model.GroupRoomState
import app.hermesconduit.model.RoomApproval
import app.hermesconduit.model.RoomChoicesInfo
import app.hermesconduit.model.RoomCopy
import app.hermesconduit.model.RoomDraft
import app.hermesconduit.model.RoomInvite
import app.hermesconduit.model.RoomPeople
import app.hermesconduit.model.roomSpeakerLabel
import app.hermesconduit.model.KanbanBoard
import app.hermesconduit.model.KanbanBoardMeta
import app.hermesconduit.model.KanbanTaskDetail
import app.hermesconduit.model.LatestPreview
import app.hermesconduit.model.LivePresentation
import app.hermesconduit.model.LiveStep
import app.hermesconduit.model.MutedChat
import app.hermesconduit.model.PageMeta
import app.hermesconduit.model.PageSummary
import app.hermesconduit.model.Prediction
import app.hermesconduit.model.PulseBackfillEstimate
import app.hermesconduit.model.PulseCard
import app.hermesconduit.model.PulseFeed
import app.hermesconduit.model.PulseFollowup
import app.hermesconduit.model.PulseLearned
import app.hermesconduit.model.PulseLeftOut
import app.hermesconduit.model.PulseMemoryItem
import app.hermesconduit.model.PulseResult
import app.hermesconduit.model.PulseState
import app.hermesconduit.model.CronNotifications
import app.hermesconduit.model.QuietTurnInfo
import app.hermesconduit.model.SelfUpdateStatus
import app.hermesconduit.model.SpeechPreset
import app.hermesconduit.model.SpeechServerStatus
import app.hermesconduit.model.SpeechTestResult
import app.hermesconduit.model.WaitingAskedQuestion
import app.hermesconduit.model.WaitingListing
import app.hermesconduit.model.WaitingRow
import app.hermesconduit.model.EventRoutesState
import app.hermesconduit.model.MEDIA_MODEL_KINDS
import app.hermesconduit.model.MediaModelsInfo
import app.hermesconduit.model.MemoryContext
import app.hermesconduit.model.PersonalityDoc
import app.hermesconduit.model.PrefsView
import app.hermesconduit.model.mediaModelKindLabel
import app.hermesconduit.model.ReplySpeed
import app.hermesconduit.model.ResolveResult
import app.hermesconduit.model.ReviewChangeSet
import app.hermesconduit.model.ReviewMarkEntry
import app.hermesconduit.model.ReviewRound
import app.hermesconduit.model.RichCard
import app.hermesconduit.model.RichBoard
import app.hermesconduit.model.isComplete
import app.hermesconduit.model.reviewTapBody
import app.hermesconduit.model.RichDiff
import app.hermesconduit.model.SessionRow
import app.hermesconduit.model.SessionUsage
import app.hermesconduit.model.StreamEvent
import app.hermesconduit.model.TerminalRow
import app.hermesconduit.model.TerminalSettings
import app.hermesconduit.model.VoiceChatCallRef
import app.hermesconduit.model.VoiceHistoryRow
import app.hermesconduit.model.VoiceSummary
import app.hermesconduit.model.VoiceTranscriptLine
import app.hermesconduit.model.mergeVoiceHistory
import app.hermesconduit.model.parseVoiceSessionMetas
import app.hermesconduit.model.parseVoiceTranscript
import app.hermesconduit.model.parseVoiceTranscriptRows
import app.hermesconduit.model.WorkspaceEntry
import app.hermesconduit.model.WorkspaceSearchResult
import app.hermesconduit.model.boardForTool
import app.hermesconduit.model.bool
import app.hermesconduit.model.arr
import app.hermesconduit.model.checklistKey
import app.hermesconduit.model.firstNonBlank
import app.hermesconduit.model.historyMessageFromRow
import app.hermesconduit.model.int
import app.hermesconduit.model.isPlainCardMessage
import app.hermesconduit.model.jsonText
import app.hermesconduit.model.messageFromRow
import app.hermesconduit.model.messagesFromRows
import app.hermesconduit.model.parseSessionRow
import app.hermesconduit.model.parseWorkspaceEntry
import app.hermesconduit.model.obj
import app.hermesconduit.model.str
import app.hermesconduit.model.tapMessage
import app.hermesconduit.audio.LocalLiveMic
import app.hermesconduit.audio.LocalLivePlayer
import app.hermesconduit.net.ConduitExtras
import app.hermesconduit.net.AppUpdater
import app.hermesconduit.net.UpdateRelease
import app.hermesconduit.net.ConduitKanban
import app.hermesconduit.net.ConduitRooms
import app.hermesconduit.net.ConduitSurfaces
import app.hermesconduit.net.DeviceChannel
import app.hermesconduit.net.DeviceChannelStatus
import app.hermesconduit.phone.PhoneSync
import app.hermesconduit.phone.PhoneSyncStatus
import app.hermesconduit.net.HermesApi
import app.hermesconduit.net.HermesRpc
import app.hermesconduit.net.PulseClient
import app.hermesconduit.net.LocalLiveApi
import app.hermesconduit.net.LocalLiveSocket
import app.hermesconduit.net.KanbanEventSocket
import app.hermesconduit.net.KanbanWsSignal
import app.hermesconduit.net.PluginTerminalSocket
import app.hermesconduit.net.WorkspacePreviewClient
import app.hermesconduit.net.ServerRequest
import app.hermesconduit.ui.Appearance
import app.hermesconduit.ui.ConduitAccentChoice
import android.net.Uri
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

data class ApprovalRequest(
    val requestId: String,
    val sessionId: String,
    val command: String,
    val description: String,
    val choices: List<String>,
)

data class ClarifyQuestion(
    val qid: String,
    val question: String,
    val choices: List<String>,
    val multiSelect: Boolean,
)

data class ClarifyRequest(val requestId: String, val sessionId: String, val questions: List<ClarifyQuestion>)

data class ModelChoice(val provider: String, val providerName: String, val model: String)

data class StagedAttachment(val path: String, val mime: String, val name: String, val ref: String? = null)

/** Bytes read from a share-sheet stream, queued until a chat is open and resumed. */
data class ShareAttachmentInput(val name: String, val mime: String, val bytes: ByteArray)

data class CommandEntry(val name: String, val desc: String)

data class QueuedPrompt(val admissionId: String, val text: String)

data class PreviewPayload(
    val title: String,
    val html: String,
    /** Set for a Live Page opened by its id: enables `window.hermes.storage` and Present slides. */
    val pageId: String? = null,
    val readOnly: Boolean = false,
)

data class ProjectInfo(val id: String, val name: String, val path: String)

data class FsEntry(val name: String, val path: String, val isDir: Boolean)

data class FsFile(val path: String, val text: String, val truncated: Boolean)

/**
 * Git write-action state for the Workspace Git tab (busy spinner, last notice, server detail
 * verbatim on failure). A single nested field so ConduitUiState stays under the JVM ctor cap.
 */
data class WorkspaceGitOps(
    val busy: Boolean = false,
    val action: String? = null,
    val notice: String? = null,
    val error: String? = null,
)

/**
 * Artifact audio/video playback state: the authenticated streaming download into the app cache
 * (``/api/fs/download`` first, then `/api/media` and `/api/fs/read-data-url` fallbacks) and the
 * local file handed to VideoView/MediaPlayer. Nested so ConduitUiState stays under the JVM cap.
 */
data class ArtifactMediaUi(
    val path: String,
    val name: String,
    val kind: String,
    val mime: String,
    val file: String? = null,
    val loading: Boolean = true,
    val progressBytes: Long = 0,
    val totalBytes: Long? = null,
    val error: String? = null,
    val source: String? = null,
)

/** Surfaces extras nested state (cache-downloaded artifact media; keeps the ctor under 255 slots). */
data class SurfacesExtrasUi(
    val artifactMedia: ArtifactMediaUi? = null,
)

/** File open in the workspace editor; [mtime] is sent back as `expected_mtime` on save. */
data class WorkspaceFile(
    val path: String,
    val text: String,
    val truncated: Boolean,
    val mtime: Double?,
    val binary: Boolean = false,
)

data class Toolset(
    val name: String,
    val description: String,
    val toolCount: Int,
    val enabled: Boolean,
    val tools: List<String>,
)

data class ProfileInfo(
    val name: String,
    val displayName: String,
    val model: String,
    val provider: String,
    val description: String,
    val skillCount: Int,
    val isDefault: Boolean,
    val path: String,
)

data class SkillCategory(val name: String, val skills: List<String>)

data class McpServer(
    val name: String,
    val transport: String,
    val tools: Int,
    val connected: Boolean,
    val disabled: Boolean,
    val status: String,
)

data class CronJob(
    val id: String,
    val name: String,
    val schedule: String,
    val nextRun: String?,
    val lastRun: String?,
    val lastStatus: String?,
    val enabled: Boolean,
    val promptPreview: String,
    val deliver: String?,
)

/** One line of the Local Live call transcript ("user" or "assistant"); streaming assistant lines grow in place. */
data class LocalLiveLine(
    val role: String,
    val text: String,
    val streaming: Boolean = false,
)

/** One `conduit_show` card board drawn on the Local Live call screen. */
data class LocalLiveCard(val key: String, val board: RichBoard)

/** Local Live call state (nested in ConduitUiState to stay under the JVM ctor slot cap). */
data class LocalLiveUi(
    val show: Boolean = false,
    val statusLoaded: Boolean = false,
    val available: Boolean = false,
    val reason: String = "",
    val serverUrl: String = "",
    val driveTurns: Boolean = false,
    val ownModel: Boolean = false,
    val inCall: Boolean = false,
    val answersAlone: Boolean = false,
    val frontModelConfigured: Boolean = false,
    val frontModelAvailable: Boolean = false,
    val frontModelName: String = "",
    val starting: Boolean = false,
    val connected: Boolean = false,
    val ready: Boolean = false,
    val muted: Boolean = false,
    val speaking: Boolean = false,
    val agentMode: Boolean = false,
    /** Reply to the readiness check: shown in the call and read aloud by the speech server. */
    val greeting: String = LocalLiveApi.DEFAULT_GREETING,
    val error: String? = null,
    val partial: String = "",
    val transcript: List<LocalLiveLine> = emptyList(),
    val cards: List<LocalLiveCard> = emptyList(),
)

/** Kanban advanced actions + live-events state (nested so ConduitUiState stays under the JVM ctor slot cap). */
data class KanbanExtraUi(
    /** Assignee picker options from `GET /assignees` merged with the board snapshot's names. */
    val assignees: List<String> = emptyList(),
    /** True while the `/api/plugins/kanban/events` WS is connected and healthy. */
    val live: Boolean = false,
    val log: KanbanWorkerLog? = null,
    val logTaskId: String? = null,
    val logLoading: Boolean = false,
    val estimate: KanbanEstimate? = null,
    val estimateTaskId: String? = null,
    val estimating: Boolean = false,
    /** Non-error action feedback (reclaim/reassign/specify/dispatch/upload/board admin). */
    val notice: String? = null,
)

/** Voice history screen state (voice_calls.py: /voice/tags, /voice/summary, /voice/archive). */
data class VoiceHistoryUi(
    val show: Boolean = false,
    /** "sessions" (tagged saved calls/voice chats) or "chat_calls" (calls kept with chats). */
    val tab: String = "sessions",
    /** Kind filter chip: "all" | "call" | "classic" | "job". */
    val filter: String = "all",
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val rows: List<VoiceHistoryRow> = emptyList(),
    val chatCalls: List<VoiceChatCallRef> = emptyList(),
    val loaded: Boolean = false,
    /** Row open in the detail view (null = list). */
    val detailRow: VoiceHistoryRow? = null,
    val detailLines: List<VoiceTranscriptLine>? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val summary: VoiceSummary? = null,
    val summaryLoading: Boolean = false,
    val busyId: String? = null,
    val confirmDelete: VoiceHistoryRow? = null,
)

/** Classic Voice screen state, including the `?mode=speak` speech-server read-aloud path. */
data class VoiceUi(
    val show: Boolean = false,
    val on: Boolean = false,
    val tts: Boolean = false,
    val available: Boolean? = null,
    val details: String = "",
    val recording: Boolean = false,
    val transcript: String = "",
    val partial: String = "",
    val speakActive: Boolean = false,
    val speakSpeaking: Boolean = false,
    val speakError: String? = null,
    /** Voice history sub-screen (nested so ConduitUiState stays under the JVM ctor slot cap). */
    val history: VoiceHistoryUi = VoiceHistoryUi(),
)

/**
 * The ~6 s undo bar after a Pulse action (Done, Not now, brief-line mark, proposal Add).
 * [kind] picks the reversing call: done → done:false, dismiss → dismissed:false,
 * brief → brief_line mark:null, proposal → /pulse/proposals/{proposalId}/undo.
 */
data class PulseUndo(
    val message: String,
    val kind: String,
    val cardId: Int,
    val proposalId: Int? = null,
    val itemId: Int? = null,
    val mark: String? = null,
)

/** In-flight or failed room message; the same [eventId] is reused on retry. */
data class PendingRoomSend(
    val roomId: String,
    val eventId: String,
    val text: String,
    val error: String? = null,
    val sending: Boolean = false,
)

data class SessionStats(
    val contextTokens: Int,
    val contextLength: Int?,
    val inputTokens: Int,
    val outputTokens: Int,
    val cacheReadTokens: Int,
    val totalTokens: Int,
    val compressions: Int,
    val model: String,
    val provider: String,
)

data class RoomsUiState(
    val roomsSupported: Boolean = false,
    val groupCapabilities: GroupCapabilities? = null,
    val showRooms: Boolean = false,
    val roomsLoading: Boolean = false,
    val roomsError: String? = null,
    val roomNotice: String? = null,
    val groupRooms: List<GroupRoom> = emptyList(),
    val roomCopies: List<RoomCopy> = emptyList(),
    val roomInvites: List<RoomInvite> = emptyList(),
    val roomDrafts: List<RoomDraft> = emptyList(),
    val roomDraftStartsAvailable: Boolean = true,
    val roomApprovals: List<RoomApproval> = emptyList(),
    val roomPreviews: Map<String, String> = emptyMap(),
    val openRoomId: String? = null,
    val openRoom: GroupRoom? = null,
    val openRoomCopy: RoomCopy? = null,
    val openRoomKind: String = "hosted",
    val openRoomEvents: List<GroupEvent> = emptyList(),
    val openRoomCursor: Int = 0,
    val openRoomDriver: GroupDriverStatus? = null,
    val openRoomContext: GroupRoomContext? = null,
    val openRoomPeople: RoomPeople? = null,
    val openRoomChoices: RoomChoicesInfo? = null,
    val openRoomLoading: Boolean = false,
    val openRoomError: String? = null,
    val openRoomNotice: String? = null,
    val openRoomBusy: Boolean = false,
    val roomSendBusy: Boolean = false,
    val roomPendingSend: PendingRoomSend? = null,
)

data class UpdateUiState(
    val updateChecking: Boolean = false,
    val updateDownloading: Boolean = false,
    val updateAvailable: Boolean = false,
    val updateStatus: String = "",
    val updateProgress: Float? = null,
    val updateProgressText: String = "",
    val updateInstallPath: String? = null,
    val updateReleaseName: String = "",
    val updateReleaseSize: String = "",
)

data class BotWorkSettingsUi(
    val editTarget: BotProfile? = null,
    val editBusy: Boolean = false,
    val avatarBusy: Boolean = false,
    val workBusyRef: String? = null,
    val workSettings: BotWorkSettings? = null,
    val workSettingsLoading: Boolean = false,
    val workSettingsBusy: Boolean = false,
    val holdBusyId: String? = null,
    val policyBusy: Boolean = false,
)

/**
 * Waiting screen + Settings extras (notification settings, speech server panel, plugin self-update).
 * Nested so ConduitUiState stays under the JVM constructor slot cap.
 */
data class ExtrasPanelsUi(
    // Waiting / Needs you
    val showWaiting: Boolean = false,
    val waitingListing: WaitingListing? = null,
    val waitingLoading: Boolean = false,
    val waitingError: String? = null,
    val waitingNotice: String? = null,
    val waitingBusyId: String? = null,
    // Notification settings (/notifications/*, /cron/notifications)
    val replySources: Map<String, Boolean>? = null,
    val replySourcesError: String? = null,
    val replySourcesBusy: String? = null,
    val cronNotifications: CronNotifications? = null,
    val cronNotificationsError: String? = null,
    val cronNotificationsBusy: String? = null,
    val quietTurn: QuietTurnInfo? = null,
    val quietTurnCheckedId: String? = null,
    val quietTurnError: String? = null,
    // Speech server panel (/speech-server/*)
    val speechStatus: SpeechServerStatus? = null,
    val speechStatusError: String? = null,
    val speechStatusLoading: Boolean = false,
    val speechPresets: List<SpeechPreset> = emptyList(),
    val speechTesting: Boolean = false,
    val speechTest: SpeechTestResult? = null,
    val speechTestError: String? = null,
    // Plugin self-update (/self/update)
    val pluginVersion: String = "",
    val pluginLoadedVersion: String = "",
    val pluginManaged: Boolean = false,
    val pluginRestartNeeded: Boolean = false,
    val selfUpdate: SelfUpdateStatus? = null,
    val selfUpdateLoading: Boolean = false,
    val selfUpdateBusy: Boolean = false,
    val selfUpdateError: String? = null,
    // Memory & personality viewer (/memory/context, /memory/recall, /personality)
    val showMemory: Boolean = false,
    val memoryTab: Int = 0,
    val memoryContext: MemoryContext? = null,
    val memoryLoading: Boolean = false,
    val memoryError: String? = null,
    val memoryRecallResult: String? = null,
    val memoryRecallBusy: Boolean = false,
    val memoryRecallError: String? = null,
    val personality: PersonalityDoc? = null,
    val personalityLoading: Boolean = false,
    val personalityError: String? = null,
    // Preferences sync (/conduit-prefs, export/import)
    val prefsView: PrefsView? = null,
    val prefsLoading: Boolean = false,
    val prefsBusy: Boolean = false,
    val prefsError: String? = null,
    val prefsNotice: String? = null,
    val prefsExportJson: String? = null,
    // Media models (/media-models/{kind})
    val mediaModels: Map<String, MediaModelsInfo> = emptyMap(),
    val mediaModelsErrors: Map<String, String> = emptyMap(),
    val mediaModelsLoading: Boolean = false,
    val mediaModelsBusyKind: String? = null,
    val mediaModelsError: String? = null,
    val mediaModelsNotice: String? = null,
    // Event routes (/event-routes)
    val showEventRoutes: Boolean = false,
    val eventRoutes: EventRoutesState? = null,
    val eventRoutesLoading: Boolean = false,
    val eventRoutesBusy: Boolean = false,
    val eventRoutesError: String? = null,
    val eventRoutesNotice: String? = null,
    // Device control channel (conduit_phone_device): Hermes drives this phone
    val deviceControlEnabled: Boolean = false,
    val deviceChannelStatus: DeviceChannelStatus = DeviceChannelStatus(),
    // Phone sync (sealed /phone/* routes: status, calendar, contacts, alarms)
    val phoneSyncEnabled: Boolean = false,
    val phoneSyncStatus: PhoneSyncStatus = PhoneSyncStatus(),
    // Root stealth manager (Magisk) opt-in: channel advertises the device-stealth cap
    val stealthControlEnabled: Boolean = false,
    // Vehicle screen (Tier 0 CarInfo telemetry from Android Auto; local only, no network)
    val showVehicle: Boolean = false,
)

data class ConduitUiState(
    val baseUrl: String = "",
    val username: String = "",
    val password: String = "",
    val token: String = "",
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val error: String? = null,
    val sessions: List<SessionRow> = emptyList(),
    val loadingSessions: Boolean = false,
    val current: SessionRow? = null,
    val messages: List<ChatMessage> = emptyList(),
    val busy: Boolean = false,
    val approval: ApprovalRequest? = null,
    val clarify: ClarifyRequest? = null,
    val model: String? = null,
    val modelOptions: List<ModelChoice> = emptyList(),
    val loadingModels: Boolean = false,
    val showModelPicker: Boolean = false,
    val renameTarget: SessionRow? = null,
    val deleteTarget: SessionRow? = null,
    val attachments: List<StagedAttachment> = emptyList(),
    val attaching: Boolean = false,
    val commands: List<CommandEntry> = emptyList(),
    val stats: SessionStats? = null,
    val showStats: Boolean = false,
    val theme: String = "system",
    val queued: List<QueuedPrompt> = emptyList(),
    val showCron: Boolean = false,
    val cronJobs: List<CronJob> = emptyList(),
    val loadingCron: Boolean = false,
    val showMcp: Boolean = false,
    val mcpServers: List<McpServer> = emptyList(),
    val loadingMcp: Boolean = false,
    val showProfiles: Boolean = false,
    val profiles: List<ProfileInfo> = emptyList(),
    val loadingProfiles: Boolean = false,
    val showSkills: Boolean = false,
    val skillCategories: List<SkillCategory> = emptyList(),
    val loadingSkills: Boolean = false,
    val skillFilter: String = "",
    val sharedText: String? = null,
    val pendingNewChat: Boolean = false,
    val showTools: Boolean = false,
    val showTerminal: Boolean = false,
    val terminalLog: List<String> = emptyList(),
    val terminalBusy: Boolean = false,
    val preview: PreviewPayload? = null,
    val previewLoading: Boolean = false,
    val showSettings: Boolean = false,
    val imgData: Map<String, String> = emptyMap(),
    val pinned: Set<String> = emptySet(),
    val showProjects: Boolean = false,
    val projects: List<ProjectInfo> = emptyList(),
    val loadingProjects: Boolean = false,
    val voice: VoiceUi = VoiceUi(),
    val showFiles: Boolean = false,
    val fsPath: String = "",
    val fsEntries: List<FsEntry> = emptyList(),
    val fsLoading: Boolean = false,
    val fsFile: FsFile? = null,
    val fsFileLoading: Boolean = false,
    val fsSaving: Boolean = false,
    val toolsets: List<Toolset> = emptyList(),
    val loadingTools: Boolean = false,
    // ---- conduit_push plugin chat extras (docs/CONTRACT_CHAT_EXTRAS.md) ----
    val capabilities: Set<String> = emptySet(),
    val doneMarks: List<ChatDoneMark> = emptyList(),
    val mutedChats: List<MutedChat> = emptyList(),
    val previews: Map<String, LatestPreview> = emptyMap(),
    val seenAt: Map<String, Double> = emptyMap(),
    val muteTarget: SessionRow? = null,
    val chatUsage: SessionUsage? = null,
    val replySpeeds: List<ReplySpeed> = emptyList(),
    val contextBaseline: ContextBaseline? = null,
    val liveWork: ChatLiveWork? = null,
    val liveStep: LiveStep? = null,
    val loadingOlder: Boolean = false,
    val hasMoreHistory: Boolean = false,
    val historyEpoch: Int = 0,
    val predictions: List<Prediction> = emptyList(),
    val predictEnabled: Boolean = false,
    val showSideQuestion: Boolean = false,
    val sideQuestionBusy: Boolean = false,
    val sideQuestionAnswer: String? = null,
    val sideQuestionError: String? = null,
    // ---- rich cards (docs/CONTRACT_CARDS.md) ----
    val checklistTicks: Map<String, List<String>> = emptyMap(),
    val diffCache: Map<String, RichDiff> = emptyMap(),
    val reviewRounds: Map<String, ReviewRound> = emptyMap(),
    // ---- rich surfaces: artifacts / Live Pages / workspace / host terminals ----
    val showArtifacts: Boolean = false,
    val artifacts: List<ArtifactItem> = emptyList(),
    val artifactsNextBefore: Long? = null,
    val artifactsLoading: Boolean = false,
    val artifactsLoadingMore: Boolean = false,
    val artifactsKind: String = "all",
    val artifactsQuery: String = "",
    val artifactPins: List<ArtifactPin> = emptyList(),
    val mediaDataUrl: String? = null,
    val showPages: Boolean = false,
    val pages: List<PageSummary> = emptyList(),
    val pagesLoading: Boolean = false,
    val pagesMeta: PageMeta? = null,
    val pagePreview: PreviewPayload? = null,
    val pagePreviewLoading: Boolean = false,
    val pageVersion: Int? = null,
    val showWorkspace: Boolean = false,
    val wsRoot: String = "",
    val wsMode: String = "files",
    val wsPath: String = "",
    val wsEntries: List<WorkspaceEntry> = emptyList(),
    val wsLoading: Boolean = false,
    val wsTruncated: Boolean = false,
    val wsQuery: String = "",
    val wsSearch: WorkspaceSearchResult? = null,
    val wsSearching: Boolean = false,
    val wsRecent: List<WorkspaceEntry> = emptyList(),
    val wsFile: WorkspaceFile? = null,
    val wsFileLoading: Boolean = false,
    val wsSaving: Boolean = false,
    val wsGitStatus: GitStatus? = null,
    val wsGitLog: GitLog? = null,
    val wsGitBranches: GitBranches? = null,
    val wsGitDiff: GitDiff? = null,
    val wsGitDiffPath: String? = null,
    val wsGitLoading: Boolean = false,
    val wsGitOps: WorkspaceGitOps = WorkspaceGitOps(),
    val wsReviews: List<ReviewChangeSet> = emptyList(),
    val wsReviewsLoading: Boolean = false,
    val wsResolveResult: ResolveResult? = null,
    val wsError: String? = null,
    val showPluginTerminals: Boolean = false,
    val pluginTerminals: List<TerminalRow> = emptyList(),
    val pluginTerminalsLoading: Boolean = false,
    val pluginTerminalsAvailable: Boolean = true,
    val pluginTerminalsReason: String? = null,
    val pluginTerminalEnabled: Boolean = false,
    val pluginTerminal: TerminalRow? = null,
    val pluginTerminalOutput: String = "",
    val pluginTerminalConnected: Boolean = false,
    val pluginTerminalExited: Boolean = false,
    val pluginTerminalExitCode: Int? = null,
    // ---- Local Live call (docs/CONTRACT_VOICE.md §3.5/§7) ----
    val localLive: LocalLiveUi = LocalLiveUi(),
    // ---- Pulse (docs/CONTRACT_PULSE.md) ----
    val showPulse: Boolean = false,
    val pulseFeed: PulseFeed? = null,
    val pulseFeedLoading: Boolean = false,
    val pulseState: PulseState? = null,
    val pulseStateLoading: Boolean = false,
    val pulseLearned: PulseLearned? = null,
    val pulseLeftOut: List<PulseLeftOut> = emptyList(),
    val pulseMemory: List<PulseMemoryItem> = emptyList(),
    val pulseMemoryLoading: Boolean = false,
    val pulseBusy: Boolean = false,
    val pulseError: String? = null,
    val pulseUndo: PulseUndo? = null,
    /** Text Do it / Ask (or share) leaves in the chat composer; ChatScreen consumes it once. */
    val pendingDraft: String? = null,
    // ---- Tasks / Kanban (docs/CONTRACT_TASKS_FEEDS.md §2-§6) ----
    val showTasks: Boolean = false,
    /** False once the Kanban plugin answers 404/405/501 on GET /boards (Tasks entry hides). */
    val kanbanAvailable: Boolean = true,
    val kanbanBoards: List<KanbanBoardMeta> = emptyList(),
    val kanbanBoardSlug: String? = null,
    val kanbanBoard: KanbanBoard? = null,
    val kanbanBoardLoading: Boolean = false,
    val kanbanTaskDetail: KanbanTaskDetail? = null,
    val kanbanTaskDetailId: String? = null,
    val kanbanDetailLoading: Boolean = false,
    val kanbanBusy: Boolean = false,
    val kanbanError: String? = null,
    val kanbanChatTasks: List<ChatKanbanTask> = emptyList(),
    val kanbanChatTasksSupported: Boolean = true,
    /** Advanced actions + live events (nested for the JVM ctor slot cap). */
    val kanbanExtra: KanbanExtraUi = KanbanExtraUi(),
    // ---- Inbox / Feeds (docs/CONTRACT_TASKS_FEEDS.md §7; feeds-only on this host) ----
    val showInbox: Boolean = false,
    /** "feeds" (feed list) or "reports" (reports list for a feed / All unread). */
    val feedView: String = "feeds",
    val feeds: List<Feed> = emptyList(),
    val feedsLoading: Boolean = false,
    val feedListener: FeedListener? = null,
    val feedReports: List<FeedReport> = emptyList(),
    val feedReportsNext: String? = null,
    val feedReportsLoading: Boolean = false,
    val feedReportsMore: Boolean = false,
    val feedReportsFeedId: String? = null,
    val feedReportsUnreadOnly: Boolean = false,
    val feedReport: FeedReport? = null,
    val feedBusy: Boolean = false,
    val feedError: String? = null,
    // ---- Bots Home (docs/CONTRACT_BOTS.md) ----
    /** True once `profiles.list` has answered successfully (the Bots menu entry gates on it). */
    val botsSupported: Boolean = false,
    val showBots: Boolean = false,
    val bots: List<BotProfile> = emptyList(),
    val botsLoading: Boolean = false,
    val botsError: String? = null,
    /** "grid" or "list" layout for Bots Home. */
    val botsView: String = "grid",
    val botNotice: String? = null,
    val botOpError: String? = null,
    val botAvatars: Map<String, String> = emptyMap(),
    val botStatuses: Map<String, BotStatus> = emptyMap(),
    /** Non-null while a bot overview is on screen. */
    val botOverviewName: String? = null,
    val botDetails: BotDetails? = null,
    val botDetailsLoading: Boolean = false,
    val botWork: BotWorkSnapshot? = null,
    val botWorkLoading: Boolean = false,
    val botHolds: BotHolds? = null,
    val botHoldsLoading: Boolean = false,
    val botPolicy: BotDirectoryPolicy? = null,
    val botPolicyLoading: Boolean = false,
    val botPlugin: BotPluginState? = null,
    val botPluginBusy: Boolean = false,
    val botBusy: Boolean = false,
    val botDeleteTarget: BotProfile? = null,
    /** Bots advanced (edit/duplicate/avatar, work actions+settings, holds/policy edits) — grouped for the slot cap. */
    val botsAdvanced: BotWorkSettingsUi = BotWorkSettingsUi(),
    /** Set while the open chat is a bot's canonical Bot Chat (drives profile-scoped RPCs). */
    val currentBotProfile: String? = null,
    val currentBotLabel: String? = null,
    // ---- Group Rooms / Group Chats (docs/CONTRACT_ROOMS.md) ----
    /** Grouped so the data-class constructor stays under the JVM 255-slot limit. */
    val rooms: RoomsUiState = RoomsUiState(),
    // ---- in-app update (download portal)
    val update: UpdateUiState = UpdateUiState(),
    // ---- Waiting + Settings extras (notifications, speech server, plugin self-update)
    val extrasPanels: ExtrasPanelsUi = ExtrasPanelsUi(),
    // ---- Surfaces extras (artifact media playback; workspace preview/terminal settings stay UI-local)
    val surfacesExtras: SurfacesExtrasUi = SurfacesExtrasUi(),
)

class ConduitViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConnectionStore(app)

    private val _state = MutableStateFlow(
        ConduitUiState(
            baseUrl = store.baseUrl,
            username = store.username,
            password = store.password,
            token = store.token,
            theme = store.theme,
            pinned = store.pinnedSessions,
            seenAt = store.seenAt,
            predictEnabled = store.predictReplies,
        )
    )
    val state: StateFlow<ConduitUiState> = _state.asStateFlow()

    override fun onCleared() {
        stopLocalLive()
        stopVoiceSpeak()
        if (instance === this) instance = null
        super.onCleared()
    }

    init {
        instance = this
        Appearance.dynamicColor = store.dynamicColor
        Appearance.accentChoice = ConduitAccentChoice.fromKey(store.accentChoice)
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(
                deviceControlEnabled = store.deviceControlEnabled,
                deviceChannelStatus = DeviceChannel.status.value,
                stealthControlEnabled = store.stealthControlEnabled,
                phoneSyncEnabled = store.phoneSyncEnabled,
                phoneSyncStatus = PhoneSync.status.value,
            ))
        }
        viewModelScope.launch {
            DeviceChannel.status.collect { st ->
                _state.update { s -> s.copy(extrasPanels = s.extrasPanels.copy(deviceChannelStatus = st)) }
            }
        }
        viewModelScope.launch {
            PhoneSync.status.collect { st ->
                _state.update { s -> s.copy(extrasPanels = s.extrasPanels.copy(phoneSyncStatus = st)) }
            }
        }
        // Creds are saved: go straight back in on launch.
        if (_state.value.baseUrl.isNotBlank() &&
            (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank())
        ) {
            connect()
        }
        maybeAutoCheckUpdates()
    }

    // ---- in-app update (https://download.gophernuttz.us) ----
    private var updateJob: Job? = null
    private var updateRelease: UpdateRelease? = null

    private fun installedUpdateMillis(): Long = runCatching {
        val app = getApplication<Application>()
        app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
    }.getOrDefault(0L)

    /** Auto-check once per day on launch; sets `updateAvailable` for the chats banner. */
    fun maybeAutoCheckUpdates() {
        val since = System.currentTimeMillis() - store.updateLastCheck
        if (store.updateLastCheck > 0L && since < 24L * 60 * 60 * 1000) return
        if (_state.value.update.updateChecking || _state.value.update.updateDownloading) return
        checkForUpdates(silent = true)
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_state.value.update.updateChecking || _state.value.update.updateDownloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _state.update {
                it.copy(update = it.update.copy(
                    updateChecking = true,
                    updateStatus = if (silent && it.update.updateStatus.isNotBlank()) it.update.updateStatus else "Checking for updates…",
                ))
            }
            try {
                val rel = AppUpdater.fetchLatest()
                if (rel == null) {
                    _state.update {
                        it.copy(update = it.update.copy(
                            updateChecking = false,
                            updateAvailable = false,
                            updateStatus = "No builds found on the download portal.",
                        ))
                    }
                    return@launch
                }
                store.updateLastCheck = System.currentTimeMillis()
                updateRelease = rel
                val newer = rel.modifiedMillis > installedUpdateMillis()
                if (newer) {
                    _state.update {
                        it.copy(update = it.update.copy(
                            updateChecking = false,
                            updateAvailable = true,
                            updateReleaseName = rel.name,
                            updateReleaseSize = rel.sizeLabel,
                            updateStatus = "Update available (" + rel.sizeLabel + ")",
                        ))
                    }
                } else {
                    _state.update {
                        it.copy(update = it.update.copy(
                            updateChecking = false,
                            updateAvailable = false,
                            updateReleaseName = rel.name,
                            updateReleaseSize = rel.sizeLabel,
                            updateStatus = "Up to date",
                        ))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(update = it.update.copy(
                        updateChecking = false,
                        updateStatus = if (silent) it.update.updateStatus else "Couldn't check for updates: " + (e.message ?: "no network"),
                    ))
                }
            }
        }
    }

    fun setUpdateNotice(msg: String) = _state.update { it.copy(update = it.update.copy(updateStatus = msg)) }

    fun downloadUpdate() {
        val rel = updateRelease ?: run {
            _state.update { it.copy(update = it.update.copy(updateStatus = "Check for updates first.")) }
            return
        }
        if (_state.value.update.updateDownloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val dir = java.io.File(app.cacheDir, "updates").apply { mkdirs() }
            val dest = java.io.File(dir, "hermes-conduit-update.apk")
            runCatching { dest.delete() }
            _state.update {
                it.copy(update = it.update.copy(
                    updateDownloading = true,
                    updateProgress = 0f,
                    updateProgressText = "Starting download…",
                    updateInstallPath = null,
                    updateStatus = "Downloading update…",
                ))
            }
            try {
                AppUpdater.download(rel, dest) { done, total ->
                    _state.update {
                        it.copy(update = it.update.copy(
                            updateProgress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null,
                            updateProgressText = "Downloading… " + AppUpdater.formatBytes(done) +
                                (if (total > 0) " / " + AppUpdater.formatBytes(total) else ""),
                        ))
                    }
                }
                _state.update {
                    it.copy(update = it.update.copy(
                        updateDownloading = false,
                        updateProgress = 1f,
                        updateProgressText = "Downloaded " + rel.sizeLabel,
                        updateStatus = "Update ready to install",
                        updateInstallPath = dest.absolutePath,
                    ))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(update = it.update.copy(
                        updateDownloading = false,
                        updateProgress = null,
                        updateProgressText = "",
                        updateStatus = "Download failed: " + (e.message ?: "error"),
                    ))
                }
            }
        }
    }

    fun consumeUpdateInstall() = _state.update { it.copy(update = it.update.copy(updateInstallPath = null)) }

    /** App shortcut (NEW_CHAT / ASK): create a chat now, or as soon as we connect. */
    fun requestNewChat() {
        if (_state.value.connected) {
            newSession()
        } else {
            _state.update { it.copy(pendingNewChat = true) }
            if (rpc == null && _state.value.baseUrl.isNotBlank() &&
                (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank()) &&
                !_state.value.connecting
            ) connect()
        }
    }

    /** Deep link conduit://new?text=…: new chat with the composer pre-filled. */
    fun requestNewChatWithText(text: String?) {
        if (!text.isNullOrBlank()) _state.update { it.copy(sharedText = text) }
        requestNewChat()
    }

    /** Deep link conduit://chat/<id>: open that chat (resumes immediately when connected). */
    fun requestOpenSession(sessionId: String) {
        val id = sessionId.trim()
        if (id.isEmpty()) return
        val st = _state.value
        if (st.connected && rpc != null) {
            val row = st.sessions.firstOrNull { it.id == id } ?: SessionRow(id = id, title = "Chat")
            openSession(row)
        } else {
            pendingOpenSessionId = id
            if (rpc == null && st.baseUrl.isNotBlank() &&
                (st.password.isNotEmpty() || st.token.isNotBlank()) && !st.connecting
            ) connect()
        }
    }

    /**
     * Quick reply from the reply notification. With a [sessionId] (a recent-chat action on the
     * notification) the prompt goes to that chat even when it isn't the open one; without one it
     * keeps the old behaviour of sending straight into the open chat.
     */
    fun onQuickReply(text: String, sessionId: String? = null): Boolean {
        val curId = _state.value.current?.id
        if (!sessionId.isNullOrBlank() && sessionId != curId) {
            return sendQuickReplyToSession(sessionId, text)
        }
        if (rpc != null && _state.value.connected && _state.value.current != null) {
            recordReplyHistory(curId, self = true, text = text)
            sendPrompt(text)
            return true
        }
        onShareText(text)
        return false
    }

    /** Submit a quick-reply prompt to a specific session without opening it (notification action). */
    fun sendQuickReplyToSession(sessionId: String, text: String): Boolean {
        val client = rpc ?: return false
        if (!_state.value.connected || client.closed.value != null) return false
        val msg = text.trim()
        if (msg.isEmpty() || sessionId.isBlank()) return false
        recordReplyHistory(sessionId, self = true, text = msg)
        viewModelScope.launch {
            try {
                val authority = client.sessionAuthority.value
                client.call("prompt.submit", profiled(sessionId, buildJsonObject {
                    put("session_id", sessionId)
                    put("text", msg)
                    if (authority) put("submission_id", UUID.randomUUID().toString())
                }))
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "quick reply failed") }
            }
        }
        return true
    }

    /**
     * Android Auto shortcut / Talk row: submit [text] to the open chat, or start a new chat and
     * submit there when no chat is open. Returns false only when the gateway isn't connected.
     */
    fun sendCarPrompt(text: String): Boolean {
        val client = rpc ?: return false
        if (!_state.value.connected || client.closed.value != null) return false
        val msg = text.trim()
        if (msg.isEmpty()) return false
        val cur = _state.value.current
        if (cur != null) return sendQuickReplyToSession(cur.id, msg)
        viewModelScope.launch {
            try {
                val createParams = if (client.sessionAuthority.value) buildJsonObject {
                    put("source", "gui")
                    put("request_id", UUID.randomUUID().toString())
                } else buildJsonObject {
                    put("cols", 96)
                    put("source", "desktop")
                }
                val res = client.call("session.create", createParams)
                val sid = res.jsonObject.str("session_id") ?: return@launch
                val row = SessionRow(id = sid, title = "New chat")
                _state.update { it.copy(current = row, messages = emptyList(), busy = false) }
                openSession(row)
                loadSessions()
                val authority = client.sessionAuthority.value
                client.call("prompt.submit", profiled(sid, buildJsonObject {
                    put("session_id", sid)
                    put("text", msg)
                    if (authority) put("submission_id", UUID.randomUUID().toString())
                }))
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "quick reply failed") }
            }
        }
        return true
    }

    fun onShareText(text: String) {
        _state.update { it.copy(sharedText = text) }
        if (rpc != null && _state.value.connected && _state.value.current == null) newSession()
    }

    fun clearSharedText() = _state.update { it.copy(sharedText = null) }

    private val pendingShareAttachments = mutableListOf<ShareAttachmentInput>()

    /** Share-sheet files/images: open a fresh chat and stage them once it is resumed. */
    fun shareAttachments(items: List<ShareAttachmentInput>) {
        if (items.isEmpty()) return
        synchronized(pendingShareAttachments) { pendingShareAttachments.addAll(items) }
        // A fresh shared chat starts clean; don't carry over chips staged in the previous chat.
        _state.update { it.copy(attachments = emptyList()) }
        val st = _state.value
        if (st.connected && rpc != null) {
            newSession()
        } else {
            _state.update { it.copy(pendingNewChat = true) }
            if (rpc == null && st.baseUrl.isNotBlank() &&
                (st.password.isNotEmpty() || st.token.isNotBlank()) && !st.connecting
            ) connect()
        }
    }

    private fun drainPendingShareAttachments() {
        val items = synchronized(pendingShareAttachments) {
            val copy = pendingShareAttachments.toList()
            pendingShareAttachments.clear()
            copy
        }
        if (items.isEmpty() || rpc == null || _state.value.current == null) return
        for (item in items) {
            val mime = item.mime.ifBlank { "application/octet-stream" }
            if (mime.startsWith("image/")) attachImage(item.name, mime, item.bytes)
            else attachFile(item.name, mime, item.bytes)
        }
    }

    fun setTheme(t: String) {
        store.theme = t
        _state.update { it.copy(theme = t) }
    }

    private var rpc: HermesRpc? = null
    private var api: HermesApi? = null
    /** Session id → bot profile for profile-scoped session RPCs (Bot Chats live in the bot's state.db). */
    private val sessionProfiles = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var botsPollJob: Job? = null
    private var botOpenFlight: String? = null
    private val botAvatarTried = java.util.Collections.synchronizedSet(HashSet<String>())
    private var pulse: PulseClient? = null
    private var pulsePollJob: Job? = null
    private var pulseSeenMarked: Boolean = false
    private var pendingOpenPulse: Boolean = false
    private var pendingOpenLocalLive: Boolean = false
    private var pendingOpenBots: Boolean = false
    private var pendingOpenInbox: Boolean = false
    private var pendingOpenSessionId: String? = null
    private var extras: ConduitExtras? = null
    private var surfaces: ConduitSurfaces? = null
    private var kanban: ConduitKanban? = null
    private var kanbanPollJob: Job? = null
    private var kanbanWsJob: Job? = null
    private var kanbanWsClient: KanbanEventSocket? = null
    private var kanbanWsBoard: String? = null
    private var kanbanWsCursor: Long? = null
    private var kanbanWsFatalBoard: String? = null
    private var kanbanEventRefreshJob: Job? = null
    private var kanbanPendingRefresh: Boolean = false
    private var rooms: ConduitRooms? = null
    private var roomPollJob: Job? = null
    private var roomsListPollJob: Job? = null
    private var feedsPollJob: Job? = null
    private var waitingPollJob: Job? = null
    private var selfUpdatePollJob: Job? = null
    private var terminalSocket: PluginTerminalSocket? = null
    private var terminalEnd: Int = 0
    private var artifactMediaJob: Job? = null
    private var liveJob: Job? = null
    private var liveSid: String? = null
    private var historyRows = 0
    private var sideQuestionJob: Job? = null
    private var revision = 0
    private var generation = 0
    private var eventJob: Job? = null
    private var closedJob: Job? = null
    private var requestJob: Job? = null

    // Local Live call: plugin relay socket, mic, playback, and the Hermes turn being answered.
    @Volatile private var localLiveSocket: LocalLiveSocket? = null
    @Volatile private var localLiveMic: LocalLiveMic? = null
    @Volatile private var localLivePlayer: LocalLivePlayer? = null
    private var localLivePingJob: Job? = null
    private var localLiveReadinessJob: Job? = null
    @Volatile private var localLiveReadinessMarker: String? = null
    @Volatile private var localLiveGreetingPending: String? = null
    private val localLiveAnsweredMarkers = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var localLiveTurnId: String? = null
    @Volatile private var localLiveTurnSession: String? = null
    @Volatile private var localLiveTurnText: StringBuilder = StringBuilder()
    /** Car-initiated Local Live ("Listen on Android Auto" / car voice screen): request audio focus, no phone screen. */
    @Volatile private var localLiveCarCall: Boolean = false
    @Volatile private var localLiveCarPending: Boolean = false
    /** Telecom "Call Hermes" owns call audio focus/route itself (no separate car media focus). */
    @Volatile private var localLiveTelecomCall: Boolean = false
    private var localLiveFocusRequest: AudioFocusRequest? = null
    private val localLiveMainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val localLiveFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // A call or another app took audio: end the car call cleanly instead of crashing.
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            runCatching {
                localLiveMainHandler.post {
                    runCatching { if (localLiveCarCall) stopLocalLive() }
                }
            }
        }
    }

    fun setBaseUrl(v: String) {
        store.baseUrl = v.trim()
        _state.update { it.copy(baseUrl = v.trim()) }
    }

    fun setUsername(v: String) {
        store.username = v.trim()
        _state.update { it.copy(username = v.trim()) }
    }

    fun setPassword(v: String) {
        store.password = v
        _state.update { it.copy(password = v) }
    }

    fun setToken(v: String) {
        store.token = v.trim()
        _state.update { it.copy(token = v.trim()) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun openSettings() {
        _state.update { it.copy(showSettings = true) }
        loadSettingsExtras()
    }

    fun closeSettings() {
        selfUpdatePollJob?.cancel()
        selfUpdatePollJob = null
        _state.update { it.copy(showSettings = false) }
    }

    // ---------------------------------------------- Waiting / Needs you (waiting.py)

    fun openWaiting() {
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(showWaiting = true, waitingError = null, waitingNotice = null))
        }
        loadWaiting()
        startWaitingPolling()
    }

    fun closeWaiting() {
        waitingPollJob?.cancel()
        waitingPollJob = null
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(showWaiting = false, waitingBusyId = null))
        }
    }

    /** Poll GET /waiting every 15 s while the screen is visible and the app is in front. */
    private fun startWaitingPolling() {
        waitingPollJob?.cancel()
        waitingPollJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val st = _state.value
                if (!st.extrasPanels.showWaiting || !st.connected) break
                if (!inForeground) continue
                loadWaiting(silent = true)
            }
        }
    }

    fun loadWaiting(silent: Boolean = false) {
        val ex = extras ?: return
        if (!ex.has("waiting-list")) return
        viewModelScope.launch {
            if (!silent) {
                _state.update { it.copy(extrasPanels = it.extrasPanels.copy(waitingLoading = true, waitingError = null)) }
            }
            val res = ex.waitingListing()
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.value != null) {
                    st.copy(extrasPanels = ep.copy(waitingListing = res.value, waitingLoading = false, waitingError = null))
                } else {
                    st.copy(
                        extrasPanels = ep.copy(
                            waitingLoading = false,
                            waitingError = if (!silent || ep.waitingListing == null) res.error else ep.waitingError,
                        )
                    )
                }
            }
        }
    }

    /** Open the chat a waiting row names (falls back to a synthetic row so openSession resumes it). */
    fun openWaitingChat(sessionId: String, title: String = "") {
        val id = sessionId.trim()
        if (id.isEmpty()) return
        closeWaiting()
        val st = _state.value
        val row = st.sessions.firstOrNull { it.id == id } ?: SessionRow(id = id, title = title.ifBlank { "Chat" })
        openSession(row)
    }

    /**
     * Deny an approval from its waiting row. `POST /waiting/approval` only answers a *pushed*
     * approval; approving needs the command_sha the list never shows, so Approve stays on the
     * chat card / notification. The plugin's status/message is shown verbatim.
     */
    fun denyWaitingApproval(row: WaitingRow) {
        val ex = extras ?: return
        val sessionId = row.sessionIds.firstOrNull() ?: return
        if (_state.value.extrasPanels.waitingBusyId != null) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(waitingBusyId = row.id, waitingError = null, waitingNotice = null))
        }
        viewModelScope.launch {
            val res = ex.answerWaitingApproval(sessionId, "deny", "")
            val v = res.value
            val status = v?.str("status") ?: ""
            val message = v?.str("message")
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.error != null) {
                    st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingError = res.error))
                } else if (status == "answered") {
                    st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingNotice = message ?: "Denied."))
                } else {
                    st.copy(
                        extrasPanels = ep.copy(
                            waitingBusyId = null,
                            waitingError = message ?: "The host refused the answer: ${status.ifBlank { "unknown" }}",
                        )
                    )
                }
            }
            loadWaiting(silent = true)
        }
    }

    /** Answer one question of a waiting row's `decision` card (`POST /waiting/answer`). */
    fun answerWaitingCard(row: WaitingRow, questionId: String, answer: String) {
        val ex = extras ?: return
        val card = row.card ?: return
        if (card.requestId.isBlank() || questionId.isBlank()) return
        if (_state.value.extrasPanels.waitingBusyId != null) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(waitingBusyId = row.id, waitingError = null, waitingNotice = null))
        }
        viewModelScope.launch {
            val res = ex.answerWaitingCard(card.requestId, questionId, answer)
            val status = res.value?.str("status") ?: ""
            _state.update { st ->
                val ep = st.extrasPanels
                when {
                    res.error != null -> st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingError = res.error))
                    status == "answered" || status == "already_answered" ->
                        st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingNotice = if (status == "answered") "Answer sent." else "That question was already answered."))
                    else -> st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingError = "The host refused the answer: ${status.ifBlank { "unknown" }}"))
                }
            }
            loadWaiting(silent = true)
        }
    }

    /** Act on an asked question (`POST /workstreams/{id}/{action}`): approve, decline, dismiss or answer. */
    fun actWaitingQuestion(q: WaitingAskedQuestion, action: String, choice: String? = null) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.waitingBusyId != null) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(waitingBusyId = q.id, waitingError = null, waitingNotice = null))
        }
        viewModelScope.launch {
            val body = buildJsonObject { if (choice != null) put("choice", choice) }
            val res = ex.botWorkAction(null, q.id, action, body)
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.error != null) st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingError = res.error))
                else st.copy(extrasPanels = ep.copy(waitingBusyId = null, waitingNotice = "Sent: $action"))
            }
            loadWaiting(silent = true)
        }
    }

    // ------------------------------------------- Settings extras: notifications / speech / self

    private fun loadSettingsExtras() {
        val ex = extras ?: return
        _state.update { st ->
            st.copy(extrasPanels = st.extrasPanels.copy(
                pluginVersion = ex.version,
                pluginLoadedVersion = ex.loadedVersion,
                pluginManaged = ex.managed,
                pluginRestartNeeded = ex.restartNeeded,
            ))
        }
        if (ex.has("reply-sources")) loadReplySources()
        if (ex.has("cron-notifications")) loadCronNotifications()
        if (ex.has("speech-server")) loadSpeechServer()
        if (ex.has("self-update")) loadSelfUpdateStatus()
        if (ex.has("conduit-prefs")) loadPrefs()
        if (ex.has("media-models")) loadMediaModels()
    }

    fun loadReplySources() {
        val ex = extras ?: return
        viewModelScope.launch {
            val res = ex.replySourcesSettings()
            _state.update { st ->
                val ep = st.extrasPanels
                when {
                    res.value != null -> st.copy(extrasPanels = ep.copy(replySources = res.value, replySourcesError = null))
                    res.error != null -> st.copy(extrasPanels = ep.copy(replySourcesError = res.error))
                    else -> st
                }
            }
        }
    }

    fun setReplySource(source: String, notify: Boolean) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.replySourcesBusy != null) return
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(replySourcesBusy = source, replySourcesError = null)) }
        viewModelScope.launch {
            val res = ex.setReplySource(source, notify)
            _state.update { st ->
                val ep = st.extrasPanels
                when {
                    res.value != null -> st.copy(extrasPanels = ep.copy(replySources = res.value, replySourcesBusy = null, replySourcesError = null))
                    else -> st.copy(extrasPanels = ep.copy(replySourcesBusy = null, replySourcesError = res.error ?: "Could not change this setting"))
                }
            }
        }
    }

    fun loadCronNotifications() {
        val ex = extras ?: return
        viewModelScope.launch {
            val res = ex.cronNotifications()
            _state.update { st ->
                val ep = st.extrasPanels
                when {
                    res.value != null -> st.copy(extrasPanels = ep.copy(cronNotifications = res.value, cronNotificationsError = null))
                    res.error != null -> st.copy(extrasPanels = ep.copy(cronNotificationsError = res.error))
                    else -> st
                }
            }
        }
    }

    fun setCronJobNotify(jobId: String, notify: Boolean) = updateCronNotification("$jobId|notify") { ex ->
        ex.setCronJobNotify(jobId, notify)
    }

    fun setCronJobAct(jobId: String, act: Boolean) = updateCronNotification("$jobId|act") { ex ->
        ex.setCronJobAct(jobId, act)
    }

    private fun updateCronNotification(key: String, call: suspend (ConduitExtras) -> app.hermesconduit.net.FeedOp<CronNotifications>) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.cronNotificationsBusy != null) return
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(cronNotificationsBusy = key, cronNotificationsError = null)) }
        viewModelScope.launch {
            val res = call(ex)
            _state.update { st ->
                val ep = st.extrasPanels
                when {
                    res.value != null -> st.copy(extrasPanels = ep.copy(cronNotifications = res.value, cronNotificationsBusy = null, cronNotificationsError = null))
                    else -> st.copy(extrasPanels = ep.copy(cronNotificationsBusy = null, cronNotificationsError = res.error ?: "Could not change this setting"))
                }
            }
        }
    }

    fun checkQuietTurn() {
        val ex = extras ?: return
        val sid = _state.value.current?.id ?: return
        viewModelScope.launch {
            val res = ex.quietTurn(listOf(sid))
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.value != null) {
                    st.copy(extrasPanels = ep.copy(quietTurn = res.value, quietTurnCheckedId = sid, quietTurnError = null))
                } else {
                    st.copy(extrasPanels = ep.copy(quietTurnError = res.error ?: "Could not read the quiet-turn decision"))
                }
            }
        }
    }

    fun loadSpeechServer() {
        val ex = extras ?: return
        viewModelScope.launch {
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(speechStatusLoading = true)) }
            val st = ex.speechServerStatus()
            val presets = ex.speechServerPresets()
            _state.update { cur ->
                val ep = cur.extrasPanels
                cur.copy(extrasPanels = ep.copy(
                    speechStatus = st.value ?: ep.speechStatus,
                    speechStatusError = st.error,
                    speechStatusLoading = false,
                    speechPresets = if (presets.isNotEmpty()) presets else ep.speechPresets,
                ))
            }
        }
    }

    fun testSpeechServer() {
        val ex = extras ?: return
        if (_state.value.extrasPanels.speechTesting) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(speechTesting = true, speechTest = null, speechTestError = null))
        }
        viewModelScope.launch {
            val res = ex.speechServerTest()
            _state.update { st ->
                st.copy(extrasPanels = st.extrasPanels.copy(
                    speechTesting = false,
                    speechTest = res.value,
                    speechTestError = res.error,
                ))
            }
            loadSpeechServer()
        }
    }

    fun loadSelfUpdateStatus() {
        val ex = extras ?: return
        viewModelScope.launch {
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(selfUpdateLoading = true)) }
            val res = ex.selfUpdateStatus()
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.value != null) {
                    st.copy(extrasPanels = ep.copy(
                        selfUpdate = res.value,
                        selfUpdateLoading = false,
                        selfUpdateError = null,
                        pluginLoadedVersion = res.value.loadedVersion?.takeIf { it.isNotBlank() } ?: ep.pluginLoadedVersion,
                    ))
                } else {
                    st.copy(extrasPanels = ep.copy(
                        selfUpdateLoading = false,
                        selfUpdateError = res.error ?: ep.selfUpdateError,
                    ))
                }
            }
            pollSelfUpdateWhileRunning()
        }
    }

    private fun pollSelfUpdateWhileRunning() {
        val job = _state.value.extrasPanels.selfUpdate?.job ?: return
        if (!job.running) return
        if (selfUpdatePollJob?.isActive == true) return
        selfUpdatePollJob = viewModelScope.launch {
            while (isActive) {
                delay(4_000)
                val st = _state.value
                if (!st.showSettings || !st.connected) break
                val cur = st.extrasPanels.selfUpdate?.job ?: break
                if (!cur.running) break
                val ex = extras ?: break
                val res = ex.selfUpdateStatus()
                if (res.value != null) {
                    _state.update { s ->
                        s.copy(extrasPanels = s.extrasPanels.copy(
                            selfUpdate = res.value,
                            pluginLoadedVersion = res.value.loadedVersion?.takeIf { it.isNotBlank() } ?: s.extrasPanels.pluginLoadedVersion,
                        ))
                    }
                }
            }
        }
    }

    fun startPluginUpdate() {
        val ex = extras ?: return
        if (_state.value.extrasPanels.selfUpdateBusy) return
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(selfUpdateBusy = true, selfUpdateError = null)) }
        viewModelScope.launch {
            val res = ex.startSelfUpdate()
            _state.update { st ->
                val ep = st.extrasPanels
                if (res.value != null) {
                    st.copy(extrasPanels = ep.copy(
                        selfUpdateBusy = false,
                        selfUpdate = SelfUpdateStatus(job = res.value, loadedVersion = ep.selfUpdate?.loadedVersion),
                    ))
                } else {
                    st.copy(extrasPanels = ep.copy(selfUpdateBusy = false, selfUpdateError = res.error ?: "Could not start the update"))
                }
            }
            loadSelfUpdateStatus()
        }
    }

    /** Save what's on the connection fields and dial again. */
    fun saveAndReconnect() {
        disconnect()
        connect()
    }

    // ------------------------------------------- host utilities: memory / prefs / media / event routes

    /** Extra header lines from the encrypted store (see ConnectionStore.extraHeaders). */
    fun extraHeadersText(): String = store.extraHeaders

    /** Persists extra header lines; takes effect on the next connect / reconnect. */
    fun setExtraHeaders(text: String) {
        store.extraHeaders = text
    }

    /**
     * `conduit://connect?url=…&username=…&token=…` (also `base`/`server`, `user`, `api_token`).
     * Prefills the connection fields; connects right away when a URL and a credential arrived
     * (unless `auto=false`), otherwise drops to the prefilled Connection screen. Never logs the
     * token.
     */
    fun applyConnectLink(uri: android.net.Uri) {
        val url = (uri.getQueryParameter("url") ?: uri.getQueryParameter("base")
            ?: uri.getQueryParameter("server"))?.trim().orEmpty()
        val user = (uri.getQueryParameter("username") ?: uri.getQueryParameter("user"))?.trim().orEmpty()
        val tok = (uri.getQueryParameter("token") ?: uri.getQueryParameter("api_token"))?.trim().orEmpty()
        if (url.isNotBlank()) setBaseUrl(url)
        if (user.isNotBlank()) setUsername(user)
        if (tok.isNotBlank()) setToken(tok)
        val auto = uri.getQueryParameter("auto")?.lowercase() != "false"
        val canConnect = url.isNotBlank() && (user.isNotBlank() || tok.isNotBlank())
        if (auto && canConnect) {
            if (_state.value.connected) disconnect()
            connect()
        } else if (_state.value.connected && url.isNotBlank()) {
            disconnect()
        }
    }

    // --- memory & personality (memory.py) ---

    fun openMemoryViewer() {
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(
                showMemory = true, memoryError = null, personalityError = null,
                memoryRecallError = null, memoryRecallResult = null,
            ))
        }
        loadMemoryViewer()
    }

    fun closeMemoryViewer() {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(showMemory = false)) }
    }

    fun setMemoryTab(tab: Int) {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(memoryTab = if (tab == 1) 1 else 0)) }
    }

    fun loadMemoryViewer() {
        val ex = extras ?: return
        val wantMemory = ex.has("memory")
        val wantPersonality = ex.has("personality")
        if (!wantMemory && !wantPersonality) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(
                memoryLoading = wantMemory,
                personalityLoading = wantPersonality,
                memoryError = null,
                personalityError = null,
            ))
        }
        if (wantMemory) {
            viewModelScope.launch {
                val res = ex.memoryContext()
                _state.update { s ->
                    val ep = s.extrasPanels
                    s.copy(extrasPanels = ep.copy(
                        memoryContext = res.value ?: ep.memoryContext,
                        memoryLoading = false,
                        memoryError = res.error,
                    ))
                }
            }
        }
        if (wantPersonality) {
            viewModelScope.launch {
                val res = ex.personalityDoc()
                _state.update { s ->
                    val ep = s.extrasPanels
                    s.copy(extrasPanels = ep.copy(
                        personality = res.value ?: ep.personality,
                        personalityLoading = false,
                        personalityError = res.error,
                    ))
                }
            }
        }
    }

    /** `POST /memory/recall` — read-only query against the host's external memory provider. */
    fun recallMemory(query: String) {
        val ex = extras ?: return
        val q = query.trim()
        if (q.isBlank() || _state.value.extrasPanels.memoryRecallBusy) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(
                memoryRecallBusy = true, memoryRecallError = null, memoryRecallResult = null,
            ))
        }
        viewModelScope.launch {
            val res = ex.memoryRecall(q)
            _state.update { s ->
                val ep = s.extrasPanels
                val v = res.value
                val text = v?.takeIf { it.available && it.results.isNotBlank() }?.results
                val err = res.error ?: when {
                    v == null -> null
                    text != null -> null
                    v.reason == "empty" -> "The memory provider returned nothing for that query."
                    v.reason == "utf8_budget_exceeded" -> "The memory provider's answer was too large."
                    v.reason == "too_many" -> "Too many memory lookups; try again shortly."
                    else -> "No external memory provider is set up for this profile (built-in memory is shown above)."
                }
                s.copy(extrasPanels = ep.copy(
                    memoryRecallBusy = false,
                    memoryRecallResult = text,
                    memoryRecallError = err,
                ))
            }
        }
    }

    // --- synced preferences (settings.py) ---

    fun loadPrefs() {
        val ex = extras ?: return
        viewModelScope.launch {
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(prefsLoading = true)) }
            val res = ex.conduitPrefs()
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) s.copy(extrasPanels = ep.copy(prefsView = res.value, prefsLoading = false, prefsError = null))
                else s.copy(extrasPanels = ep.copy(prefsLoading = false, prefsError = res.error ?: ep.prefsError))
            }
        }
    }

    /** `GET /conduit-prefs/export` — fetches the export JSON into state for Copy / Share / Save. */
    fun exportPrefs() {
        val ex = extras ?: return
        if (_state.value.extrasPanels.prefsBusy) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(prefsBusy = true, prefsError = null, prefsNotice = null, prefsExportJson = null))
        }
        viewModelScope.launch {
            val res = ex.exportConduitPrefs()
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(
                        prefsBusy = false,
                        prefsExportJson = res.value.json,
                        prefsNotice = "Exported ${res.value.count} preferences.",
                        prefsError = null,
                    ))
                } else {
                    s.copy(extrasPanels = ep.copy(prefsBusy = false, prefsError = res.error ?: "Could not export preferences"))
                }
            }
        }
    }

    fun clearPrefsExport() {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(prefsExportJson = null)) }
    }

    /**
     * `POST /conduit-prefs/import?replace=…` — takes pasted/picked export JSON. Local JSON shape
     * errors stay client-side; host refusals come back verbatim in `prefsError`.
     */
    fun importPrefs(documentText: String, replace: Boolean) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.prefsBusy) return
        val doc = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(documentText.trim()) as? JsonObject
        }.getOrNull()
        if (doc == null) {
            _state.update {
                it.copy(extrasPanels = it.extrasPanels.copy(
                    prefsError = "That isn't a JSON object — paste a Conduit preferences export (kind: conduit-prefs).",
                    prefsNotice = null,
                ))
            }
            return
        }
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(prefsBusy = true, prefsError = null, prefsNotice = null))
        }
        viewModelScope.launch {
            val res = ex.importConduitPrefs(doc, replace)
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(
                        prefsBusy = false,
                        prefsView = res.value,
                        prefsNotice = "Imported; ${res.value.entries.size} preferences now on the host (revision ${res.value.revision}).",
                        prefsError = null,
                    ))
                } else {
                    s.copy(extrasPanels = ep.copy(prefsBusy = false, prefsError = res.error ?: "Could not import preferences"))
                }
            }
        }
    }

    // --- media models (media_models.py) ---

    fun loadMediaModels() {
        val ex = extras ?: return
        if (!ex.has("media-models")) return
        viewModelScope.launch {
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(mediaModelsLoading = true)) }
            for (kind in MEDIA_MODEL_KINDS) {
                val res = ex.mediaModels(kind)
                _state.update { s ->
                    val ep = s.extrasPanels
                    if (res.value != null) {
                        s.copy(extrasPanels = ep.copy(
                            mediaModels = ep.mediaModels + (kind to res.value),
                            mediaModelsErrors = ep.mediaModelsErrors - kind,
                        ))
                    } else {
                        s.copy(extrasPanels = ep.copy(
                            mediaModelsErrors = ep.mediaModelsErrors + (kind to (res.error ?: "Could not load models")),
                        ))
                    }
                }
            }
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(mediaModelsLoading = false)) }
        }
    }

    fun setMediaModel(kind: String, modelId: String) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.mediaModelsBusyKind != null) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(mediaModelsBusyKind = kind, mediaModelsError = null, mediaModelsNotice = null))
        }
        viewModelScope.launch {
            val res = ex.setMediaModel(kind, modelId)
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.error != null) {
                    s.copy(extrasPanels = ep.copy(mediaModelsBusyKind = null, mediaModelsError = res.error))
                } else {
                    s.copy(extrasPanels = ep.copy(
                        mediaModelsBusyKind = null,
                        mediaModelsNotice = "Saved ${mediaModelKindLabel(kind).lowercase()} model: ${res.value ?: modelId}",
                    ))
                }
            }
            if (res.error == null) {
                val fresh = ex.mediaModels(kind)
                _state.update { s ->
                    val ep = s.extrasPanels
                    if (fresh.value != null) {
                        s.copy(extrasPanels = ep.copy(
                            mediaModels = ep.mediaModels + (kind to fresh.value),
                            mediaModelsErrors = ep.mediaModelsErrors - kind,
                        ))
                    } else s
                }
            }
        }
    }

    // --- event routes (event_routes.py) ---

    fun openEventRoutes() {
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(
                showEventRoutes = true, eventRoutesError = null, eventRoutesNotice = null,
            ))
        }
        loadEventRoutes()
    }

    fun closeEventRoutes() {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(showEventRoutes = false)) }
    }

    // --- vehicle screen (Tier 0 CarInfo telemetry; read-only, local only, no network) ---

    fun openVehicle() {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(showVehicle = true)) }
    }

    fun closeVehicle() {
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(showVehicle = false)) }
    }

    fun loadEventRoutes() {
        val ex = extras ?: return
        viewModelScope.launch {
            _state.update { it.copy(extrasPanels = it.extrasPanels.copy(eventRoutesLoading = true)) }
            val res = ex.eventRoutes()
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(eventRoutes = res.value, eventRoutesLoading = false, eventRoutesError = null))
                } else {
                    s.copy(extrasPanels = ep.copy(
                        eventRoutesLoading = false,
                        eventRoutesError = res.error ?: ep.eventRoutesError,
                    ))
                }
            }
        }
    }

    private fun ruleFilterList(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(20)

    /** `POST /event-routes` — adds a connector event rule (source required by the host). */
    fun addEventRoute(
        name: String,
        source: String,
        delivery: String,
        content: String,
        botChatOnly: Boolean,
        senders: String,
        chats: String,
        words: String,
    ) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.eventRoutesBusy) return
        val body = buildJsonObject {
            put("source", source.trim().lowercase())
            name.trim().takeIf { it.isNotEmpty() }?.let { put("name", it) }
            put("enabled", true)
            put("delivery", if (delivery == "wake") "wake" else "notice")
            put("content", if (content == "full") "full" else "excerpt")
            put("bot_chat_only", botChatOnly)
            ruleFilterList(senders).takeIf { it.isNotEmpty() }?.let { list ->
                put("senders", buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
            }
            ruleFilterList(chats).takeIf { it.isNotEmpty() }?.let { list ->
                put("chats", buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
            }
            ruleFilterList(words).takeIf { it.isNotEmpty() }?.let { list ->
                put("words", buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
            }
        }
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(eventRoutesBusy = true, eventRoutesError = null, eventRoutesNotice = null))
        }
        viewModelScope.launch {
            val res = ex.addEventRoute(body)
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(
                        eventRoutes = res.value,
                        eventRoutesBusy = false,
                        eventRoutesNotice = "Added rule for ${source.trim().lowercase()}.",
                        eventRoutesError = null,
                    ))
                } else {
                    s.copy(extrasPanels = ep.copy(eventRoutesBusy = false, eventRoutesError = res.error ?: "Could not add the rule"))
                }
            }
        }
    }

    /** `PATCH /event-routes/{id} {enabled}` — enable/disable a rule. */
    fun toggleEventRoute(ruleId: String, enabled: Boolean) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.eventRoutesBusy) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(eventRoutesBusy = true, eventRoutesError = null, eventRoutesNotice = null))
        }
        viewModelScope.launch {
            val res = ex.updateEventRoute(ruleId, buildJsonObject { put("enabled", enabled) })
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(
                        eventRoutes = res.value,
                        eventRoutesBusy = false,
                        eventRoutesNotice = if (enabled) "Rule enabled." else "Rule disabled.",
                    ))
                } else {
                    s.copy(extrasPanels = ep.copy(eventRoutesBusy = false, eventRoutesError = res.error ?: "Could not update the rule"))
                }
            }
        }
    }

    /** `DELETE /event-routes/{id}` — removes a rule and its log rows. */
    fun deleteEventRoute(ruleId: String) {
        val ex = extras ?: return
        if (_state.value.extrasPanels.eventRoutesBusy) return
        _state.update {
            it.copy(extrasPanels = it.extrasPanels.copy(eventRoutesBusy = true, eventRoutesError = null, eventRoutesNotice = null))
        }
        viewModelScope.launch {
            val res = ex.deleteEventRoute(ruleId)
            _state.update { s ->
                val ep = s.extrasPanels
                if (res.value != null) {
                    s.copy(extrasPanels = ep.copy(
                        eventRoutes = res.value,
                        eventRoutesBusy = false,
                        eventRoutesNotice = "Rule deleted.",
                        eventRoutesError = null,
                    ))
                } else {
                    s.copy(extrasPanels = ep.copy(eventRoutesBusy = false, eventRoutesError = res.error ?: "Could not delete the rule"))
                }
            }
        }
    }

    private fun startConnectionService() {
        val ctx = getApplication<Application>()
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, HermesConnectionService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun stopConnectionService() {
        val ctx = getApplication<Application>()
        try {
            ctx.stopService(Intent(ctx, HermesConnectionService::class.java))
        } catch (_: Exception) {
        }
    }

    /** Settings → Device control: the master switch for the phone device channel (default off). */
    fun setDeviceControlEnabled(on: Boolean) {
        store.deviceControlEnabled = on
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(deviceControlEnabled = on)) }
        // Flipping restarts the loop when on (re-reads root with `su -c id`); stops it when off.
        DeviceChannel.sync(getApplication(), recheck = true)
    }

    /**
     * Settings → Device control: "Root stealth manager (Magisk)" opt-in (default off). Adds the
     * device-stealth cap to the channel while on; restarts the poll so the host sees it at once.
     */
    fun setStealthControlEnabled(on: Boolean) {
        store.stealthControlEnabled = on
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(stealthControlEnabled = on)) }
        DeviceChannel.sync(getApplication(), recheck = true)
    }

    /** Settings → Phone sync: master switch "Share phone data with Hermes" (default off). */
    fun setPhoneSyncEnabled(on: Boolean) {
        store.phoneSyncEnabled = on
        _state.update { it.copy(extrasPanels = it.extrasPanels.copy(phoneSyncEnabled = on)) }
        PhoneSync.sync(getApplication(), recheck = true)
    }

    fun connect() {
        val s = _state.value
        if (s.connecting) return
        viewModelScope.launch {
            _state.update { it.copy(connecting = true, error = null) }
            try {
                val api = HermesApi(s.baseUrl, s.token, ConnectionStore.parseExtraHeaders(store.extraHeaders))
                if (s.username.isNotBlank() && s.password.isNotEmpty()) {
                    api.loginPassword(s.username, s.password)
                }
                this@ConduitViewModel.api = api
                val extrasClient = ConduitExtras(api)
                extras = extrasClient
                surfaces = ConduitSurfaces(api, extrasClient)
                pulse = PulseClient(api, extrasClient)
                kanban = ConduitKanban(api)
                val client = HermesRpc(api)
                client.connect()
                rpc = client
                rooms = ConduitRooms(client, api, extrasClient)

                eventJob?.cancel()
                eventJob = launch {
                    client.events.collect { onEvent(it) }
                }
                requestJob?.cancel()
                requestJob = launch {
                    client.requests.collect { onServerRequest(it) }
                }
                closedJob?.cancel()
                closedJob = launch {
                    client.closed.collect { reason ->
                        if (reason != null && rpc === client) {
                            rpc = null
                            stopConnectionService()
                            _state.update { it.copy(connected = false, error = reason) }
                        }
                    }
                }
                _state.update { it.copy(connected = true, connecting = false) }
                startConnectionService()
                launch {
                    try {
                        client.call("client.capabilities", buildJsonObject { put("server_requests", true) })
                    } catch (_: Exception) {
                    }
                }
                launch {
                    // Probe the conduit_push plugin once; every chat extra is gated on its caps.
                    val caps = extrasClient.loadCapabilities()
                    _state.update { it.copy(capabilities = caps) }
                    if (pendingOpenPulse) {
                        pendingOpenPulse = false
                        openPulse()
                    }
                    if (pendingOpenLocalLive) {
                        pendingOpenLocalLive = false
                        openLocalLive()
                    }
                    if (pendingOpenBots) {
                        pendingOpenBots = false
                        openBots()
                    }
                    if (pendingOpenInbox) {
                        pendingOpenInbox = false
                        openInbox()
                    }
                    if (caps.isNotEmpty()) refreshChatExtras()
                    if (caps.contains("board-checklists")) _state.value.current?.id?.let { loadChecklistTicks(it) }
                    if (caps.contains("feeds")) loadFeeds(silent = true)
                }
                launch {
                    // Probe the Kanban plugin (no conduit_push cap): GET /boards 404/405/501 hides Tasks.
                    val kb = kanban
                    if (kb != null) {
                        val res = kb.boards()
                        _state.update {
                            val selected = it.kanbanBoardSlug
                                ?: res?.current?.takeIf { c -> res.boards.any { b -> b.slug == c } }
                                ?: res?.boards?.firstOrNull()?.slug
                            it.copy(
                                kanbanAvailable = kb.available,
                                kanbanBoards = res?.boards ?: it.kanbanBoards,
                                kanbanBoardSlug = selected,
                            )
                        }
                    }
                }
                loadSessions()
                launch { loadBotRoster(silent = true) }
                launch { probeGroupCapabilities() }
            } catch (e: Exception) {
                _state.update { it.copy(connecting = false, error = e.message ?: "Connection failed") }
            }
        }
    }

    fun disconnect() {
        stopLocalLive()
        stopVoiceSpeak()
        rpc?.close()
        rpc = null
        stopLivePolling()
        stopPulsePolling()
        stopTasksPolling()
        stopKanbanWs(clearBoard = true)
        kanbanWsFatalBoard = null
        stopFeedsPolling()
        waitingPollJob?.cancel()
        waitingPollJob = null
        selfUpdatePollJob?.cancel()
        selfUpdatePollJob = null
        stopRoomsPolling()
        rooms = null
        botsPollJob?.cancel()
        botsPollJob = null
        botOpenFlight = null
        sessionProfiles.clear()
        botAvatarTried.clear()
        extras = null
        surfaces = null
        pulse = null
        kanban = null
        terminalSocket?.close()
        terminalSocket = null
        stopConnectionService()
        eventJob?.cancel()
        closedJob?.cancel()
        requestJob?.cancel()
        _state.update {
            it.copy(
                connected = false, current = null, messages = emptyList(),
                capabilities = emptySet(), doneMarks = emptyList(), mutedChats = emptyList(),
                previews = emptyMap(), chatUsage = null, replySpeeds = emptyList(),
                contextBaseline = null, predictions = emptyList(), muteTarget = null,
                showSideQuestion = false, checklistTicks = emptyMap(),
                diffCache = emptyMap(), reviewRounds = emptyMap(),
                showArtifacts = false, showPages = false, showWorkspace = false,
                showPluginTerminals = false, pluginTerminal = null, pluginTerminalOutput = "",
                localLive = LocalLiveUi(),
                voice = VoiceUi(),
                showPulse = false, pulseFeed = null, pulseState = null, pulseLearned = null,
                pulseLeftOut = emptyList(), pulseMemory = emptyList(), pulseError = null,
                pulseUndo = null, pulseBusy = false, pendingDraft = null,
                extrasPanels = ExtrasPanelsUi(
                    deviceControlEnabled = store.deviceControlEnabled,
                    deviceChannelStatus = DeviceChannel.status.value,
                    stealthControlEnabled = store.stealthControlEnabled,
                ),
                showTasks = false, kanbanAvailable = true, kanbanBoards = emptyList(),
                kanbanBoardSlug = null, kanbanBoard = null, kanbanBoardLoading = false,
                kanbanTaskDetail = null, kanbanTaskDetailId = null, kanbanDetailLoading = false,
                kanbanBusy = false, kanbanError = null, kanbanChatTasks = emptyList(),
                kanbanChatTasksSupported = true,
                kanbanExtra = KanbanExtraUi(),
                showInbox = false, feedView = "feeds", feeds = emptyList(), feedsLoading = false,
                feedListener = null, feedReports = emptyList(), feedReportsNext = null,
                feedReportsLoading = false, feedReportsMore = false, feedReportsFeedId = null,
                feedReportsUnreadOnly = false, feedReport = null, feedBusy = false, feedError = null,
                pagePreview = null, mediaDataUrl = null, wsFile = null, wsGitDiff = null,
                wsGitOps = WorkspaceGitOps(),
                botsSupported = false, showBots = false, bots = emptyList(), botsLoading = false,
                botsError = null, botNotice = null, botOpError = null, botAvatars = emptyMap(),
                botStatuses = emptyMap(), botOverviewName = null, botDetails = null,
                botDetailsLoading = false, botWork = null, botWorkLoading = false,
                botHolds = null, botHoldsLoading = false, botPolicy = null, botPolicyLoading = false,
                botPlugin = null, botPluginBusy = false, botBusy = false, botDeleteTarget = null,
                botsAdvanced = BotWorkSettingsUi(),
                currentBotProfile = null, currentBotLabel = null,
                rooms = RoomsUiState(),
                surfacesExtras = SurfacesExtrasUi(),
            )
        }
    }

    fun loadSessions() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingSessions = true) }
            try {
                val res = client.call("session.list", buildJsonObject { put("limit", 200) })
                val arr = (res.jsonObject as? JsonObject)?.get("sessions") as? JsonArray
                val rows = arr?.mapNotNull { (it as? JsonObject)?.let(::parseSessionRow) } ?: emptyList()
                val pinned = _state.value.pinned
                val sorted = rows.sortedBy { if (it.id in pinned) 0 else 1 }
                _state.update { it.copy(sessions = sorted, loadingSessions = false) }
                refreshChatExtras()
                if (!_state.value.botsSupported) loadBotRoster(silent = true)
                val st = _state.value
                val deepLinkId = pendingOpenSessionId
                if (deepLinkId != null) {
                    pendingOpenSessionId = null
                    val row = sorted.firstOrNull { it.id == deepLinkId } ?: SessionRow(id = deepLinkId, title = "Chat")
                    openSession(row)
                } else if (st.pendingNewChat) {
                    _state.update { it.copy(pendingNewChat = false) }
                    newSession()
                } else if (st.current == null) {
                    when {
                        st.sharedText != null -> newSession()
                        store.lastSession.isNotBlank() -> restoreLastSession()
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(loadingSessions = false, error = e.message) }
            }
        }
    }

    fun newSession() {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                // A session authority (webapp) rejects `cols` and wants source "gui" + request_id.
                val createParams = if (client.sessionAuthority.value) buildJsonObject {
                    put("source", "gui")
                    put("request_id", UUID.randomUUID().toString())
                } else buildJsonObject {
                    put("cols", 96)
                    put("source", "desktop")
                }
                val res = client.call("session.create", createParams)
                val sid = res.jsonObject.str("session_id") ?: return@launch
                val row = SessionRow(id = sid, title = "New chat")
                _state.update { it.copy(current = row, messages = emptyList(), busy = false) }
                // Resume it too: that loads the model, slash commands, stats and the turn fences.
                openSession(row)
                loadSessions()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun parsePending(p: JsonObject?): List<QueuedPrompt>? {
        val arr = p?.arr("pending") ?: return null
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val st = o.str("status") ?: ""
            if (st != "queued") return@mapNotNull null
            val id = o.str("admission_id") ?: return@mapNotNull null
            val text = o.str("text") ?: ""
            QueuedPrompt(id, text)
        }
    }

    fun cancelQueued(q: QueuedPrompt) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        _state.update { it.copy(queued = it.queued.filterNot { p -> p.admissionId == q.admissionId }) }
        if (q.admissionId.isEmpty()) return
        viewModelScope.launch {
            try {
                client.call("prompt.cancel", buildJsonObject {
                    put("session_id", cur.id)
                    put("admission_id", q.admissionId)
                })
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun restoreLastSession() {
        val last = store.lastSession
        if (last.isBlank()) return
        val row = _state.value.sessions.firstOrNull { it.id == last } ?: return
        openSession(row)
    }

    fun openSession(row: SessionRow, profile: String? = null, label: String? = null) {
        val client = rpc ?: return
        val botProfile = profile?.takeIf { it.isNotBlank() } ?: sessionProfiles[row.id]
        if (botProfile != null) sessionProfiles[row.id] = botProfile
        if (botProfile == null) store.lastSession = row.id
        if (row.title.isNotBlank()) {
            store.lastTitle = row.title
            HermesWidgetProvider.refresh(getApplication())
        }
        val wasDone = isDoneChat(row.id)
        stopLivePolling()
        historyRows = 0
        val canHistory = extras?.has("history-page") == true
        _state.update {
            it.copy(
                current = row, messages = emptyList(), busy = false, error = null,
                currentBotProfile = botProfile,
                currentBotLabel = if (botProfile != null) (label ?: row.title.ifBlank { null }) else null,
                chatUsage = null, replySpeeds = emptyList(), contextBaseline = null,
                predictions = emptyList(), liveWork = null, liveStep = null,
                loadingOlder = false, hasMoreHistory = false,
                checklistTicks = emptyMap(), diffCache = emptyMap(), reviewRounds = emptyMap(),
            )
        }
        // Opening a chat reads it: clear a Done mark on it and update the read watermark.
        if (wasDone) setChatDone(row, false)
        markVisible(row.id, opened = true)
        viewModelScope.launch {
            try {
                val res = client.call("session.resume", buildJsonObject {
                    put("session_id", row.id)
                    put("cols", 96)
                    put("source", "desktop")
                    if (botProfile != null) put("profile", botProfile)
                }, timeoutMs = 120_000)
                val msgs = (res.jsonObject["messages"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }
                    ?.let { messagesFromRows(it) }
                    ?: emptyList()
                historyRows = (res.jsonObject["messages"] as? JsonArray)?.size ?: 0
                val info = res.jsonObject["info"] as? JsonObject
                val curModel = info?.str("model")
                val curProv = info?.str("provider")
                revision = res.jsonObject.int("revision") ?: revision
                generation = res.jsonObject.int("execution_generation") ?: generation
                _state.update {
                    it.copy(
                        messages = msgs,
                        model = curModel?.let { m -> if (!curProv.isNullOrBlank()) "$curProv/$m" else m },
                        hasMoreHistory = canHistory && historyRows > 0,
                    )
                }
                loadChecklistTicks(row.id)
                loadCommands()
                loadStats()
                res.jsonObject.int("revision")?.let { revision = maxOf(revision, it) }
                parsePending(res.jsonObject)?.let { q -> _state.update { it.copy(queued = q) } }
                res.jsonObject.bool("running")?.let { r ->
                    if (r) {
                        _state.update { it.copy(busy = true) }
                        ensureLivePolling()
                    }
                }
                // Approvals/clarify requests still waiting (reconnect snapshot).
                (res.jsonObject["open_requests"] as? JsonArray)?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    val id = o.str("id") ?: return@forEach
                    val method = o.str("method") ?: return@forEach
                    onServerRequest(ServerRequest(id, method, o.obj("params") ?: JsonObject(emptyMap())))
                }
                // image.attach_bytes needs a resumed session, so stage share-sheet files only now.
                if (_state.value.current?.id == row.id) drainPendingShareAttachments()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun closeSession() {
        _state.value.current?.id?.let { markVisible(it, opened = false) }
        store.lastSession = ""
        stopLivePolling()
        _state.update {
            it.copy(
                current = null, messages = emptyList(), busy = false,
                currentBotProfile = null, currentBotLabel = null,
                chatUsage = null, replySpeeds = emptyList(), contextBaseline = null,
                predictions = emptyList(), liveWork = null, liveStep = null,
                loadingOlder = false, hasMoreHistory = false,
                checklistTicks = emptyMap(), diffCache = emptyMap(), reviewRounds = emptyMap(),
            )
        }
        loadSessions()
    }

    fun sendPrompt(text: String) = sendPromptInternal(text, null, null)

    /** Add the session's bot profile to a session-scoped RPC (Bot Chats live in the bot's profile db). */
    private fun profiled(sessionId: String, params: JsonObject): JsonObject {
        val p = sessionProfiles[sessionId]?.takeIf { it.isNotBlank() } ?: return params
        return JsonObject(params + ("profile" to JsonPrimitive(p)))
    }

    /**
     * Send a chat message. When [tapId] is given (a card tap already POSTed to /boards/taps), the
     * tap is dropped (DELETE /boards/taps) if the message never goes out — chat switched, staged
     * attachment, not connected or submit failed — so a later message can't consume it.
     */
    private fun sendPromptInternal(text: String, tapId: String?, tapSessionId: String?) {
        val ex = extras
        fun dropTapNow() {
            if (tapId == null) return
            viewModelScope.launch { ex?.dropTap(tapId) }
        }
        val client = rpc
        if (client == null) { dropTapNow(); return }
        val cur = _state.value.current
        if (cur == null) { dropTapNow(); return }
        if (_state.value.attaching) { dropTapNow(); return }
        if (text.isBlank()) { dropTapNow(); return }
        if (tapSessionId != null && cur.id != tapSessionId) { dropTapNow(); return }
        if (tapId != null && _state.value.attachments.isNotEmpty()) { dropTapNow(); return }
        val userMsg = ChatMessage(key = "u-" + UUID.randomUUID(), role = "user", text = text)
        _state.update { it.copy(messages = it.messages + userMsg, error = null, predictions = emptyList()) }
        viewModelScope.launch {
            var delivered = false
            try {
                if (text.startsWith("/")) {
                    val res = client.call("slash.exec", profiled(cur.id, buildJsonObject {
                        put("session_id", cur.id)
                        put("command", text)
                    }), timeoutMs = 120_000)
                    val o = res.jsonObject
                    val out = listOfNotNull(o.str("output"), o.str("display"), o.str("message"), o.str("notice"))
                        .firstOrNull { it.isNotBlank() } ?: o.str("type") ?: "ok"
                    _state.update {
                        it.copy(messages = it.messages + ChatMessage(key = "cmd-" + UUID.randomUUID(), role = "system", text = out))
                    }
                    delivered = true
                    return@launch
                }
                val authority = client.sessionAuthority.value
                val staged = _state.value.attachments
                val fileRefs = staged.mapNotNull { it.ref }
                val promptText = when {
                    fileRefs.isEmpty() -> text
                    text.isBlank() -> fileRefs.joinToString("\n")
                    else -> fileRefs.joinToString("\n") + "\n\n" + text
                }
                val stagedImages = staged.filter { it.ref == null }
                // A turn is already running: the authority takes a mid-turn steering line instead of a
                // second prompt (a second prompt queues behind the turn and never reaches the agent).
                if (authority && _state.value.busy) {
                    val steerParams = {
                        profiled(cur.id, buildJsonObject {
                            put("session_id", cur.id)
                            put("execution_generation", generation)
                            put("text", promptText)
                        })
                    }
                    val status = try {
                        client.call("session.steer", steerParams()).jsonObject.str("status")
                    } catch (e: Exception) {
                        if ((e.message ?: "").contains("stale_generation")) {
                            refreshFences(client, cur.id)
                            client.call("session.steer", steerParams()).jsonObject.str("status")
                        } else throw e
                    }
                    if (status != "rejected") {
                        delivered = true
                        return@launch
                    }
                }
                // A session authority admits a prompt by its own id and rejects extra keys like `surface`.
                val receipt = client.call("prompt.submit", profiled(cur.id, buildJsonObject {
                    put("session_id", cur.id)
                    put("text", promptText)
                    if (authority) {
                        put("submission_id", UUID.randomUUID().toString())
                        if (stagedImages.isNotEmpty()) {
                            put("attachments", buildJsonArray {
                                for (a in stagedImages) add(buildJsonObject {
                                    put("path", a.path)
                                    put("mime", a.mime)
                                })
                            })
                        }
                    }
                }))
                val rc = receipt.jsonObject
                rc.int("execution_generation")?.let { g -> generation = maxOf(generation, g) }
                val queuedNow = rc.str("status") == "queued"
                val admissionId = rc.str("admission_id") ?: ""
                _state.update {
                    it.copy(
                        attachments = emptyList(),
                        queued = if (queuedNow && admissionId.isNotEmpty())
                            it.queued + QueuedPrompt(admissionId, text) else it.queued,
                    )
                }
                delivered = true
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            } finally {
                if (tapId != null && !delivered) {
                    try {
                        ex?.dropTap(tapId)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ rich cards
    // conduit_show boards + /boards/* actions (docs/CONTRACT_CARDS.md). Capability-gated inside
    // ConduitExtras; every failure is swallowed so cards just keep their layout.

    private fun loadChecklistTicks(sessionId: String) {
        val ex = extras ?: return
        if (!ex.has("board-checklists")) return
        viewModelScope.launch {
            val ticks = ex.checklistTicks(listOf(sessionId)) ?: return@launch
            if (_state.value.current?.id == sessionId) {
                _state.update { it.copy(checklistTicks = ticks) }
            }
        }
    }

    private fun fieldValuesJson(card: RichCard, values: Map<String, String>): JsonObject? {
        if (values.isEmpty()) return null
        val fields = card.sections.flatMap { it.items }.filter { it.kind == "field" && !it.id.isNullOrBlank() }
        if (fields.isEmpty()) return null
        return buildJsonObject {
            for (f in fields) {
                val id = f.id ?: continue
                val raw = values[id] ?: continue
                when (f.input) {
                    "toggle" -> put(id, raw.equals("true", ignoreCase = true))
                    "number" -> {
                        val n = raw.trim().toDoubleOrNull()
                        if (n != null) put(id, n) else put(id, raw)
                    }
                    else -> put(id, raw.take(2000))
                }
            }
        }
    }

    /** Tap a card button: POST /boards/taps, then send its message (drop the tap if sending fails). */
    fun tapCard(card: RichCard, action: CardAction, values: Map<String, String> = emptyMap()) {
        val ex = extras ?: return
        val cur = _state.value.current ?: return
        if (!ex.has("card-taps")) return
        val actionId = action.id?.takeIf { it.isNotBlank() } ?: return
        val message = tapMessage(action.label, card.title)
        viewModelScope.launch {
            val res = ex.postTap(
                sessions = listOf(cur.id),
                card = card.raw,
                action = actionId,
                values = fieldValuesJson(card, values),
            )
            val tapId = res.id ?: return@launch
            sendPromptInternal(message, tapId, cur.id)
        }
    }

    /**
     * Send review marks through POST /boards/taps with action "review" (§2.2/§2.4), all marks in
     * one pass. A quick pick (one decision, approve) sends "<label> <option_id> · <option_label>"
     * per the contract; several decisions send `label` + card title and the review sheet's marks.
     * [onDone] gets null on success, or the server's `detail` verbatim on refusal/failure; on
     * success the round is read again from GET /boards/reviews so sent marks show settled.
     */
    fun sendReviewMarks(
        card: RichCard,
        marks: List<ReviewMarkEntry>,
        note: String? = null,
        onDone: (String?) -> Unit = {},
    ) {
        val ex = extras
        val cur = _state.value.current
        val review = card.review
        val complete = marks.filter { it.isComplete() }
        if (ex == null || cur == null || review == null) {
            onDone("Not connected to the host")
            return
        }
        if (complete.isEmpty()) {
            onDone("Mark at least one decision to send")
            return
        }
        if (!ex.has("card-taps")) {
            onDone("Card taps are not available on this host")
            return
        }
        val quick = review.decisions.size == 1
        val label = if (quick) "Picked" else "Sent review"
        val reviewBody = reviewTapBody(review.round, label, complete, note)
        val message = if (quick && complete.size == 1 && complete[0].mark == "approve" &&
            !complete[0].option.isNullOrBlank()
        ) {
            val decision = review.decisions.first()
            val optionId = complete[0].option!!
            val option = decision.options.firstOrNull { it.id == optionId }
            val optLabel = option?.label ?: optionId
            val text = "$label $optionId · $optLabel"
            if (isPlainCardMessage(text)) text else label
        } else {
            tapMessage(label, card.title)
        }
        viewModelScope.launch {
            val res = ex.postTap(
                sessions = listOf(cur.id),
                card = card.raw,
                action = "review",
                review = reviewBody,
            )
            if (!res.ok || res.id == null) {
                onDone(res.error ?: "Could not send the review")
                return@launch
            }
            sendPromptInternal(message, res.id, cur.id)
            onDone(null)
            val refreshed = ex.reviewRound(review.id, review.round)
            if (refreshed != null) {
                val keys = setOf("${review.id}:${review.round}", "${review.id}:${refreshed.round}")
                _state.update { st ->
                    st.copy(reviewRounds = st.reviewRounds + keys.associateWith { refreshed })
                }
            }
        }
    }

    /**
     * Send a single review mark (quick pick / legacy callers). Kept for convenience; the review
     * sheet calls [sendReviewMarks] with every decision in one POST.
     */
    fun sendReviewMark(
        card: RichCard,
        decisionId: String,
        mark: String,
        optionId: String? = null,
        note: String? = null,
    ) {
        sendReviewMarks(
            card = card,
            marks = listOf(ReviewMarkEntry(decision = decisionId, mark = mark, option = optionId, note = note)),
        )
    }

    /** Optimistic checklist tick, then POST /boards/checklists with a single `change`. */
    fun toggleChecklist(card: RichCard, key: String, item: String, ticked: Boolean) {
        val k = key.lowercase()
        _state.update { st ->
            val curTicks = st.checklistTicks[k] ?: emptyList()
            val next = if (ticked) {
                curTicks.filterNot { it.equals(item, ignoreCase = true) } + item
            } else {
                curTicks.filterNot { it.equals(item, ignoreCase = true) }
            }
            st.copy(checklistTicks = st.checklistTicks + (k to next))
        }
        val ex = extras ?: return
        val cur = _state.value.current ?: return
        if (!ex.has("board-checklists")) return
        viewModelScope.launch {
            val res = ex.saveChecklist(
                sessions = listOf(cur.id),
                key = key,
                title = card.title ?: "",
                items = card.checklist.map { it.text },
                changeItem = item,
                ticked = ticked,
            )
            if (res != null && _state.value.current?.id == cur.id) {
                _state.update { it.copy(checklistTicks = it.checklistTicks + res) }
            }
        }
    }

    /** GET /boards/diffs for a long diff card (capability diff-cards). */
    fun loadDiff(id: String) {
        val ex = extras ?: return
        if (!ex.has("diff-cards") || id.isBlank() || _state.value.diffCache.containsKey(id)) return
        viewModelScope.launch {
            val diff = ex.diff(id) ?: return@launch
            _state.update { it.copy(diffCache = it.diffCache + (id to diff)) }
        }
    }

    /** GET /boards/reviews for a review round's pages (capability review-cards). */
    fun loadReviewRound(id: String, round: Int? = null) {
        val ex = extras ?: return
        if (!ex.has("review-cards") || id.isBlank()) return
        val key = "$id:${round ?: 0}"
        if (_state.value.reviewRounds.containsKey(key)) return
        viewModelScope.launch {
            val r = ex.reviewRound(id, round) ?: return@launch
            _state.update { it.copy(reviewRounds = it.reviewRounds + (key to r)) }
        }
    }

    /**
     * GET /boards/reviews again, replacing any kept round (sheet open / after Submit): the host
     * may have advanced the round or another device may have answered it. Stored under the
     * requested key and the round the host returned.
     */
    fun refreshReviewRound(id: String, round: Int? = null) {
        val ex = extras ?: return
        if (!ex.has("review-cards") || id.isBlank()) return
        viewModelScope.launch {
            val r = ex.reviewRound(id, round) ?: return@launch
            val keys = buildSet {
                add("$id:${r.round}")
                add("$id:${round ?: 0}")
                if (round != null) add("$id:$round")
            }
            _state.update { st ->
                st.copy(reviewRounds = st.reviewRounds + keys.associateWith { r })
            }
        }
    }

    /** Fetch card media (https image or MEDIA:<path>) into imgData as a data URL. */
    fun loadCardImage(url: String) {
        if (url.isBlank() || _state.value.imgData.containsKey(url)) return
        val api = api ?: return
        viewModelScope.launch {
            try {
                if (url.startsWith("MEDIA:")) {
                    val path = url.removePrefix("MEDIA:").trim()
                    if (path.isEmpty()) return@launch
                    val res = api.get("/api/fs/read-data-url?path=" + android.net.Uri.encode(path))
                    val dataUrl = res?.str("dataUrl") ?: return@launch
                    _state.update { it.copy(imgData = it.imgData + (url to dataUrl)) }
                } else if (url.startsWith("https://") || url.startsWith("http://")) {
                    val bin = api.getBinary(url, timeoutMs = 20_000) ?: return@launch
                    if (bin.bytes.isEmpty() || bin.bytes.size > 6 * 1024 * 1024) return@launch
                    val mime = bin.contentType?.substringBefore(';')?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
                    val b64 = android.util.Base64.encodeToString(bin.bytes, android.util.Base64.NO_WRAP)
                    val dataUrl = "data:$mime;base64,$b64"
                    _state.update { it.copy(imgData = it.imgData + (url to dataUrl)) }
                }
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun refreshFences(client: HermesRpc, sessionId: String) {
        val r = client.call("session.resume", profiled(sessionId, buildJsonObject {
            put("session_id", sessionId)
            put("cols", 96)
            put("source", "desktop")
        }), timeoutMs = 120_000)
        revision = r.jsonObject.int("revision") ?: revision
        generation = r.jsonObject.int("execution_generation") ?: generation
    }

    fun interrupt() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                val params = { profiled(cur.id, buildJsonObject {
                    put("session_id", cur.id)
                    if (client.sessionAuthority.value) put("execution_generation", generation)
                }) }
                try {
                    client.call("session.interrupt", params())
                } catch (e: Exception) {
                    if ((e.message ?: "").contains("stale_generation")) {
                        refreshFences(client, cur.id)
                        client.call("session.interrupt", params())
                    } else throw e
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    /** Branch the conversation at this message into a new session (copies rows up to row_id). */
    fun branchFrom(m: ChatMessage) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        val rowId = m.key.toLongOrNull() ?: return
        viewModelScope.launch {
            try {
                val res = authorityMutate(
                    client, cur.id, "branch",
                    buildJsonObject { put("through_message_id", rowId) },
                    fencesGeneration = true,
                    timeoutMs = 180_000,
                )
                val newId = res.jsonObject.str("branched_session_id")
                loadSessions()
                if (!newId.isNullOrBlank()) {
                    openSession(SessionRow(id = newId, title = (cur.title.ifBlank { "Chat" }) + " (branch)"))
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "branch failed") }
            }
        }
    }

    // ------------------------------------------------------------------- cron

    fun openCron() {
        _state.update { it.copy(showCron = true) }
        loadCron()
    }

    fun closeCron() = _state.update { it.copy(showCron = false) }

    fun loadCron() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingCron = true) }
            try {
                val res = client.call("cron.manage", buildJsonObject {
                    put("action", "list")
                    put("include_disabled", true)
                }, timeoutMs = 60_000).jsonObject
                val arr = res.arr("jobs")
                val jobs = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val id = o.str("job_id") ?: return@mapNotNull null
                    CronJob(
                        id = id,
                        name = o.str("name") ?: "",
                        schedule = o.str("schedule") ?: "",
                        nextRun = o.str("next_run_at"),
                        lastRun = o.str("last_run_at"),
                        lastStatus = o.str("last_status"),
                        enabled = o.bool("enabled") ?: (o.str("state") != "paused"),
                        promptPreview = o.str("prompt_preview") ?: "",
                        deliver = o.str("deliver"),
                    )
                } ?: emptyList()
                _state.update { it.copy(cronJobs = jobs, loadingCron = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingCron = false, error = e.message) }
            }
        }
    }

    fun addCron(name: String, schedule: String, prompt: String) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                client.call("cron.manage", buildJsonObject {
                    put("action", "add")
                    put("name", name)
                    put("schedule", schedule)
                    put("prompt", prompt)
                }, timeoutMs = 60_000)
                loadCron()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun cronAction(job: CronJob, action: String) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                client.call("cron.manage", buildJsonObject {
                    put("action", action)
                    put("name", job.id)
                }, timeoutMs = 60_000)
                loadCron()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    // ------------------------------------------------------------------- pin

    fun togglePin(row: SessionRow) {
        val client = rpc
        val nowPinned = row.id !in _state.value.pinned
        val next = if (nowPinned) _state.value.pinned + row.id else _state.value.pinned - row.id
        store.pinnedSessions = next
        _state.update { it.copy(pinned = next) }
        if (client == null) return
        viewModelScope.launch {
            try {
                authorityMutate(client, row.id, "sidebar", buildJsonObject { put("pinned", nowPinned) })
            } catch (_: Exception) {
                // The pin is kept locally either way; the gateway flag is best-effort.
            }
        }
    }

    // --------------------------------------------------------------- projects

    fun openProjects() {
        _state.update { it.copy(showProjects = true) }
        loadProjects()
    }

    fun closeProjects() = _state.update { it.copy(showProjects = false) }

    fun loadProjects() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingProjects = true) }
            try {
                val res = client.call("projects.list", buildJsonObject { }, timeoutMs = 60_000).jsonObject
                val arr = res.arr("projects")
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name") ?: o.str("slug") ?: o.str("id") ?: return@mapNotNull null
                    ProjectInfo(
                        id = o.str("id") ?: name,
                        name = name,
                        path = o.str("path") ?: o.str("root") ?: "",
                    )
                } ?: emptyList()
                _state.update { it.copy(projects = list, loadingProjects = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingProjects = false, error = e.message) }
            }
        }
    }

    // ----------------------------------------------------------------- voice

    @Volatile private var speakSocket: LocalLiveSocket? = null
    @Volatile private var speakPlayer: LocalLivePlayer? = null
    @Volatile private var speakPendingText: String? = null
    @Volatile private var speakSessionReady = false
    private var speakPingJob: Job? = null

    fun openVoice() {
        _state.update { it.copy(voice = it.voice.copy(show = true, transcript = "", partial = "", speakError = null)) }
        loadVoiceStatus()
    }

    fun closeVoice() {
        stopVoiceSpeak()
        _state.update { it.copy(voice = it.voice.copy(show = false)) }
    }

    fun loadVoiceStatus() {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                val res = client.call("voice.toggle", buildJsonObject { put("action", "status") }, timeoutMs = 30_000).jsonObject
                _state.update {
                    it.copy(
                        voice = it.voice.copy(
                            on = res.bool("enabled") ?: false,
                            tts = res.bool("tts") ?: false,
                            available = res.bool("available"),
                            details = res.str("details") ?: "",
                        )
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun setVoiceOn(on: Boolean) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                client.call("voice.toggle", buildJsonObject { put("action", if (on) "on" else "off") }, timeoutMs = 30_000)
                loadVoiceStatus()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun toggleVoiceTts() {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                client.call("voice.toggle", buildJsonObject { put("action", "tts") }, timeoutMs = 30_000)
                loadVoiceStatus()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    /** Server-side push-to-talk: the host mic records, STT sends a voice.transcript event. */
    fun voiceRecord(start: Boolean) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                val res = client.call("voice.record", buildJsonObject {
                    put("action", if (start) "start" else "stop")
                    put("session_id", cur.id)
                }, timeoutMs = 30_000).jsonObject
                val st = res.str("status") ?: ""
                _state.update {
                    it.copy(
                        voice = it.voice.copy(
                            recording = st == "recording",
                        ),
                        error = if (st == "busy") (res.str("reason") ?: "voice is busy") else it.error,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun clearVoiceTranscript() = _state.update { it.copy(voice = it.voice.copy(transcript = "", partial = "")) }

    fun sendVoiceTranscript() {
        val t = _state.value.voice.transcript.trim()
        if (t.isEmpty()) return
        _state.update { it.copy(voice = it.voice.copy(show = false, transcript = "", partial = "")) }
        sendPrompt(t)
    }

    /**
     * Classic speak socket (`/local-live/socket?mode=speak`, contract §3.5/§7): send the words as a
     * `conversation.item.create` user item plus `response.create`; the speech server reads them back
     * verbatim and its audio deltas play through a [LocalLivePlayer]. Counts as a "speaks" call, not
     * a live call, so it never blocks Local Live.
     */
    fun speakWithSpeechServer(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) {
            _state.update { it.copy(voice = it.voice.copy(speakError = "Nothing to read aloud yet.")) }
            return
        }
        val api = api ?: return
        stopVoiceSpeak()
        _state.update { it.copy(voice = it.voice.copy(speakActive = true, speakSpeaking = false, speakError = null)) }
        val player = LocalLivePlayer()
        player.onSpeaking = { speaking -> _state.update { it.copy(voice = it.voice.copy(speakSpeaking = speaking)) } }
        player.start()
        speakPlayer = player
        speakPendingText = text
        speakSessionReady = false
        val listener = object : LocalLiveSocket.Listener {
            override fun onOpen() {
                speakSocket?.sendSpeakSessionUpdate()
                speakPingJob?.cancel()
                speakPingJob = viewModelScope.launch {
                    while (isActive) {
                        delay(LocalLiveApi.KEEPALIVE_MS)
                        speakSocket?.sendPing()
                    }
                }
            }

            override fun onSessionUpdated() {
                if (speakSessionReady) return
                speakSessionReady = true
                val words = speakPendingText ?: return
                val sock = speakSocket ?: return
                speakPendingText = null
                sock.sendSpeak(words)
            }

            override fun onError(message: String) {
                if (speakSessionReady) {
                    _state.update { it.copy(voice = it.voice.copy(speakError = message)) }
                } else {
                    failVoiceSpeak(message)
                }
            }

            override fun onAudioDelta(pcm: ByteArray) {
                speakPlayer?.enqueue(pcm)
            }

            override fun onSpeechStarted() {
                speakPlayer?.clear()
            }

            override fun onSpeechStopped() {}

            override fun onInputTranscript(text: String, final: Boolean) {}

            override fun onOutputTranscript(text: String, final: Boolean) {}

            override fun onTurn(turnId: String, text: String) {
                speakSocket?.sendTurnDone(turnId)
            }

            override fun onTurnCancel(turnId: String) {}

            override fun onStopPlayback() {
                speakPlayer?.clear()
            }

            override fun onResponseDone(status: String?) {
                if (status == "cancelled" || status == "failed") return
                finishVoiceSpeakResponse()
            }

            override fun onClosed(reason: String) {
                if (speakSocket != null) failVoiceSpeak(reason)
            }
        }
        viewModelScope.launch {
            try {
                val sock = LocalLiveSocket(api, listener, speak = true)
                speakSocket = sock
                sock.connect()
            } catch (e: Exception) {
                failVoiceSpeak(e.message ?: "Could not open the speech connection")
            }
        }
    }

    fun stopVoiceSpeak() {
        speakPingJob?.cancel()
        speakPingJob = null
        val sock = speakSocket
        speakSocket = null
        if (sock != null) {
            if (_state.value.voice.speakActive) sock.sendResponseCancel()
            sock.close()
        }
        speakPlayer?.stop()
        speakPlayer = null
        speakPendingText = null
        speakSessionReady = false
        _state.update {
            if (it.voice.speakActive || it.voice.speakSpeaking || it.voice.speakError != null) {
                it.copy(voice = it.voice.copy(speakActive = false, speakSpeaking = false, speakError = null))
            } else it
        }
    }

    private fun finishVoiceSpeakResponse() {
        speakPingJob?.cancel()
        speakPingJob = null
        val sock = speakSocket
        speakSocket = null
        sock?.close()
        _state.update { it.copy(voice = it.voice.copy(speakActive = false)) }
    }

    private fun failVoiceSpeak(message: String) {
        speakPingJob?.cancel()
        speakPingJob = null
        val sock = speakSocket
        speakSocket = null
        sock?.close()
        speakPlayer?.stop()
        speakPlayer = null
        speakPendingText = null
        speakSessionReady = false
        _state.update {
            it.copy(voice = it.voice.copy(speakActive = false, speakSpeaking = false, speakError = message))
        }
    }

    // ------------------------------------------------------------ voice history
    // voice_calls.py: GET /voice/tags (labels + chat calls), GET /voice/summary?session_id=,
    // POST /voice/archive {session_id}. The tagged rows are ordinary Hermes sessions: metadata from
    // GET /api/sessions?archived=include, transcript from /sessions/history-page (Hermes messages
    // route as fallback), delete via DELETE /api/sessions/{id} (with confirm).

    private fun voiceHistoryCapable(): Boolean = extras?.has("voice-sessions") == true

    fun openVoiceHistory() {
        _state.update { st ->
            val ex = extras
            val h = if (ex == null || !ex.has("voice-sessions")) {
                VoiceHistoryUi(
                    show = true, loaded = true,
                    error = if (ex?.available != true) "The conduit_push plugin is not available on this dashboard."
                    else "Update the Conduit plugin on your Hermes host to use voice history.",
                )
            } else {
                st.voice.history.copy(
                    show = true, error = null, notice = null, detailRow = null, detailLines = null,
                    detailError = null, detailLoading = false, summary = null, summaryLoading = false,
                    confirmDelete = null,
                )
            }
            st.copy(voice = st.voice.copy(history = h))
        }
        if (voiceHistoryCapable()) loadVoiceHistory()
    }

    fun closeVoiceHistory() {
        _state.update { st ->
            st.copy(voice = st.voice.copy(history = VoiceHistoryUi(tab = st.voice.history.tab, filter = st.voice.history.filter)))
        }
    }

    fun closeVoiceHistoryDetail() {
        _state.update { st ->
            val h = st.voice.history
            st.copy(voice = st.voice.copy(history = h.copy(
                detailRow = null, detailLines = null, detailError = null, detailLoading = false,
                summary = null, summaryLoading = false, confirmDelete = null,
            )))
        }
    }

    fun setVoiceHistoryTab(tab: String) {
        _state.update { it.copy(voice = it.voice.copy(history = it.voice.history.copy(tab = tab, notice = null))) }
    }

    fun setVoiceHistoryFilter(filter: String) {
        _state.update { it.copy(voice = it.voice.copy(history = it.voice.history.copy(filter = filter, notice = null))) }
    }

    fun loadVoiceHistory(silent: Boolean = false) {
        val ex = extras ?: return
        val api0 = api ?: return
        if (!ex.has("voice-tags")) {
            _state.update { st ->
                val h = st.voice.history
                st.copy(voice = st.voice.copy(history = h.copy(
                    loading = false, loaded = true,
                    error = "This host doesn't list voice history (voice-tags is missing). Update the Conduit plugin.",
                )))
            }
            return
        }
        viewModelScope.launch {
            if (!silent) {
                _state.update { it.copy(voice = it.voice.copy(history = it.voice.history.copy(loading = true, error = null))) }
            }
            val res = ex.voiceTags()
            val answer = res.value
            if (answer == null) {
                _state.update { st ->
                    val h = st.voice.history
                    st.copy(voice = st.voice.copy(history = h.copy(
                        loading = false, loaded = true,
                        error = res.error ?: "Couldn't read voice history from this host.",
                    )))
                }
                return@launch
            }
            // Session rows carry titles/dates/previews; archived rows are hidden from session.list,
            // so read them through Hermes' own list route with archived=include.
            var metaError: String? = null
            val metas = try {
                parseVoiceSessionMetas(api0.get("/api/sessions?archived=include&order=recent&limit=100", timeoutMs = 20_000))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: app.hermesconduit.net.ApiException) {
                metaError = "Couldn't read the host's sessions: " + app.hermesconduit.net.apiErrorDetail(e)
                emptyList()
            } catch (e: Exception) {
                metaError = "Couldn't read the host's sessions: " + (e.message ?: "request failed")
                emptyList()
            }
            val rows = mergeVoiceHistory(answer.tags, metas)
            val titles = metas.associate { it.id to it.title.ifBlank { "Untitled chat" } }
            val calls = answer.chatCalls.map { c ->
                c.copy(chatTitle = titles[c.chatId] ?: c.chatTitle)
            }
            _state.update { st ->
                val h = st.voice.history
                val open = h.detailRow
                val refreshed = if (open != null) rows.firstOrNull { it.sessionId == open.sessionId } ?: open else null
                st.copy(voice = st.voice.copy(history = h.copy(
                    loading = false, loaded = true, error = metaError,
                    rows = rows, chatCalls = calls, detailRow = refreshed,
                )))
            }
        }
    }

    fun openVoiceHistoryDetail(row: VoiceHistoryRow) {
        val ex = extras ?: return
        val api0 = api ?: return
        _state.update { st ->
            val h = st.voice.history
            st.copy(voice = st.voice.copy(history = h.copy(
                detailRow = row, detailLines = null, detailLoading = true, detailError = null,
                summary = null, summaryLoading = ex.has("voice-summary"), notice = null, error = null,
                confirmDelete = null,
            )))
        }
        viewModelScope.launch {
            val lines: List<VoiceTranscriptLine>? = try {
                if (ex.has("history-page")) {
                    ex.historyPage(row.sessionId, 500, 0, order = "oldest")?.rows?.let(::parseVoiceTranscriptRows)
                } else {
                    parseVoiceTranscript(
                        api0.get(
                            "/api/sessions/" + Uri.encode(row.sessionId) + "/messages?limit=500&order=oldest",
                            timeoutMs = 25_000,
                        ),
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update { st ->
                val h = st.voice.history
                if (h.detailRow?.sessionId != row.sessionId) st
                else st.copy(voice = st.voice.copy(history = h.copy(
                    detailLoading = false, detailLines = lines,
                    detailError = if (lines == null) "Couldn't read this call's transcript from the host." else null,
                )))
            }
        }
        if (ex.has("voice-summary")) {
            viewModelScope.launch {
                val res = ex.voiceSummary(row.sessionId)
                _state.update { st ->
                    val h = st.voice.history
                    if (h.detailRow?.sessionId != row.sessionId) st
                    else st.copy(voice = st.voice.copy(history = h.copy(summaryLoading = false, summary = res.value)))
                }
            }
        }
    }

    fun askDeleteVoiceHistory(row: VoiceHistoryRow) {
        _state.update { it.copy(voice = it.voice.copy(history = it.voice.history.copy(confirmDelete = row))) }
    }

    fun cancelDeleteVoiceHistory() {
        _state.update { it.copy(voice = it.voice.copy(history = it.voice.history.copy(confirmDelete = null))) }
    }

    /** Delete a tagged voice session through Hermes' REST route (archived rows included). */
    fun deleteVoiceHistoryRow(row: VoiceHistoryRow) {
        val api0 = api ?: return
        if (_state.value.voice.history.busyId != null) return
        _state.update { st ->
            val h = st.voice.history
            st.copy(voice = st.voice.copy(history = h.copy(
                busyId = row.sessionId, confirmDelete = null, error = null, notice = null,
            )))
        }
        viewModelScope.launch {
            try {
                api0.delete("/api/sessions/" + Uri.encode(row.sessionId), timeoutMs = 20_000)
                _state.update { st ->
                    val h = st.voice.history
                    val wasOpen = h.detailRow?.sessionId == row.sessionId
                    st.copy(
                        sessions = st.sessions.filterNot { it.id == row.sessionId },
                        current = if (st.current?.id == row.sessionId) null else st.current,
                        voice = st.voice.copy(history = h.copy(
                            busyId = null,
                            rows = h.rows.filterNot { it.sessionId == row.sessionId },
                            detailRow = if (wasOpen) null else h.detailRow,
                            detailLines = if (wasOpen) null else h.detailLines,
                            summary = if (wasOpen) null else h.summary,
                            confirmDelete = null,
                            notice = "Deleted.",
                        )),
                    )
                }
                loadVoiceHistory(silent = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: app.hermesconduit.net.ApiException) {
                _state.update { st ->
                    val h = st.voice.history
                    st.copy(voice = st.voice.copy(history = h.copy(
                        busyId = null, error = "Delete failed: " + app.hermesconduit.net.apiErrorDetail(e),
                    )))
                }
            } catch (e: Exception) {
                _state.update { st ->
                    val h = st.voice.history
                    st.copy(voice = st.voice.copy(history = h.copy(
                        busyId = null, error = "Delete failed: " + (e.message ?: "request failed"),
                    )))
                }
            }
        }
    }

    /** `POST /voice/archive` — archives a Classic voice chat the host still lists (pinned/archived: unchanged). */
    fun archiveVoiceHistoryRow(row: VoiceHistoryRow) {
        val ex = extras ?: return
        if (_state.value.voice.history.busyId != null) return
        _state.update { st ->
            val h = st.voice.history
            st.copy(voice = st.voice.copy(history = h.copy(busyId = row.sessionId, error = null, notice = null)))
        }
        viewModelScope.launch {
            val res = ex.voiceArchive(row.sessionId)
            _state.update { st ->
                val h = st.voice.history
                val archived = res.value == true
                val updated = if (archived && h.detailRow?.sessionId == row.sessionId) {
                    h.copy(rows = h.rows.map { if (it.sessionId == row.sessionId) it.copy(archived = true) else it },
                        detailRow = h.detailRow?.let { d -> if (d.sessionId == row.sessionId) d.copy(archived = true) else d })
                } else h
                st.copy(voice = st.voice.copy(history = updated.copy(
                    busyId = null,
                    error = res.error,
                    notice = when {
                        res.error != null -> null
                        archived -> "Archived."
                        else -> "Nothing changed — the chat is pinned or already archived."
                    },
                )))
            }
            if (res.error == null) loadVoiceHistory(silent = true)
        }
    }

    /** Open a tagged voice session as an ordinary chat (closes Voice history + Voice screen). */
    fun openVoiceHistorySession(row: VoiceHistoryRow) {
        val id = row.sessionId.trim()
        if (id.isEmpty()) return
        closeVoiceHistory()
        _state.update { it.copy(voice = it.voice.copy(show = false)) }
        val st = _state.value
        val existing = st.sessions.firstOrNull { it.id == id }
        openSession(existing ?: SessionRow(id = id, title = row.title.ifBlank { "Voice call" }))
    }

    /** Open the chat a chat call belongs to (closes Voice history + Voice screen). */
    fun openVoiceHistoryChat(chatId: String, title: String = "") {
        val id = chatId.trim()
        if (id.isEmpty()) return
        closeVoiceHistory()
        _state.update { it.copy(voice = it.voice.copy(show = false)) }
        val st = _state.value
        val existing = st.sessions.firstOrNull { it.id == id }
        openSession(existing ?: SessionRow(id = id, title = title.ifBlank { "Chat" }))
    }

    // -------------------------------------------------------------- local live
    // A Local Live call through the conduit_push plugin's `/local-live/socket` relay
    // (docs/CONTRACT_VOICE.md §3.5, §6, §7): mic -> input_audio_buffer.append (PCM16 24 kHz base64),
    // server deltas -> AudioTrack, plugin `conduit.turn` -> a Hermes chat turn streamed back as
    // `conduit.turn.delta` / `conduit.turn.done`. Gated on the `local-live` capability and
    // `/local-live/status`. Deferred bits: greeting-on-ready, cards on call, agent mode, answers_alone.

    fun openLocalLive() {
        _state.update {
            it.copy(localLive = LocalLiveUi(show = true, agentMode = it.localLive.agentMode))
        }
        if (!localLiveCapable()) {
            _state.update {
                it.copy(
                    localLive = it.localLive.copy(
                        statusLoaded = true,
                        available = false,
                        reason = if (extras?.available != true)
                            "The conduit_push plugin is not available on this dashboard."
                        else
                            "Update the Conduit plugin on your Hermes host to use Local Live.",
                    )
                )
            }
            return
        }
        loadLocalLiveStatus()
    }

    private fun localLiveCapable(): Boolean =
        extras?.available == true && extras?.has("local-live") == true

    private fun loadLocalLiveStatus() {
        val api = api ?: return
        _state.update { it.copy(localLive = it.localLive.copy(statusLoaded = false)) }
        viewModelScope.launch {
            val st = LocalLiveApi.status(api)
            val available = st?.available == true
            _state.update {
                it.copy(
                    localLive = it.localLive.copy(
                        statusLoaded = true,
                        available = available,
                        reason = st?.reason
                            ?: if (st == null) "Could not read Local Live status from the host." else "",
                        serverUrl = st?.speechServerUrl ?: "",
                        driveTurns = st?.driveTurns == true,
                        ownModel = st?.ownModel == true,
                        inCall = st?.inCall == true,
                        answersAlone = st?.answersAlone == true,
                        frontModelConfigured = st?.frontModelConfigured == true,
                        frontModelAvailable = st?.frontModelAvailable == true,
                        frontModelName = st?.frontModelName ?: "",
                    )
                )
            }
            if (localLiveCarPending) {
                localLiveCarPending = false
                if (available) {
                    if (!localLiveTelecomCall) localLiveCarCall = true
                    startLocalLive()
                } else {
                    // Surface why the car-requested call couldn't start (Error state on the car screen).
                    val why = st?.reason?.takeIf { it.isNotBlank() }
                        ?: if (st == null) "Could not read Local Live status from the host."
                        else "Local Live is not available on this server."
                    _state.update { it.copy(localLive = it.localLive.copy(error = why)) }
                }
            }
        }
    }

    fun refreshLocalLiveStatus() = loadLocalLiveStatus()

    fun reportLocalLiveError(message: String) {
        _state.update { it.copy(localLive = it.localLive.copy(error = message)) }
    }

    /** Agent mode toggle (`conduit.agent` before `session.update`; contract §3.5). Used on next call start. */
    fun setLocalLiveAgentMode(on: Boolean) {
        val ll = _state.value.localLive
        if (ll.connected || ll.starting) return
        _state.update { it.copy(localLive = it.localLive.copy(agentMode = on)) }
    }

    fun closeLocalLive() {
        stopLocalLive()
        _state.update { it.copy(localLive = it.localLive.copy(show = false)) }
    }

    /**
     * "Listen on Android Auto" (Settings → Android Auto): start a Local Live call from the car using
     * the same VM path as the phone, without opening the phone call screen. Loads the host status
     * first if needed and starts as soon as it reports available.
     */
    fun startLocalLiveForCar() {
        val ll = _state.value.localLive
        if (ll.connected || ll.starting) return
        if (!localLiveCapable()) return
        if (ll.statusLoaded && ll.available) {
            localLiveCarCall = true
            startLocalLive()
            return
        }
        localLiveCarPending = true
        loadLocalLiveStatus()
    }

    /**
     * Telecom "Call Hermes" (Android Auto Phase 3): start Local Live for a self-managed call.
     * Telecom owns the call's audio focus and route (mode MODE_IN_COMMUNICATION), so no separate
     * car media-focus request is made and an AUDIOFOCUS_LOSS from the call itself does not stop
     * the voice session.
     */
    fun startLocalLiveForTelecom() {
        val ll = _state.value.localLive
        if (ll.connected || ll.starting) return
        if (!localLiveCapable()) return
        localLiveTelecomCall = true
        if (ll.statusLoaded && ll.available) {
            startLocalLive()
            return
        }
        localLiveCarPending = true
        loadLocalLiveStatus()
    }

    private fun requestCarAudioFocus() {
        runCatching {
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(localLiveFocusListener, localLiveMainHandler)
                .build()
            localLiveFocusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun releaseCarAudioFocus() {
        runCatching {
            val req = localLiveFocusRequest ?: return
            localLiveFocusRequest = null
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.abandonAudioFocusRequest(req)
        }
    }

    fun startLocalLive() {
        val ll = _state.value.localLive
        if (ll.connected || ll.starting) return
        val api = api ?: run { localLiveCarCall = false; localLiveTelecomCall = false; return }
        if (!localLiveCapable()) { localLiveCarCall = false; localLiveTelecomCall = false; return }
        if (!ll.available) {
            loadLocalLiveStatus()
            return
        }
        localLiveGreetingPending = null
        if (localLiveCarCall) requestCarAudioFocus()
        _state.update {
            it.copy(
                localLive = it.localLive.copy(
                    starting = true,
                    error = null,
                    transcript = emptyList(),
                    partial = "",
                    muted = false,
                    speaking = false,
                    cards = emptyList(),
                )
            )
        }
        val player = LocalLivePlayer()
        player.onSpeaking = { speaking -> _state.update { it.copy(localLive = it.localLive.copy(speaking = speaking)) } }
        localLivePlayer = player
        localLiveMic = LocalLiveMic { pcm -> localLiveSocket?.sendAudio(pcm) }
        viewModelScope.launch {
            try {
                val sock = LocalLiveSocket(api, localLiveListener)
                localLiveSocket = sock
                sock.connect()
            } catch (e: Exception) {
                failLocalLive("Could not open the Local Live connection: " + (e.message ?: "failed"))
            }
        }
    }

    fun toggleLocalLiveMute() {
        setLocalLiveMuted(!_state.value.localLive.muted)
    }

    /**
     * Absolute mute (used by the Telecom "Call Hermes" in-call mute): applies the mic flag even
     * while the call is still connecting, and mirrors it into `localLive.muted`.
     */
    fun setLocalLiveMuted(muted: Boolean) {
        localLiveMic?.setMuted(muted)
        if (_state.value.localLive.muted != muted) {
            _state.update { it.copy(localLive = it.localLive.copy(muted = muted)) }
        }
    }

    /** Stop the reply playing now and ask the speech server to drop it. */
    fun interruptLocalLive() {
        localLiveSocket?.sendResponseCancel()
        localLivePlayer?.clear()
        _state.update { it.copy(localLive = it.localLive.copy(speaking = false)) }
    }

    fun stopLocalLive() {
        localLiveCarPending = false
        localLiveCarCall = false
        localLiveTelecomCall = false
        releaseCarAudioFocus()
        localLiveReadinessJob?.cancel()
        localLiveReadinessJob = null
        localLiveReadinessMarker = null
        localLiveGreetingPending = null
        localLivePingJob?.cancel()
        localLivePingJob = null
        localLiveTurnId = null
        localLiveTurnSession = null
        localLiveSocket?.close()
        localLiveSocket = null
        localLiveMic?.setMuted(true)
        localLiveMic?.stop()
        localLiveMic = null
        localLivePlayer?.stop()
        localLivePlayer = null
        if (localLiveAnsweredMarkers.size > 32) localLiveAnsweredMarkers.clear()
        _state.update {
            it.copy(
                localLive = it.localLive.copy(
                    starting = false,
                    connected = false,
                    ready = false,
                    speaking = false,
                    muted = false,
                    partial = "",
                )
            )
        }
    }

    private fun failLocalLive(message: String) {
        stopLocalLive()
        _state.update { it.copy(localLive = it.localLive.copy(error = message)) }
    }

    private fun startLocalLivePing() {
        localLivePingJob?.cancel()
        localLivePingJob = viewModelScope.launch {
            while (isActive) {
                delay(LocalLiveApi.KEEPALIVE_MS)
                localLiveSocket?.sendPing()
            }
        }
    }

    private fun becomeLocalLiveReady() {
        if (_state.value.localLive.ready) return
        localLiveReadinessMarker = null
        localLiveReadinessJob?.cancel()
        localLiveReadinessJob = null
        val playerOk = localLivePlayer?.start() == true
        val mic = localLiveMic
        if (mic?.start() != true) {
            failLocalLive(mic?.error ?: "Could not start the microphone")
            return
        }
        _state.update {
            it.copy(
                localLive = it.localLive.copy(
                    ready = true,
                    error = if (playerOk) null else "Could not start audio playback",
                )
            )
        }
        localLiveSocket?.sendPing()
    }

    private fun appendLocalLiveLine(role: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        _state.update { st ->
            val lines = st.localLive.transcript.toMutableList()
            val last = lines.lastOrNull()
            if (role == "user" && last?.role == "user" && last.text.trim() == trimmed) return@update st
            lines.add(LocalLiveLine(role, trimmed))
            st.copy(localLive = st.localLive.copy(transcript = lines.takeLast(200)))
        }
    }

    private fun streamLocalLiveAssistant(delta: String, final: Boolean) {
        _state.update { st ->
            val lines = st.localLive.transcript.toMutableList()
            val idx = lines.indexOfLast { it.role == "assistant" && it.streaming }
            if (!final) {
                if (delta.isEmpty()) return@update st
                if (idx >= 0) lines[idx] = lines[idx].copy(text = lines[idx].text + delta)
                else lines.add(LocalLiveLine("assistant", delta, streaming = true))
            } else {
                if (idx >= 0) {
                    val text = delta.ifBlank { lines[idx].text }
                    lines[idx] = lines[idx].copy(text = text.trim(), streaming = false)
                } else if (delta.isNotBlank()) {
                    val last = lines.lastOrNull()
                    if (!(last?.role == "assistant" && !last.streaming && last.text.trim() == delta.trim())) {
                        lines.add(LocalLiveLine("assistant", delta.trim(), streaming = false))
                    }
                }
            }
            st.copy(localLive = st.localLive.copy(transcript = lines.takeLast(200)))
        }
    }

    /** Add a `conduit_show` board produced during a live call to the call screen (latest 6). */
    private fun addLocalLiveCard(board: RichBoard) {
        _state.update { st ->
            val cards = st.localLive.cards.toMutableList()
            if (cards.lastOrNull()?.board == board) return@update st
            cards.add(LocalLiveCard("call-card-" + UUID.randomUUID(), board))
            st.copy(localLive = st.localLive.copy(cards = cards.takeLast(6)))
        }
    }

    private val localLiveListener = object : LocalLiveSocket.Listener {
        override fun onOpen() {
            val ll = _state.value.localLive
            // Agent mode: conduit.agent first, then session.update (contract §3.5).
            if (ll.agentMode) localLiveSocket?.sendAgent()
            localLiveSocket?.sendSessionUpdate()
            startLocalLivePing()
            _state.update { it.copy(localLive = it.localLive.copy(starting = false, connected = true)) }
        }

        override fun onSessionUpdated() {
            if (_state.value.localLive.ready || localLiveReadinessMarker != null) return
            val marker = "conduit-ready-" + UUID.randomUUID().toString().lowercase()
            localLiveReadinessMarker = marker
            localLiveAnsweredMarkers.add(marker)
            localLiveSocket?.sendReadiness(marker)
            localLiveReadinessJob?.cancel()
            localLiveReadinessJob = viewModelScope.launch {
                delay(LocalLiveApi.READINESS_TIMEOUT_MS)
                if (localLiveReadinessMarker == marker && !_state.value.localLive.ready) {
                    failLocalLive(
                        "Your speech server didn't ask Hermes for a reply. Check that it's running " +
                            "and that its model address and key match Local Live."
                    )
                }
            }
        }

        override fun onError(message: String) {
            if (_state.value.localLive.ready) {
                _state.update { it.copy(localLive = it.localLive.copy(error = message)) }
                return
            }
            if (localLiveReadinessMarker != null) {
                // A server that refused the readiness check can't say it's ready; go ready without it.
                becomeLocalLiveReady()
                return
            }
            failLocalLive("Your speech server refused the call: $message")
        }

        override fun onAudioDelta(pcm: ByteArray) {
            if (!_state.value.localLive.ready) return
            localLivePlayer?.enqueue(pcm)
        }

        override fun onSpeechStarted() {
            localLivePlayer?.clear()
            _state.update {
                it.copy(localLive = it.localLive.copy(speaking = false, partial = ""))
            }
        }

        override fun onSpeechStopped() {}

        override fun onInputTranscript(text: String, final: Boolean) {
            if (!_state.value.localLive.ready) return
            if (!final) {
                if (text.isNotEmpty()) _state.update {
                    it.copy(localLive = it.localLive.copy(partial = it.localLive.partial + text))
                }
            } else {
                _state.update { it.copy(localLive = it.localLive.copy(partial = "")) }
                if (text.isNotBlank()) appendLocalLiveLine("user", text)
            }
        }

        override fun onOutputTranscript(text: String, final: Boolean) {
            if (!_state.value.localLive.ready) return
            val pending = localLiveGreetingPending
            if (pending != null) {
                if (!final) return
                localLiveGreetingPending = null
                if (text.isBlank() || text.trim() == pending) return
            }
            streamLocalLiveAssistant(text, final)
        }

        override fun onTurn(turnId: String, text: String) {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty() && trimmed in localLiveAnsweredMarkers) {
                if (trimmed == localLiveReadinessMarker) {
                    // Greeting-on-ready: the readiness turn's reply; the server reads it aloud.
                    val greeting = _state.value.localLive.greeting.trim()
                    localLiveGreetingPending = greeting.ifEmpty { null }
                    becomeLocalLiveReady()
                    if (greeting.isNotEmpty() && _state.value.localLive.ready) {
                        appendLocalLiveLine("assistant", greeting)
                        localLiveSocket?.sendTurnDelta(turnId, greeting)
                    }
                }
                localLiveSocket?.sendTurnDone(turnId)
                return
            }
            if (!_state.value.localLive.ready) {
                localLiveSocket?.sendTurnDone(turnId)
                return
            }
            localLiveGreetingPending = null
            _state.update { it.copy(localLive = it.localLive.copy(partial = "")) }
            appendLocalLiveLine("user", trimmed)
            runLocalLiveTurn(turnId, trimmed)
        }

        override fun onTurnCancel(turnId: String) {
            if (localLiveTurnId == turnId) {
                localLiveTurnId = null
                localLiveTurnSession = null
            }
        }

        override fun onStopPlayback() {
            localLivePlayer?.clear()
            _state.update { it.copy(localLive = it.localLive.copy(speaking = false)) }
        }

        override fun onToolCall(callId: String, name: String, arguments: String) {
            // Agent-mode tools belong to the phone; Android has no call tools wired yet.
            localLiveSocket?.sendToolResult(
                callId,
                buildJsonObject {
                    put("error", "The tool '$name' isn't available on this Android call yet.")
                }.toString(),
            )
        }

        override fun onClosed(reason: String) {
            if (localLiveSocket == null) return
            failLocalLive(reason)
        }
    }

    private fun runLocalLiveTurn(turnId: String, text: String) {
        val client = rpc
        val sock = localLiveSocket
        if (client == null || sock == null) {
            sock?.sendTurnError(turnId, "Not connected to Hermes")
            return
        }
        if (text.isBlank()) {
            sock.sendTurnDone(turnId)
            return
        }
        localLiveTurnId = turnId
        localLiveTurnSession = null
        localLiveTurnText = StringBuilder()
        viewModelScope.launch {
            try {
                var sid = _state.value.current?.id
                if (sid == null) sid = createLocalLiveChat(client)
                localLiveTurnSession = sid
                _state.update { st ->
                    if (st.current?.id == sid) {
                        st.copy(messages = st.messages + ChatMessage("u-" + UUID.randomUUID(), "user", text))
                    } else {
                        st
                    }
                }
                val authority = client.sessionAuthority.value
                if (authority && _state.value.busy) {
                    try {
                        client.call("session.steer", buildJsonObject {
                            put("session_id", sid)
                            put("execution_generation", generation)
                            put("text", text)
                        }, timeoutMs = 30_000)
                        return@launch
                    } catch (_: Exception) {
                        // fall through to prompt.submit
                    }
                }
                client.call("prompt.submit", buildJsonObject {
                    put("session_id", sid)
                    put("text", text)
                    if (authority) put("submission_id", UUID.randomUUID().toString())
                }, timeoutMs = 30_000)
            } catch (e: Exception) {
                if (localLiveTurnId == turnId) {
                    localLiveTurnId = null
                    localLiveTurnSession = null
                    sock.sendTurnError(turnId, e.message ?: "Hermes couldn't take that turn")
                }
            }
        }
    }

    private suspend fun createLocalLiveChat(client: HermesRpc): String {
        val params = if (client.sessionAuthority.value) buildJsonObject {
            put("source", "gui")
            put("request_id", UUID.randomUUID().toString())
        } else buildJsonObject {
            put("cols", 96)
            put("source", "desktop")
        }
        val res = client.call("session.create", params, timeoutMs = 30_000).jsonObject
        val sid = res.str("session_id") ?: throw IllegalStateException("Could not start a chat for the call")
        _state.update {
            it.copy(current = SessionRow(id = sid, title = "New chat"), messages = emptyList(), busy = false)
        }
        return sid
    }

    /** Stream the Hermes reply of a Local Live turn back to the plugin as conduit.turn.delta/done. */
    private fun forwardLocalLiveEvent(e: StreamEvent) {
        val id = localLiveTurnId ?: return
        val sid = localLiveTurnSession ?: return
        if (e.sessionId != sid) return
        val sock = localLiveSocket ?: return
        when (e.type) {
            "tool.start", "tool_call" -> {
                boardForTool(toolEventName(e.payload), toolEventInput(e.payload), null)
                    ?.let(::addLocalLiveCard)
            }
            "tool.complete", "tool_result" -> {
                boardForTool(toolEventName(e.payload), toolEventInput(e.payload), toolEventOutput(e.payload))
                    ?.let(::addLocalLiveCard)
            }
            "message.delta", "thinking.delta" -> {
                val t = e.text
                if (t.isNotEmpty()) {
                    localLiveTurnText.append(t)
                    sock.sendTurnDelta(id, t)
                }
            }
            "message.complete" -> {
                val full = e.content ?: e.text
                if (localLiveTurnText.isEmpty() && !full.isNullOrBlank()) sock.sendTurnDelta(id, full)
                sock.sendTurnDone(id)
                localLiveTurnId = null
                localLiveTurnSession = null
            }
            "message.interrupted", "session.interrupted" -> {
                sock.sendTurnDone(id)
                localLiveTurnId = null
                localLiveTurnSession = null
            }
            "message.error", "error" -> {
                sock.sendTurnError(id, e.message ?: "Hermes ran into a problem with that turn")
                localLiveTurnId = null
                localLiveTurnSession = null
            }
        }
    }

    // ----------------------------------------------------------------- files

    fun openFiles() {
        _state.update { it.copy(showFiles = true) }
        if (_state.value.fsPath.isBlank()) loadDefaultCwd() else loadDir(_state.value.fsPath)
    }

    fun closeFiles() = _state.update { it.copy(showFiles = false, fsFile = null) }

    private fun loadDefaultCwd() {
        val api = api ?: return
        viewModelScope.launch {
            try {
                val res = api.get("/api/fs/default-cwd")
                val cwd = res?.str("cwd")?.ifBlank { "/" } ?: "/"
                loadDir(cwd)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "default folder failed") }
            }
        }
    }

    fun loadDir(path: String) {
        val api = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(fsLoading = true, fsPath = path) }
            try {
                val res = api.get("/api/fs/list?path=" + android.net.Uri.encode(path))
                val arr = res?.arr("entries")
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name") ?: return@mapNotNull null
                    FsEntry(name, o.str("path") ?: (path.trimEnd('/') + "/" + name), o.bool("isDirectory") ?: false)
                } ?: emptyList()
                _state.update { it.copy(fsEntries = list, fsLoading = false) }
            } catch (e: Exception) {
                _state.update { it.copy(fsLoading = false, fsEntries = emptyList(), error = e.message) }
            }
        }
    }

    fun fsOpen(entry: FsEntry) {
        if (entry.isDir) {
            loadDir(entry.path)
            return
        }
        val api = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(fsFileLoading = true, fsFile = FsFile(entry.path, "", false)) }
            try {
                val res = api.get("/api/fs/read-text?path=" + android.net.Uri.encode(entry.path))
                val bin = res?.bool("binary") ?: false
                val text = res?.str("text") ?: ""
                _state.update {
                    it.copy(
                        fsFileLoading = false,
                        fsFile = FsFile(entry.path, if (bin) "[binary file — no text preview]" else text, res?.bool("truncated") ?: false),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(fsFileLoading = false, fsFile = null, error = e.message) }
            }
        }
    }

    fun fsCloseFile() = _state.update { it.copy(fsFile = null) }

    fun fsSave(path: String, content: String) {
        val api = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(fsSaving = true) }
            try {
                api.post("/api/fs/write-text", buildJsonObject {
                    put("path", path)
                    put("content", content)
                })
                _state.update { it.copy(fsSaving = false, fsFile = FsFile(path, content, false)) }
            } catch (e: Exception) {
                _state.update { it.copy(fsSaving = false, error = e.message ?: "save failed") }
            }
        }
    }

    // ------------------------------------------------------------ chat images

    /** Fetch an image the transcript points at ([Image attached at: …]) as a data URL. */
    fun loadImage(path: String) {
        if (_state.value.imgData.containsKey(path)) return
        val api = api ?: return
        viewModelScope.launch {
            try {
                val res = api.get("/api/fs/read-data-url?path=" + android.net.Uri.encode(path))
                val dataUrl = res?.str("dataUrl") ?: return@launch
                _state.update { it.copy(imgData = it.imgData + (path to dataUrl)) }
            } catch (_: Exception) {
            }
        }
    }

    // --------------------------------------------------------------- preview

    fun openPreview(path: String) {
        val api = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true, preview = PreviewPayload(path.substringAfterLast('/'), "")) }
            try {
                val enc = android.net.Uri.encode(path)
                val res = api.get("/api/fs/read-data-url?path=" + enc)
                val dataUrl = res?.str("dataUrl") ?: throw IllegalStateException("no dataUrl in response")
                val html = decodeDataUrl(dataUrl)
                _state.update { it.copy(previewLoading = false, preview = PreviewPayload(path.substringAfterLast('/'), html)) }
            } catch (e: Exception) {
                _state.update { it.copy(previewLoading = false, preview = null, error = e.message ?: "preview failed") }
            }
        }
    }

    fun closePreview() = _state.update { it.copy(preview = null) }

    private fun decodeDataUrl(dataUrl: String): String {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) return dataUrl
        val meta = dataUrl.substring(5, comma)
        val payload = dataUrl.substring(comma + 1)
        return if (meta.contains("base64")) {
            String(android.util.Base64.decode(payload, android.util.Base64.DEFAULT), Charsets.UTF_8)
        } else {
            java.net.URLDecoder.decode(payload, "UTF-8")
        }
    }

    // ---------------------------------------------------------------- terminal

    private var shellSessionId: String? = null
    private var inForeground = true

    fun setInForeground(value: Boolean) {
        inForeground = value
        if (value) {
            try {
                NotificationManagerCompat.from(getApplication()).cancelAll()
            } catch (_: Exception) {
            }
            if (_state.value.showTasks) startKanbanWs()
            PhoneSync.requestSync()
        } else {
            if (_state.value.showTasks) stopKanbanWs()
        }
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(NOTIFY_CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(NOTIFY_CHANNEL, "Hermes", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Approvals, questions and replies"
                    }
                )
            }
        }
    }

    private fun approvalLabel(choice: String): String = when (choice.trim().lowercase()) {
        "approve", "once", "approved" -> "Approve"
        "deny", "denied", "reject", "rejected" -> "Deny"
        "always", "always_allow", "always allow" -> "Always allow"
        "allow", "allowed" -> "Allow"
        else -> choice.trim().replaceFirstChar { it.uppercase() }.take(18).ifBlank { "Choose" }
    }

    private fun broadcastPi(ctx: Context, requestCode: Int, intent: Intent, mutable: Boolean = false): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
        )

    private fun postEventNotification(
        id: Int,
        title: String,
        body: String,
        actions: List<NotificationCompat.Action> = emptyList(),
    ) {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(ctx)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(ctx, NOTIFY_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
        for (action in actions) builder.addAction(action)
        val n = builder.build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: Exception) {
        }
    }

    /** Approval notification with one shade action per choice (up to 3). */
    private fun notifyApproval(a: ApprovalRequest) {
        val ctx = getApplication<Application>()
        val actions = a.choices.take(3).mapIndexed { idx, choice ->
            val i = Intent(ctx, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_APPROVAL
                data = android.net.Uri.parse("conduit://notif/approval/" + android.net.Uri.encode(a.requestId) + "/" + idx)
                putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, a.requestId)
                putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, a.sessionId)
                putExtra(NotificationActionReceiver.EXTRA_CHOICE, choice)
                putExtra(NotificationActionReceiver.EXTRA_COMMAND, a.command)
            }
            NotificationCompat.Action.Builder(android.R.drawable.ic_menu_manage, approvalLabel(choice), broadcastPi(ctx, 100 + idx, i)).build()
        }
        val body = listOf(a.description, a.command).filter { it.isNotBlank() }.joinToString("\n")
            .ifBlank { "Hermes is waiting for your choice" }
        postEventNotification(1001, "Approval needed", body, actions)
    }

    /** Clarify notification: up to 3 choice actions for the first question + a free-text reply. */
    private fun notifyClarify(c: ClarifyRequest) {
        val ctx = getApplication<Application>()
        val q = c.questions.firstOrNull()
        val actions = mutableListOf<NotificationCompat.Action>()
        if (q != null) {
            q.choices.take(3).forEachIndexed { idx, choice ->
                val i = Intent(ctx, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_CLARIFY
                    data = android.net.Uri.parse("conduit://notif/clarify/" + android.net.Uri.encode(c.requestId) + "/" + idx)
                    putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, c.requestId)
                    putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, c.sessionId)
                    putExtra(NotificationActionReceiver.EXTRA_QID, q.qid)
                    putExtra(NotificationActionReceiver.EXTRA_ANSWER, choice)
                }
                actions += NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_edit,
                    choice.trim().take(18).ifBlank { "Choose" },
                    broadcastPi(ctx, 200 + idx, i),
                ).build()
            }
        }
        val replyIntent = Intent(ctx, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_CLARIFY_REPLY
            data = android.net.Uri.parse("conduit://notif/clarify-reply/" + android.net.Uri.encode(c.requestId))
            putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, c.requestId)
            putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, c.sessionId)
            putExtra(NotificationActionReceiver.EXTRA_QID, q?.qid ?: "")
        }
        val remoteInput = androidx.core.app.RemoteInput.Builder(NotificationActionReceiver.KEY_CLARIFY_REPLY)
            .setLabel("Type an answer")
            .build()
        actions += NotificationCompat.Action.Builder(android.R.drawable.ic_menu_send, "Reply", broadcastPi(ctx, 250, replyIntent, mutable = true))
            .addRemoteInput(remoteInput)
            .build()
        postEventNotification(1002, "Hermes asks", q?.question ?: "Hermes has a question", actions)
    }

    // ---- reply notification history + MessagingStyle channel (Android Auto reads these aloud) ----

    /** Last few messages per chat (self flag, text, timestamp) so MessagingStyle carries history. */
    private val replyHistory = HashMap<String, ArrayDeque<Triple<Boolean, String, Long>>>()
    private val replyHistoryLock = Any()

    private fun historyKey(sessionId: String?): String =
        sessionId?.trim().orEmpty().ifBlank { "_current" }

    private fun recordReplyHistory(sessionId: String?, self: Boolean, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        synchronized(replyHistoryLock) {
            val q = replyHistory.getOrPut(historyKey(sessionId)) { ArrayDeque() }
            q.addLast(Triple(self, body.take(2000), System.currentTimeMillis()))
            while (q.size > 5) q.removeFirst()
        }
    }

    private fun replyHistoryFor(sessionId: String?): List<Triple<Boolean, String, Long>> {
        synchronized(replyHistoryLock) {
            return replyHistory[historyKey(sessionId)]?.toList() ?: emptyList()
        }
    }

    /** DEFAULT-importance channel for reply notifications (AA messaging asks for ≤ DEFAULT). */
    private fun ensureReplyChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(REPLY_CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(REPLY_CHANNEL, "Hermes messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Replies read aloud on Android Auto and in the shade"
                    }
                )
            }
        }
    }

    /**
     * Reply notification: the existing quick-reply action for the open chat, plus RemoteInput
     * reply actions for the last two recent chats (each carrying its session id).
     */
    private fun notifyReply(text: String, sessionId: String?) {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val st = _state.value
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: st.current?.id
        val title = st.sessions.firstOrNull { it.id == sid }?.title?.trim()?.ifBlank { null }
            ?: st.current?.takeIf { it.id == sid }?.title?.trim()?.ifBlank { null }
            ?: "Hermes"
        val notifId = ReplyReceiver.notificationId(sid)
        recordReplyHistory(sid, self = false, text = text)

        // MessagingStyle conversation so Android Auto reads it aloud and takes a dictated reply.
        val selfPerson = androidx.core.app.Person.Builder().setName("You").build()
        val hermesPerson = androidx.core.app.Person.Builder().setName("Hermes").build()
        val style = NotificationCompat.MessagingStyle(selfPerson)
            .setConversationTitle(title.take(60))
            .setGroupConversation(false)
        for ((isSelf, body, ts) in replyHistoryFor(sid)) {
            style.addMessage(
                NotificationCompat.MessagingStyle.Message(body, ts, if (isSelf) selfPerson else hermesPerson),
            )
        }

        val actions = mutableListOf<NotificationCompat.Action>()
        fun replyAction(intent: Intent, code: Int, label: String, hint: String): NotificationCompat.Action {
            val remoteInput = androidx.core.app.RemoteInput.Builder(ReplyReceiver.KEY_REPLY)
                .setLabel(hint)
                .build()
            return NotificationCompat.Action.Builder(android.R.drawable.ic_menu_send, label, broadcastPi(ctx, code, intent, mutable = true))
                .setAllowGeneratedReplies(true)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .addRemoteInput(remoteInput)
                .build()
        }
        val openIntent = Intent(ctx, ReplyReceiver::class.java).setAction(ReplyReceiver.ACTION_REPLY).apply {
            data = android.net.Uri.parse("conduit://notif/reply/open")
            putExtra(ReplyReceiver.EXTRA_NOTIF_ID, notifId)
            if (!sid.isNullOrBlank()) putExtra(ReplyReceiver.EXTRA_SESSION_ID, sid)
        }
        actions += replyAction(openIntent, 300, "Reply", "Reply to Hermes")
        val currentId = st.current?.id
        st.sessions
            .filter { it.id != currentId && it.id != sid && it.id.isNotBlank() }
            .take(2)
            .forEachIndexed { idx, row ->
                val label = row.title.trim().ifBlank { "Recent chat" }.take(16)
                val i = Intent(ctx, ReplyReceiver::class.java).setAction(ReplyReceiver.ACTION_REPLY).apply {
                    data = android.net.Uri.parse("conduit://notif/reply/" + android.net.Uri.encode(row.id))
                    putExtra(ReplyReceiver.EXTRA_SESSION_ID, row.id)
                    putExtra(ReplyReceiver.EXTRA_NOTIF_ID, notifId)
                }
                actions += replyAction(i, 320 + idx, label, "Reply to $label")
            }
        // Mark-as-read needs to sit alongside the reply action for AA notification messaging.
        val markIntent = Intent(ctx, ReplyReceiver::class.java).setAction(ReplyReceiver.ACTION_MARK_READ).apply {
            data = android.net.Uri.parse("conduit://notif/read/" + android.net.Uri.encode(sid ?: "open"))
            putExtra(ReplyReceiver.EXTRA_NOTIF_ID, notifId)
            if (!sid.isNullOrBlank()) putExtra(ReplyReceiver.EXTRA_SESSION_ID, sid)
        }
        actions += NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_view, "Mark as read", broadcastPi(ctx, 340, markIntent),
        ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        ensureReplyChannel(ctx)
        val pi = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(ctx, REPLY_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.take(60))
            .setContentText(text.take(200))
            .setStyle(style)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        for (action in actions) builder.addAction(action)
        try {
            NotificationManagerCompat.from(ctx).notify(notifId, builder.build())
        } catch (_: Exception) {
        }
    }

    fun openTerminal() {
        _state.update { it.copy(showTerminal = true) }
    }

    fun closeTerminal() = _state.update { it.copy(showTerminal = false) }

    fun clearTerminal() = _state.update { it.copy(terminalLog = emptyList()) }

    /** One host command through shell.exec (canonical shape needs the resumed session id). */
    fun runShell(command: String) {
        val client = rpc ?: return
        val cmd = command.trim()
        if (cmd.isEmpty()) return
        val sid = _state.value.current?.id
            ?: _state.value.sessions.firstOrNull()?.id
            ?: run {
                _state.update { it.copy(error = "No session on this gateway to run a shell from") }
                return
            }
        viewModelScope.launch {
            _state.update { it.copy(terminalBusy = true) }
            try {
                if (shellSessionId != sid) {
                    client.call("session.resume", buildJsonObject {
                        put("session_id", sid)
                        put("cols", 96)
                        put("source", "desktop")
                    }, timeoutMs = 60_000)
                    shellSessionId = sid
                }
                val res = client.call("shell.exec", buildJsonObject {
                    put("session_id", sid)
                    put("command", cmd)
                }, timeoutMs = 60_000).jsonObject
                val code = res.int("code") ?: 0
                val out = res.str("stdout") ?: ""
                val err = res.str("stderr") ?: ""
                val entry = buildString {
                    append("$ ").append(cmd).append("\n")
                    if (out.isNotBlank()) append(out.trimEnd('\n')).append("\n")
                    if (err.isNotBlank()) append(err.trimEnd('\n')).append("\n")
                    if (code != 0) append("[exit ").append(code).append("]\n")
                }
                _state.update { it.copy(terminalLog = (it.terminalLog + entry).takeLast(40), terminalBusy = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        terminalBusy = false,
                        terminalLog = it.terminalLog + ("$ " + cmd + "\n" + (e.message ?: "failed") + "\n"),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------- tools

    fun openTools() {
        _state.update { it.copy(showTools = true) }
        loadTools()
    }

    fun closeTools() = _state.update { it.copy(showTools = false) }

    fun loadTools() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingTools = true) }
            try {
                val res = client.call("tools.list", buildJsonObject { }, timeoutMs = 60_000).jsonObject
                val arr = res.arr("toolsets")
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name") ?: return@mapNotNull null
                    Toolset(
                        name = name,
                        description = o.str("description") ?: "",
                        toolCount = o.int("tool_count") ?: 0,
                        enabled = o.bool("enabled") ?: true,
                        tools = o.arr("tools")?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
                    )
                } ?: emptyList()
                _state.update { it.copy(toolsets = list, loadingTools = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingTools = false, error = e.message) }
            }
        }
    }

    // ---------------------------------------------------------------- profiles

    fun openProfiles() {
        _state.update { it.copy(showProfiles = true) }
        loadProfiles()
    }

    fun closeProfiles() = _state.update { it.copy(showProfiles = false) }

    fun loadProfiles() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingProfiles = true) }
            try {
                val res = client.call("profiles.list", buildJsonObject { put("include_sessions", false) }, timeoutMs = 60_000).jsonObject
                val arr = res.arr("profiles")
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name") ?: return@mapNotNull null
                    ProfileInfo(
                        name = name,
                        displayName = o.str("display_name") ?: "",
                        model = o.str("model") ?: "",
                        provider = o.str("provider") ?: "",
                        description = o.str("description") ?: "",
                        skillCount = o.int("skill_count") ?: 0,
                        isDefault = o.bool("is_default") ?: false,
                        path = o.str("path") ?: "",
                    )
                } ?: emptyList()
                _state.update { it.copy(profiles = list, loadingProfiles = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingProfiles = false, error = e.message) }
            }
        }
    }

    // ------------------------------------------------------------------ skills

    fun openSkills() {
        _state.update { it.copy(showSkills = true) }
        loadSkills()
    }

    fun closeSkills() = _state.update { it.copy(showSkills = false) }

    fun loadSkills() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingSkills = true) }
            try {
                val res = client.call("skills.manage", buildJsonObject { put("action", "list") }, timeoutMs = 60_000).jsonObject
                val map = res["skills"] as? JsonObject
                val cats = map?.entries?.map { (cat, arr) ->
                    SkillCategory(
                        name = cat,
                        skills = (arr as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
                    )
                }?.sortedBy { it.name } ?: emptyList()
                _state.update { it.copy(skillCategories = cats, loadingSkills = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingSkills = false, error = e.message) }
            }
        }
    }

    // -------------------------------------------------------------------- mcp

    fun openMcp() {
        _state.update { it.copy(showMcp = true) }
        loadMcp()
    }

    fun closeMcp() = _state.update { it.copy(showMcp = false) }

    fun loadMcp() {
        val client = rpc ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingMcp = true) }
            try {
                val res = client.call("mcp.servers.status", buildJsonObject { }, timeoutMs = 60_000).jsonObject
                val arr = res.arr("servers")
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name") ?: return@mapNotNull null
                    McpServer(
                        name = name,
                        transport = o.str("transport") ?: "",
                        tools = o.int("tools") ?: 0,
                        connected = o.bool("connected") ?: false,
                        disabled = o.bool("disabled") ?: false,
                        status = o.str("status") ?: "",
                    )
                } ?: emptyList()
                _state.update { it.copy(mcpServers = list, loadingMcp = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loadingMcp = false, error = e.message) }
            }
        }
    }

    // ------------------------------------------------------------------ stats

    fun loadStats() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                val r = client.call("session.stats", profiled(cur.id, buildJsonObject { put("session_id", cur.id) }), timeoutMs = 60_000).jsonObject
                val st = SessionStats(
                    contextTokens = r.int("context_tokens") ?: 0,
                    contextLength = r.int("context_length") ?: r.int("config_context_length"),
                    inputTokens = r.int("input_tokens") ?: 0,
                    outputTokens = r.int("output_tokens") ?: 0,
                    cacheReadTokens = r.int("cache_read_tokens") ?: 0,
                    totalTokens = r.int("total_tokens") ?: 0,
                    compressions = r.int("compression_count") ?: 0,
                    model = r.str("model") ?: "",
                    provider = r.str("provider") ?: "",
                )
                _state.update { it.copy(stats = st) }
            } catch (_: Exception) {
            }
        }
    }

    fun openStats() {
        _state.update { it.copy(showStats = true) }
        loadStats()
        loadExtrasUsage()
    }

    fun closeStats() = _state.update { it.copy(showStats = false) }

    private suspend fun refreshTranscript(client: HermesRpc, row: SessionRow) {
        val res = client.call("session.resume", profiled(row.id, buildJsonObject {
            put("session_id", row.id)
            put("cols", 96)
            put("source", "desktop")
        }), timeoutMs = 120_000).jsonObject
        val msgs = (res["messages"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.let { messagesFromRows(it) } ?: emptyList()
        revision = res.int("revision") ?: revision
        generation = res.int("execution_generation") ?: generation
        _state.update { it.copy(messages = msgs) }
    }

    fun compressNow() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        _state.update { it.copy(showStats = false) }
        viewModelScope.launch {
            try {
                if (client.sessionAuthority.value) {
                    // On the authority compression is a mutation (not slash.exec: a big session outlives
                    // the generic timeout) and names the running generation.
                    authorityMutate(client, cur.id, "compress", buildJsonObject { }, fencesGeneration = true, timeoutMs = 600_000)
                } else {
                    client.call("session.compress", buildJsonObject { put("session_id", cur.id) }, timeoutMs = 600_000)
                }
                refreshTranscript(client, cur)
                loadStats()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    // ----------------------------------------------------------- slash commands

    fun loadCommands() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                val res = client.call("commands.catalog", profiled(cur.id, buildJsonObject { put("session_id", cur.id) }), timeoutMs = 60_000)
                val pairs = res.jsonObject["pairs"] as? JsonArray
                val list = pairs?.mapNotNull { el ->
                    val arr = el as? JsonArray ?: return@mapNotNull null
                    val name = (arr.getOrNull(0) as? JsonPrimitive)?.content ?: return@mapNotNull null
                    val desc = (arr.getOrNull(1) as? JsonPrimitive)?.content ?: ""
                    CommandEntry(name, desc)
                } ?: emptyList()
                if (list.isNotEmpty()) _state.update { it.copy(commands = list) }
            } catch (_: Exception) {
            }
        }
    }

    // -------------------------------------------------------------- attachments

    fun attachImage(name: String, mime: String, bytes: ByteArray) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(attaching = true) }
            try {
                val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                val res = client.call("image.attach_bytes", buildJsonObject {
                    put("session_id", cur.id)
                    put("content_base64", b64)
                    put("filename", name)
                }, timeoutMs = 180_000)
                val o = res.jsonObject
                val path = o.str("path")
                if (path == null) {
                    _state.update { it.copy(error = "attach failed: no path returned") }
                    return@launch
                }
                val resolvedMime = o.str("mime") ?: mime
                _state.update {
                    it.copy(attachments = it.attachments + StagedAttachment(path, resolvedMime, o.str("name") ?: name))
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "attach failed") }
            } finally {
                _state.update { it.copy(attaching = false) }
            }
        }
    }

    fun attachFile(name: String, mime: String, bytes: ByteArray) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(attaching = true) }
            try {
                val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                val res = client.call("file.attach", buildJsonObject {
                    put("session_id", cur.id)
                    put("data_url", "data:" + mime + ";base64," + b64)
                    put("name", name)
                    put("path", "")
                }, timeoutMs = 300_000)
                val o = res.jsonObject
                val refRaw = o.str("ref_text")?.trim()
                val ref = if (refRaw != null && refRaw.startsWith("@file:") && refRaw.length > 6) refRaw else {
                    val p = o.str("ref_path") ?: o.str("path")
                    if (p.isNullOrBlank()) null else "@file:" + quoteRef(p)
                }
                if (ref == null) {
                    _state.update { it.copy(error = "file not staged") }
                    return@launch
                }
                val path = o.str("path") ?: ref
                _state.update {
                    it.copy(attachments = it.attachments + StagedAttachment(path, mime, o.str("name") ?: name, ref))
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "attach failed") }
            } finally {
                _state.update { it.copy(attaching = false) }
            }
        }
    }

    /** Quote a reference value holding whitespace/brackets so Hermes reads it back whole. */
    private fun quoteRef(value: String): String {
        val needsQuote = value.any { it.isWhitespace() || it in "()[]{}<>\"'`" }
        if (!needsQuote) return value
        for (q in listOf("`", "\"", "'")) if (!value.contains(q)) return q + value + q
        return value
    }

    fun removeAttachment(att: StagedAttachment) {
        val client = rpc
        val cur = _state.value.current
        _state.update { it.copy(attachments = it.attachments.filterNot { a -> a.path == att.path }) }
        // On the authority the staged list lives here and is named at prompt.submit; legacy gateway
        // keeps its own staged copy, so it has to be told to drop it.
        if (client != null && cur != null && !client.sessionAuthority.value) {
            viewModelScope.launch {
                try {
                    client.call("image.detach", buildJsonObject { put("session_id", cur.id); put("path", att.path) })
                } catch (_: Exception) {
                }
            }
        }
    }

    // -------------------------------------------------------------- session ops

    fun askRename(row: SessionRow) = _state.update { it.copy(renameTarget = row) }
    fun cancelRename() = _state.update { it.copy(renameTarget = null) }

    private suspend fun authorityMutate(
        client: HermesRpc,
        sessionId: String,
        operation: String,
        payload: JsonObject,
        rev: Int? = null,
        fencesGeneration: Boolean = false,
        timeoutMs: Long = 60_000,
        profile: String? = null,
    ): kotlinx.serialization.json.JsonElement {
        val isCurrent = _state.value.current?.id == sessionId
        var revNow = rev ?: (if (isCurrent) revision else 0)
        var genNow = if (isCurrent) generation else 0
        fun params(r: Int) = buildJsonObject {
            put("session_id", sessionId)
            put("request_id", UUID.randomUUID().toString())
            put("operation", operation)
            put("expected_revision", r)
            if (!profile.isNullOrBlank()) put("profile", profile)
            // delete/model/compress/branch/rewind/reset refuse without the generation fence.
            if (fencesGeneration) put("expected_generation", genNow)
            put("payload", payload)
        }
        var attempt = 0
        while (true) {
            try {
                return client.call("session.mutate", params(revNow), timeoutMs = timeoutMs)
            } catch (e: app.hermesconduit.net.RpcException) {
                val msg = e.message ?: ""
                val rm = Regex("\"revision\"\\s*:\\s*(\\d+)").find(msg)
                val gm = Regex("\"execution_generation\"\\s*:\\s*(\\d+)").find(msg)
                if ((rm == null && gm == null) || attempt >= 2) throw e
                if (rm != null) revNow = rm.groupValues[1].toInt()
                if (gm != null) genNow = gm.groupValues[1].toInt()
                if (isCurrent) {
                    if (rm != null) revision = revNow
                    if (gm != null) generation = maxOf(generation, genNow)
                }
                attempt++
            }
        }
    }

    fun renameSession(row: SessionRow, title: String) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                if (client.sessionAuthority.value) {
                    authorityMutate(client, row.id, "rename", buildJsonObject { put("title", title) }, profile = sessionProfiles[row.id])
                } else {
                    client.call("session.title", profiled(row.id, buildJsonObject { put("session_id", row.id); put("title", title) }))
                }
                _state.update { st ->
                    st.copy(
                        renameTarget = null,
                        sessions = st.sessions.map { if (it.id == row.id) it.copy(title = title) else it },
                        current = st.current?.let { c -> if (c.id == row.id) c.copy(title = title) else c },
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "rename failed") }
            }
        }
    }

    fun archiveSession(row: SessionRow) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                if (client.sessionAuthority.value) {
                    authorityMutate(client, row.id, "archive", buildJsonObject { put("archived", true) })
                } else {
                    client.call("session.archive", buildJsonObject { put("session_id", row.id); put("archived", true) })
                }
                _state.update { st -> st.copy(sessions = st.sessions.filterNot { it.id == row.id }) }
                loadSessions()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "archive failed") }
            }
        }
    }

    /** Second step of Delete: ask first (a session can't be undeleted by the client). */
    fun confirmDelete(row: SessionRow) {
        _state.update { it.copy(deleteTarget = row) }
    }

    fun cancelDelete() = _state.update { it.copy(deleteTarget = null) }

    fun deleteSession(row: SessionRow) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                if (client.sessionAuthority.value) {
                    authorityMutate(client, row.id, "delete", buildJsonObject { }, fencesGeneration = true)
                } else {
                    client.call("session.delete", buildJsonObject { put("session_id", row.id) })
                }
                _state.update { st ->
                    st.copy(
                        sessions = st.sessions.filterNot { it.id == row.id },
                        current = if (st.current?.id == row.id) null else st.current,
                    )
                }
                loadSessions()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "delete failed") }
            }
        }
    }

    // ------------------------------------------------------------------ model

    fun openModelPicker() {
        _state.update { it.copy(showModelPicker = true) }
        loadModelOptions()
    }

    fun closeModelPicker() = _state.update { it.copy(showModelPicker = false) }

    fun loadModelOptions() {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingModels = true, error = null) }
            try {
                val res = client.call("model.options", buildJsonObject {
                    put("explicit_only", true)
                    put("session_id", cur.id)
                }, timeoutMs = 60_000)
                val r = res.jsonObject
                val choices = (r["providers"] as? JsonArray)?.flatMap { el ->
                    val p = el as? JsonObject ?: return@flatMap emptyList()
                    val slug = p.str("slug") ?: return@flatMap emptyList()
                    val name = p.str("name") ?: slug
                    (p["models"] as? JsonArray)?.mapNotNull { mEl ->
                        val m = (mEl as? JsonPrimitive)?.content ?: return@mapNotNull null
                        ModelChoice(slug, name, m)
                    } ?: emptyList()
                } ?: emptyList()
                val curModel = r.str("model")
                val curProv = r.str("provider")
                _state.update {
                    it.copy(
                        modelOptions = choices,
                        loadingModels = false,
                        model = if (curModel != null) "$curProv/$curModel" else it.model,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loadingModels = false, error = e.message) }
            }
        }
    }

    fun pickModel(c: ModelChoice) {
        val client = rpc ?: return
        val cur = _state.value.current ?: return
        viewModelScope.launch {
            try {
                if (client.sessionAuthority.value) {
                    var res = client.call("session.mutate", mutateModelParams(cur.id, c))
                    if ((res.jsonObject.bool("confirm_required") == true)) {
                        val token = res.jsonObject.str("confirm") ?: ""
                        res = client.call("session.mutate", mutateModelParams(cur.id, c, token))
                    }
                    val obj = res.jsonObject
                    revision = obj.int("revision") ?: revision
                    generation = obj.int("execution_generation") ?: generation
                } else {
                    client.call("config.set", buildJsonObject {
                        put("key", "model")
                        put("session_id", cur.id)
                        put("value", "${c.model} --provider ${c.provider} --session")
                    })
                }
                _state.update { it.copy(model = "${c.provider}/${c.model}", showModelPicker = false, error = null) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "model switch failed") }
            }
        }
    }

    private fun mutateModelParams(sessionId: String, c: ModelChoice, confirmToken: String? = null) = buildJsonObject {
        put("session_id", sessionId)
        put("request_id", UUID.randomUUID().toString())
        put("operation", "model")
        put("expected_revision", revision)
        put("expected_generation", generation)
        putJsonObject("payload") {
            put("model", c.model)
            put("provider", c.provider)
            if (confirmToken != null) put("confirm", confirmToken)
        }
    }

    // ------------------------------------------------------- server->client requests

    private fun onServerRequest(req: ServerRequest) {
        val curId = _state.value.current?.id
        val reqSid = req.params.str("session_id") ?: ""
        // Only surface prompts for the chat that is open (or session-less prompts).
        val forUs = curId == null || reqSid.isEmpty() || reqSid == curId
        when (req.method) {
            "approval" -> {
                if (!forUs) return
                val p = req.params
                val choices = (p["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                    ?: listOf("approve", "deny")
                val approval = ApprovalRequest(
                    requestId = req.id,
                    sessionId = p.str("session_id") ?: "",
                    command = p.str("command") ?: "",
                    description = p.str("description") ?: "",
                    choices = choices,
                )
                _state.update { it.copy(approval = approval) }
                if (!inForeground) notifyApproval(approval)
            }
            "clarify" -> {
                if (!forUs) return
                val p = req.params
                val qs = (p["questions"] as? JsonArray)?.mapNotNull { el ->
                    val q = el as? JsonObject ?: return@mapNotNull null
                    ClarifyQuestion(
                        qid = q.str("qid") ?: "",
                        question = q.str("question") ?: "",
                        choices = (q["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
                        multiSelect = q.bool("multi_select") ?: false,
                    )
                } ?: emptyList()
                val clarify = ClarifyRequest(req.id, p.str("session_id") ?: "", qs)
                _state.update { it.copy(clarify = clarify) }
                if (!inForeground) notifyClarify(clarify)
            }
            else -> rpc?.respondError(req.id, -32601, "not supported by this client")
        }
    }

    fun respondApproval(choice: String) {
        val a = _state.value.approval ?: return
        rpc?.respond(a.requestId, buildJsonObject { put("choice", choice) })
        _state.update { it.copy(approval = null) }
    }

    /**
     * Answer an approval from its notification action. Returns true when the live WebSocket took
     * the JSON-RPC response; false means the caller should fall back to the plugin route
     * (`POST /api/plugins/conduit_push/waiting/approval`).
     */
    fun answerApprovalFromNotification(requestId: String, sessionId: String, choice: String, command: String): Boolean {
        val client = rpc ?: return false
        if (!_state.value.connected || client.closed.value != null || requestId.isBlank()) return false
        val sent = client.respond(requestId, buildJsonObject { put("choice", choice) })
        if (sent) {
            _state.update { st -> st.copy(approval = if (st.approval?.requestId == requestId) null else st.approval) }
        }
        return sent
    }

    fun respondClarify(answers: Map<String, String>) {
        val c = _state.value.clarify ?: return
        rpc?.respond(c.requestId, buildJsonObject {
            putJsonObject("answers") { for ((k, v) in answers) put(k, v) }
        })
        _state.update { it.copy(clarify = null) }
    }

    /** Answer a clarify question from a notification action (live WebSocket only). */
    fun answerClarifyFromNotification(requestId: String, qid: String, answer: String): Boolean {
        val client = rpc ?: return false
        if (!_state.value.connected || client.closed.value != null || requestId.isBlank()) return false
        val sent = client.respond(requestId, buildJsonObject {
            putJsonObject("answers") { if (qid.isNotBlank()) put(qid, answer) }
        })
        if (sent) {
            _state.update { st -> st.copy(clarify = if (st.clarify?.requestId == requestId) null else st.clarify) }
        }
        return sent
    }

    // ------------------------------------------------------------ chat extras
    // conduit_push plugin routes (docs/CONTRACT_CHAT_EXTRAS.md). Every call is capability-gated in
    // ConduitExtras and fails silently: a missing plugin/capability just hides the feature.

    private fun refreshChatExtras() {
        val ex = extras ?: return
        if (!ex.available) return
        val ids = _state.value.sessions.map { it.id }
        viewModelScope.launch {
            val done = ex.doneMarks()
            val muted = ex.mutedChats()
            val prev = if (ids.isNotEmpty()) ex.latestPreviews(ids) else null
            _state.update { st ->
                st.copy(
                    doneMarks = done ?: st.doneMarks,
                    mutedChats = muted ?: st.mutedChats,
                    previews = if (prev != null) prev else st.previews,
                )
            }
        }
    }

    fun isDoneChat(id: String): Boolean = _state.value.doneMarks.any { id in it.ids }

    fun isMutedChat(id: String): Boolean = _state.value.mutedChats.any { id in it.sessionIds }

    private fun applyDoneMark(askedIds: List<String>, mark: ChatDoneMark?) {
        _state.update { st ->
            val drop = if (mark != null) mark.ids.toSet() + askedIds.toSet() else askedIds.toSet()
            val rest = st.doneMarks.filterNot { m -> m.ids.any { it in drop } }
            st.copy(doneMarks = if (mark != null) listOf(mark) + rest else rest)
        }
    }

    /** Mark/unmark a chat done (POST /chats/done). Sends a known mark's full id list so lineage matches. */
    fun setChatDone(row: SessionRow, done: Boolean) {
        val ex = extras ?: return
        if (!ex.has("chat-done")) return
        val ids = _state.value.doneMarks.firstOrNull { row.id in it.ids }?.ids?.ifEmpty { null } ?: listOf(row.id)
        viewModelScope.launch {
            val res = ex.setChatDone(ids, done)
            if (res.ok) applyDoneMark(ids, res.mark)
        }
    }

    fun toggleChatDone(row: SessionRow) = setChatDone(row, !isDoneChat(row.id))

    fun askMute(row: SessionRow) = _state.update { it.copy(muteTarget = row) }

    fun cancelMute() = _state.update { it.copy(muteTarget = null) }

    /** `muteS`: seconds, null = until unmuted, 0 = unmute (PUT /notifications/muted-chats). */
    fun setChatMuted(row: SessionRow, muteS: Double?) {
        val ex = extras ?: return
        _state.update { it.copy(muteTarget = null) }
        if (!ex.has("chat-mute")) return
        viewModelScope.launch {
            val list = ex.setMuted(listOf(row.id), muteS) ?: return@launch
            _state.update { it.copy(mutedChats = list) }
        }
    }

    fun toggleChatMute(row: SessionRow) {
        if (isMutedChat(row.id)) setChatMuted(row, 0.0) else askMute(row)
    }

    private fun recordSeen(id: String, at: Double) {
        val next = _state.value.seenAt + (id to at)
        store.seenAt = next
        _state.update { it.copy(seenAt = next) }
    }

    /** POST /sessions/last-visible on open/leave, and move the chat's read watermark to now. */
    private fun markVisible(id: String, opened: Boolean) {
        if (id.isBlank()) return
        val ex = extras
        if (ex == null || !ex.has("last-visible")) {
            if (opened) recordSeen(id, System.currentTimeMillis() / 1000.0)
            return
        }
        viewModelScope.launch {
            val shownAt = ex.lastVisible(listOf(id))?.get(id)
            val now = System.currentTimeMillis() / 1000.0
            recordSeen(id, maxOf(now, shownAt ?: 0.0))
        }
    }

    // ------------------------------------------------------------ live steps / work

    private fun ensureLivePolling() {
        val sid = _state.value.current?.id ?: return
        val ex = extras ?: return
        if (!ex.has("chat-live-work") && !ex.has("live-steps")) return
        if (liveJob?.isActive == true && liveSid == sid) return
        liveJob?.cancel()
        liveSid = sid
        liveJob = viewModelScope.launch {
            try {
                while (isActive) {
                    val cur = _state.value.current
                    if (cur == null || cur.id != sid) break
                    var keepGoing = _state.value.busy
                    if (ex.has("chat-live-work")) {
                        val work = ex.liveWork(sid)
                        if (work != null) {
                            _state.update { st ->
                                if (st.current?.id == sid) st.copy(liveWork = work, liveStep = work.step) else st
                            }
                            keepGoing = work.running || work.queuedCount > 0 || _state.value.busy
                        }
                    } else if (ex.has("live-steps")) {
                        val step = ex.liveSteps()[sid]
                        _state.update { st ->
                            if (st.current?.id == sid) st.copy(liveStep = step) else st
                        }
                        keepGoing = step != null || _state.value.busy
                    } else break
                    if (!keepGoing) break
                    delay(4_000)
                }
            } finally {
                if (liveSid == sid) {
                    liveSid = null
                    _state.update { st ->
                        if (st.current?.id == sid) st.copy(liveWork = null, liveStep = null) else st
                    }
                }
            }
        }
    }

    private fun stopLivePolling() {
        liveJob?.cancel()
        liveJob = null
        liveSid = null
        _state.update {
            if (it.liveWork != null || it.liveStep != null) it.copy(liveWork = null, liveStep = null) else it
        }
    }

    // ------------------------------------------------------------ usage extras

    private fun loadExtrasUsage() {
        val ex = extras ?: return
        val sid = _state.value.current?.id ?: return
        if (ex.has("session-usage")) viewModelScope.launch {
            val u = ex.usage(sid)
            if (u != null) _state.update { if (it.current?.id == sid) it.copy(chatUsage = u) else it }
        }
        if (ex.has("reply-speeds")) viewModelScope.launch {
            val list = ex.replySpeeds(sid)
            if (list.isNotEmpty()) _state.update { if (it.current?.id == sid) it.copy(replySpeeds = list) else it }
        }
        if (ex.has("context-baseline") && _state.value.messages.isEmpty()) viewModelScope.launch {
            val b = ex.contextBaseline(_state.value.model?.substringAfterLast('/'))
            if (b != null) _state.update { if (it.current?.id == sid) it.copy(contextBaseline = b) else it }
        }
    }

    // ------------------------------------------------------------ history paging

    /** Load the next older page (POST /sessions/history-page, order latest, offset = rows held). */
    fun loadOlderMessages() {
        val ex = extras ?: return
        val st = _state.value
        val cur = st.current ?: return
        if (!st.hasMoreHistory || st.loadingOlder || st.messages.isEmpty() || !ex.has("history-page")) return
        val offset = historyRows
        _state.update { it.copy(loadingOlder = true) }
        viewModelScope.launch {
            try {
                val page = ex.historyPage(cur.id, limit = 30, offset = offset)
                if (_state.value.current?.id != cur.id) return@launch
                if (page == null) {
                    _state.update { it.copy(loadingOlder = false, hasMoreHistory = false) }
                    return@launch
                }
                val rows = messagesFromRows(page.rows, history = true)
                val more = page.limit > 0 && page.returned >= page.limit
                val existing = _state.value.messages.map { it.key }.toSet()
                val older = rows.filter { it.key !in existing }.distinctBy { it.key }
                historyRows = offset + page.rows.size
                _state.update { s ->
                    if (s.current?.id != cur.id) s
                    else s.copy(
                        messages = if (older.isNotEmpty()) older + s.messages else s.messages,
                        loadingOlder = false,
                        hasMoreHistory = more,
                        historyEpoch = if (older.isNotEmpty()) s.historyEpoch + 1 else s.historyEpoch,
                    )
                }
            } catch (_: Exception) {
                _state.update { it.copy(loadingOlder = false, hasMoreHistory = false) }
            }
        }
    }

    // ------------------------------------------------------------ predict

    fun setPredictEnabled(on: Boolean) {
        store.predictReplies = on
        _state.update { it.copy(predictEnabled = on, predictions = if (on) it.predictions else emptyList()) }
    }

    fun clearPredictions() = _state.update { it.copy(predictions = emptyList()) }

    private fun maybePredict() {
        val ex = extras ?: return
        val cur = _state.value.current ?: return
        if (!_state.value.predictEnabled || _state.value.busy || _state.value.messages.isEmpty()) return
        if (!ex.has("predict")) return
        viewModelScope.launch {
            val guesses = ex.predictReplies(cur.id, count = 3, waitS = 20.0)
            if (guesses.isNotEmpty() && _state.value.current?.id == cur.id && !_state.value.busy) {
                _state.update { it.copy(predictions = guesses.take(3)) }
            }
        }
    }

    // ------------------------------------------------------------ side question

    fun openSideQuestion() =
        _state.update { it.copy(showSideQuestion = true, sideQuestionAnswer = null, sideQuestionError = null) }

    fun closeSideQuestion() {
        sideQuestionJob?.cancel()
        sideQuestionJob = null
        _state.update { it.copy(showSideQuestion = false, sideQuestionBusy = false) }
    }

    fun askSideQuestion(question: String) {
        val ex = extras ?: return
        val cur = _state.value.current ?: return
        val q = question.trim()
        if (q.isEmpty() || !ex.has("side-question")) return
        sideQuestionJob?.cancel()
        _state.update { it.copy(sideQuestionBusy = true, sideQuestionAnswer = null, sideQuestionError = null) }
        sideQuestionJob = viewModelScope.launch {
            val text = ex.sideQuestion(cur.id, q, waitS = 100.0)
            _state.update {
                it.copy(
                    sideQuestionBusy = false,
                    sideQuestionAnswer = text,
                    sideQuestionError = if (text == null) "Side question failed or unavailable." else null,
                )
            }
        }
    }

    // ------------------------------------------------------------------ events

    private fun onEvent(e: StreamEvent) {
        val cur = _state.value.current
        val mine = cur != null && e.sessionId == cur.id
        forwardLocalLiveEvent(e)
        // Every authority event names the running turn's generation: only moves forward.
        e.generation?.let { g ->
            if (cur == null || e.sessionId.isEmpty() || mine) generation = maxOf(generation, g)
        }
        when (e.type) {
            "voice.transcript" -> _state.update {
                it.copy(voice = it.voice.copy(transcript = e.text, partial = "", recording = false))
            }
            "voice.partial" -> _state.update { it.copy(voice = it.voice.copy(partial = e.text)) }
            "voice.status" -> {
                val st = e.payload?.str("state") ?: ""
                _state.update {
                    it.copy(voice = it.voice.copy(recording = st == "recording" || st == "capturing" || st == "listening"))
                }
            }
            "message.start" -> if (mine) {
                _state.update { it.copy(busy = true) }
                ensureLivePolling()
                appendStreaming()
            }
            "tool.start", "tool_call" -> if (mine) onToolStart(e.payload)
            "tool.complete", "tool_result" -> if (mine) onToolComplete(e.payload)
            "message.delta", "thinking.delta" -> if (mine) appendText(e.text)
            "reasoning.delta", "message.reasoning", "message.reasoning.delta" ->
                if (mine) appendReasoning(e.reasoning ?: e.text)
            "message.complete" -> if (mine) {
                completeMessage(e)
                stopLivePolling()
                loadStats()
                maybePredict()
            }
            "message.interim" -> if (mine) appendStreaming()
            "message.error", "error" -> if (mine || e.sessionId.isEmpty()) {
                _state.update {
                    it.copy(messages = it.messages + ChatMessage("e-" + UUID.randomUUID(), "system", e.message ?: "Hermes reported an error.", error = true))
                }
            }
            "message.interrupted", "session.interrupted" -> if (mine) {
                _state.update { it.copy(busy = false) }
                stopLivePolling()
            }
            "request.cancel" -> _state.update { st ->
                val rid = e.messageId
                st.copy(
                    approval = if (st.approval?.requestId == rid) null else st.approval,
                    clarify = if (st.clarify?.requestId == rid) null else st.clarify,
                )
            }
            "session.busy" -> if (mine) {
                _state.update { it.copy(busy = e.busy == true) }
                if (e.busy == true) ensureLivePolling() else stopLivePolling()
            }
            "session.title" -> if (e.sessionId.isNotEmpty() && e.title != null) {
                if (_state.value.current?.id == e.sessionId) {
                    store.lastTitle = e.title
                    HermesWidgetProvider.refresh(getApplication())
                }
                _state.update { st ->
                    val updated = st.sessions.map { if (it.id == e.sessionId) it.copy(title = e.title) else it }
                    st.copy(
                        sessions = updated,
                        current = st.current?.let { c -> if (c.id == e.sessionId) c.copy(title = e.title) else c },
                    )
                }
            }
            "session.info" -> if (mine || e.sessionId.isEmpty()) {
                val p = e.payload
                p?.int("revision")?.let { revision = maxOf(revision, it) }
                p?.int("execution_generation")?.let { g -> generation = maxOf(generation, g) }
                parsePending(p)?.let { q -> _state.update { it.copy(queued = q) } }
                p?.bool("running")?.let { r ->
                    if (r) {
                        _state.update { it.copy(busy = true) }
                        ensureLivePolling()
                    }
                }
            }
            "sessions.changed" -> loadSessions()
        }
    }

    private fun toolEventId(p: JsonObject?): String? =
        firstNonBlank(p?.str("tool_id"), p?.str("tool_call_id"), p?.str("call_id"))

    private fun toolEventName(p: JsonObject?): String? = firstNonBlank(
        p?.str("name"),
        p?.str("tool_name"),
        p?.obj("function")?.str("name"),
        p?.obj("tool")?.str("name"),
        p?.obj("input")?.str("name"),
    )

    private fun toolEventInput(p: JsonObject?): String? {
        if (p == null) return null
        val argsText = p.str("args_text")
        if (!argsText.isNullOrBlank()) return argsText
        val direct = p["input"] ?: p["arguments"] ?: p["args"]
        if (direct != null && direct !is JsonNull) return jsonText(direct)
        return p.str("context")
    }

    private fun toolEventOutput(p: JsonObject?): String? {
        if (p == null) return null
        val direct = p.str("output") ?: p.str("result")
        if (!direct.isNullOrBlank()) return direct
        val raw = p["output"] ?: p["result"]
        if (raw != null && raw !is JsonNull) return jsonText(raw)?.takeIf { it.isNotBlank() }
        return p.str("content")
    }

    private fun onToolStart(p: JsonObject?) {
        val name = toolEventName(p) ?: return
        val id = toolEventId(p)
        val input = toolEventInput(p)
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = if (!id.isNullOrBlank()) msgs.indexOfFirst { it.role == "tool" && it.toolId == id } else -1
            if (idx >= 0) {
                // Replays after resume can resend tool.start: dedupe by stable tool id.
                val m = msgs[idx]
                val effName = m.toolName ?: name
                val effInput = m.toolInput ?: input
                msgs[idx] = m.copy(
                    toolName = effName,
                    toolInput = effInput,
                    board = m.board ?: boardForTool(effName, effInput, m.toolOutput),
                )
            } else {
                msgs.add(
                    ChatMessage(
                        key = if (!id.isNullOrBlank()) "tool-$id" else "tool-" + UUID.randomUUID(),
                        role = "tool",
                        text = "",
                        toolName = name,
                        toolId = id,
                        toolInput = input,
                        board = boardForTool(name, input, null),
                    )
                )
            }
            st.copy(messages = msgs)
        }
    }

    private fun onToolComplete(p: JsonObject?) {
        val id = toolEventId(p)
        val name = toolEventName(p)
        val output = toolEventOutput(p)
        val input = toolEventInput(p)
        if (id.isNullOrBlank() && name.isNullOrBlank()) return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            var idx = if (!id.isNullOrBlank()) msgs.indexOfFirst { it.role == "tool" && it.toolId == id } else -1
            if (idx < 0 && !name.isNullOrBlank()) {
                idx = msgs.indexOfLast { it.role == "tool" && it.toolName == name && it.toolOutput.isNullOrBlank() }
            }
            if (idx >= 0) {
                val m = msgs[idx]
                val effName = m.toolName ?: name
                val effOutput = output ?: m.toolOutput
                msgs[idx] = m.copy(
                    toolName = effName,
                    toolId = m.toolId ?: id,
                    toolOutput = effOutput,
                    board = boardForTool(effName, m.toolInput, effOutput) ?: m.board,
                )
            } else if (!name.isNullOrBlank()) {
                msgs.add(
                    ChatMessage(
                        key = if (!id.isNullOrBlank()) "tool-$id" else "tool-" + UUID.randomUUID(),
                        role = "tool",
                        text = "",
                        toolName = name,
                        toolId = id,
                        toolInput = input,
                        toolOutput = output,
                        board = boardForTool(name, input, output),
                    )
                )
            }
            st.copy(messages = msgs)
        }
    }

    private fun appendStreaming() {
        _state.update { st ->
            val existing = st.messages.lastOrNull()
            if (existing != null && existing.streaming) st
            else st.copy(messages = st.messages + ChatMessage("s-" + UUID.randomUUID(), "assistant", "", streaming = true))
        }
    }

    // ======================================================================
    // Pulse (docs/CONTRACT_PULSE.md): feed cards + actions, learned / left out / memory,
    // and the host on/off toggle. Every route is capability-gated in PulseClient and every
    // response/refusal is parsed defensively; a missing plugin leaves the screen unavailable.
    // ======================================================================

    fun pulseCapable(cap: String = "pulse_feed"): Boolean = pulse?.has(cap) == true

    /** Widget / deep-link tap: open the Pulse screen now, or as soon as the host connects. */
    fun requestOpenPulse() {
        if (_state.value.connected) {
            openPulse()
        } else {
            pendingOpenPulse = true
            if (rpc == null && _state.value.baseUrl.isNotBlank() &&
                (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank()) &&
                !_state.value.connecting
            ) connect()
        }
    }

    /** App shortcut / tile / deep link: open Local Live now, or as soon as the host connects. */
    fun requestOpenLocalLive() {
        if (_state.value.connected) {
            openLocalLive()
        } else {
            pendingOpenLocalLive = true
            if (rpc == null && _state.value.baseUrl.isNotBlank() &&
                (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank()) &&
                !_state.value.connecting
            ) connect()
        }
    }

    /** App shortcut / deep link: open Bots now, or as soon as the host connects. */
    fun requestOpenBots() {
        if (_state.value.connected) {
            openBots()
        } else {
            pendingOpenBots = true
            if (rpc == null && _state.value.baseUrl.isNotBlank() &&
                (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank()) &&
                !_state.value.connecting
            ) connect()
        }
    }

    /** App shortcut / deep link: open Inbox now, or as soon as the host connects. */
    fun requestOpenInbox() {
        if (_state.value.connected) {
            openInbox()
        } else {
            pendingOpenInbox = true
            if (rpc == null && _state.value.baseUrl.isNotBlank() &&
                (_state.value.password.isNotEmpty() || _state.value.token.isNotBlank()) &&
                !_state.value.connecting
            ) connect()
        }
    }

    fun openPulse() {
        _state.update { it.copy(showPulse = true, pulseError = null) }
        pulseSeenMarked = false
        loadPulseFeed(showLoading = true)
        loadPulseState()
        loadPulseLearned()
        loadPulseLeftOut()
        loadPulseMemory()
        startPulsePolling()
    }

    fun closePulse() {
        stopPulsePolling()
        _state.update { it.copy(showPulse = false, pulseUndo = null) }
    }

    /** Poll GET /pulse/feed every 60 s while the Pulse screen is visible and the app is in front. */
    private fun startPulsePolling() {
        pulsePollJob?.cancel()
        pulsePollJob = viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                val st = _state.value
                if (!st.showPulse || !st.connected) break
                if (!inForeground) continue
                if (st.current != null) break
                loadPulseFeed()
            }
        }
    }

    private fun stopPulsePolling() {
        pulsePollJob?.cancel()
        pulsePollJob = null
    }

    fun refreshPulse() {
        loadPulseFeed()
        loadPulseState()
        loadPulseLearned()
        loadPulseLeftOut()
        loadPulseMemory()
    }

    fun clearPulseError() = _state.update { it.copy(pulseError = null) }

    fun clearPulseUndo() = _state.update { it.copy(pulseUndo = null) }

    fun clearPendingDraft() = _state.update { it.copy(pendingDraft = null) }

    fun loadPulseState() {
        val p = pulse ?: return
        if (!p.has("pulse")) return
        viewModelScope.launch {
            _state.update { it.copy(pulseStateLoading = true) }
            when (val r = p.state()) {
                is PulseResult.Ok -> _state.update { it.copy(pulseState = r.value, pulseStateLoading = false) }
                else -> _state.update { it.copy(pulseStateLoading = false, pulseError = r.errorText) }
            }
        }
    }

    fun loadPulseFeed(showLoading: Boolean = false) {
        val p = pulse ?: return
        if (!p.has("pulse_feed")) return
        val proposals = p.has("pulse_proposals")
        val looks = p.has("pulse_looks")
        viewModelScope.launch {
            if (showLoading) _state.update { it.copy(pulseFeedLoading = true) }
            when (val r = p.feed(proposals, looks)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseFeed = r.value, pulseFeedLoading = false) }
                    WidgetCache.savePulse(
                        getApplication(),
                        WidgetCache.pulseDataFromFeed(r.value, _state.value.capabilities),
                    )
                    PulseWidgetProvider.refresh(getApplication())
                    val cur = _state.value
                    // Mark every shown card seen once per visit when there are unseen cards.
                    if (r.value.unseen > 0 && !pulseSeenMarked && cur.showPulse) {
                        pulseSeenMarked = true
                        viewModelScope.launch {
                            p.markSeen(null, proposals)
                            loadPulseFeed()
                        }
                    }
                }
                else -> _state.update { it.copy(pulseFeedLoading = false, pulseError = r.errorText) }
            }
        }
    }

    fun pulseRate(card: PulseCard, up: Boolean, reason: String? = null) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.rate(card.id, up, reason)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseError = null, pulseUndo = null) }
                    loadPulseFeed()
                    loadPulseLearned()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseDone(card: PulseCard, done: Boolean = true) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.done(card.id, done)) {
                is PulseResult.Ok -> {
                    _state.update {
                        it.copy(
                            pulseError = null,
                            pulseUndo = if (done) PulseUndo("Done", "done", card.id) else null,
                        )
                    }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseDismiss(card: PulseCard, until: String? = null, dismissed: Boolean = true) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.dismiss(card.id, dismissed, until)) {
                is PulseResult.Ok -> {
                    val msg = when {
                        !dismissed -> "Put back"
                        until == "half_hour" -> "Put off for 30 minutes. It comes back as new then."
                        until == "later_today" -> "Put off until later today. It comes back as new then."
                        until == "tomorrow" -> "Put off until tomorrow. It comes back as new then."
                        until == "next_week" -> "Put off until next week. It comes back as new then."
                        else -> "Put away for good"
                    }
                    _state.update {
                        it.copy(
                            pulseError = null,
                            pulseUndo = if (dismissed) PulseUndo(msg, "dismiss", card.id) else null,
                        )
                    }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseBriefLine(card: PulseCard, item: Int, mark: String?) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.briefLine(card.id, item, mark)) {
                is PulseResult.Ok -> {
                    val msg = if (mark == "done") "Done" else "Kept out of the brief for a week"
                    _state.update {
                        it.copy(
                            pulseError = null,
                            pulseUndo = if (mark != null)
                                PulseUndo(msg, "brief", card.id, itemId = item, mark = mark)
                            else null,
                        )
                    }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseProposal(proposalId: Int, action: String) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.proposalAction(proposalId, action)) {
                is PulseResult.Ok -> {
                    val msg = when (action) {
                        "add" -> "Added — Undo to take it back"
                        "dismiss" -> "Set aside"
                        else -> "Removed"
                    }
                    _state.update {
                        it.copy(
                            pulseError = null,
                            pulseUndo = if (action == "add")
                                PulseUndo(msg, "proposal", 0, proposalId = proposalId)
                            else null,
                        )
                    }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    /** Reverses the last Pulse action shown in the undo bar (~6 s window, UI clears it). */
    fun undoPulseAction() {
        val u = _state.value.pulseUndo ?: return
        val p = pulse ?: return
        _state.update { it.copy(pulseUndo = null) }
        viewModelScope.launch {
            val r: PulseResult<*>? = when (u.kind) {
                "done" -> p.done(u.cardId, false)
                "dismiss" -> p.dismiss(u.cardId, false)
                "brief" -> u.itemId?.let { p.briefLine(u.cardId, it, null) }
                "proposal" -> u.proposalId?.let { p.proposalAction(it, "undo") }
                else -> null
            }
            if (r == null) return@launch
            if (r is PulseResult.Ok) {
                _state.update { it.copy(pulseError = null) }
                loadPulseFeed()
            } else {
                _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    /** Open a card's chat from the Pulse screen (the "Open chat" link; no /pulse/acted call). */
    fun pulseChatLink(card: PulseCard) {
        if (card.chatId.isEmpty()) return
        val row = _state.value.sessions.firstOrNull { it.id == card.chatId }
            ?: SessionRow(id = card.chatId, title = card.chatTitle.ifBlank { "Chat" })
        stopPulsePolling()
        _state.update { it.copy(showPulse = false, pulseUndo = null) }
        openSession(row)
    }

    /**
     * Do it / Ask: open the card's chat (or a new one) with the reminder text left in the composer,
     * then tell the host via POST /pulse/acted. [words] overrides the default actionMessage (Ask).
     */
    fun pulseDoIt(card: PulseCard, words: String? = null) {
        val p = pulse ?: return
        val caps = _state.value.capabilities
        val text = words ?: card.actionMessage
        val hasOwn = card.chatId.isNotEmpty() && card.kanbanTask == null
        val elsewhere = card.doItElsewhere != null && "pulse_do_it_elsewhere" in caps
        val like = card.doItLike?.takeIf { "pulse_do_it_like" in caps }
        val openOwn = hasOwn && (!elsewhere || like?.route == "own")
        if (openOwn) {
            val row = _state.value.sessions.firstOrNull { it.id == card.chatId }
                ?: SessionRow(id = card.chatId, title = card.chatTitle.ifBlank { "Chat" })
            stopPulsePolling()
            _state.update { it.copy(showPulse = false, pulseUndo = null, pendingDraft = text) }
            openSession(row)
            viewModelScope.launch {
                val r = p.acted(card.id)
                if (r !is PulseResult.Ok) _state.update { it.copy(pulseError = r.errorText) }
            }
            return
        }
        // Another chat: a new chat with the reminder and where it came from. A Bot Chat in
        // another profile can't be resolved from the feed on this build, so it falls back to a
        // new chat and reports `new_chat` when the card's own chat was passed over.
        val newText = if (hasOwn) text + "\n\n" + card.cameFromLine else text
        stopPulsePolling()
        _state.update { it.copy(showPulse = false, pulseUndo = null, pendingDraft = newText) }
        newSession()
        viewModelScope.launch {
            val r = p.acted(card.id, newChat = hasOwn && "pulse_do_it_elsewhere" in caps)
            if (r !is PulseResult.Ok) _state.update { it.copy(pulseError = r.errorText) }
        }
    }

    /** PUT /pulse with a settings subset; replaces state from the PUT response (single source of truth). */
    fun pulseUpdate(body: kotlinx.serialization.json.JsonObject) {
        val p = pulse ?: return
        viewModelScope.launch {
            _state.update { it.copy(pulseBusy = true, pulseError = null) }
            when (val r = p.updateState(body)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseState = r.value, pulseBusy = false) }
                    loadPulseFeed()
                    loadPulseLearned()
                }
                else -> _state.update { it.copy(pulseBusy = false, pulseError = r.errorText) }
            }
        }
    }

    fun pulseSetEnabled(on: Boolean) {
        pulseUpdate(buildJsonObject { put("enabled", on) })
    }

    fun pulseSendReport() {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.report()) {
                is PulseResult.Ok -> _state.update { it.copy(pulseError = null, pulseUndo = PulseUndo("Report asked for", "none", 0)) }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    /**
     * GET /pulse/followups → callback (the list is held by the Compose screen so no ConduitUiState
     * constructor slot is added).
     */
    fun pulseFollowups(onResult: (PulseResult<List<PulseFollowup>>) -> Unit) {
        val p = pulse
        if (p == null || !p.has("pulse")) {
            onResult(PulseResult.Failed("Pulse isn't available on this host (pulse missing)."))
            return
        }
        viewModelScope.launch { onResult(p.followups()) }
    }

    /** POST /pulse/backfill estimate → callback (estimate is local screen state). */
    fun pulseBackfillEstimate(days: Int, onResult: (PulseResult<PulseBackfillEstimate>) -> Unit) {
        val p = pulse
        if (p == null || !p.has("pulse")) {
            onResult(PulseResult.Failed("Pulse isn't available on this host (pulse missing)."))
            return
        }
        viewModelScope.launch { onResult(p.backfillEstimate(days)) }
    }

    /** POST /pulse/backfill start|stop|cancel; replaces pulseState from the returned full state. */
    fun pulseBackfill(action: String, days: Int? = null) {
        val p = pulse ?: return
        viewModelScope.launch {
            _state.update { it.copy(pulseBusy = true, pulseError = null) }
            when (val r = p.backfill(action, days)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseState = r.value, pulseBusy = false) }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseBusy = false, pulseError = r.errorText) }
            }
        }
    }

    /** `model.options` RPC for the Pulse model picker; callback keeps ConduitUiState unchanged. */
    fun pulseModelOptions(onResult: (List<ModelChoice>) -> Unit) {
        val client = rpc
        if (client == null) {
            onResult(emptyList())
            return
        }
        val sid = _state.value.current?.id
        viewModelScope.launch {
            try {
                val params = buildJsonObject {
                    put("explicit_only", true)
                    if (!sid.isNullOrBlank()) put("session_id", sid)
                }
                val r = client.call("model.options", params, timeoutMs = 30_000).jsonObject
                val choices = (r["providers"] as? JsonArray)?.flatMap { el ->
                    val prow = el as? JsonObject ?: return@flatMap emptyList()
                    val slug = prow.str("slug") ?: return@flatMap emptyList()
                    val name = prow.str("name") ?: slug
                    (prow["models"] as? JsonArray)?.mapNotNull { mEl ->
                        val m = (mEl as? JsonPrimitive)?.content ?: return@mapNotNull null
                        ModelChoice(slug, name, m)
                    } ?: emptyList()
                } ?: emptyList()
                onResult(choices)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult(emptyList())
            }
        }
    }

    fun loadPulseLearned() {
        val p = pulse ?: return
        if (!p.has("pulse_feed")) return
        viewModelScope.launch {
            val r = p.learned()
            if (r is PulseResult.Ok) _state.update { it.copy(pulseLearned = r.value) }
        }
    }

    fun pulseUndoLesson(id: Int) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.undoLesson(id)) {
                is PulseResult.Ok -> _state.update { it.copy(pulseLearned = r.value, pulseError = null) }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseResetLearned(scope: String, value: String) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.resetLearned(scope, value)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseLearned = r.value, pulseError = null) }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseSetLevel(kind: String, level: String) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.setLevel(kind, level)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseLearned = r.value, pulseError = null) }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun loadPulseLeftOut() {
        val p = pulse ?: return
        if (!p.has("pulse_explains")) return
        viewModelScope.launch {
            val r = p.leftOut()
            if (r is PulseResult.Ok) _state.update { it.copy(pulseLeftOut = r.value) }
        }
    }

    fun pulseBringUp(id: Int) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.bringUp(id)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseError = null) }
                    loadPulseFeed()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun loadPulseMemory() {
        val p = pulse ?: return
        if (!p.has("pulse")) return
        viewModelScope.launch {
            _state.update { it.copy(pulseMemoryLoading = true) }
            when (val r = p.memory()) {
                is PulseResult.Ok -> _state.update { it.copy(pulseMemory = r.value, pulseMemoryLoading = false) }
                else -> _state.update { it.copy(pulseMemoryLoading = false, pulseError = r.errorText) }
            }
        }
    }

    fun pulseForget(id: Int) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.forget(id)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseError = null) }
                    loadPulseMemory()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    fun pulseAsk(what: String, at: Double? = null) {
        val p = pulse ?: return
        viewModelScope.launch {
            when (val r = p.ask(what, at)) {
                is PulseResult.Ok -> {
                    _state.update { it.copy(pulseError = null, pulseUndo = null) }
                    loadPulseMemory()
                }
                else -> _state.update { it.copy(pulseError = r.errorText) }
            }
        }
    }

    private fun appendText(text: String) {
        if (text.isEmpty()) return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            if (idx < 0) {
                msgs.add(ChatMessage("s-" + UUID.randomUUID(), "assistant", text, streaming = true))
            } else {
                msgs[idx] = msgs[idx].copy(text = msgs[idx].text + text)
            }
            st.copy(messages = msgs)
        }
    }

    // ======================================================================
    // Rich surfaces: artifacts / Live Pages / workspace / host terminals
    // (docs/CONTRACT_CARDS.md §3-§5). Every call is capability-gated in
    // ConduitSurfaces; absent caps leave the screens empty / hidden.
    // ======================================================================

    // -------------------------------------------------- artifacts (§3)

    fun openArtifacts() {
        _state.update { it.copy(showArtifacts = true) }
        loadArtifacts(reset = true)
        loadArtifactPins()
    }

    fun closeArtifacts() {
        artifactMediaJob?.cancel()
        artifactMediaJob = null
        _state.update {
            it.copy(
                showArtifacts = false,
                mediaDataUrl = null,
                surfacesExtras = it.surfacesExtras.copy(artifactMedia = null),
            )
        }
    }

    fun setArtifactQuery(q: String) = _state.update { it.copy(artifactsQuery = q) }

    fun setArtifactKind(kind: String) {
        _state.update { it.copy(artifactsKind = kind) }
        loadArtifacts(reset = true, kind = kind)
    }

    fun searchArtifacts() = loadArtifacts(reset = true, query = _state.value.artifactsQuery)

    fun loadArtifacts(reset: Boolean = true, kind: String? = null, query: String? = null) {
        val s = surfaces ?: return
        val st = _state.value
        val k = kind ?: st.artifactsKind
        val q = query ?: st.artifactsQuery
        viewModelScope.launch {
            _state.update {
                it.copy(
                    artifactsLoading = reset && it.artifacts.isEmpty(),
                    artifactsLoadingMore = !reset,
                    artifactsKind = k,
                    artifactsQuery = q,
                )
            }
            val before = if (reset) null else _state.value.artifactsNextBefore
            val page = s.artifacts(
                before = before,
                kind = k.takeIf { it != "all" },
                query = q.takeIf { it.isNotBlank() },
            )
            if (page == null) {
                _state.update { it.copy(artifactsLoading = false, artifactsLoadingMore = false) }
                return@launch
            }
            _state.update { state ->
                val base = if (reset) emptyList() else state.artifacts
                state.copy(
                    artifacts = (base + page.items).distinctBy { it.idKey },
                    artifactsNextBefore = page.nextBefore,
                    artifactsLoading = false,
                    artifactsLoadingMore = false,
                )
            }
        }
    }

    fun loadMoreArtifacts() = loadArtifacts(reset = false)

    fun loadArtifactPins() {
        val s = surfaces ?: return
        viewModelScope.launch {
            val pins = s.pins() ?: return@launch
            _state.update { it.copy(artifactPins = pins) }
        }
    }

    fun isArtifactPinned(key: String): Boolean = _state.value.artifactPins.any { it.idKey == key }

    fun togglePinArtifact(item: ArtifactItem) {
        val s = surfaces ?: return
        val key = item.idKey
        val existing = _state.value.artifactPins.any { it.idKey == key }
        viewModelScope.launch {
            if (existing) {
                if (s.unpinArtifact(key)) {
                    _state.update { st -> st.copy(artifactPins = st.artifactPins.filterNot { it.idKey == key }) }
                }
            } else {
                val pin = s.pinArtifact(item.raw) ?: return@launch
                _state.update { st ->
                    st.copy(artifactPins = listOf(pin) + st.artifactPins.filterNot { it.idKey == key })
                }
            }
        }
    }

    fun unpinArtifactByKey(key: String) {
        val s = surfaces ?: return
        viewModelScope.launch {
            if (s.unpinArtifact(key)) {
                _state.update { st -> st.copy(artifactPins = st.artifactPins.filterNot { it.idKey == key }) }
            }
        }
    }

    fun openArtifact(item: ArtifactItem) = openArtifactPath(item.path, item.kind, item.name, item.size)

    private fun mediaKindFor(kind: String, name: String): String? {
        if (kind == "audio") return "audio"
        if (kind == "video") return "video"
        val ext = name.lowercase().substringAfterLast('.', "")
        return when (ext) {
            "mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac", "amr" -> "audio"
            "mp4", "m4v", "webm", "mkv", "mov", "avi", "ts", "m3u8" -> "video"
            else -> null
        }
    }

    private fun mimeForMedia(name: String, kind: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "amr" -> "audio/amr"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"
        "m3u8" -> "application/vnd.apple.mpegurl"
        else -> if (kind == "audio") "audio/*" else "video/*"
    }

    fun openArtifactPath(path: String?, kind: String, name: String, size: Long? = null) {
        val api = api ?: return
        if (path.isNullOrBlank()) return
        val mediaKind = mediaKindFor(kind, name)
        if (mediaKind != null) {
            openArtifactMedia(path, kind, name, size)
            return
        }
        val lower = name.lowercase()
        val imageLike = kind == "image" || lower.endsWith(".png") || lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") || lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".bmp")
        val htmlLike = kind == "page" || lower.endsWith(".html") || lower.endsWith(".htm")
        viewModelScope.launch {
            try {
                when {
                    imageLike -> {
                        val res = api.get("/api/fs/read-data-url?path=" + Uri.encode(path), timeoutMs = 30_000)
                        val dataUrl = res?.str("dataUrl") ?: res?.str("data_url")
                        if (dataUrl != null) _state.update { it.copy(mediaDataUrl = dataUrl, error = null) }
                        else _state.update { it.copy(error = "Couldn't load image") }
                    }
                    htmlLike -> {
                        val res = api.get("/api/fs/read-data-url?path=" + Uri.encode(path), timeoutMs = 30_000)
                        val dataUrl = res?.str("dataUrl") ?: res?.str("data_url")
                            ?: throw IllegalStateException("no dataUrl in response")
                        _state.update { it.copy(preview = PreviewPayload(name, decodeDataUrl(dataUrl))) }
                    }
                    else -> {
                        val res = api.get("/api/fs/read-text?path=" + Uri.encode(path), timeoutMs = 30_000)
                        val bin = res?.bool("binary") ?: false
                        val text = if (bin) "[binary file]" else res?.str("text") ?: ""
                        val html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head>" +
                            "<body><pre style='white-space:pre-wrap;word-break:break-word;font-family:monospace;font-size:13px;padding:8px'>" +
                            escapeHtml(text) + "</pre></body></html>"
                        _state.update { it.copy(preview = PreviewPayload(name, html)) }
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Couldn't open artifact") }
            }
        }
    }

    /**
     * Artifact audio/video playback: stream the authenticated file into the app cache via
     * `/api/fs/download` (no 16 MB read-data-url cap, never held in memory), falling back to
     * `/api/media?path=` (gateway-local media) and then `/api/fs/read-data-url?path=` for older
     * hosts. The UI plays the cached local file with VideoView/MediaPlayer.
     */
    private fun openArtifactMedia(path: String, kind: String, name: String, expectedSize: Long?) {
        val api = api ?: return
        val mediaKind = mediaKindFor(kind, name) ?: kind
        val mime = mimeForMedia(name, mediaKind)
        val app = getApplication<Application>()
        val dir = java.io.File(app.cacheDir, "artifact-media").apply { mkdirs() }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "media" }
        val target = java.io.File(dir, Integer.toHexString(path.hashCode()) + "_" + safeName)
        artifactMediaJob?.cancel()
        val cached = target.isFile && target.length() > 0 &&
            (expectedSize == null || expectedSize <= 0 || target.length() == expectedSize)
        if (cached) {
            _state.update { st ->
                st.copy(
                    surfacesExtras = st.surfacesExtras.copy(
                        artifactMedia = ArtifactMediaUi(
                            path = path,
                            name = name,
                            kind = mediaKind,
                            mime = mime,
                            file = target.absolutePath,
                            loading = false,
                            progressBytes = target.length(),
                            totalBytes = target.length(),
                            source = "cache",
                        ),
                    ),
                )
            }
            return
        }
        _state.update { st ->
            st.copy(
                surfacesExtras = st.surfacesExtras.copy(
                    artifactMedia = ArtifactMediaUi(
                        path = path,
                        name = name,
                        kind = mediaKind,
                        mime = mime,
                        loading = true,
                        totalBytes = expectedSize,
                    ),
                ),
            )
        }
        val token = path
        fun update(fn: (ArtifactMediaUi) -> ArtifactMediaUi) {
            _state.update { st ->
                val cur = st.surfacesExtras.artifactMedia
                if (cur == null || cur.path != token) {
                    st
                } else {
                    st.copy(surfacesExtras = st.surfacesExtras.copy(artifactMedia = fn(cur)))
                }
            }
        }
        artifactMediaJob = viewModelScope.launch {
            var lastErr: String? = null
            var lastProgressAt = 0L
            val streamErr = api.downloadToFile(
                "/api/fs/download?path=" + Uri.encode(path),
                target,
                timeoutMs = 10 * 60_000,
            ) { done, total ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastProgressAt >= 150 || (total != null && total > 0 && done >= total)) {
                    lastProgressAt = now
                    update { it.copy(progressBytes = done, totalBytes = total ?: it.totalBytes) }
                }
            }
            if (streamErr == null && target.isFile && target.length() > 0) {
                update {
                    it.copy(
                        file = target.absolutePath,
                        loading = false,
                        error = null,
                        source = "download",
                        totalBytes = target.length(),
                        progressBytes = target.length(),
                    )
                }
                return@launch
            }
            lastErr = streamErr

            // Gateway-local media fallback: GET /api/media?path= -> {"data_url": "data:…;base64,…"}.
            val mediaRes = try {
                api.get("/api/media?path=" + Uri.encode(path), timeoutMs = 60_000)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val mediaUrl = mediaRes?.str("data_url") ?: mediaRes?.str("dataUrl")
            if (mediaUrl != null) {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    decodeDataUrlToFile(mediaUrl, target)
                }
                if (ok) {
                    update {
                        it.copy(
                            file = target.absolutePath,
                            loading = false,
                            error = null,
                            source = "media",
                            totalBytes = target.length(),
                            progressBytes = target.length(),
                        )
                    }
                    return@launch
                }
            }

            // Older-host fallback: /api/fs/read-data-url (16 MB cap).
            val readRes = try {
                api.get("/api/fs/read-data-url?path=" + Uri.encode(path), timeoutMs = 60_000)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val dataUrl = readRes?.str("dataUrl") ?: readRes?.str("data_url")
            if (dataUrl != null) {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    decodeDataUrlToFile(dataUrl, target)
                }
                if (ok) {
                    update {
                        it.copy(
                            file = target.absolutePath,
                            loading = false,
                            error = null,
                            source = "data-url",
                            totalBytes = target.length(),
                            progressBytes = target.length(),
                        )
                    }
                    return@launch
                }
            }
            update { it.copy(loading = false, error = lastErr ?: "Couldn't load " + name) }
        }
    }

    private fun decodeDataUrlToFile(dataUrl: String, dest: java.io.File): Boolean {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) return false
        val meta = dataUrl.substring(5, comma)
        val payload = dataUrl.substring(comma + 1)
        return try {
            val bytes = if (meta.contains("base64")) {
                android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
            } else {
                java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            dest.parentFile?.mkdirs()
            val part = java.io.File(dest.parentFile, dest.name + ".part")
            part.writeBytes(bytes)
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            dest.isFile && dest.length() > 0
        } catch (_: Exception) {
            false
        }
    }

    fun closeArtifactMedia() {
        artifactMediaJob?.cancel()
        artifactMediaJob = null
        _state.update { st ->
            st.copy(surfacesExtras = st.surfacesExtras.copy(artifactMedia = null))
        }
    }

    fun closeMedia() = _state.update { it.copy(mediaDataUrl = null) }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    // -------------------------------------------------- Live Pages (§4)

    fun openPages() {
        _state.update { it.copy(showPages = true) }
        loadPages()
    }

    fun closePages() = _state.update { it.copy(showPages = false, pagePreview = null, pagesMeta = null) }

    fun loadPages() {
        val s = surfaces ?: return
        viewModelScope.launch {
            _state.update { it.copy(pagesLoading = true) }
            val list = s.pages()
            _state.update { it.copy(pagesLoading = false, pages = list ?: it.pages) }
        }
    }

    fun togglePageMeta(id: String) {
        val s = surfaces ?: return
        if (_state.value.pagesMeta?.id == id) {
            _state.update { it.copy(pagesMeta = null) }
            return
        }
        viewModelScope.launch {
            val meta = s.pageMeta(id)
            if (meta != null) _state.update { it.copy(pagesMeta = meta) }
        }
    }

    fun openLivePage(id: String, version: Int? = null) {
        val s = surfaces ?: return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    pagePreviewLoading = true,
                    pagePreview = PreviewPayload("Page $id", ""),
                    pageVersion = version,
                )
            }
            val meta = _state.value.pagesMeta?.takeIf { it.id == id } ?: s.pageMeta(id)
            val html = s.pageHtml(id, version)
            if (html == null) {
                _state.update { it.copy(pagePreviewLoading = false, pagePreview = null, error = "Couldn't load page $id") }
                return@launch
            }
            val title = meta?.title?.ifBlank { id } ?: id
            val current = meta?.current
            val readOnly = version != null && (current == null || version < current)
            _state.update { st ->
                st.copy(
                    pagePreviewLoading = false,
                    pagePreview = PreviewPayload(title, html.body, pageId = id, readOnly = readOnly),
                    pagesMeta = meta ?: st.pagesMeta,
                )
            }
        }
    }

    fun closePagePreview() = _state.update { it.copy(pagePreview = null) }

    /** Open a new chat with the presentation prompt in the composer; nothing is sent until Send. */
    fun createPresentationDraft() {
        _state.update {
            it.copy(
                showPages = false,
                pagePreview = null,
                pagesMeta = null,
                pendingDraft = LivePresentation.PROMPT,
            )
        }
        newSession()
    }

    /** Page data for the JS storage bridge and the Data dialog (null on failure/unavailable). */
    suspend fun loadPageDataForBridge(id: String): JsonObject? = surfaces?.pageData(id)

    suspend fun savePageDataForBridge(id: String, key: String, value: JsonElement): Boolean {
        val s = surfaces ?: return false
        if (!s.has("pages")) return false
        return s.setPageData(id, key, value) != null
    }

    suspend fun removePageDataForBridge(id: String, key: String): Boolean {
        val s = surfaces ?: return false
        if (!s.has("pages")) return false
        return s.removePageData(id, key)
    }

    fun deletePage(id: String) {
        val s = surfaces ?: return
        viewModelScope.launch {
            if (s.deletePage(id)) {
                _state.update { st ->
                    val wasMeta = st.pagesMeta?.id == id
                    st.copy(
                        pages = st.pages.filterNot { it.id == id },
                        pagesMeta = if (wasMeta) null else st.pagesMeta,
                        pagePreview = if (wasMeta) null else st.pagePreview,
                    )
                }
            } else {
                _state.update { it.copy(error = "Couldn't delete page $id") }
            }
        }
    }

    // -------------------------------------------------- workspace (§5.1-5.5)

    fun openWorkspace() {
        _state.update { it.copy(showWorkspace = true) }
        val st = _state.value
        if (st.wsRoot.isNotBlank()) {
            refreshWorkspace()
            return
        }
        val api = api ?: return
        viewModelScope.launch {
            val cwd = try {
                api.get("/api/fs/default-cwd", timeoutMs = 15_000)?.str("cwd")
            } catch (_: Exception) {
                null
            } ?: "/"
            _state.update { it.copy(wsRoot = cwd, wsPath = cwd) }
            loadWorkspaceDir(cwd)
        }
    }

    fun closeWorkspace() = _state.update {
        it.copy(showWorkspace = false, wsFile = null, wsGitDiff = null, wsResolveResult = null)
    }

    fun setWorkspaceRoot(root: String) {
        val r = root.trim()
        if (r.isBlank()) return
        _state.update { it.copy(wsRoot = r, wsPath = r, wsResolveResult = null) }
        refreshWorkspace()
    }

    fun setWorkspaceMode(mode: String) {
        _state.update { it.copy(wsMode = mode) }
        refreshWorkspace()
    }

    fun refreshWorkspace() {
        val st = _state.value
        if (st.wsRoot.isBlank()) return
        when (st.wsMode) {
            "search" -> if (st.wsQuery.isNotBlank()) searchWorkspace() else _state.update { it.copy(wsSearch = null) }
            "recent" -> loadWorkspaceRecent()
            "git" -> loadWorkspaceGit()
            "reviews" -> loadWorkspaceReviews()
            else -> loadWorkspaceDir(st.wsPath.ifBlank { st.wsRoot })
        }
    }

    fun loadWorkspaceDir(path: String) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        val target = path.ifBlank { root }
        viewModelScope.launch {
            _state.update { it.copy(wsLoading = true, wsPath = target, wsError = null) }
            val listing = s.wsList(root, target)
            if (listing == null) {
                _state.update { it.copy(wsLoading = false, wsEntries = emptyList(), wsError = "Can't list $target") }
                return@launch
            }
            _state.update {
                it.copy(
                    wsLoading = false,
                    wsEntries = listing.entries,
                    wsTruncated = listing.truncated,
                    wsPath = listing.path.ifBlank { target },
                )
            }
        }
    }

    fun workspaceOpen(entry: WorkspaceEntry) {
        if (entry.isDirectory) loadWorkspaceDir(entry.path) else openWorkspaceFile(entry.path, entry.mtime)
    }

    fun openWorkspaceFile(path: String, mtime: Double? = null) {
        val api = api ?: return
        viewModelScope.launch {
            _state.update {
                it.copy(wsFileLoading = true, wsFile = WorkspaceFile(path, "", false, mtime), wsError = null)
            }
            try {
                val res = api.get("/api/fs/read-text?path=" + Uri.encode(path), timeoutMs = 25_000)
                val bin = res?.bool("binary") ?: false
                val text = res?.str("text") ?: ""
                _state.update {
                    it.copy(
                        wsFileLoading = false,
                        wsFile = WorkspaceFile(path, if (bin) "" else text, res?.bool("truncated") ?: false, mtime, bin),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(wsFileLoading = false, wsFile = null, wsError = e.message ?: "Couldn't open $path") }
            }
        }
    }

    fun closeWorkspaceFile() = _state.update { it.copy(wsFile = null) }

    fun saveWorkspaceFile(path: String, content: String) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        val mtime = _state.value.wsFile?.mtime
        viewModelScope.launch {
            _state.update { it.copy(wsSaving = true) }
            val body = buildJsonObject {
                put("root", root)
                put("path", path)
                put("content", content)
                if (mtime != null) put("expected_mtime", mtime)
            }
            val res = s.wsAction("save", body)
            if (res == null || res.bool("ok") == false) {
                _state.update {
                    it.copy(wsSaving = false, wsError = "Save failed (the file may have changed on the host; reopen it)")
                }
                return@launch
            }
            val entry = res.obj("entry")?.let(::parseWorkspaceEntry)
            _state.update { st ->
                st.copy(
                    wsSaving = false,
                    wsError = null,
                    wsFile = st.wsFile?.copy(text = content, mtime = entry?.mtime ?: mtime, truncated = false),
                )
            }
            loadWorkspaceDir(_state.value.wsPath.ifBlank { root })
        }
    }

    private fun wsCreate(action: String, name: String) {
        val s = surfaces ?: return
        val st = _state.value
        val root = st.wsRoot
        if (root.isBlank() || name.isBlank()) return
        val dir = st.wsPath.ifBlank { root }
        viewModelScope.launch {
            val body = buildJsonObject {
                put("root", root)
                put("path", dir)
                put("name", name.trim())
            }
            val res = s.wsAction(action, body)
            if (res == null || res.bool("ok") == false) {
                _state.update { it.copy(wsError = "Couldn't create ${name.trim()}") }
                return@launch
            }
            _state.update { it.copy(wsError = null) }
            loadWorkspaceDir(dir)
        }
    }

    fun workspaceNewFile(name: String) = wsCreate("new-file", name)
    fun workspaceMkdir(name: String) = wsCreate("mkdir", name)

    fun workspaceMove(entry: WorkspaceEntry, name: String, toFolder: String) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank() || name.isBlank() || toFolder.isBlank()) return
        viewModelScope.launch {
            val body = buildJsonObject {
                put("root", root)
                put("path", entry.path)
                put("to", toFolder.trim())
                put("name", name.trim())
            }
            val res = s.wsAction("move", body)
            if (res == null || res.bool("ok") == false) {
                _state.update { it.copy(wsError = "Couldn't move ${entry.name}") }
                return@launch
            }
            _state.update { it.copy(wsError = null) }
            loadWorkspaceDir(_state.value.wsPath.ifBlank { root })
        }
    }

    fun workspaceDuplicate(entry: WorkspaceEntry) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        viewModelScope.launch {
            val body = buildJsonObject {
                put("root", root)
                put("path", entry.path)
            }
            val res = s.wsAction("duplicate", body)
            if (res == null || res.bool("ok") == false) {
                _state.update { it.copy(wsError = "Couldn't duplicate ${entry.name}") }
                return@launch
            }
            _state.update { it.copy(wsError = null) }
            loadWorkspaceDir(_state.value.wsPath.ifBlank { root })
        }
    }

    fun workspaceDelete(entry: WorkspaceEntry) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        viewModelScope.launch {
            val body = buildJsonObject {
                put("root", root)
                put("path", entry.path)
            }
            val res = s.wsAction("delete", body)
            if (res == null || res.bool("ok") == false) {
                _state.update { it.copy(wsError = "Couldn't delete ${entry.name}") }
                return@launch
            }
            _state.update { st ->
                st.copy(wsError = null, wsFile = if (st.wsFile?.path == entry.path) null else st.wsFile)
            }
            loadWorkspaceDir(_state.value.wsPath.ifBlank { root })
        }
    }

    fun setWorkspaceQuery(q: String) = _state.update { it.copy(wsQuery = q) }

    fun searchWorkspace(contents: Boolean = true) {
        val s = surfaces ?: return
        val st = _state.value
        if (st.wsRoot.isBlank() || st.wsQuery.isBlank()) {
            _state.update { it.copy(wsSearch = null) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(wsSearching = true, wsError = null) }
            val res = s.wsSearch(st.wsRoot, st.wsQuery.trim(), contents)
            _state.update {
                it.copy(
                    wsSearching = false,
                    wsSearch = res,
                    wsError = if (res == null) "Search failed" else null,
                )
            }
        }
    }

    fun loadWorkspaceRecent() {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(wsLoading = true, wsError = null) }
            val recent = s.wsRecent(root)
            _state.update {
                it.copy(
                    wsLoading = false,
                    wsRecent = recent?.entries ?: emptyList(),
                    wsError = if (recent == null) "Couldn't list recent files" else null,
                )
            }
        }
    }

    fun resolveWorkspace(query: String) {
        val s = surfaces ?: return
        val q = query.trim()
        if (q.isBlank()) return
        val sid = _state.value.current?.id
        viewModelScope.launch {
            val res = s.wsResolve(q, listOfNotNull(sid))
            _state.update { it.copy(wsResolveResult = res, wsError = if (res == null) "Couldn't resolve $q" else null) }
            val p = res?.path ?: return@launch
            if (res.isDirectory) {
                val curRoot = _state.value.wsRoot
                val inside = curRoot.isNotBlank() && (p == curRoot || p.startsWith(curRoot.trimEnd('/') + "/"))
                if (inside) {
                    loadWorkspaceDir(p)
                } else {
                    _state.update { it.copy(wsRoot = p, wsPath = p, wsMode = "files") }
                    loadWorkspaceDir(p)
                }
            } else {
                openWorkspaceFile(p)
            }
        }
    }

    fun clearWorkspaceResolve() = _state.update { it.copy(wsResolveResult = null) }

    fun clearWorkspaceError() = _state.update { it.copy(wsError = null) }

    // -------------------------------------------------- workspace git (§5.6, read views)

    fun loadWorkspaceGit() {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(wsGitLoading = true, wsError = null) }
            val status = s.gitStatus(root)
            val log = if (status?.repo == true) s.gitLog(root, limit = 50) else null
            val branches = if (status?.repo == true) s.gitBranches(root) else null
            _state.update {
                it.copy(
                    wsGitLoading = false,
                    wsGitStatus = status,
                    wsGitLog = log,
                    wsGitBranches = branches,
                    wsError = if (status == null) "Couldn't read git status" else null,
                )
            }
        }
    }

    fun loadGitDiff(path: String, staged: Boolean = false) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        viewModelScope.launch {
            _state.update { it.copy(wsGitDiffPath = path) }
            val diff = s.gitDiff(root, path, staged)
            _state.update { it.copy(wsGitDiff = diff, wsError = if (diff == null) "Couldn't load diff for $path" else null) }
        }
    }

    fun closeGitDiff() = _state.update { it.copy(wsGitDiff = null, wsGitDiffPath = null) }

    // ---- workspace git write actions (POST /workspace/git/{action}) ----

    fun clearWorkspaceGitOps() = _state.update {
        it.copy(wsGitOps = it.wsGitOps.copy(notice = null, error = null))
    }

    /**
     * POST one git write action (init/stage/unstage/discard/commit/switch/pull/push/fetch) with
     * `root` plus [build]'s fields. Disabled while another action runs. On success the returned
     * status replaces the view's, then log/branches are re-read and — for actions that touch the
     * working tree — the workspace file listing too. On failure the server's `detail` lands in
     * [WorkspaceGitOps.error] verbatim.
     */
    private fun gitMutate(
        action: String,
        notice: String,
        refreshFiles: Boolean = false,
        build: () -> JsonObject = { buildJsonObject { } },
    ) {
        val s = surfaces ?: return
        val root = _state.value.wsRoot
        if (root.isBlank()) return
        if (_state.value.wsGitOps.busy) return
        val extra = try {
            build()
        } catch (_: Exception) {
            return
        }
        _state.update {
            it.copy(wsGitOps = it.wsGitOps.copy(busy = true, action = action, notice = null, error = null))
        }
        viewModelScope.launch {
            val body = buildJsonObject {
                put("root", root)
                for ((k, v) in extra) put(k, v)
            }
            val res = s.gitAction(action, body)
            if (res.error != null) {
                _state.update {
                    it.copy(wsGitOps = it.wsGitOps.copy(busy = false, action = null, error = res.error))
                }
                return@launch
            }
            var msg = notice
            if (action == "commit") {
                res.body?.str("commit")?.takeIf { it.isNotBlank() }?.let { msg = "Committed $it" }
            }
            _state.update {
                it.copy(wsGitOps = it.wsGitOps.copy(busy = false, action = null, notice = msg, error = null))
            }
            val status = res.status
            if (status != null) _state.update { it.copy(wsGitStatus = status) }
            val repo = status?.repo ?: (_state.value.wsGitStatus?.repo == true)
            val log = if (repo) s.gitLog(root, limit = 50) else null
            val branches = if (repo) s.gitBranches(root) else null
            _state.update { it.copy(wsGitLog = log, wsGitBranches = branches) }
            if (refreshFiles) loadWorkspaceDir(_state.value.wsPath.ifBlank { root })
        }
    }

    fun gitInit() = gitMutate("init", "Repository initialized")

    fun gitStage(path: String) {
        if (path.isBlank()) return
        gitMutate("stage", "Staged $path") {
            buildJsonObject { put("paths", buildJsonArray { add(JsonPrimitive(path)) }) }
        }
    }

    fun gitStageAll() = gitMutate("stage", "Staged all changes") {
        buildJsonObject { put("all", true) }
    }

    fun gitUnstage(path: String) {
        if (path.isBlank()) return
        gitMutate("unstage", "Unstaged $path") {
            buildJsonObject { put("paths", buildJsonArray { add(JsonPrimitive(path)) }) }
        }
    }

    fun gitUnstageAll() = gitMutate("unstage", "Unstaged all changes") {
        buildJsonObject { put("all", true) }
    }

    fun gitDiscard(path: String) {
        if (path.isBlank()) return
        gitMutate("discard", "Discarded changes to $path", refreshFiles = true) {
            buildJsonObject { put("paths", buildJsonArray { add(JsonPrimitive(path)) }) }
        }
    }

    fun gitCommit(message: String) {
        val msg = message.trim()
        if (msg.isBlank()) return
        gitMutate("commit", "Committed") {
            buildJsonObject { put("message", msg) }
        }
    }

    fun gitSwitch(branch: String) {
        val name = branch.trim()
        if (name.isBlank()) return
        gitMutate("switch", "Switched to $name", refreshFiles = true) {
            buildJsonObject { put("branch", name) }
        }
    }

    fun gitPull() = gitMutate("pull", "Pulled", refreshFiles = true)
    fun gitPush() = gitMutate("push", "Pushed")
    fun gitFetch() = gitMutate("fetch", "Fetched")

    // -------------------------------------------------- review changes (§5.9)

    fun loadWorkspaceReviews() {
        val s = surfaces ?: return
        val sid = _state.value.current?.id
        viewModelScope.launch {
            _state.update { it.copy(wsReviewsLoading = true, wsError = null) }
            val revs = s.reviewChanges(listOfNotNull(sid))
            _state.update {
                it.copy(
                    wsReviewsLoading = false,
                    wsReviews = revs ?: emptyList(),
                    wsError = if (revs == null) "Couldn't load review changes" else null,
                )
            }
        }
    }

    // -------------------------------------------------- host terminals (§5.8)

    /** Client for the workspace preview WebView relay; null while disconnected. */
    fun workspacePreviewClient(): WorkspacePreviewClient? = api?.let { WorkspacePreviewClient(it) }

    /** GET /terminals/settings for the terminal settings dialog (null when unavailable). */
    suspend fun loadTerminalSettingsForUi(): TerminalSettings? = surfaces?.terminalSettings()

    /**
     * POST /terminals/settings {enabled}. Turning off closes the open terminal view and ends the
     * viewer's list because the host closes every shell; both refresh the list afterwards.
     */
    suspend fun setTerminalEnabledForUi(enabled: Boolean): Boolean? {
        val s = surfaces ?: return null
        val res = s.setTerminalSettings(enabled) ?: return null
        if (!enabled) closePluginTerminal()
        _state.update { it.copy(pluginTerminalEnabled = res) }
        loadPluginTerminals()
        return res
    }

    /** WS `{type:"resize", cols, rows}` (documented in terminals.py socket frames). */
    fun resizePluginTerminal(cols: Int, rows: Int) {
        terminalSocket?.sendResize(cols.coerceIn(2, 500), rows.coerceIn(2, 200))
    }

    fun openPluginTerminals() {
        _state.update { it.copy(showPluginTerminals = true) }
        loadPluginTerminals()
    }

    fun closePluginTerminals() {
        closePluginTerminal()
        _state.update { it.copy(showPluginTerminals = false) }
    }

    fun loadPluginTerminals() {
        val s = surfaces ?: return
        viewModelScope.launch {
            _state.update { it.copy(pluginTerminalsLoading = true) }
            val res = s.terminals(null)
            if (res == null) {
                _state.update {
                    it.copy(
                        pluginTerminalsLoading = false,
                        pluginTerminals = emptyList(),
                        pluginTerminalsAvailable = false,
                        pluginTerminalsReason = "Host terminals aren't available",
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    pluginTerminalsLoading = false,
                    pluginTerminals = res.terminals,
                    pluginTerminalsAvailable = res.available,
                    pluginTerminalsReason = res.reason,
                    pluginTerminalEnabled = res.enabled,
                )
            }
        }
    }

    fun createPluginTerminal(title: String) {
        val s = surfaces ?: return
        val api = api ?: return
        viewModelScope.launch {
            var root = _state.value.wsRoot
            if (root.isBlank()) {
                root = try {
                    api.get("/api/fs/default-cwd", timeoutMs = 15_000)?.str("cwd")
                } catch (_: Exception) {
                    null
                } ?: "/"
            }
            val row = s.createTerminal(root, title.ifBlank { null }) ?: run {
                _state.update { it.copy(pluginTerminalsReason = "Couldn't create a terminal") }
                return@launch
            }
            _state.update {
                it.copy(
                    pluginTerminals = listOf(row) + it.pluginTerminals.filterNot { t -> t.id == row.id },
                    pluginTerminalsReason = null,
                )
            }
            openPluginTerminal(row)
        }
    }

    fun renamePluginTerminal(id: String, title: String) {
        val s = surfaces ?: return
        viewModelScope.launch {
            val row = s.renameTerminal(id, title) ?: return@launch
            _state.update { st ->
                st.copy(
                    pluginTerminals = st.pluginTerminals.map { if (it.id == id) row else it },
                    pluginTerminal = if (st.pluginTerminal?.id == id) row else st.pluginTerminal,
                )
            }
        }
    }

    fun deletePluginTerminal(id: String) {
        val s = surfaces ?: return
        viewModelScope.launch {
            if (s.deleteTerminal(id)) {
                if (_state.value.pluginTerminal?.id == id) closePluginTerminal()
                _state.update { st -> st.copy(pluginTerminals = st.pluginTerminals.filterNot { it.id == id }) }
            }
        }
    }

    fun openPluginTerminal(row: TerminalRow) {
        val api = api ?: return
        closePluginTerminal()
        terminalEnd = row.end
        _state.update {
            it.copy(
                pluginTerminal = row,
                pluginTerminalOutput = "",
                pluginTerminalConnected = true,
                pluginTerminalExited = row.exited,
                pluginTerminalExitCode = row.exitCode,
            )
        }
        viewModelScope.launch {
            try {
                val sock = PluginTerminalSocket(api, row.id, row.end, terminalListener)
                terminalSocket = sock
                sock.connect()
            } catch (e: Exception) {
                _state.update {
                    it.copy(pluginTerminalConnected = false, pluginTerminalsReason = e.message ?: "Terminal socket failed")
                }
            }
        }
    }

    private val terminalListener = object : PluginTerminalSocket.Listener {
        override fun onOpen() {
            _state.update { it.copy(pluginTerminalConnected = true) }
        }

        override fun onHello(row: TerminalRow?, start: Int, end: Int) {
            val clear = start > terminalEnd && terminalEnd > 0
            if (end > 0) terminalEnd = end
            _state.update { st ->
                st.copy(
                    pluginTerminal = row ?: st.pluginTerminal,
                    pluginTerminalConnected = true,
                    pluginTerminalOutput = if (clear) "" else st.pluginTerminalOutput,
                )
            }
        }

        override fun onOutput(text: String, end: Int) {
            if (end > 0) terminalEnd = end
            appendTerminalOutput(text)
        }

        override fun onExit(code: Int?, end: Int) {
            if (end > 0) terminalEnd = end
            _state.update { st ->
                val id = st.pluginTerminal?.id
                st.copy(
                    pluginTerminalExited = true,
                    pluginTerminalExitCode = code,
                    pluginTerminals = st.pluginTerminals.map { t ->
                        if (t.id == id) t.copy(exited = true, exitCode = code) else t
                    },
                )
            }
        }

        override fun onClosed(reason: String) {
            _state.update { it.copy(pluginTerminalConnected = false, pluginTerminalsReason = reason) }
        }
    }

    private fun appendTerminalOutput(chunk: String) {
        if (chunk.isEmpty()) return
        val clean = stripAnsi(chunk)
        if (clean.isEmpty()) return
        _state.update { st ->
            var out = st.pluginTerminalOutput + clean
            if (out.length > 64_000) out = out.takeLast(64_000)
            st.copy(pluginTerminalOutput = out)
        }
    }

    /** Crude ANSI/VT stripper: the terminal is rendered as plain monospace text, not a VT emulator. */
    private fun stripAnsi(input: String): String {
        val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
        val osc = Regex("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)")
        val single = Regex("\u001B[@-Z\\\\-_]")
        val out = input.replace(ansi, "").replace(osc, "").replace(single, "")
            .replace("\r\n", "\n").replace("\r", "\n")
        val sb = StringBuilder(out.length)
        for (ch in out) {
            if (ch == '\n' || ch == '\t' || ch.code >= 0x20) sb.append(ch)
        }
        return sb.toString()
    }

    fun sendPluginTerminalInput(text: String) {
        val sock = terminalSocket ?: return
        sock.sendInput(if (text.endsWith("\n")) text else text + "\n")
    }

    fun sendPluginTerminalCtrlC() {
        terminalSocket?.sendInput("\u0003")
    }

    fun clearPluginTerminalOutput() = _state.update { it.copy(pluginTerminalOutput = "") }

    fun closePluginTerminal() {
        terminalSocket?.close()
        terminalSocket = null
        _state.update {
            it.copy(
                pluginTerminal = null,
                pluginTerminalOutput = "",
                pluginTerminalConnected = false,
                pluginTerminalExited = false,
                pluginTerminalExitCode = null,
            )
        }
    }

    private fun appendReasoning(text: String?) {
        if (text.isNullOrEmpty()) return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            if (idx < 0) {
                msgs.add(ChatMessage("s-" + UUID.randomUUID(), "assistant", "", reasoning = text, streaming = true))
            } else {
                val m = msgs[idx]
                msgs[idx] = m.copy(reasoning = ((m.reasoning ?: "") + text))
            }
            st.copy(messages = msgs)
        }
    }

    private fun completeMessage(e: StreamEvent) {
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            val idx = msgs.indexOfLast { it.streaming }
            val text = e.content ?: e.text
            if (idx < 0) {
                if (!text.isNullOrEmpty()) msgs.add(ChatMessage(e.messageId ?: ("c-" + UUID.randomUUID()), "assistant", text))
            } else {
                val m = msgs[idx]
                msgs[idx] = m.copy(
                    text = text ?: m.text,
                    streaming = false,
                )
            }
            st.copy(messages = msgs, busy = false)
        }
        if (!inForeground) {
            val text = e.content ?: e.text
            if (!text.isNullOrBlank()) notifyReply(text, e.sessionId)
        }
    }

    // ======================================================================
    // Tasks / Kanban (docs/CONTRACT_TASKS_FEEDS.md): /api/plugins/kanban/* belongs to Hermes'
    // own dashboard plugin — no conduit_push capability gate. Reachability is probed with
    // GET /boards; 404/405/501 flips kanbanAvailable=false and the Tasks entry hides. Live
    // updates ride the `/api/plugins/kanban/events` WS (coalesced 300 ms → GET /board + open
    // task detail, reconnect backoff, 1008 fatal per board); polling is the fallback: board
    // every 8 s / open detail every 4 s, stretched to 60 s while the stream is healthy.
    // ======================================================================

    fun openTasks() {
        _state.update { it.copy(showTasks = true, kanbanError = null) }
        val st = _state.value
        if (st.kanbanBoards.isEmpty() || st.kanbanBoardSlug == null) {
            loadKanbanBoards()
        } else if (st.kanbanBoard == null) {
            loadKanbanBoard()
        }
        loadChatKanbanTasks()
        startTasksPolling()
        startKanbanWs()
        loadKanbanAssignees()
    }

    fun closeTasks() {
        stopTasksPolling()
        stopKanbanWs(clearBoard = true)
        _state.update {
            it.copy(
                showTasks = false,
                kanbanTaskDetail = null,
                kanbanTaskDetailId = null,
                kanbanDetailLoading = false,
                kanbanBusy = false,
                kanbanError = null,
                kanbanExtra = KanbanExtraUi(),
            )
        }
    }

    fun clearKanbanError() = _state.update { it.copy(kanbanError = null) }

    fun clearKanbanNotice() = _state.update { it.copy(kanbanExtra = it.kanbanExtra.copy(notice = null)) }

    fun refreshTasks() {
        kanbanWsFatalBoard = null
        loadKanbanBoards()
        loadKanbanAssignees()
        _state.value.kanbanTaskDetailId?.let { loadKanbanTask(it) }
        loadChatKanbanTasks()
        startKanbanWs(force = true)
    }

    private fun startTasksPolling() {
        kanbanPollJob?.cancel()
        kanbanPollJob = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(4_000)
                val st = _state.value
                if (!st.showTasks || !st.connected) break
                if (!inForeground || st.kanbanBusy) continue
                tick++
                val detailId = st.kanbanTaskDetailId
                if (st.kanbanExtra.live) {
                    // Events stream healthy: stretch the fallback reads to 60 s.
                    if (tick % 15 != 0) continue
                    loadKanbanBoard()
                    if (detailId != null) loadKanbanTask(detailId, silent = true)
                } else {
                    if (detailId != null) loadKanbanTask(detailId, silent = true)
                    if (tick % 2 == 0) loadKanbanBoard()
                }
            }
        }
    }

    private fun stopTasksPolling() {
        kanbanPollJob?.cancel()
        kanbanPollJob = null
    }

    // ------------------------------------------------------ Kanban live events WS

    /**
     * One `/api/plugins/kanban/events` socket for the selected board. Fresh ticket each connect;
     * `since` only when a cursor is known (>0), otherwise the server starts at the current tail.
     * Backoff 1/2/4/8/15/30/60 s with 75–100% jitter, reset after 15 s healthy; 1008 policy
     * violation (unknown/archived board, refused auth) ends the stream for that board; 3
     * consecutive failures without a healthy open also stop until refresh/board change. Polling
     * keeps running as the fallback.
     */
    private fun startKanbanWs(force: Boolean = false) {
        val st = _state.value
        val slug = st.kanbanBoardSlug
        if (!st.showTasks || !st.connected || slug.isNullOrBlank()) return
        if (!force && kanbanWsBoard == slug && kanbanWsJob?.isActive == true) return
        val boardChanged = kanbanWsBoard != slug
        stopKanbanWs(keepBoard = true)
        kanbanWsBoard = slug
        if (boardChanged) kanbanWsCursor = null
        if (!force && !boardChanged && kanbanWsFatalBoard == slug) {
            return
        }
        if (force && kanbanWsFatalBoard == slug) kanbanWsFatalBoard = null
        val k = kanban ?: return
        kanbanWsJob = viewModelScope.launch {
            val channel = Channel<KanbanWsSignal>(Channel.UNLIMITED)
            var attempt = 0
            val backoff = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 60_000L)
            fun delayFor(n: Int): Long {
                val base = backoff[(n - 1).coerceIn(0, backoff.lastIndex)]
                return (base * (0.75 + Math.random() * 0.25)).toLong()
            }
            try {
                while (isActive) {
                    val cur = _state.value
                    if (!cur.showTasks || !cur.connected || !inForeground) break
                    if (cur.kanbanBoardSlug != slug) break
                    while (channel.tryReceive().isSuccess) { /* drain stale signals */ }
                    val socket = k.openEventSocket(slug, kanbanWsCursor) { sig -> channel.trySend(sig) }
                    kanbanWsClient = socket
                    val minted = try {
                        socket.connect()
                        true
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (!minted) {
                        socket.close()
                        kanbanWsClient = null
                        attempt++
                        if (attempt >= 3) {
                            kanbanWsFatalBoard = slug
                            break
                        }
                        delay(delayFor(attempt))
                        continue
                    }
                    var sawOpen = false
                    var healthySince = 0L
                    var terminal: KanbanWsSignal.Closed? = null
                    for (sig in channel) {
                        when (sig) {
                            is KanbanWsSignal.Open -> {
                                sawOpen = true
                                healthySince = System.currentTimeMillis()
                                attempt = 0
                                _state.update { it.copy(kanbanExtra = it.kanbanExtra.copy(live = true)) }
                            }
                            is KanbanWsSignal.Events -> {
                                sig.cursor?.let { kanbanWsCursor = it }
                                onKanbanLiveEvents(sig.events)
                            }
                            is KanbanWsSignal.Closed -> {
                                terminal = sig
                                break
                            }
                        }
                    }
                    _state.update { it.copy(kanbanExtra = it.kanbanExtra.copy(live = false)) }
                    socket.close()
                    if (kanbanWsClient === socket) kanbanWsClient = null
                    val code = terminal?.code ?: 0
                    val httpCode = terminal?.httpCode
                    // 1008 policy violation (stale/archived board or refused auth) or auth HTTP:
                    // this board's stream is dead; polling carries on.
                    if (code == 1008 || httpCode == 401 || httpCode == 403 || httpCode == 404) {
                        kanbanWsFatalBoard = slug
                        break
                    }
                    val healthyMs = if (sawOpen) System.currentTimeMillis() - healthySince else 0L
                    if (healthyMs >= 15_000L) attempt = 0
                    attempt++
                    if (!sawOpen && attempt >= 3) {
                        kanbanWsFatalBoard = slug
                        break
                    }
                    delay(delayFor(attempt))
                }
            } finally {
                kanbanWsClient?.close()
                kanbanWsClient = null
                _state.update { it.copy(kanbanExtra = it.kanbanExtra.copy(live = false)) }
            }
        }
    }

    private fun stopKanbanWs(clearBoard: Boolean = false, keepBoard: Boolean = false) {
        kanbanWsJob?.cancel()
        kanbanWsJob = null
        kanbanWsClient?.close()
        kanbanWsClient = null
        kanbanEventRefreshJob?.cancel()
        kanbanEventRefreshJob = null
        kanbanPendingRefresh = false
        if (clearBoard || !keepBoard) {
            kanbanWsBoard = null
            kanbanWsCursor = null
        }
        _state.update { it.copy(kanbanExtra = it.kanbanExtra.copy(live = false)) }
    }

    /** Coalesce WS event batches with a trailing 300 ms window, then re-read REST authority. */
    private fun onKanbanLiveEvents(events: List<KanbanLiveEvent>) {
        if (events.isEmpty()) return
        kanbanPendingRefresh = true
        if (kanbanEventRefreshJob?.isActive == true) return
        kanbanEventRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(300)
                if (!kanbanPendingRefresh) break
                kanbanPendingRefresh = false
                var st = _state.value
                if (!st.showTasks || !st.connected) break
                if (st.kanbanBusy) {
                    delay(750)
                    st = _state.value
                    if (!st.showTasks || !st.connected || st.kanbanBusy) break
                }
                loadKanbanBoard()
                st.kanbanTaskDetailId?.let { loadKanbanTask(it, silent = true) }
                if (!kanbanPendingRefresh) break
            }
        }
    }

    // ---------------------------------------------------- Kanban reads / actions

    fun loadKanbanBoards() {
        val k = kanban ?: return
        viewModelScope.launch {
            if (_state.value.kanbanBoard == null) _state.update { it.copy(kanbanBoardLoading = true) }
            val res = k.boards()
            if (res == null) {
                _state.update { it.copy(kanbanBoardLoading = false, kanbanAvailable = k.available) }
                return@launch
            }
            val boards = res.boards
            val st = _state.value
            val selected = st.kanbanBoardSlug?.takeIf { slug -> boards.any { it.slug == slug } }
                ?: res.current?.takeIf { c -> boards.any { it.slug == c } }
                ?: boards.firstOrNull()?.slug
            val changed = selected != null && selected != st.kanbanBoardSlug
            _state.update {
                it.copy(
                    kanbanBoards = boards,
                    kanbanBoardSlug = selected,
                    kanbanAvailable = k.available,
                    kanbanBoardLoading = false,
                    kanbanBoard = if (changed) null else it.kanbanBoard,
                )
            }
            if (selected != null && (changed || _state.value.kanbanBoard == null)) loadKanbanBoard(selected)
        }
    }

    fun selectKanbanBoard(slug: String) {
        val st = _state.value
        if (st.kanbanBoardSlug == slug && st.kanbanBoard != null) return
        if (kanbanWsBoard != slug) kanbanWsFatalBoard = null
        _state.update {
            it.copy(
                kanbanBoardSlug = slug,
                kanbanBoard = null,
                kanbanBoardLoading = true,
                kanbanTaskDetail = null,
                kanbanTaskDetailId = null,
                kanbanError = null,
                kanbanExtra = it.kanbanExtra.copy(notice = null, estimate = null, estimateTaskId = null),
            )
        }
        loadKanbanBoard(slug)
        loadKanbanAssignees()
        startKanbanWs()
    }

    fun loadKanbanBoard(slugOverride: String? = null) {
        val k = kanban ?: return
        val slug = slugOverride ?: _state.value.kanbanBoardSlug
        viewModelScope.launch {
            if (_state.value.kanbanBoard == null) _state.update { it.copy(kanbanBoardLoading = true) }
            val b = k.board(slug)
            val cur = _state.value
            if (b != null && cur.kanbanBoardSlug == slug) {
                _state.update {
                    it.copy(kanbanBoard = b, kanbanBoardLoading = false, kanbanAvailable = k.available)
                }
                if (_state.value.showTasks && _state.value.kanbanBoardSlug == slug) {
                    // Seed the WS cursor from the snapshot watermark so a later reconnect can
                    // send a valid `since` (never 0 / never guessed from nothing).
                    if (kanbanWsCursor == null && b.latestEventId > 0) kanbanWsCursor = b.latestEventId
                    startKanbanWs()
                }
            } else {
                _state.update {
                    if (it.kanbanBoardSlug == slug) it.copy(kanbanBoardLoading = false, kanbanAvailable = k.available)
                    else it.copy(kanbanAvailable = k.available)
                }
            }
        }
    }

    /** `GET /assignees?board=` merged with the board snapshot names for the reassign picker. */
    fun loadKanbanAssignees() {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            val res = k.assignees(slug) ?: return@launch
            val names = LinkedHashSet<String>()
            _state.value.kanbanBoard?.assignees?.forEach { if (it.isNotBlank()) names.add(it) }
            res.forEach { if (it.name.isNotBlank()) names.add(it.name) }
            _state.update {
                it.copy(
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(assignees = names.toList()),
                )
            }
        }
    }

    fun openKanbanTask(taskId: String) {
        _state.update {
            it.copy(
                kanbanTaskDetailId = taskId,
                kanbanTaskDetail = null,
                kanbanError = null,
                kanbanExtra = it.kanbanExtra.copy(
                    notice = null,
                    estimate = null,
                    estimateTaskId = null,
                    estimating = false,
                    log = null,
                    logTaskId = null,
                    logLoading = false,
                ),
            )
        }
        loadKanbanTask(taskId)
        if (_state.value.kanbanExtra.assignees.isEmpty()) loadKanbanAssignees()
    }

    fun closeKanbanTask() {
        _state.update {
            it.copy(
                kanbanTaskDetail = null,
                kanbanTaskDetailId = null,
                kanbanDetailLoading = false,
                kanbanError = null,
                kanbanExtra = it.kanbanExtra.copy(notice = null, estimate = null, estimateTaskId = null, estimating = false),
            )
        }
    }

    fun loadKanbanTask(taskId: String, silent: Boolean = false) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(kanbanDetailLoading = true) }
            val d = k.task(slug, taskId)
            val cur = _state.value
            if (d != null) {
                if (cur.kanbanTaskDetailId == taskId) {
                    _state.update {
                        it.copy(kanbanTaskDetail = d, kanbanDetailLoading = false, kanbanAvailable = k.available)
                    }
                }
            } else {
                _state.update {
                    if (it.kanbanTaskDetailId == taskId) it.copy(kanbanDetailLoading = false, kanbanAvailable = k.available)
                    else it.copy(kanbanAvailable = k.available)
                }
            }
        }
    }

    fun createKanbanTask(title: String, bodyText: String?, status: String? = null, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        val slug = _state.value.kanbanBoardSlug
        val t = title.trim()
        if (t.isEmpty()) {
            _state.update { it.copy(kanbanError = "A task needs a title") }
            return onDone(false)
        }
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val payload = buildJsonObject {
                put("title", t)
                if (!bodyText.isNullOrBlank()) put("body", bodyText)
            }
            val res = k.createTask(slug, payload)
            val created = res.value
            if (res.error != null || created == null) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't create the task",
                        kanbanAvailable = k.available,
                    )
                }
                onDone(false)
                return@launch
            }
            var warning: String? = null
            if (status != null && status != created.status) {
                val moved = k.patchTask(slug, created.id, buildJsonObject { put("status", status) })
                if (moved.error != null) warning = "Task was created but could not move to $status: ${moved.error}"
            }
            _state.update { it.copy(kanbanBusy = false, kanbanError = warning, kanbanAvailable = k.available) }
            loadKanbanBoard(slug)
            onDone(true)
        }
    }

    /** PATCH one task with only the changed keys; 400/409 `detail` strings land in kanbanError verbatim. */
    fun editKanbanTask(taskId: String, patch: JsonObject, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        if (patch.isEmpty()) return onDone(true)
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.patchTask(slug, taskId, patch)
            if (res.error != null) {
                _state.update {
                    it.copy(kanbanBusy = false, kanbanError = res.error, kanbanAvailable = k.available)
                }
                onDone(false)
                return@launch
            }
            _state.update { it.copy(kanbanBusy = false, kanbanAvailable = k.available) }
            loadKanbanBoard(slug)
            if (_state.value.kanbanTaskDetailId == taskId) loadKanbanTask(taskId)
            onDone(true)
        }
    }

    fun deleteKanbanTask(taskId: String, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.deleteTask(slug, taskId)
            if (res.error != null || res.value != true) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't delete the task",
                        kanbanAvailable = k.available,
                    )
                }
                onDone(false)
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanTaskDetail = null,
                    kanbanTaskDetailId = null,
                    kanbanDetailLoading = false,
                )
            }
            loadKanbanBoard(slug)
            onDone(true)
        }
    }

    fun commentKanbanTask(taskId: String, bodyText: String, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        val t = bodyText.trim()
        if (t.isEmpty()) return onDone(false)
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.addComment(slug, taskId, t, "conduit")
            if (res.error != null) {
                _state.update {
                    it.copy(kanbanBusy = false, kanbanError = res.error, kanbanAvailable = k.available)
                }
                onDone(false)
                return@launch
            }
            _state.update { it.copy(kanbanBusy = false, kanbanAvailable = k.available) }
            loadKanbanTask(taskId)
            loadKanbanBoard(slug)
            onDone(true)
        }
    }

    // ------------------------------------------------- Kanban advanced actions

    /** `POST /tasks/{id}/reclaim` — releases a live worker claim; 409 detail shown verbatim. */
    fun kanbanReclaim(taskId: String) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update {
                it.copy(kanbanBusy = true, kanbanError = null, kanbanExtra = it.kanbanExtra.copy(notice = null))
            }
            val res = k.reclaim(slug, taskId)
            if (res.error != null || res.value != true) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't reclaim the task",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = "Claim released"),
                )
            }
            loadKanbanBoard(slug)
            if (_state.value.kanbanTaskDetailId == taskId) loadKanbanTask(taskId)
        }
    }

    /** `POST /tasks/{id}/reassign` — always sends `reclaim_first: true` like iOS; null/blank unassigns. */
    fun kanbanReassign(taskId: String, profile: String?) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        val target = profile?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            _state.update {
                it.copy(kanbanBusy = true, kanbanError = null, kanbanExtra = it.kanbanExtra.copy(notice = null))
            }
            val res = k.reassign(slug, taskId, target, reclaimFirst = true)
            if (res.error != null || res.value != true) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't reassign the task",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(
                        notice = if (target == null) "Task unassigned" else "Reassigned to $target",
                    ),
                )
            }
            loadKanbanBoard(slug)
            if (_state.value.kanbanTaskDetailId == taskId) loadKanbanTask(taskId)
        }
    }

    /** `POST /tasks/{id}/specify` — triage-only auxiliary-LLM specifier; `ok:false` reason verbatim. */
    fun kanbanSpecify(taskId: String) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update {
                it.copy(kanbanBusy = true, kanbanError = null, kanbanExtra = it.kanbanExtra.copy(notice = null))
            }
            val res = k.specify(slug, taskId)
            val result = res.value
            if (res.error != null || result == null) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't specify the task",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            if (!result.ok) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = result.reason ?: "The specifier declined this task",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(
                        notice = result.newTitle?.let { "Task specified: $it" } ?: "Task specified",
                    ),
                )
            }
            loadKanbanBoard(slug)
            if (_state.value.kanbanTaskDetailId == taskId) loadKanbanTask(taskId)
        }
    }

    /** `POST /tasks/{id}/estimate` — rough token/complexity guess (auxiliary LLM, up to 120 s). */
    fun kanbanEstimate(taskId: String) {
        val k = kanban ?: return
        if (_state.value.kanbanExtra.estimating) return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update {
                it.copy(
                    kanbanError = null,
                    kanbanExtra = it.kanbanExtra.copy(estimating = true, estimateTaskId = taskId, estimate = null),
                )
            }
            val res = k.estimate(slug, taskId)
            val est = res.value
            if (res.error != null || est == null) {
                _state.update {
                    it.copy(
                        kanbanAvailable = k.available,
                        kanbanError = res.error ?: "Couldn't estimate the task",
                        kanbanExtra = it.kanbanExtra.copy(estimating = false, estimate = null),
                    )
                }
                return@launch
            }
            if (!est.ok) {
                _state.update {
                    it.copy(
                        kanbanAvailable = k.available,
                        kanbanError = est.reason ?: "Couldn't estimate the task",
                        kanbanExtra = it.kanbanExtra.copy(estimating = false, estimate = null),
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(estimating = false, estimate = est, estimateTaskId = taskId),
                )
            }
        }
    }

    /** `POST /dispatch?board=` — dispatcher nudge; result counts land in the notice banner. */
    fun kanbanDispatch() {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update {
                it.copy(kanbanBusy = true, kanbanError = null, kanbanExtra = it.kanbanExtra.copy(notice = null))
            }
            val res = k.dispatch(slug)
            if (res.error != null || res.value == null) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "The dispatcher didn't answer",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = res.value),
                )
            }
            loadKanbanBoard(slug)
            _state.value.kanbanTaskDetailId?.let { loadKanbanTask(it, silent = true) }
        }
    }

    /** `GET /tasks/{id}/log?board=&tail=` — worker stdout/stderr log for the log dialog. */
    fun kanbanLoadLog(taskId: String, tail: Int = 200_000) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        viewModelScope.launch {
            _state.update {
                it.copy(kanbanExtra = it.kanbanExtra.copy(logLoading = true, logTaskId = taskId, log = null))
            }
            val log = k.log(slug, taskId, tail)
            _state.update { st ->
                st.copy(
                    kanbanAvailable = k.available,
                    kanbanExtra = st.kanbanExtra.copy(
                        logLoading = false,
                        log = if (st.kanbanExtra.logTaskId == taskId) log else st.kanbanExtra.log,
                    ),
                )
            }
        }
    }

    fun clearKanbanLog() = _state.update {
        it.copy(kanbanExtra = it.kanbanExtra.copy(log = null, logTaskId = null, logLoading = false))
    }

    /** `POST /tasks/{id}/attachments` multipart upload; reloads the open task detail. */
    fun kanbanUploadAttachment(taskId: String, fileName: String, contentType: String?, bytes: ByteArray) {
        val k = kanban ?: return
        val slug = _state.value.kanbanBoardSlug
        if (bytes.isEmpty()) {
            _state.update { it.copy(kanbanError = "The picked file is empty") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.uploadAttachment(slug, taskId, fileName, contentType, bytes)
            if (res.error != null || res.value == null) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't upload the attachment",
                        kanbanAvailable = k.available,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = "Attached ${res.value.filename}"),
                )
            }
            if (_state.value.kanbanTaskDetailId == taskId) loadKanbanTask(taskId)
        }
    }

    // --------------------------------------------------------- Kanban board admin

    /** `POST /boards` (`switch` stays false); selects the new board client-side after reload. */
    fun createKanbanBoard(
        slug: String,
        name: String?,
        description: String?,
        icon: String?,
        color: String?,
        onDone: (Boolean) -> Unit = {},
    ) {
        val k = kanban ?: return onDone(false)
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.createBoard(slug, name, description, icon, color)
            if (res.error != null) {
                _state.update {
                    it.copy(kanbanBusy = false, kanbanError = res.error, kanbanAvailable = k.available)
                }
                onDone(false)
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = "Board created"),
                )
            }
            val created = res.value
            if (created != null) {
                kanbanWsFatalBoard = null
                selectKanbanBoard(created.slug)
            }
            loadKanbanBoards()
            onDone(true)
        }
    }

    /** `PATCH /boards/{slug}` — only changed keys go in [patch]; reloads chips + board. */
    fun updateKanbanBoard(slug: String, patch: JsonObject, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        if (patch.isEmpty()) return onDone(true)
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.updateBoard(slug, patch)
            if (res.error != null) {
                _state.update {
                    it.copy(kanbanBusy = false, kanbanError = res.error, kanbanAvailable = k.available)
                }
                onDone(false)
                return@launch
            }
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = "Board updated"),
                )
            }
            _state.update { st ->
                val updated = res.value
                if (updated != null) {
                    st.copy(kanbanBoards = st.kanbanBoards.map { if (it.slug == slug) updated else it })
                } else st
            }
            loadKanbanBoards()
            if (_state.value.kanbanBoardSlug == slug) loadKanbanBoard(slug)
            onDone(true)
        }
    }

    /** `DELETE /boards/{slug}` — archives (recoverable; never `delete=true`). */
    fun archiveKanbanBoard(slug: String, onDone: (Boolean) -> Unit = {}) {
        val k = kanban ?: return onDone(false)
        viewModelScope.launch {
            _state.update { it.copy(kanbanBusy = true, kanbanError = null) }
            val res = k.archiveBoard(slug)
            if (res.error != null || res.value != true) {
                _state.update {
                    it.copy(
                        kanbanBusy = false,
                        kanbanError = res.error ?: "Couldn't archive the board",
                        kanbanAvailable = k.available,
                    )
                }
                onDone(false)
                return@launch
            }
            if (_state.value.kanbanBoardSlug == slug) {
                stopKanbanWs(clearBoard = true)
                _state.update {
                    it.copy(
                        kanbanBoardSlug = null,
                        kanbanBoard = null,
                        kanbanTaskDetail = null,
                        kanbanTaskDetailId = null,
                        kanbanDetailLoading = false,
                    )
                }
            }
            if (kanbanWsFatalBoard == slug) kanbanWsFatalBoard = null
            _state.update {
                it.copy(
                    kanbanBusy = false,
                    kanbanAvailable = k.available,
                    kanbanExtra = it.kanbanExtra.copy(notice = "Board archived"),
                )
            }
            loadKanbanBoards()
            onDone(true)
        }
    }

    /** Chat's Kanban tasks line (`GET /sessions/kanban-tasks?session_id=`, cap `chat-kanban-tasks`). */
    fun loadChatKanbanTasks() {
        val e = extras ?: return
        val sid = _state.value.current?.id ?: return
        if (!e.has("chat-kanban-tasks")) return
        viewModelScope.launch {
            val res = e.chatKanbanTasks(sid)
            if (res == null) return@launch
            _state.update { st ->
                if (st.current?.id != sid) st
                else st.copy(kanbanChatTasks = res.tasks, kanbanChatTasksSupported = res.supported)
            }
        }
    }

    /** Tap on a chat's task (Tasks screen "This chat" section or chat menu): open it on its board. */
    fun openChatKanbanTask(task: ChatKanbanTask) {
        if (kanbanWsBoard != task.board) kanbanWsFatalBoard = null
        stopKanbanWs(clearBoard = true)
        _state.update {
            it.copy(
                showTasks = true,
                kanbanError = null,
                kanbanBoardSlug = task.board,
                kanbanBoard = if (it.kanbanBoardSlug == task.board) it.kanbanBoard else null,
                kanbanTaskDetailId = task.id,
                kanbanTaskDetail = null,
                kanbanExtra = it.kanbanExtra.copy(
                    notice = null,
                    estimate = null,
                    estimateTaskId = null,
                    estimating = false,
                ),
            )
        }
        startTasksPolling()
        loadKanbanBoard(task.board)
        loadKanbanAssignees()
        loadKanbanTask(task.id)
        startKanbanWs()
    }

    // ======================================================================
    // Inbox / Feeds (docs/CONTRACT_TASKS_FEEDS.md §7): conduit_push `/feeds*` gated on the
    // `feeds` capability. `inbox.list` is -32601 on this host, so the Inbox is feeds-only.
    // ======================================================================

    fun openInbox() {
        resetFeedReportFilters()
        _state.update {
            it.copy(
                showInbox = true,
                feedError = null,
                feedReport = null,
                feedView = "feeds",
                feedReportsFeedId = null,
                feedReportsUnreadOnly = false,
            )
        }
        loadFeeds()
        startFeedsPolling()
    }

    fun closeInbox() {
        stopFeedsPolling()
        _state.update {
            it.copy(
                showInbox = false,
                feedReport = null,
                feedError = null,
                feedView = "feeds",
                feedReportsFeedId = null,
                feedReports = emptyList(),
                feedReportsNext = null,
            )
        }
    }

    fun clearFeedError() = _state.update { it.copy(feedError = null) }

    private fun startFeedsPolling() {
        feedsPollJob?.cancel()
        feedsPollJob = viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                val st = _state.value
                if (!st.showInbox || !st.connected) break
                if (!inForeground) continue
                loadFeeds(silent = true)
            }
        }
    }

    private fun stopFeedsPolling() {
        feedsPollJob?.cancel()
        feedsPollJob = null
    }

    fun loadFeeds(silent: Boolean = false) {
        val e = extras ?: return
        if (!e.has("feeds")) return
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(feedsLoading = true) }
            val listing = e.feeds()
            if (listing == null) {
                _state.update { it.copy(feedsLoading = false) }
                return@launch
            }
            _state.update {
                it.copy(
                    feeds = listing.feeds,
                    feedListener = listing.listener ?: it.feedListener,
                    feedsLoading = false,
                )
            }
            WidgetCache.saveInbox(getApplication(), WidgetCache.inboxDataFromListing(listing.feeds))
            InboxWidgetProvider.refresh(getApplication())
        }
    }

    // Report filters live outside ConduitUiState (ctor slots are capped): the UI keeps its
    // field/chip values in Compose remember, mirrors them here for paging, and resets on open.
    private var feedReportsSeverity: String? = null
    private var feedReportsQuery: String = ""

    private fun resetFeedReportFilters() {
        feedReportsSeverity = null
        feedReportsQuery = ""
    }

    fun openFeedReports(feedId: String?, unreadOnly: Boolean = false) {
        resetFeedReportFilters()
        _state.update {
            it.copy(
                feedView = "reports",
                feedReportsFeedId = feedId,
                feedReportsUnreadOnly = unreadOnly,
                feedReports = emptyList(),
                feedReportsNext = null,
                feedError = null,
            )
        }
        loadFeedReports(reset = true)
    }

    fun closeFeedReports() {
        resetFeedReportFilters()
        _state.update {
            it.copy(
                feedView = "feeds",
                feedReportsFeedId = null,
                feedReportsUnreadOnly = false,
                feedReports = emptyList(),
                feedReportsNext = null,
                feedReportsLoading = false,
                feedReportsMore = false,
            )
        }
    }

    fun toggleFeedReportsUnread() {
        _state.update {
            it.copy(
                feedReportsUnreadOnly = !it.feedReportsUnreadOnly,
                feedReports = emptyList(),
                feedReportsNext = null,
            )
        }
        loadFeedReports(reset = true)
    }

    /** Severity (`info`/`warning`/`critical`, null = any) and `q` search for the reports page. */
    fun setFeedReportsFilters(severity: String?, q: String) {
        val sev = severity?.takeIf { it in setOf("info", "warning", "critical") }
        val query = q.trim()
        if (sev == feedReportsSeverity && query == feedReportsQuery) return
        feedReportsSeverity = sev
        feedReportsQuery = query
        _state.update {
            it.copy(
                feedReports = emptyList(),
                feedReportsNext = null,
                feedError = null,
            )
        }
        loadFeedReports(reset = true)
    }

    fun loadFeedReports(reset: Boolean = false) {
        val e = extras ?: return
        if (!e.has("feeds")) return
        val st = _state.value
        if (!reset && (st.feedReportsNext == null || st.feedReportsLoading || st.feedReportsMore)) return
        val feedId = st.feedReportsFeedId
        val unread = st.feedReportsUnreadOnly
        val unmuted = feedId == null
        val severity = feedReportsSeverity
        val query = feedReportsQuery
        val before = if (reset) null else st.feedReportsNext
        viewModelScope.launch {
            if (reset) {
                _state.update { it.copy(feedReportsLoading = true, feedReportsMore = false, feedError = null) }
            } else {
                _state.update { it.copy(feedReportsMore = true) }
            }
            val page = e.feedReports(
                feedId = feedId, unread = unread, unmuted = unmuted,
                severity = severity, before = before, q = query.takeIf { it.isNotBlank() },
            )
            if (page == null) {
                _state.update { it.copy(feedReportsLoading = false, feedReportsMore = false) }
                return@launch
            }
            _state.update { cur ->
                if (cur.feedReportsFeedId != feedId || cur.feedReportsUnreadOnly != unread ||
                    feedReportsSeverity != severity || feedReportsQuery != query) cur
                else cur.copy(
                    feedReports = if (reset) page.reports
                    else cur.feedReports + page.reports.filter { r -> cur.feedReports.none { it.id == r.id } },
                    feedReportsNext = page.next,
                    feedReportsLoading = false,
                    feedReportsMore = false,
                )
            }
        }
    }

    private fun adjustFeedCounts(r: FeedReport, read: Boolean) {
        _state.update { st ->
            st.copy(
                feeds = st.feeds.map { f ->
                    if (f.id != r.feed) f
                    else f.copy(
                        unread = (if (read) f.unread - 1 else f.unread + 1).coerceAtLeast(0),
                        criticalUnread = if (r.severity == "critical") {
                            (if (read) f.criticalUnread - 1 else f.criticalUnread + 1).coerceAtLeast(0)
                        } else f.criticalUnread,
                    )
                }
            )
        }
    }

    /** Open a report: mark read on open, fetch the full report, refresh feed counts. */
    fun openFeedReport(r: FeedReport) {
        val e = extras ?: return
        if (!e.has("feeds")) return
        if (!r.read) {
            _state.update { st ->
                st.copy(
                    feedReport = r.copy(read = true),
                    feedReports = st.feedReports.map { if (it.id == r.id) it.copy(read = true) else it },
                )
            }
            viewModelScope.launch {
                val op = e.markFeedReports(listOf(r.id), true)
                if (op.error != null) {
                    _state.update { it.copy(feedError = op.error) }
                } else {
                    adjustFeedCounts(r, read = true)
                    loadFeeds(silent = true)
                }
            }
        } else {
            _state.update { it.copy(feedReport = r) }
        }
        viewModelScope.launch {
            val full = e.feedReport(r.id)
            if (full != null) {
                _state.update { st ->
                    if (st.feedReport?.id == r.id) {
                        st.copy(feedReport = full.copy(read = st.feedReport?.read ?: full.read))
                    } else st
                }
            }
        }
    }

    fun closeFeedReport() = _state.update { it.copy(feedReport = null) }

    fun setFeedReportRead(r: FeedReport, read: Boolean) {
        val e = extras ?: return
        if (!e.has("feeds")) return
        if (r.read == read) return
        _state.update { st ->
            st.copy(
                feedReport = st.feedReport?.let { if (it.id == r.id) it.copy(read = read) else it },
                feedReports = st.feedReports.map { if (it.id == r.id) it.copy(read = read) else it },
            )
        }
        viewModelScope.launch {
            val op = e.markFeedReports(listOf(r.id), read)
            if (op.error != null) {
                _state.update { it.copy(feedError = op.error) }
            } else {
                adjustFeedCounts(r, read)
                loadFeeds(silent = true)
            }
        }
    }

    /** Mark all read for one feed, or (feedId null) every non-muted feed up to what was shown. */
    fun markAllFeedsRead(feedId: String?) {
        val e = extras ?: return
        if (!e.has("feeds")) return
        val st = _state.value
        val upTo = st.feedReports
            .filter { feedId == null || it.feed == feedId }
            .mapNotNull { it.at }
            .maxOrNull()
            ?: st.feedReport?.at
        val unmuted = feedId == null
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.markFeedsReadAll(feedId = feedId, upTo = upTo, unmuted = unmuted)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                return@launch
            }
            _state.update { s ->
                val mutedIds = s.feeds.filter { it.muted }.map { it.id }.toSet()
                s.copy(
                    feedBusy = false,
                    feedReports = s.feedReports.map { r ->
                        val affected = if (feedId == null) r.feed !in mutedIds else r.feed == feedId
                        if (affected) r.copy(read = true) else r
                    },
                    feeds = s.feeds.map { f ->
                        when {
                            feedId == null && !f.muted -> f.copy(unread = 0, criticalUnread = 0)
                            f.id == feedId -> f.copy(unread = 0, criticalUnread = 0)
                            else -> f
                        }
                    },
                    feedReport = s.feedReport?.let { r ->
                        val affected = if (feedId == null) r.feed !in mutedIds else r.feed == feedId
                        if (affected) r.copy(read = true) else r
                    },
                    feedReportsNext = s.feedReportsNext,
                )
            }
            loadFeeds(silent = true)
        }
    }

    fun createFeed(name: String, push: String = "badge", onDone: (Boolean) -> Unit = {}) {
        val e = extras ?: return onDone(false)
        if (!e.has("feeds")) {
            _state.update { it.copy(feedError = "Inbox isn't available on this host.") }
            return onDone(false)
        }
        val n = name.trim()
        if (n.isEmpty()) {
            _state.update { it.copy(feedError = "A feed needs a name") }
            return onDone(false)
        }
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.createFeed(n, push)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                onDone(false)
                return@launch
            }
            _state.update {
                it.copy(feedBusy = false, feedListener = op.value?.listener ?: it.feedListener)
            }
            loadFeeds()
            onDone(true)
        }
    }

    fun deleteFeed(feedId: String, onDone: (Boolean) -> Unit = {}) {
        val e = extras ?: return onDone(false)
        if (!e.has("feeds")) {
            _state.update { it.copy(feedError = "Inbox isn't available on this host.") }
            return onDone(false)
        }
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.deleteFeed(feedId)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                onDone(false)
                return@launch
            }
            _state.update { st ->
                st.copy(
                    feedBusy = false,
                    feeds = st.feeds.filterNot { it.id == feedId },
                    feedReports = if (st.feedReportsFeedId == feedId) emptyList() else st.feedReports,
                    feedReportsNext = if (st.feedReportsFeedId == feedId) null else st.feedReportsNext,
                    feedReportsFeedId = if (st.feedReportsFeedId == feedId) null else st.feedReportsFeedId,
                    feedView = if (st.feedReportsFeedId == feedId) "feeds" else st.feedView,
                )
            }
            loadFeeds(silent = true)
            onDone(true)
        }
    }

    /** PATCH a feed's settings (pin / mute / name / push / …); the host echoes the updated row. */
    fun updateFeed(feedId: String, patch: JsonObject, onDone: (Boolean) -> Unit = {}) {
        updateFeedResult(feedId, patch) { err -> onDone(err == null) }
    }

    /** PATCH a feed's settings and hand the refusal detail (verbatim) or null on success. */
    fun updateFeedResult(feedId: String, patch: JsonObject, onDone: (String?) -> Unit = {}) {
        val e = extras ?: return onDone("Inbox isn't available on this host.")
        if (!e.has("feeds")) return onDone("Inbox isn't available on this host.")
        if (patch.isEmpty()) return onDone(null)
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.updateFeed(feedId, patch)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                onDone(op.error)
                return@launch
            }
            val updated = op.value
            _state.update { st ->
                st.copy(
                    feedBusy = false,
                    feeds = if (updated != null) st.feeds.map { if (it.id == feedId) updated else it } else st.feeds,
                )
            }
            loadFeeds(silent = true)
            onDone(null)
        }
    }

    /** `PUT /feeds/listener` (owner-only). Error detail verbatim (e.g. 403 "…answers the dashboard's owner only"). */
    fun saveFeedListener(
        enabled: Boolean,
        port: Int,
        bind: String,
        onDone: (String?) -> Unit = {},
    ) {
        val e = extras ?: return onDone("Inbox isn't available on this host.")
        if (!e.has("feeds")) return onDone("Inbox isn't available on this host.")
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.saveFeedListener(enabled = enabled, port = port, bind = bind)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                onDone(op.error)
                return@launch
            }
            val listener = op.value
            _state.update { st ->
                st.copy(feedBusy = false, feedListener = listener ?: st.feedListener)
            }
            loadFeeds(silent = true)
            onDone(null)
        }
    }

    /**
     * `POST /feeds/{id}/rotate` — hands the rotated feed (with its new token) to [onDone] once,
     * never stored elsewhere or logged; error detail verbatim.
     */
    fun rotateFeed(feedId: String, keepOld: Boolean, onDone: (Feed?, String?) -> Unit = { _, _ -> }) {
        val e = extras ?: return onDone(null, "Inbox isn't available on this host.")
        if (!e.has("feeds")) return onDone(null, "Inbox isn't available on this host.")
        viewModelScope.launch {
            _state.update { it.copy(feedBusy = true, feedError = null) }
            val op = e.rotateFeed(feedId, keepOld)
            if (op.error != null) {
                _state.update { it.copy(feedBusy = false, feedError = op.error) }
                onDone(null, op.error)
                return@launch
            }
            val updated = op.value
            _state.update { st ->
                st.copy(
                    feedBusy = false,
                    feeds = if (updated != null) st.feeds.map { if (it.id == feedId) updated else it } else st.feeds,
                )
            }
            loadFeeds(silent = true)
            onDone(updated, null)
        }
    }

    // ======================================================================
    // Bots Home / Bot Chat (docs/CONTRACT_BOTS.md)
    // Bots are Hermes profiles: roster from RPC profiles.list, canonical chat = the
    // profile's one session titled exactly "Bot Chat" (lookup → adopt/create → resume with
    // "profile"). Workstreams / holds / policy / waiting / profiles-plugin are conduit_push
    // REST calls on ConduitExtras, capability-gated; per-bot 404 Plugin not found is a normal
    // "plugin off for that bot" state and shows as unavailable instead of an error.
    // ======================================================================

    fun openBots() {
        _state.update { it.copy(showBots = true, botsError = null, botNotice = null, botOpError = null) }
        loadBotRoster()
        startBotsPolling()
    }

    fun closeBots() {
        stopBotsPolling()
        _state.update {
            it.copy(
                showBots = false, botOverviewName = null, botDetails = null, botWork = null,
                botHolds = null, botPolicy = null, botPlugin = null, botOpError = null,
                botDeleteTarget = null, botNotice = null, botsAdvanced = BotWorkSettingsUi(),
            )
        }
    }

    fun setBotsView(v: String) = _state.update { it.copy(botsView = if (v == "list") "list" else "grid") }

    fun clearBotNotice() = _state.update { it.copy(botNotice = null, botOpError = null) }

    /** `profiles.list` → roster. Missing method (-32601) hides Bot Mode (`botsSupported=false`). */
    fun loadBotRoster(silent: Boolean = false) {
        val client = rpc ?: return
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(botsLoading = true, botsError = null) }
            try {
                val res = client.call("profiles.list", buildJsonObject { }, timeoutMs = 45_000).jsonObject
                val roster = parseBotRoster(res)
                if (roster == null) {
                    _state.update { it.copy(botsLoading = false, botsError = "Unexpected answer from the host") }
                    return@launch
                }
                _state.update { it.copy(bots = roster, botsLoading = false, botsError = null, botsSupported = true) }
                WidgetCache.saveBots(getApplication(), WidgetCache.botsDataFromRoster(roster))
                BotsWidgetProvider.refresh(getApplication())
                loadBotAvatars()
                loadBotPreviews(roster)
                if (_state.value.showBots || _state.value.botOverviewName != null) refreshBotStatuses()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "profiles.list failed"
                if (isMissingMethodError(msg)) {
                    _state.update { it.copy(botsLoading = false, botsSupported = false, showBots = false) }
                } else {
                    _state.update {
                        it.copy(
                            botsLoading = false,
                            botsError = if (silent) it.botsError else "Couldn't load bots: " + msg,
                        )
                    }
                }
            }
        }
    }

    /** Avatars (`profiles.get_asset name, asset:"avatar"`) for visible bots, once per connection. */
    private fun loadBotAvatars() {
        val client = rpc ?: return
        val targets = _state.value.bots
            .filter { it.hasAvatar && !it.isHidden && !it.isDefault }
            .map { it.name }
            .filter { botAvatarTried.add(it) }
            .take(24)
        if (targets.isEmpty()) return
        viewModelScope.launch {
            for (name in targets) {
                try {
                    val res = client.call("profiles.get_asset", buildJsonObject {
                        put("name", name)
                        put("asset", "avatar")
                    }, timeoutMs = 15_000).jsonObject
                    if (res.bool("found") == true) {
                        val data = res.str("data") ?: continue
                        if (data.startsWith("data:")) {
                            _state.update { it.copy(botAvatars = it.botAvatars + (name to data)) }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** `latest-preview` for each bot's canonical chat id (idle subtitle, cap `latest-preview`). */
    private fun loadBotPreviews(roster: List<BotProfile>) {
        val ex = extras ?: return
        if (!ex.has("latest-preview")) return
        val known = _state.value.previews.keys
        val want = roster.mapNotNull { it.canonicalSessionId }.filter { it !in known }.take(60)
        if (want.isEmpty()) return
        viewModelScope.launch {
            val got = ex.latestPreviews(want) ?: return@launch
            if (got.isEmpty()) return@launch
            _state.update { it.copy(previews = it.previews + got) }
        }
    }

    /** Per-bot Bots Home status: `/workstreams` counts + `/waiting` count + `/live-steps` "replying". */
    private fun refreshBotStatuses() {
        val ex = extras ?: return
        val canWork = ex.has("bot-workstreams") && ex.available
        val canWait = ex.has("waiting-list") && ex.available
        val canSteps = ex.has("live-steps") && ex.available
        if (!canWork && !canWait && !canSteps) return
        val bots = _state.value.bots.filter { !it.isHidden }
        if (bots.isEmpty()) return
        viewModelScope.launch {
            val out = LinkedHashMap<String, BotStatus>()
            for (b in bots) {
                if (!_state.value.showBots && _state.value.botOverviewName == null) break
                val work = if (canWork) ex.botWorkstreams(b.name) else null
                val waiting = if (canWait) ex.botWaitingCount(b.name) else null
                val replying = if (canSteps) botReplyingLabel(ex.botLiveSteps(b.name)) else null
                out[b.name] = botStatusFrom(work, waiting ?: 0, replying)
            }
            if (out.isNotEmpty()) _state.update { it.copy(botStatuses = it.botStatuses + out) }
        }
    }

    private fun startBotsPolling() {
        botsPollJob?.cancel()
        botsPollJob = viewModelScope.launch {
            while (isActive) {
                delay(20_000)
                val st = _state.value
                if (!st.showBots || !st.connected || !st.botsSupported) break
                if (!inForeground) continue
                loadBotRoster(silent = true)
                st.botOverviewName?.let { name ->
                    st.bots.firstOrNull { it.name == name }?.let { b -> loadBotOverviewWork(b) }
                }
            }
        }
    }

    private fun stopBotsPolling() {
        botsPollJob?.cancel()
        botsPollJob = null
    }

    // ---- canonical Bot Chat open (§3) ----

    private suspend fun lookupBotChat(client: HermesRpc, name: String): List<BotChatLookupRow> {
        val res = client.call("session.list", buildJsonObject {
            put("profile", name)
            put("title", BOT_CHAT_TITLE)
            put("limit", 200)
            put("include_hidden", true)
        }, timeoutMs = 30_000).jsonObject
        return parseBotChatLookup(res)
            ?: throw IllegalStateException("The host answered the Bot Chat lookup in an unexpected shape")
    }

    /** Tap on a bot: identity lookup → open confirmed row, refuse unconfirmed absence, or create. */
    fun openBotChat(bot: BotProfile) {
        val client = rpc ?: return
        if (botOpenFlight != null) return
        botOpenFlight = bot.name
        _state.update { it.copy(botNotice = null, botOpError = null) }
        viewModelScope.launch {
            try {
                val rows = lookupBotChat(client, bot.name)
                when (val r = resolveBotChat(rows, bot.canonicalSessionId)) {
                    is BotChatResolution.UnconfirmedAbsence -> _state.update {
                        it.copy(botNotice = "Couldn't confirm " + bot.displayLabel + "'s Bot Chat — tap again to retry.")
                    }
                    is BotChatResolution.OpenExisting -> openBotChatSession(bot, r.registryId, r.resumeId)
                    is BotChatResolution.Create -> createBotChatSessionFor(client, bot)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(botNotice = "Couldn't open " + bot.displayLabel + "'s Bot Chat: " + (e.message ?: "error"))
                }
            } finally {
                botOpenFlight = null
            }
        }
    }

    /** Create the forever chat only after confirmed absence, then title it "Bot Chat" eagerly (§3.3). */
    private suspend fun createBotChatSessionFor(client: HermesRpc, bot: BotProfile) {
        val authority = client.sessionAuthority.value
        fun baseParams() = buildJsonObject {
            put("profile", bot.name)
            put("title", BOT_CHAT_TITLE)
            put("hidden", true)
            put("follow_profile_config", true)
        }
        fun authorityParams() = buildJsonObject {
            put("profile", bot.name)
            put("title", BOT_CHAT_TITLE)
            put("hidden", true)
            put("follow_profile_config", true)
            put("source", "gui")
            put("request_id", UUID.randomUUID().toString())
        }
        fun legacyParams() = buildJsonObject {
            put("profile", bot.name)
            put("title", BOT_CHAT_TITLE)
            put("hidden", true)
            put("follow_profile_config", true)
            put("cols", 96)
            put("source", "desktop")
        }
        val created = try {
            try {
                client.call("session.create", if (authority) authorityParams() else legacyParams(), timeoutMs = 45_000).jsonObject
            } catch (e: Exception) {
                if (!authority && isShapeRefusal(e)) {
                    // Older/newer gateways want the authority shape (source gui + request_id).
                    client.call("session.create", authorityParams(), timeoutMs = 45_000).jsonObject
                } else throw e
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isBotChatTitleCollision(e)) {
                adoptWinningBotChat(client, bot)
                return
            }
            throw e
        }
        val sid = created.str("session_id")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("session.create returned no session id")
        val stored = listOf("stored_session_id", "storedSessionId", "session_key")
            .mapNotNull { created.str(it)?.trim() }.firstOrNull { it.isNotEmpty() }
        // Eager title materializes the lazy hidden row before any open (adopt-before-mint on collision).
        try {
            if (client.sessionAuthority.value) {
                authorityMutate(client, sid, "rename", buildJsonObject { put("title", BOT_CHAT_TITLE) }, profile = bot.name)
            } else {
                try {
                    client.call("session.title", JsonObject(baseParams() + mapOf(
                        "session_id" to JsonPrimitive(sid),
                        "title" to JsonPrimitive(BOT_CHAT_TITLE),
                    )), timeoutMs = 30_000)
                } catch (e: Exception) {
                    if (isShapeRefusal(e)) {
                        authorityMutate(client, sid, "rename", buildJsonObject { put("title", BOT_CHAT_TITLE) }, profile = bot.name)
                    } else throw e
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isBotChatTitleCollision(e)) {
                adoptWinningBotChat(client, bot)
                return
            }
            throw e
        }
        sessionProfiles[sid] = bot.name
        if (stored == null) {
            // No stored id named: the lookup just landed on the titled chat; open the winner.
            adoptWinningBotChat(client, bot)
            return
        }
        sessionProfiles[stored] = bot.name
        openBotChatSession(bot, registryId = stored, resumeId = stored)
    }

    private suspend fun adoptWinningBotChat(client: HermesRpc, bot: BotProfile) {
        val rows = lookupBotChat(client, bot.name)
        when (val r = resolveBotChat(rows, bot.canonicalSessionId)) {
            is BotChatResolution.OpenExisting -> openBotChatSession(bot, r.registryId, r.resumeId)
            else -> _state.update {
                it.copy(botNotice = "Couldn't confirm " + bot.displayLabel + "'s Bot Chat — tap again to retry.")
            }
        }
    }

    private fun openBotChatSession(bot: BotProfile, registryId: String, resumeId: String) {
        sessionProfiles[resumeId] = bot.name
        if (registryId.isNotBlank()) sessionProfiles[registryId] = bot.name
        stopBotsPolling()
        _state.update { it.copy(showBots = false, botOverviewName = null, botNotice = null) }
        openSession(SessionRow(id = resumeId, title = bot.displayLabel), profile = bot.name, label = bot.displayLabel)
    }

    // ---- bot overview (§4): details, work, holds, policy, plugin state ----

    fun openBotOverview(bot: BotProfile) {
        _state.update {
            it.copy(
                botOverviewName = bot.name, botDetails = null, botWork = null, botHolds = null,
                botPolicy = null, botPlugin = null, botOpError = null, botDeleteTarget = null,
                botDetailsLoading = true, botWorkLoading = true, botHoldsLoading = true,
                botPolicyLoading = true,
                botsAdvanced = it.botsAdvanced.copy(
                    editTarget = null, editBusy = false, workBusyRef = null, workSettings = null,
                    workSettingsLoading = true, workSettingsBusy = false, holdBusyId = null,
                    policyBusy = false,
                ),
            )
        }
        loadBotDetails(bot.name)
        loadBotOverviewWork(bot)
        loadBotHolds(bot)
        loadBotPolicy()
        loadBotPlugin(bot.name)
        loadBotWorkSettings()
    }

    fun closeBotOverview() {
        _state.update {
            it.copy(
                botOverviewName = null, botDetails = null, botDetailsLoading = false, botWork = null,
                botWorkLoading = false, botHolds = null, botHoldsLoading = false, botPolicy = null,
                botPolicyLoading = false, botPlugin = null, botPluginBusy = false, botDeleteTarget = null,
                botOpError = null, botsAdvanced = BotWorkSettingsUi(),
            )
        }
    }

    fun refreshBotOverview() {
        val name = _state.value.botOverviewName ?: return
        val bot = _state.value.bots.firstOrNull { it.name == name } ?: return
        _state.update { it.copy(botDetailsLoading = true, botWorkLoading = true, botHoldsLoading = true, botPolicyLoading = true) }
        loadBotDetails(name)
        loadBotOverviewWork(bot)
        loadBotHolds(bot)
        loadBotPolicy()
        loadBotPlugin(name)
        loadBotWorkSettings()
    }

    private fun loadBotDetails(name: String) {
        val client = rpc ?: return
        viewModelScope.launch {
            try {
                val res = client.call("profiles.describe", buildJsonObject { put("name", name) }, timeoutMs = 45_000).jsonObject
                if (_state.value.botOverviewName != name) return@launch
                _state.update { it.copy(botDetails = parseBotDetails(res), botDetailsLoading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_state.value.botOverviewName == name) _state.update { it.copy(botDetailsLoading = false) }
            }
        }
    }

    private fun loadBotOverviewWork(bot: BotProfile) {
        val ex = extras ?: run {
            _state.update { it.copy(botWorkLoading = false) }
            return
        }
        if (!ex.has("bot-workstreams")) {
            _state.update { it.copy(botWorkLoading = false, botWork = null) }
            return
        }
        viewModelScope.launch {
            val snap = ex.botWorkstreams(bot.name)
            if (_state.value.botOverviewName != bot.name) return@launch
            val prev = _state.value.botStatuses[bot.name]
            _state.update {
                it.copy(
                    botWork = snap,
                    botWorkLoading = false,
                    botStatuses = it.botStatuses + (bot.name to botStatusFrom(snap, prev?.waiting ?: 0, prev?.replying)),
                )
            }
        }
    }

    private fun loadBotHolds(bot: BotProfile) {
        val ex = extras ?: run {
            _state.update { it.copy(botHoldsLoading = false) }
            return
        }
        if (!ex.has("bot-directory")) {
            _state.update { it.copy(botHoldsLoading = false, botHolds = null) }
            return
        }
        viewModelScope.launch {
            val holds = ex.botHolds(bot.name)
            if (_state.value.botOverviewName != bot.name) return@launch
            _state.update { it.copy(botHolds = holds, botHoldsLoading = false) }
        }
    }

    private fun loadBotPolicy() {
        val ex = extras ?: run {
            _state.update { it.copy(botPolicyLoading = false) }
            return
        }
        if (!ex.has("bot-directory")) {
            _state.update { it.copy(botPolicyLoading = false, botPolicy = null) }
            return
        }
        viewModelScope.launch {
            val policy = ex.botPolicy()
            if (_state.value.botOverviewName == null) return@launch
            _state.update { it.copy(botPolicy = policy, botPolicyLoading = false) }
        }
    }

    private fun loadBotPlugin(name: String) {
        val ex = extras
        if (ex == null || !ex.has("bot-plugin")) {
            _state.update { it.copy(botPlugin = null) }
            return
        }
        viewModelScope.launch {
            val st = ex.botPluginState(name)
            if (_state.value.botOverviewName != name) return@launch
            _state.update { it.copy(botPlugin = st) }
        }
    }

    /** Refresh work settings from the host (Work settings dialog opens). */
    fun reloadBotWorkSettings() = loadBotWorkSettings()

    private fun loadBotWorkSettings() {
        val ex = extras
        val name = _state.value.botOverviewName ?: return
        if (ex == null || !ex.has("bot-work-settings")) {
            _state.update { it.copy(botsAdvanced = it.botsAdvanced.copy(workSettings = null, workSettingsLoading = false)) }
            return
        }
        _state.update { it.copy(botsAdvanced = it.botsAdvanced.copy(workSettingsLoading = true)) }
        viewModelScope.launch {
            val st = ex.botWorkSettings(name)
            if (_state.value.botOverviewName != name) return@launch
            _state.update { it.copy(botsAdvanced = it.botsAdvanced.copy(workSettings = st, workSettingsLoading = false)) }
        }
    }

    /** Turn the bot's own Conduit plugin on (POST /profiles/plugin, 100 s client timeout). */
    fun turnOnBotPlugin(name: String) {
        val ex = extras ?: return
        if (!ex.has("bot-plugin") || _state.value.botPluginBusy) return
        viewModelScope.launch {
            _state.update { it.copy(botPluginBusy = true, botOpError = null) }
            val op = ex.botTurnOnPlugin(name)
            _state.update {
                it.copy(
                    botPluginBusy = false,
                    botPlugin = op.value ?: it.botPlugin,
                    botOpError = op.error?.let { e -> "Couldn't turn the plugin on: $e" },
                )
            }
            if (op.value != null) {
                loadBotRoster(silent = true)
                refreshBotStatuses()
            }
        }
    }

    // ---- create / delete (§9) ----

    /** `profiles.create` with the slug derived from [typedName]; model pin needs provider + model. */
    fun createBot(typedName: String, description: String, provider: String, model: String) {
        val client = rpc ?: return
        val slug = BotSlug.slug(typedName)
        if (!BotSlug.isValid(slug)) {
            _state.update { it.copy(botOpError = "That name doesn't make a valid bot id (needs a letter or digit).") }
            return
        }
        if (_state.value.botBusy) return
        viewModelScope.launch {
            _state.update { it.copy(botBusy = true, botOpError = null, botNotice = null) }
            try {
                val pr = provider.trim()
                val md = model.trim()
                val pinsModel = pr.isNotEmpty() && md.isNotEmpty()
                val params = buildJsonObject {
                    put("name", slug)
                    put("description", description.trim())
                    if (pinsModel) {
                        put("provider", pr)
                        put("model", md)
                    }
                }
                val res = client.call("profiles.create", params, timeoutMs = 60_000).jsonObject
                val modelSet = res.bool("model_set") ?: true
                var notice = "Created " + slug
                if (pinsModel && !modelSet) notice += " (the model pin didn't apply)"
                _state.update { it.copy(botBusy = false, botNotice = notice) }
                loadBotRoster()
                // Fresh profiles start with the Conduit plugin off; turn it on when the host can.
                val ex = extras
                if (ex?.has("bot-plugin") == true) {
                    launch {
                        val op = ex.botTurnOnPlugin(slug)
                        if (op.error != null) {
                            _state.update { it.copy(botNotice = (it.botNotice ?: "Created $slug") + " · plugin: " + op.error) }
                        } else if (op.value != null) {
                            _state.update { it.copy(botNotice = (it.botNotice ?: "Created $slug") + " · Conduit plugin on") }
                        }
                        loadBotRoster(silent = true)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(botBusy = false, botOpError = "Couldn't create the bot: " + (e.message ?: "error"))
                }
            }
        }
    }

    fun askDeleteBot(bot: BotProfile) = _state.update { it.copy(botDeleteTarget = bot) }

    fun cancelDeleteBot() = _state.update { it.copy(botDeleteTarget = null) }

    /** `DELETE /api/profiles/{name}` (dashboard route, 30 s timeout); never for the default profile. */
    fun deleteBot(bot: BotProfile) {
        val api = this.api ?: return
        if (!bot.isDeletable) return
        viewModelScope.launch {
            _state.update { it.copy(botDeleteTarget = null, botBusy = true, botOpError = null, botNotice = null) }
            try {
                api.delete("/api/profiles/" + android.net.Uri.encode(bot.name), timeoutMs = 30_000)
                _state.update {
                    it.copy(
                        botBusy = false,
                        botNotice = "Deleted " + bot.displayLabel,
                        bots = it.bots.filterNot { b -> b.name == bot.name },
                    )
                }
                if (_state.value.botOverviewName == bot.name) closeBotOverview()
                loadBotRoster()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: app.hermesconduit.net.ApiException) {
                _state.update {
                    it.copy(botBusy = false, botOpError = "Could not delete " + bot.displayLabel + ": " + app.hermesconduit.net.apiErrorDetail(e))
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(botBusy = false, botOpError = "Could not delete " + bot.displayLabel + ": " + (e.message ?: "error"))
                }
            }
        }
    }

    // ---- advanced bot management (§9): edit, duplicate, avatar ----

    fun openBotEdit(bot: BotProfile) {
        _state.update {
            it.copy(botOpError = null, botsAdvanced = it.botsAdvanced.copy(editTarget = bot, editBusy = false))
        }
    }

    fun closeBotEdit() {
        _state.update {
            it.copy(botOpError = null, botsAdvanced = it.botsAdvanced.copy(editTarget = null, editBusy = false))
        }
    }

    /**
     * `profiles.configure` (contract §9.3): only changed sections. [title] non-null edits
     * `ui_meta.hermes-bots.title` with the roster's CAS revision; capability lists are sent only
     * when non-null (the UI sends null when the user left that section unchanged).
     */
    fun saveBotEdit(
        bot: BotProfile,
        title: String,
        description: String,
        soul: String,
        provider: String,
        model: String,
        disabledSkills: List<String>?,
        enabledToolsets: List<String>?,
        enabledMcpServers: List<String>?,
    ) {
        val client = rpc ?: return
        if (_state.value.botsAdvanced.editBusy) return
        val d = _state.value.botDetails ?: BotDetails(name = bot.name, description = bot.description)
        val pr = provider.trim()
        val md = model.trim()
        if (pr.isEmpty() != md.isEmpty()) {
            _state.update { it.copy(botOpError = "Set both provider and model, or leave both empty to inherit.") }
            return
        }
        var changed = false
        val titleChanged = title.trim() != (bot.botTitle ?: "").trim()
        val params = buildJsonObject {
            put("name", bot.name)
            if (description != d.description) { put("description", description); changed = true }
            if (soul != d.soul) { put("soul", soul); changed = true }
            if (pr != d.modelProvider.trim() || md != d.modelDefault.trim()) {
                put("provider", pr)
                put("model", md)
                changed = true
            }
            if (disabledSkills != null) {
                put("disabled_skills", buildJsonArray { for (s in disabledSkills.distinct()) add(JsonPrimitive(s)) })
                changed = true
            }
            if (enabledToolsets != null) {
                put("enabled_toolsets", buildJsonArray { for (t in enabledToolsets.distinct()) add(JsonPrimitive(t)) })
                changed = true
            }
            if (enabledMcpServers != null) {
                put("enabled_mcp_servers", buildJsonArray { for (m in enabledMcpServers.distinct()) add(JsonPrimitive(m)) })
                changed = true
            }
            if (titleChanged) {
                val meta = LinkedHashMap<String, JsonElement>()
                bot.uiMeta?.obj("hermes-bots")?.let { meta.putAll(it) }
                meta.remove("image"); meta.remove("pet"); meta.remove("chat")
                meta["title"] = JsonPrimitive(title.trim())
                val ui = LinkedHashMap<String, JsonElement>()
                bot.uiMeta?.forEach { (k, v) -> if (k != "hermes-bots") ui[k] = v }
                ui["hermes-bots"] = JsonObject(meta)
                put("ui_meta", JsonObject(ui))
                put("ui_meta_expected_revisions", buildJsonObject { put("hermes-bots", bot.metaRevision ?: 0) })
                changed = true
            }
        }
        if (!changed) {
            closeBotEdit()
            _state.update { it.copy(botNotice = "No changes to save") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(botsAdvanced = it.botsAdvanced.copy(editBusy = true), botOpError = null) }
            try {
                val res = client.call("profiles.configure", params, timeoutMs = 45_000).jsonObject
                if (res.bool("confirm_required") == true) {
                    val msg = res.str("confirm_message") ?: res.str("warning")
                        ?: "The host wants confirmation for that model change."
                    _state.update {
                        it.copy(botsAdvanced = it.botsAdvanced.copy(editBusy = false), botOpError = msg)
                    }
                    return@launch
                }
                val applied = res.obj("applied")
                var notice = "Saved " + bot.displayLabel
                if (applied == null) {
                    notice = "The host accepted the change but didn't confirm what applied (older gateway)."
                } else {
                    val conflicts = applied.obj("ui_meta_conflicts")
                    if (conflicts != null && conflicts.isNotEmpty()) {
                        _state.update {
                            it.copy(
                                botsAdvanced = it.botsAdvanced.copy(editBusy = false),
                                botOpError = "Title changed elsewhere — refresh and try again.",
                            )
                        }
                        return@launch
                    }
                    if (titleChanged && applied.bool("ui_meta") == false) {
                        _state.update {
                            it.copy(
                                botsAdvanced = it.botsAdvanced.copy(editBusy = false),
                                botOpError = "The host didn't apply the title change.",
                            )
                        }
                        return@launch
                    }
                }
                _state.update {
                    it.copy(
                        botsAdvanced = it.botsAdvanced.copy(editTarget = null, editBusy = false),
                        botNotice = notice, botOpError = null,
                    )
                }
                loadBotDetails(bot.name)
                loadBotRoster(silent = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        botsAdvanced = it.botsAdvanced.copy(editBusy = false),
                        botOpError = "Couldn't save " + bot.displayLabel + ": " + (e.message ?: "error"),
                    )
                }
            }
        }
    }

    /** Duplicate (§9.1): `profiles.create {name: <name>-N, clone_from, description}`, then copy ui_meta. */
    fun duplicateBot(bot: BotProfile) {
        val client = rpc ?: return
        if (_state.value.botBusy) return
        viewModelScope.launch {
            _state.update { it.copy(botBusy = true, botOpError = null, botNotice = null) }
            try {
                val used = _state.value.bots.map { it.name }.toSet()
                var suffix = 2
                var slug = ""
                while (suffix < 100) {
                    val tail = "-" + suffix
                    val base = bot.name.take(64 - tail.length).trimEnd('-', '_')
                    val cand = base + tail
                    if (cand !in used) { slug = cand; break }
                    suffix++
                }
                if (slug.isEmpty()) throw IllegalStateException("No free name for a copy")
                val create = buildJsonObject {
                    put("name", slug)
                    put("clone_from", bot.name)
                    put("description", bot.description)
                }
                val res = client.call("profiles.create", create, timeoutMs = 60_000).jsonObject
                var notice = "Duplicated as " + slug
                if (res.bool("model_set") == false) notice += " (the model pin didn't apply)"
                val meta = LinkedHashMap<String, JsonElement>()
                bot.uiMeta?.obj("hermes-bots")?.let { meta.putAll(it) }
                meta.remove("created"); meta.remove("hidden"); meta.remove("pinned")
                meta.remove("chat"); meta.remove("image"); meta.remove("pet")
                meta["title"] = JsonPrimitive(
                    (bot.botTitle?.trim()?.takeIf { it.isNotEmpty() } ?: bot.displayLabel) + " (copy)"
                )
                val ui = LinkedHashMap<String, JsonElement>()
                bot.uiMeta?.forEach { (k, v) -> if (k != "hermes-bots") ui[k] = v }
                ui["hermes-bots"] = JsonObject(meta)
                try {
                    client.call("profiles.configure", buildJsonObject {
                        put("name", slug)
                        put("ui_meta", JsonObject(ui))
                        put("ui_meta_expected_revisions", buildJsonObject { put("hermes-bots", 0) })
                    }, timeoutMs = 45_000)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice += " (its look wasn't copied)"
                }
                _state.update { it.copy(botBusy = false, botNotice = notice) }
                loadBotRoster()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        botBusy = false,
                        botOpError = "Couldn't duplicate " + bot.displayLabel + ": " + (e.message ?: "error"),
                    )
                }
            }
        }
    }

    /** Center-crop to 256×256 PNG, base64 data URL (§9.4: ≤2 MB). Runs on an IO thread. */
    private fun botAvatarDataUrl(bytes: ByteArray): String? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        var minSide = minOf(bounds.outWidth, bounds.outHeight)
        while (minSide / (sample * 2) >= 512) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val src = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val edge = minOf(src.width, src.height)
        val left = (src.width - edge) / 2
        val top = (src.height - edge) / 2
        val out = android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
        )
        canvas.drawBitmap(
            src,
            android.graphics.Rect(left, top, left + edge, top + edge),
            android.graphics.Rect(0, 0, 256, 256),
            paint,
        )
        src.recycle()
        val bos = java.io.ByteArrayOutputStream()
        out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos)
        out.recycle()
        val png = bos.toByteArray()
        if (png.isEmpty() || png.size > 2_000_000) return null
        return "data:image/png;base64," + android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)
    }

    /** `profiles.set_asset {name, asset:"avatar", data}` from picked image bytes (§9.4). */
    fun setBotAvatar(name: String, bytes: ByteArray) {
        val client = rpc ?: return
        if (_state.value.botsAdvanced.avatarBusy || bytes.isEmpty()) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    botsAdvanced = it.botsAdvanced.copy(avatarBusy = true),
                    botOpError = null, botNotice = null,
                )
            }
            try {
                val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { botAvatarDataUrl(bytes) }
                    ?: throw IllegalStateException("Couldn't read that image (use a PNG or JPEG under 2 MB)")
                client.call("profiles.set_asset", buildJsonObject {
                    put("name", name)
                    put("asset", "avatar")
                    put("data", url)
                }, timeoutMs = 30_000)
                _state.update { st ->
                    st.copy(
                        bots = st.bots.map { b -> if (b.name == name) b.copy(hasAvatar = true) else b },
                        botAvatars = st.botAvatars + (name to url),
                        botsAdvanced = st.botsAdvanced.copy(avatarBusy = false),
                        botNotice = "Avatar updated",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        botsAdvanced = it.botsAdvanced.copy(avatarBusy = false),
                        botOpError = "Couldn't set the avatar: " + (e.message ?: "error"),
                    )
                }
            }
        }
    }

    /** `profiles.set_asset {name, asset:"avatar", clear:true}`. */
    fun clearBotAvatar(name: String) {
        val client = rpc ?: return
        if (_state.value.botsAdvanced.avatarBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    botsAdvanced = it.botsAdvanced.copy(avatarBusy = true),
                    botOpError = null, botNotice = null,
                )
            }
            try {
                client.call("profiles.set_asset", buildJsonObject {
                    put("name", name)
                    put("asset", "avatar")
                    put("clear", true)
                }, timeoutMs = 30_000)
                _state.update { st ->
                    st.copy(
                        bots = st.bots.map { b -> if (b.name == name) b.copy(hasAvatar = false) else b },
                        botAvatars = st.botAvatars - name,
                        botsAdvanced = st.botsAdvanced.copy(avatarBusy = false),
                        botNotice = "Avatar removed",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        botsAdvanced = it.botsAdvanced.copy(avatarBusy = false),
                        botOpError = "Couldn't remove the avatar: " + (e.message ?: "error"),
                    )
                }
            }
        }
    }

    // ---- work actions + settings (§5.2, §5.3) ----

    /** `POST /workstreams/{ref}/{action}`; send/approve/deny/answer carry their body field. */
    fun botWorkAction(
        ref: String,
        action: String,
        text: String? = null,
        requestId: String? = null,
        choice: String? = null,
    ) {
        val ex = extras ?: return
        val name = _state.value.botOverviewName ?: return
        if (_state.value.botsAdvanced.workBusyRef != null) return
        if (action == "send" && (text ?: "").isBlank()) {
            _state.update { it.copy(botOpError = "Write what to send to " + ref + ".") }
            return
        }
        if (action == "answer" && (choice ?: "").isBlank()) {
            _state.update { it.copy(botOpError = "Write an answer for " + ref + ".") }
            return
        }
        val body = buildJsonObject {
            when (action) {
                "send" -> put("text", text?.trim() ?: "")
                "approve", "deny" -> if (!requestId.isNullOrBlank()) put("request_id", requestId)
                "answer" -> put("choice", choice?.trim() ?: "")
            }
        }
        viewModelScope.launch {
            _state.update {
                it.copy(botsAdvanced = it.botsAdvanced.copy(workBusyRef = ref), botOpError = null)
            }
            val op = ex.botWorkAction(name, ref, action, body)
            _state.update { st ->
                st.copy(
                    botsAdvanced = st.botsAdvanced.copy(workBusyRef = null),
                    botOpError = op.error?.let { "Couldn't $action $ref: $it" },
                    botNotice = if (op.error == null) "Done: $ref $action" else st.botNotice,
                )
            }
            if (op.error == null) {
                _state.value.bots.firstOrNull { it.name == name }?.let { loadBotOverviewWork(it) }
            }
        }
    }

    /** `POST /workstreams/settings` — subset of policy/max_running/after_restart/… */
    fun saveBotWorkSettings(patch: JsonObject) {
        val ex = extras ?: return
        val name = _state.value.botOverviewName ?: return
        if (_state.value.botsAdvanced.workSettingsBusy) return
        if (patch.isEmpty()) return
        viewModelScope.launch {
            _state.update {
                it.copy(botsAdvanced = it.botsAdvanced.copy(workSettingsBusy = true), botOpError = null)
            }
            val op = ex.saveBotWorkSettings(name, patch)
            _state.update { st ->
                st.copy(
                    botsAdvanced = st.botsAdvanced.copy(
                        workSettingsBusy = false,
                        workSettings = op.value ?: st.botsAdvanced.workSettings,
                    ),
                    botOpError = op.error?.let { "Couldn't save work settings: $it" },
                    botNotice = if (op.error == null) "Work settings saved" else st.botNotice,
                )
            }
            if (op.error == null) {
                _state.value.bots.firstOrNull { it.name == name }?.let { loadBotOverviewWork(it) }
                refreshBotStatuses()
            }
        }
    }

    // ---- holds + directory policy edits (§6.2-§6.5) ----

    fun removeBotHold(entryId: String) {
        val ex = extras ?: return
        val name = _state.value.botOverviewName ?: return
        if (entryId.isBlank() || _state.value.botsAdvanced.holdBusyId != null) return
        viewModelScope.launch {
            _state.update {
                it.copy(botsAdvanced = it.botsAdvanced.copy(holdBusyId = entryId), botOpError = null)
            }
            val op = ex.removeBotHold(name, entryId)
            _state.update { st ->
                st.copy(
                    botHolds = if (op.error == null) st.botHolds?.let { h ->
                        h.copy(entries = h.entries.filterNot { it.id == entryId })
                    } else st.botHolds,
                    botsAdvanced = st.botsAdvanced.copy(holdBusyId = null),
                    botOpError = op.error?.let { "Couldn't remove that hold: $it" },
                    botNotice = if (op.error == null) "Hold removed" else st.botNotice,
                )
            }
        }
    }

    fun setBotHoldVisibility(entryId: String, level: String, bots: List<String>) {
        val ex = extras ?: return
        val name = _state.value.botOverviewName ?: return
        if (entryId.isBlank() || _state.value.botsAdvanced.holdBusyId != null) return
        viewModelScope.launch {
            _state.update {
                it.copy(botsAdvanced = it.botsAdvanced.copy(holdBusyId = entryId), botOpError = null)
            }
            val op = ex.setBotHoldVisibility(name, entryId, level, bots)
            _state.update { st ->
                val entry = op.value
                st.copy(
                    botHolds = if (entry != null) st.botHolds?.let { h ->
                        h.copy(entries = h.entries.map { if (it.id == entry.id) entry else it })
                    } else st.botHolds,
                    botsAdvanced = st.botsAdvanced.copy(holdBusyId = null),
                    botOpError = op.error?.let { "Couldn't change visibility: $it" },
                    botNotice = if (op.error == null) "Visibility updated" else st.botNotice,
                )
            }
        }
    }

    fun saveBotPolicy(category: String, level: String, bots: List<String>) {
        val ex = extras ?: return
        if (category.isBlank() || _state.value.botsAdvanced.policyBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(botsAdvanced = it.botsAdvanced.copy(policyBusy = true), botOpError = null)
            }
            val op = ex.saveBotPolicy(category, level, bots)
            _state.update { st ->
                val saved = op.value
                st.copy(
                    botPolicy = if (saved != null) st.botPolicy?.let { p ->
                        p.copy(categories = p.categories.map { if (it.category == saved.category) saved else it })
                    } else st.botPolicy,
                    botsAdvanced = st.botsAdvanced.copy(policyBusy = false),
                    botOpError = op.error?.let { "Couldn't save policy: $it" },
                    botNotice = if (op.error == null) "Policy saved" else st.botNotice,
                )
            }
        }
    }

    // ======================================================================
    // Group Rooms / Group Chats (docs/CONTRACT_ROOMS.md)
    // Two planes: gateway JSON-RPC `groups.*` (hosted rooms: list/state/log/send/stop/
    // continue/disband/approve/context) and conduit_push REST `/rooms/…` (copies, invites,
    // drafts, approvals, people, choices, leave). Gated on `groups.capabilities` foundation
    // methods + plugin capability strings. No push stream for room logs: poll every 3 s
    // while the room screen is visible and the app is foregrounded; gap → state+tail resync.
    // ======================================================================

    private suspend fun probeGroupCapabilities() {
        val rm = rooms ?: return
        val caps = rm.capabilities()
        _state.update {
            it.copy(rooms = it.rooms.copy(
                groupCapabilities = caps,
                roomsSupported = caps?.foundationSupported == true,
            ))
        }
    }

    /** Can the Rooms entry show at all? Gateway foundation OR any Linked Rooms plugin cap. */
    fun roomsEntryAvailable(state: ConduitUiState = _state.value): Boolean {
        if (state.rooms.roomsSupported) return true
        val caps = state.capabilities
        return listOf("room-invites", "room-copies", "room-approvals", "room-links", "room-leave")
            .any { it in caps }
    }

    fun openRooms() {
        _state.update { it.copy(rooms = it.rooms.copy(showRooms = true, roomsError = null, roomNotice = null)) }
        refreshRooms()
        startRoomsListPolling()
    }

    fun closeRooms() {
        stopRoomsPolling()
        _state.update {
            it.copy(rooms = it.rooms.copy(
                showRooms = false, roomsLoading = false, roomsError = null, roomNotice = null,
                openRoomId = null, openRoom = null, openRoomCopy = null, openRoomKind = "hosted",
                openRoomEvents = emptyList(), openRoomCursor = 0, openRoomDriver = null,
                openRoomContext = null, openRoomPeople = null, openRoomChoices = null,
                openRoomLoading = false, openRoomError = null, openRoomNotice = null,
                openRoomBusy = false, roomSendBusy = false, roomPendingSend = null,
            ))
        }
    }

    fun clearRoomNotice() = _state.update { it.copy(rooms = it.rooms.copy(roomNotice = null, roomsError = null)) }

    fun clearOpenRoomError() = _state.update { it.copy(rooms = it.rooms.copy(openRoomError = null, openRoomNotice = null)) }

    fun refreshRooms() {
        val rm = rooms ?: return
        viewModelScope.launch {
            _state.update { it.copy(rooms = it.rooms.copy(roomsLoading = true, roomsError = null)) }
            var caps = _state.value.rooms.groupCapabilities
            if (caps == null) {
                caps = rm.capabilities()
                _state.update { it.copy(rooms = it.rooms.copy(groupCapabilities = caps, roomsSupported = caps?.foundationSupported == true)) }
            }
            val copies = rm.roomCopies()
            val invites = rm.roomInvites()
            val drafts = rm.roomDrafts()
            val approvals = rm.roomApprovals()
            var roomsList: List<GroupRoom>? = null
            if (caps?.foundationSupported == true) {
                val acc = mutableListOf<GroupRoom>()
                var offset: Int? = null
                var pages = 0
                var gotAny = false
                while (pages < 10) {
                    val page = rm.list(includeDisbanded = false, limit = 100, offset = offset)
                    if (page == null) break
                    gotAny = true
                    acc.addAll(page.rooms)
                    val next = page.nextOffset
                    if (next == null || next <= (offset ?: 0)) break
                    offset = next
                    pages++
                }
                if (gotAny) roomsList = acc.distinctBy { it.roomId }.filter { !it.isDisbanded }
            }
            val pluginAny = copies != null || invites != null || drafts != null || approvals != null
            _state.update { st ->
                st.copy(rooms = st.rooms.copy(
                    roomsLoading = false,
                    groupRooms = roomsList ?: st.rooms.groupRooms,
                    roomCopies = copies ?: st.rooms.roomCopies,
                    roomInvites = invites ?: st.rooms.roomInvites,
                    roomDrafts = drafts?.drafts ?: st.rooms.roomDrafts,
                    roomDraftStartsAvailable = drafts?.startsAvailable ?: st.rooms.roomDraftStartsAvailable,
                    roomApprovals = approvals ?: st.rooms.roomApprovals,
                    roomsError = if (caps?.foundationSupported != true && !pluginAny)
                        "Group Chats aren't available on this host." else null,
                ))
            }
            val cur = _state.value
            if (cur.rooms.openRoomId == null) loadRoomPreviews(cur.rooms.groupRooms)
        }
    }

    /** Latest message snippet per hosted room (cheap `groups.log` tail peek, up to 12 rooms). */
    private suspend fun loadRoomPreviews(roomList: List<GroupRoom>) {
        val rm = rooms ?: return
        val known = _state.value.rooms.roomPreviews
        val targets = roomList.filter { !it.isDisbanded && (it.latestSeq ?: 0) > 0 && it.roomId !in known }.take(12)
        if (targets.isEmpty()) return
        val updates = LinkedHashMap<String, String>()
        for (r in targets) {
            if (_state.value.rooms.openRoomId != null) break
            val latest = r.latestSeq ?: continue
            val page = rm.log(r.roomId, sinceSeq = maxOf(0, latest - 1), limit = 2, includeDisbanded = true)
            if (page.error != null) continue
            val ev = page.value?.events?.lastOrNull { it.isMessage && it.text.isNotBlank() } ?: continue
            val sender = roomSpeakerLabel(ev, r.members)
            val snippet = ev.text.replace('\n', ' ').trim().take(120)
            if (snippet.isNotEmpty()) updates[r.roomId] = "$sender: $snippet"
        }
        if (updates.isNotEmpty()) _state.update { it.copy(rooms = it.rooms.copy(roomPreviews = it.rooms.roomPreviews + updates)) }
    }

    private fun startRoomsListPolling() {
        roomsListPollJob?.cancel()
        roomsListPollJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val st = _state.value
                if (!st.rooms.showRooms || !st.connected) break
                if (!inForeground || st.rooms.roomsLoading || st.rooms.openRoomId != null) continue
                refreshRooms()
            }
        }
    }

    private fun stopRoomPolling() {
        roomPollJob?.cancel()
        roomPollJob = null
    }

    private fun stopRoomsPolling() {
        stopRoomPolling()
        roomsListPollJob?.cancel()
        roomsListPollJob = null
    }

    // ---- open room ----

    private fun isRoomGone(text: String): Boolean {
        val low = text.lowercase()
        return low.contains("4112") || low.contains("4114") ||
            low.contains("room not found") || low.contains("hosted room not found")
    }

    private fun closeRoomSurfaceWithNotice(notice: String) {
        stopRoomPolling()
        _state.update {
            it.copy(rooms = it.rooms.copy(
                openRoomId = null, openRoom = null, openRoomCopy = null, openRoomKind = "hosted",
                openRoomEvents = emptyList(), openRoomCursor = 0, openRoomDriver = null,
                openRoomContext = null, openRoomPeople = null, openRoomChoices = null,
                openRoomLoading = false, openRoomError = null, openRoomNotice = null,
                openRoomBusy = false, roomSendBusy = false, roomPendingSend = null,
                showRooms = true, roomNotice = notice,
            ))
        }
        refreshRooms()
        if (roomsListPollJob?.isActive != true) startRoomsListPolling()
    }

    fun openRoom(room: GroupRoom) {
        _state.update {
            it.copy(rooms = it.rooms.copy(
                openRoomId = room.roomId, openRoom = room, openRoomCopy = null, openRoomKind = "hosted",
                openRoomEvents = emptyList(), openRoomCursor = 0, openRoomDriver = null,
                openRoomContext = null, openRoomPeople = null, openRoomChoices = null,
                openRoomLoading = true, openRoomError = null, openRoomNotice = null,
                openRoomBusy = false, roomSendBusy = false, roomPendingSend = null,
            ))
        }
        loadHostedRoomOpen(room.roomId, silent = false)
        startRoomPolling()
    }

    fun openCopyRoom(copy: RoomCopy) {
        _state.update {
            it.copy(rooms = it.rooms.copy(
                openRoomId = copy.roomId, openRoom = null, openRoomCopy = copy, openRoomKind = "copy",
                openRoomEvents = emptyList(), openRoomCursor = 0, openRoomDriver = null,
                openRoomContext = null, openRoomPeople = null, openRoomChoices = null,
                openRoomLoading = true, openRoomError = null, openRoomNotice = null,
                openRoomBusy = false, roomSendBusy = false, roomPendingSend = null,
            ))
        }
        loadCopyRoomOpen(copy)
        startRoomPolling()
    }

    fun closeRoom() {
        stopRoomPolling()
        _state.update {
            it.copy(rooms = it.rooms.copy(
                openRoomId = null, openRoom = null, openRoomCopy = null, openRoomKind = "hosted",
                openRoomEvents = emptyList(), openRoomCursor = 0, openRoomDriver = null,
                openRoomContext = null, openRoomPeople = null, openRoomChoices = null,
                openRoomLoading = false, openRoomError = null, openRoomNotice = null,
                openRoomBusy = false, roomSendBusy = false, roomPendingSend = null,
            ))
        }
        if (_state.value.rooms.showRooms) refreshRooms()
    }

    private fun loadHostedRoomOpen(roomId: String, silent: Boolean) {
        val rm = rooms ?: return
        viewModelScope.launch {
            if (!silent) _state.update { if (it.rooms.openRoomId == roomId) it.copy(rooms = it.rooms.copy(openRoomLoading = true)) else it }
            val st = rm.state(roomId)
            if (st.error != null) {
                if (isRoomGone(st.error!!)) {
                    closeRoomSurfaceWithNotice("That room is gone.")
                } else {
                    _state.update {
                        if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(openRoomLoading = false, openRoomError = st.error))
                    }
                }
                return@launch
            }
            val stateVal = st.value ?: return@launch
            val room = stateVal.room
            if (room.isDisbanded) {
                closeRoomSurfaceWithNotice("“${room.displayName}” was disbanded.")
                return@launch
            }
            val window = minOf(200, _state.value.rooms.groupCapabilities?.maxLogLimit ?: 500)
            val latest = room.latestSeq ?: 0
            val start = maxOf(0, latest - window)
            val page = rm.log(roomId, sinceSeq = start, limit = window, includeDisbanded = true)
            if (page.error != null) {
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                        openRoom = room,
                        openRoomDriver = stateVal.driverStatus,
                        openRoomContext = stateVal.context,
                        openRoomLoading = false,
                        openRoomError = page.error,
                    ))
                }
                return@launch
            }
            val events = page.value?.events?.filter { it.roomId == roomId }?.sortedBy { it.seq } ?: emptyList()
            val cursor = events.lastOrNull()?.seq ?: page.value?.latestSeq ?: latest
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoom = room,
                    openRoomDriver = stateVal.driverStatus,
                    openRoomContext = stateVal.context,
                    openRoomEvents = events,
                    openRoomCursor = cursor,
                    openRoomLoading = false,
                    openRoomError = null,
                ))
            }
            if (!silent) loadRoomExtras(roomId)
        }
    }

    private fun loadCopyRoomOpen(copy: RoomCopy) {
        val rm = rooms ?: return
        val roomId = copy.roomId
        viewModelScope.launch {
            val latest = copy.latestSeq
            val start = maxOf(0, latest - 200)
            val page = rm.copyLog(roomId, sinceSeq = start, limit = 200)
            if (page == null) {
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                        openRoomLoading = false,
                        openRoomError = "Couldn't load this room's log.",
                    ))
                }
                return@launch
            }
            val events = page.events.filter { it.roomId == roomId }.sortedBy { it.seq }
            val cursor = events.lastOrNull()?.seq ?: page.latestSeq
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomEvents = events,
                    openRoomCursor = cursor,
                    openRoomLoading = false,
                    openRoomError = null,
                ))
            }
            loadRoomExtras(roomId)
        }
    }

    private fun loadRoomExtras(roomId: String) {
        val rm = rooms ?: return
        viewModelScope.launch {
            val people = rm.roomPeople(roomId)
            val choices = rm.roomChoices(roomId)
            val approvals = rm.roomApprovals()
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomPeople = people ?: it.rooms.openRoomPeople,
                    openRoomChoices = choices ?: it.rooms.openRoomChoices,
                    roomApprovals = approvals ?: it.rooms.roomApprovals,
                ))
            }
        }
    }

    private fun startRoomPolling() {
        roomPollJob?.cancel()
        roomPollJob = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(3_000)
                val st = _state.value
                if (!st.connected || st.rooms.openRoomId == null) break
                if (!inForeground || st.rooms.openRoomLoading || st.rooms.openRoomBusy) continue
                tick++
                val id = st.rooms.openRoomId
                if (st.rooms.openRoomKind == "copy") pollCopyRoom(id) else pollHostedRoom(id, tick)
            }
        }
    }

    /** Whether a page of events leaves a hole after [cursor] (mirrors iOS pageSkipsAhead). */
    private fun pageSkipsAhead(events: List<GroupEvent>, cursor: Int, roomId: String): Boolean {
        val seqs = events.filter { it.roomId == roomId && it.seq > cursor }.map { it.seq }.toSortedSet()
        var expected = cursor + 1
        for (seq in seqs) {
            if (seq != expected) return true
            expected++
        }
        return false
    }

    private fun pollHostedRoom(roomId: String, tick: Int) {
        val rm = rooms ?: return
        viewModelScope.launch {
            val st = _state.value
            if (st.rooms.openRoomId != roomId) return@launch
            val limit = minOf(200, st.rooms.groupCapabilities?.maxLogLimit ?: 500)
            val res = rm.log(roomId, sinceSeq = st.rooms.openRoomCursor, limit = limit, includeDisbanded = true)
            if (res.error != null) {
                if (isRoomGone(res.error!!)) closeRoomSurfaceWithNotice("That room is gone.")
                else _state.update { if (it.rooms.openRoomId == roomId) it.copy(rooms = it.rooms.copy(openRoomError = res.error)) else it }
                return@launch
            }
            val page = res.value ?: return@launch
            val cur = _state.value.rooms.openRoomCursor
            if (pageSkipsAhead(page.events, cur, roomId)) {
                // Gap: resync from authoritative state + bounded tail.
                loadHostedRoomOpen(roomId, silent = true)
                return@launch
            }
            val incoming = page.events.filter { it.roomId == roomId && it.seq > cur }
                .sortedBy { it.seq }.distinctBy { it.seq }
            if (incoming.isNotEmpty()) {
                _state.update { s ->
                    if (s.rooms.openRoomId != roomId) s else {
                        val merged = (s.rooms.openRoomEvents + incoming)
                            .distinctBy { it.seq }.sortedBy { it.seq }
                            .takeLast(400)
                        s.copy(rooms = s.rooms.copy(
                            openRoomEvents = merged,
                            openRoomCursor = incoming.last().seq,
                            openRoomError = null,
                        ))
                    }
                }
                // Fetch more pages right away when the server says there are more.
                var hasMore = page.hasMore
                var guard = 0
                while (hasMore && guard < 5) {
                    guard++
                    val s2 = _state.value
                    if (s2.rooms.openRoomId != roomId) return@launch
                    val more = rm.log(roomId, sinceSeq = s2.rooms.openRoomCursor, limit = limit, includeDisbanded = true)
                    val p2 = more.value ?: break
                    if (pageSkipsAhead(p2.events, s2.rooms.openRoomCursor, roomId)) {
                        loadHostedRoomOpen(roomId, silent = true)
                        return@launch
                    }
                    val inc2 = p2.events.filter { it.roomId == roomId && it.seq > s2.rooms.openRoomCursor }
                        .sortedBy { it.seq }.distinctBy { it.seq }
                    if (inc2.isEmpty()) { hasMore = p2.hasMore && false; break }
                    _state.update { s ->
                        if (s.rooms.openRoomId != roomId) s else s.copy(rooms = s.rooms.copy(
                            openRoomEvents = (s.rooms.openRoomEvents + inc2).distinctBy { it.seq }.sortedBy { it.seq }.takeLast(400),
                            openRoomCursor = inc2.last().seq,
                        ))
                    }
                    hasMore = p2.hasMore
                }
            }
            // Driver status / revision: every tick when no fresh events, else every 4th.
            if (incoming.isEmpty() || tick % 4 == 0) {
                val stRes = rm.state(roomId)
                if (stRes.error != null) {
                    if (isRoomGone(stRes.error!!)) closeRoomSurfaceWithNotice("That room is gone.")
                    return@launch
                }
                val sv = stRes.value ?: return@launch
                if (sv.room.isDisbanded) {
                    closeRoomSurfaceWithNotice("“${sv.room.displayName}” was disbanded.")
                    return@launch
                }
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                        openRoom = sv.room,
                        openRoomDriver = sv.driverStatus,
                        openRoomContext = sv.context ?: it.rooms.openRoomContext,
                        openRoomError = null,
                    ))
                }
                if (pollCopyTick(tick)) loadRoomExtras(roomId)
            }
        }
    }

    private fun pollCopyTick(tick: Int): Boolean = tick % 5 == 0

    private fun pollCopyRoom(roomId: String) {
        val rm = rooms ?: return
        viewModelScope.launch {
            val st = _state.value
            if (st.rooms.openRoomId != roomId) return@launch
            val page = rm.copyLog(roomId, sinceSeq = st.rooms.openRoomCursor, limit = 200) ?: return@launch
            val cur = st.rooms.openRoomCursor
            if (pageSkipsAhead(page.events, cur, roomId)) {
                val s2 = _state.value
                val tailStart = maxOf(0, page.latestSeq - 200)
                val tail = rm.copyLog(roomId, sinceSeq = tailStart, limit = 200) ?: return@launch
                val events = tail.events.filter { it.roomId == roomId }.sortedBy { it.seq }
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                        openRoomEvents = events,
                        openRoomCursor = events.lastOrNull()?.seq ?: tail.latestSeq,
                    ))
                }
                return@launch
            }
            val incoming = page.events.filter { it.roomId == roomId && it.seq > cur }
                .sortedBy { it.seq }.distinctBy { it.seq }
            if (incoming.isNotEmpty()) {
                _state.update { s ->
                    if (s.rooms.openRoomId != roomId) s else s.copy(rooms = s.rooms.copy(
                        openRoomEvents = (s.rooms.openRoomEvents + incoming).distinctBy { it.seq }.sortedBy { it.seq }.takeLast(400),
                        openRoomCursor = incoming.last().seq,
                    ))
                }
            }
        }
    }

    // ---- send / retry (same event_id on retry) ----

    fun sendRoomMessage(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val st = _state.value
        val roomId = st.rooms.openRoomId ?: return
        if (st.rooms.openRoomKind != "hosted" || st.rooms.roomSendBusy) return
        val eventId = "conduit-" + UUID.randomUUID().toString()
        dispatchRoomSend(roomId, eventId, text)
    }

    private fun dispatchRoomSend(roomId: String, eventId: String, text: String) {
        val rm = rooms ?: return
        _state.update {
            it.copy(rooms = it.rooms.copy(
                roomSendBusy = true,
                roomPendingSend = PendingRoomSend(roomId, eventId, text, null, true),
                openRoomError = null,
            ))
        }
        viewModelScope.launch {
            val res = rm.send(roomId, eventId, text)
            if (res.error != null) {
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                        roomSendBusy = false,
                        roomPendingSend = PendingRoomSend(roomId, eventId, text, res.error, false),
                    ))
                }
                return@launch
            }
            val receipt = res.value
            _state.update { s ->
                if (s.rooms.openRoomId != roomId) s else {
                    val ev = receipt?.event
                    var events = s.rooms.openRoomEvents
                    var cursor = s.rooms.openRoomCursor
                    if (ev != null && ev.roomId == roomId && events.none { it.seq == ev.seq }) {
                        events = (events + ev).distinctBy { it.seq }.sortedBy { it.seq }
                        if (ev.seq > cursor) cursor = ev.seq
                    }
                    s.copy(rooms = s.rooms.copy(
                        roomSendBusy = false,
                        roomPendingSend = null,
                        openRoomEvents = events,
                        openRoomCursor = cursor,
                        openRoomNotice = if (receipt?.accepted == false) "The host didn't accept that message." else s.rooms.openRoomNotice,
                    ))
                }
            }
        }
    }

    fun retryRoomSend() {
        val p = _state.value.rooms.roomPendingSend ?: return
        if (p.sending) return
        dispatchRoomSend(p.roomId, p.eventId, p.text)
    }

    fun discardRoomSend() = _state.update { it.copy(rooms = it.rooms.copy(roomPendingSend = null)) }

    // ---- stop / continue / approve / disband / leave ----

    fun stopRoom() {
        val rm = rooms ?: return
        val roomId = _state.value.rooms.openRoomId ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.stop(roomId)
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    openRoomNotice = if (res.error == null) "Stop requested" else null,
                    openRoomError = res.error,
                ))
            }
        }
    }

    fun continueRoomDiscussion(discussionEventId: String) {
        val rm = rooms ?: return
        val roomId = _state.value.rooms.openRoomId ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.continueRoom(roomId, discussionEventId)
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    openRoomNotice = if (res.error == null) "Continued the discussion" else null,
                    openRoomError = res.error,
                ))
            }
            if (res.error == null) pollHostedRoom(roomId, 1)
        }
    }

    fun approveRoomPending(pending: GroupPendingApproval, choice: String) {
        val rm = rooms ?: return
        val roomId = _state.value.rooms.openRoomId ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.approve(roomId, pending, choice)
            val label = if (choice == "once") "Approved (once)" else "Denied"
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    openRoomNotice = when {
                        res.error != null -> null
                        res.value == false -> "That request had already been settled."
                        else -> label
                    },
                    openRoomError = res.error,
                ))
            }
            if (res.error == null) pollHostedRoom(roomId, 1)
        }
    }

    fun disbandRoom() {
        val rm = rooms ?: return
        val roomId = _state.value.rooms.openRoomId ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.disband(roomId)
            if (res.error != null) {
                _state.update {
                    if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(openRoomBusy = false, openRoomError = res.error))
                }
                return@launch
            }
            closeRoomSurfaceWithNotice("Group chat deleted.")
        }
    }

    fun saveRoomContext(purpose: String, notes: String, routing: String?, leadMemberId: String?) {
        val rm = rooms ?: return
        val roomId = _state.value.rooms.openRoomId ?: return
        if (_state.value.rooms.openRoomBusy) return
        val cleanPurpose = purpose.trim().replace(Regex("\\s+"), " ").take(500)
        val cleanNotes = notes.take(4096)
        val cleanRouting = routing?.takeIf { it == "everyone" || it == "lead" || it == "auto" }
        val cleanLead = if (cleanRouting == "lead") leadMemberId?.takeIf { it.isNotBlank() } else ""
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.context(
                roomId = roomId,
                eventId = "conduit-" + UUID.randomUUID().toString(),
                purpose = cleanPurpose,
                notes = cleanNotes,
                routing = cleanRouting,
                leadMemberId = cleanLead,
            )
            _state.update {
                if (it.rooms.openRoomId != roomId) it else it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    openRoomContext = if (res.error == null) (res.value ?: it.rooms.openRoomContext) else it.rooms.openRoomContext,
                    openRoomNotice = if (res.error == null) "Room settings saved" else null,
                    openRoomError = res.error,
                ))
            }
            if (res.error == null) pollHostedRoom(roomId, 1)
        }
    }

    fun approveRoomElsewhere(approval: RoomApproval, choice: String) {
        val rm = rooms ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null)) }
        viewModelScope.launch {
            val res = rm.answerRoomApproval(approval.runId, approval.requestId, choice)
            _state.update { st ->
                st.copy(rooms = st.rooms.copy(
                    openRoomBusy = false,
                    roomApprovals = if (res.error == null)
                        st.rooms.roomApprovals.filterNot { it.runId == approval.runId && it.requestId == approval.requestId }
                    else st.rooms.roomApprovals,
                    openRoomNotice = if (res.error == null) (if (choice == "once") "Approved (once)" else "Denied") else st.rooms.openRoomNotice,
                    openRoomError = res.error,
                    roomsError = if (st.rooms.openRoomId == null) res.error else st.rooms.roomsError,
                ))
            }
        }
    }

    fun leaveRoomCopy(copy: RoomCopy) {
        val rm = rooms ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, openRoomError = null, roomsError = null)) }
        viewModelScope.launch {
            val res = rm.leaveRoom(copy.link, copy.roomId, agents = null)
            _state.update { st ->
                st.copy(rooms = st.rooms.copy(
                    openRoomBusy = false,
                    roomNotice = if (res.error == null) "Left “${copy.displayName}”." else null,
                    openRoomNotice = if (res.error == null) "Left the room" else null,
                    openRoomError = res.error,
                    roomsError = if (st.rooms.openRoomId == null) res.error else st.rooms.roomsError,
                ))
            }
            if (res.error == null) {
                refreshRooms()
                if (_state.value.rooms.openRoomId == copy.roomId) {
                    val updated = _state.value.rooms.roomCopies.firstOrNull { it.roomId == copy.roomId }
                    if (updated != null) _state.update { it.copy(rooms = it.rooms.copy(openRoomCopy = updated, openRoom = null)) }
                }
            }
        }
    }

    fun declineInvite(invite: RoomInvite) {
        val rm = rooms ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, roomsError = null, roomNotice = null)) }
        viewModelScope.launch {
            val res = rm.declineInvite(invite.link, invite.roomId)
            _state.update {
                it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    roomNotice = if (res.error == null) "Declined the invite." else null,
                    roomsError = res.error,
                ))
            }
            if (res.error == null) refreshRooms()
        }
    }

    fun removeInvite(invite: RoomInvite) {
        val rm = rooms ?: return
        if (_state.value.rooms.openRoomBusy) return
        _state.update { it.copy(rooms = it.rooms.copy(openRoomBusy = true, roomsError = null, roomNotice = null)) }
        viewModelScope.launch {
            val res = rm.removeInvite(invite.link, invite.roomId)
            _state.update {
                it.copy(rooms = it.rooms.copy(
                    openRoomBusy = false,
                    roomNotice = if (res.error == null) "Invite removed." else null,
                    roomsError = res.error,
                ))
            }
            if (res.error == null) refreshRooms()
        }
    }

    companion object {
        private const val NOTIFY_CHANNEL = "hermes_events"

        /** DEFAULT-importance channel for MessagingStyle reply notifications (Android Auto). */
        private const val REPLY_CHANNEL = "hermes_messages"

        /** The live VM for this process, so a notification broadcast can send without an Activity. */
        @Volatile
        var instance: ConduitViewModel? = null
            private set
    }
}
