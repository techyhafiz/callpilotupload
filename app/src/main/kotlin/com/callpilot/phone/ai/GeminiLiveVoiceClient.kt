package com.callpilot.phone.ai

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Bidirectional Gemini Live Voice Agent (`models/gemini-3.8-live`) over WebSockets.
 * - Accepts `16 kHz` mono PCM-16 caller audio via a non-blocking send queue
 * - Emits `24 kHz` mono PCM-16 AI speech audio directly to the telephony TX uplink (or speaker)
 * - Configures low-latency Gemini Live VAD (`silenceDurationMs=280`), non-blocking tool calls,
 *   and real TTFA measurement without letting delayed STT rescue turns interrupt active speech.
 */
class GeminiLiveVoiceClient(
    private val httpClient: OkHttpClient = AiHttpClients.liveWebSocketClient,
) {
    interface Callbacks {
        fun onConnected()
        fun onAudioOut24k(pcm24k: ByteArray)
        fun onFirstAudioChunk(ttfaMs: Long) {}
        fun onTurnComplete() {}
        fun onTurnComplete(receivedAudio: Boolean) {
            onTurnComplete()
        }
        fun onInputTranscript(text: String)
        fun onOutputTranscript(text: String)
        fun onBargeInInterrupted()
        fun onSaveCallerMessage(callerName: String, summary: String, urgency: String, callbackRequested: Boolean)
        fun onCreateReminder(title: String, whenText: String)
        fun onRequestHandoffToUser(reason: String)
        fun onRequestEndCall(reason: String)
        fun onSaveMemoryRule(
            instruction: String,
            scope: String,
            targetContactName: String?,
            timeWindow: String,
            expiresToday: Boolean,
            durationMinutes: Int = 0,
        ) {}

        fun onScheduleAiCall(
            recipientName: String,
            phoneNumber: String?,
            objective: String,
            scheduledIsoIst: String?,
            delayMinutes: Int,
        ) {}

        fun onOwnerAgentToolCall(toolName: String, args: JSONObject): JSONObject? = null

        fun onError(message: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connected = AtomicBoolean(false)
    private val connecting = AtomicBoolean(false)
    private val intentionallyClosed = AtomicBoolean(false)
    private val awaitingFirstAudio = AtomicBoolean(false)
    private val turnEmittedAudio = AtomicBoolean(false)
    private val pendingFramesLock = Any()
    private val pendingPostConnectFrames = java.util.ArrayDeque<String>()
    private val audioSendQueue = LinkedBlockingQueue<String>(256)

    @Volatile
    private var contextRecapProvider: (() -> String)? = null

    @Volatile
    private var reconnectRecapNote: String? = null

    @Volatile
    private var userSpeechEndNs: Long = 0L

    @Volatile
    private var txSenderThread: Thread? = null

    @Volatile
    private var ws: WebSocket? = null

    @Volatile
    private var resumptionHandle: String? = null

    @Volatile
    private var currentCallbacks: Callbacks? = null

    @Volatile
    private var currentApiKey: String = ""

    @Volatile
    private var currentSystemPrompt: String = ""

    @Volatile
    private var currentVoiceName: String = "Charon"

    @Volatile
    private var currentVocabulary: List<String> = emptyList()

    @Volatile
    private var currentAllowHandoff: Boolean = true

    @Volatile
    private var currentManualTurnControl: Boolean = true

    @Volatile
    private var currentAllowOwnerAdminTools: Boolean = false

    private var setupLatch: CompletableDeferred<Boolean>? = null
    private var reconnectJob: Job? = null

    suspend fun startSession(
        apiKey: String,
        systemPrompt: String,
        voiceName: String,
        customVocabulary: List<String>,
        callbacks: Callbacks,
        initialTriggerText: String? = null,
        allowHandoff: Boolean = true,
        manualTurnControl: Boolean = true,
        allowOwnerAdminTools: Boolean = false,
        contextRecapProvider: (() -> String)? = null,
    ): Boolean {
        stopSession()
        val key = apiKey.trim()
        if (key.isEmpty()) {
            callbacks.onError("Missing Gemini API key")
            return false
        }
        intentionallyClosed.set(false)
        connecting.set(false)
        resumptionHandle = null
        turnEmittedAudio.set(false)
        synchronized(pendingFramesLock) { pendingPostConnectFrames.clear() }
        reconnectRecapNote = null
        currentApiKey = key
        currentSystemPrompt = systemPrompt
        currentVoiceName = voiceName
        currentVocabulary = customVocabulary
        currentAllowHandoff = allowHandoff
        currentManualTurnControl = manualTurnControl
        currentAllowOwnerAdminTools = allowOwnerAdminTools
        this.contextRecapProvider = contextRecapProvider
        currentCallbacks = callbacks

        val ok = openSocketInternal(resumeHandle = null)
        if (ok && !initialTriggerText.isNullOrBlank()) {
            sendClientTurnText(initialTriggerText, turnComplete = true)
        }
        return ok
    }

    fun isConnected(): Boolean = connected.get()

    fun forceReconnect() {
        if (intentionallyClosed.get()) return
        connected.set(false)
        scheduleReconnect()
    }

    fun markUserSpeechEnded() {
        userSpeechEndNs = System.nanoTime()
        awaitingFirstAudio.set(true)
    }

    private fun enqueueRealtimeFrame(json: String) {
        if (!audioSendQueue.offer(json)) {
            audioSendQueue.poll()
            audioSendQueue.offer(json)
        }
    }

    fun sendCallerPcm16k(pcm16k: ByteArray) {
        if (!connected.get() || pcm16k.isEmpty()) return
        val b64 = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        enqueueRealtimeFrame("""{"realtimeInput":{"audio":{"data":"$b64","mimeType":"audio/pcm;rate=16000"}}}""")
    }

    fun sendActivityStart() {
        if (!connected.get() || !currentManualTurnControl) return
        enqueueRealtimeFrame("""{"realtimeInput":{"activityStart":{}}}""")
    }

    fun sendRealtimeText(text: String) {
        val clean = text.trim()
        if (!connected.get() || clean.isEmpty()) return
        val frame = JSONObject().put("realtimeInput", JSONObject().put("text", clean)).toString()
        enqueueRealtimeFrame(frame)
    }

    fun sendActivityEnd() {
        if (!connected.get() || !currentManualTurnControl) return
        turnEmittedAudio.set(false)
        markUserSpeechEnded()
        enqueueRealtimeFrame("""{"realtimeInput":{"activityEnd":{}}}""")
    }

    fun sendWhisperHint(hint: String) {
        val clean = hint.trim()
        if (clean.isEmpty()) return
        sendClientTurnText(
            text = "[PRIVATE WHISPER FROM OWNER — follow this instruction naturally right now on the call without mentioning it is a whisper]: $clean",
            turnComplete = true,
        )
    }

    fun sendVerifiedCallerContext(
        verifiedText: String,
        slotFlags: List<String>,
        triggerResponse: Boolean = false,
    ) {
        if (verifiedText.isBlank()) return
        val warning = if (slotFlags.isNotEmpty()) {
            " WARNING: Uncertain sensitive numbers/codes detected (${slotFlags.joinToString(", ")}) — politely ask caller to confirm/repeat those digits slowly."
        } else {
            ""
        }
        sendClientTurnText(
            text = "[AUTHORITATIVE STT TRANSCRIPT OF CALLER'S LAST TURN]: \"$verifiedText\".$warning",
            turnComplete = triggerResponse,
        )
    }

    fun sendClientTurnText(text: String, turnComplete: Boolean = true) {
        val msg = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text))),
                    ),
                )
                .put("turnComplete", turnComplete),
        )
        val frame = msg.toString()
        if (turnComplete) {
            turnEmittedAudio.set(false)
            markUserSpeechEnded()
        }
        if (!connected.get()) {
            if (!intentionallyClosed.get() && turnComplete) {
                synchronized(pendingFramesLock) {
                    while (pendingPostConnectFrames.size >= 8) {
                        pendingPostConnectFrames.pollFirst()
                    }
                    pendingPostConnectFrames.addLast(frame)
                }
                if (!connecting.get() && reconnectJob?.isActive != true) {
                    scheduleReconnect()
                }
            }
            return
        }
        enqueueRealtimeFrame(frame)
    }

    fun stopSession() {
        intentionallyClosed.set(true)
        connected.set(false)
        connecting.set(false)
        awaitingFirstAudio.set(false)
        turnEmittedAudio.set(false)
        synchronized(pendingFramesLock) { pendingPostConnectFrames.clear() }
        reconnectRecapNote = null
        contextRecapProvider = null
        audioSendQueue.clear()
        txSenderThread?.interrupt()
        txSenderThread = null
        reconnectJob?.cancel()
        reconnectJob = null
        setupLatch?.cancel()
        setupLatch = null
        runCatching { ws?.close(1000, "session ended") }
        ws = null
    }

    private suspend fun openSocketInternal(resumeHandle: String?): Boolean {
        connecting.set(true)
        val openStartNs = System.nanoTime()
        val latch = CompletableDeferred<Boolean>()
        setupLatch = latch
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage." +
            "v1beta.GenerativeService.BidiGenerateContent?key=$currentApiKey"
        val request = Request.Builder().url(url).build()

        val socket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildSetupFrame(resumeHandle).toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleIncomingMessage(webSocket, text, latch)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleIncomingMessage(webSocket, bytes.utf8(), latch)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    connected.set(false)
                    if (!latch.isCompleted) latch.complete(false)
                    if (!intentionallyClosed.get()) {
                        currentCallbacks?.onError("Gemini Live disconnected: ${t.message ?: "network error"}")
                        scheduleReconnect()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    connected.set(false)
                    if (!latch.isCompleted) latch.complete(false)
                    if (!intentionallyClosed.get() && code != 1000) {
                        scheduleReconnect()
                    }
                }
            },
        )
        ws = socket
        val ready = withTimeoutOrNull(10_000) { latch.await() } ?: false
        connecting.set(false)
        if (ready) {
            connected.set(true)
            val setupMs = (System.nanoTime() - openStartNs) / 1_000_000L
            runCatching { Log.i("PhonexaLatency", "live_setup_complete_ms=$setupMs") }
            startTxSenderLoop()
            currentCallbacks?.onConnected()
            val drainedFrames = synchronized(pendingFramesLock) {
                buildList {
                    while (pendingPostConnectFrames.isNotEmpty()) {
                        add(pendingPostConnectFrames.removeFirst())
                    }
                }
            }
            drainedFrames.forEach { enqueueRealtimeFrame(it) }
        } else if (!intentionallyClosed.get()) {
            currentCallbacks?.onError("Timed out initializing Gemini Live voice session")
        }
        return ready
    }

    private fun startTxSenderLoop() {
        txSenderThread?.interrupt()
        val iter = audioSendQueue.iterator()
        while (iter.hasNext()) {
            val queued = iter.next()
            if (queued.startsWith("""{"realtimeInput":{"audio":""")) {
                iter.remove()
            }
        }
        val thread = Thread({
            while (connected.get() && !intentionallyClosed.get() && !Thread.currentThread().isInterrupted) {
                val frame = try {
                    audioSendQueue.poll(100, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue
                val sock = ws ?: continue
                if (connected.get()) {
                    val sent = sock.send(frame)
                    if (!sent && !intentionallyClosed.get()) {
                        connected.set(false)
                        scheduleReconnect()
                        break
                    }
                }
            }
        }, "phonexa-live-ws-tx").apply {
            isDaemon = true
            start()
        }
        txSenderThread = thread
    }

    private fun scheduleReconnect() {
        if (intentionallyClosed.get() || currentApiKey.isBlank()) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            val delaysMs = longArrayOf(300L, 800L, 1_500L, 2_500L, 4_000L)
            for ((attempt, delayMs) in delaysMs.withIndex()) {
                if (intentionallyClosed.get() || connected.get()) return@launch
                if (attempt > 0) delay(delayMs)
                if (intentionallyClosed.get() || connected.get()) return@launch

                runCatching { ws?.cancel() }
                val handle = if (attempt == 0) resumptionHandle?.takeIf { it.isNotBlank() } else null
                if (handle == null) {
                    resumptionHandle = null
                    reconnectRecapNote = contextRecapProvider?.invoke()?.takeIf { it.isNotBlank() }
                } else {
                    reconnectRecapNote = null
                }

                val ok = openSocketInternal(resumeHandle = handle)
                if (ok) {
                    reconnectRecapNote = null
                    return@launch
                }
                if (handle != null && !intentionallyClosed.get() && !connected.get()) {
                    resumptionHandle = null
                    reconnectRecapNote = contextRecapProvider?.invoke()?.takeIf { it.isNotBlank() }
                    if (openSocketInternal(resumeHandle = null)) {
                        reconnectRecapNote = null
                        return@launch
                    }
                }
            }
        }
    }

    internal fun handleIncomingBytesForTest(
        bytes: ByteString,
        latch: CompletableDeferred<Boolean>,
        callbacks: Callbacks? = null,
    ) {
        if (callbacks != null) currentCallbacks = callbacks
        handleIncomingMessage(null, bytes.utf8(), latch)
    }

    private fun handleIncomingMessage(webSocket: WebSocket?, raw: String, latch: CompletableDeferred<Boolean>) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (obj.has("setupComplete")) {
            if (!latch.isCompleted) latch.complete(true)
            return
        }

        obj.optJSONObject("sessionResumptionUpdate")?.let { sru ->
            val resumable = sru.optBoolean("resumable", false)
            val newHandle = sru.optString("newHandle", "")
            if (resumable && newHandle.isNotBlank()) {
                resumptionHandle = newHandle
            }
        }

        if (obj.has("goAway")) {
            scheduleReconnect()
        }

        obj.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) {
                awaitingFirstAudio.set(false)
                turnEmittedAudio.set(false)
                currentCallbacks?.onBargeInInterrupted()
            }
            // Dispatch 24 kHz PCM audio FIRST before Compose transcript updates to cut speaker lag.
            val modelTurn = sc.optJSONObject("modelTurn")
            val parts = modelTurn?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inline = part.optJSONObject("inlineData") ?: continue
                    val mime = inline.optString("mimeType", "")
                    if (mime.startsWith("audio/pcm")) {
                        val b64 = inline.optString("data", "")
                        if (b64.isNotEmpty()) {
                            val pcm = Base64.decode(b64, Base64.DEFAULT)
                            if (pcm.isNotEmpty()) {
                                turnEmittedAudio.set(true)
                                if (awaitingFirstAudio.compareAndSet(true, false)) {
                                    val ttfaMs = if (userSpeechEndNs > 0L) {
                                        maxOf(0L, (System.nanoTime() - userSpeechEndNs) / 1_000_000L)
                                    } else {
                                        0L
                                    }
                                    runCatching { Log.i("PhonexaLatency", "ai_ttfa_ms=$ttfaMs") }
                                    currentCallbacks?.onFirstAudioChunk(ttfaMs)
                                }
                                currentCallbacks?.onAudioOut24k(pcm)
                            }
                        }
                    }
                }
            }
            sc.optJSONObject("inputTranscription")?.optString("text", "")?.takeIf { it.isNotBlank() }?.let {
                currentCallbacks?.onInputTranscript(it)
            }
            sc.optJSONObject("outputTranscription")?.optString("text", "")?.takeIf { it.isNotBlank() }?.let {
                currentCallbacks?.onOutputTranscript(it)
            }
            if (sc.optBoolean("turnComplete", false)) {
                awaitingFirstAudio.set(false)
                val hadAudio = turnEmittedAudio.getAndSet(false)
                currentCallbacks?.onTurnComplete(hadAudio)
            }
        }

        obj.optJSONObject("toolCall")?.let { tc ->
            webSocket?.let { handleToolCalls(it, tc) }
        }
    }

    private fun handleToolCalls(webSocket: WebSocket, toolCall: JSONObject) {
        val calls = toolCall.optJSONArray("functionCalls") ?: return
        val responses = JSONArray()
        for (i in 0 until calls.length()) {
            val fc = calls.optJSONObject(i) ?: continue
            val id = fc.optString("id", "")
            val name = fc.optString("name", "")
            val args = fc.optJSONObject("args") ?: JSONObject()

            val resultObj = when (name) {
                "get_current_time_ist" -> JSONObject()
                    .put("status", "ok")
                    .put("ist_time", AiSettingsStore.nowIstString())

                "save_caller_message" -> {
                    val callerName = args.optString("caller_name", "Caller")
                    val summary = args.optString("summary", "")
                    val urgency = args.optString("urgency", "normal")
                    val callbackReq = args.optBoolean("callback_requested", false)
                    currentCallbacks?.onSaveCallerMessage(callerName, summary, urgency, callbackReq)
                    JSONObject().put("status", "saved").put("caller_name", callerName)
                }

                "create_reminder" -> {
                    val title = args.optString("title", "Reminder")
                    val whenText = args.optString("when_text", "")
                    currentCallbacks?.onCreateReminder(title, whenText)
                    JSONObject().put("status", "created").put("title", title)
                }

                "handoff_to_user" -> {
                    if (!currentAllowHandoff) {
                        JSONObject()
                            .put("status", "denied")
                            .put("reason", "Handoff is strictly disabled in the current mode. Inform the caller politely and save a high-urgency message instead.")
                    } else {
                        val reason = args.optString("reason", "Caller requested owner")
                        currentCallbacks?.onRequestHandoffToUser(reason)
                        JSONObject().put("status", "handing_off_now")
                    }
                }

                "end_call" -> {
                    val reason = args.optString("reason", "Conversation complete")
                    currentCallbacks?.onRequestEndCall(reason)
                    JSONObject().put("status", "ending_call")
                }

                "save_memory_rule" -> {
                    if (!currentAllowOwnerAdminTools) {
                        JSONObject().put("status", "denied").put("reason", "Owner-only tool unavailable on caller lines.")
                    } else {
                        val instruction = args.optString("instruction", "")
                        val scope = args.optString("scope", "GENERAL_CALLERS")
                        val contactName = args.optString("target_contact_name", "").takeIf { it.isNotBlank() }
                        val window = args.optString("time_window", "ANYTIME")
                        val expiresToday = args.optBoolean("expires_today", false)
                        val durationMinutes = args.optInt("duration_minutes", 0)
                        currentCallbacks?.onSaveMemoryRule(instruction, scope, contactName, window, expiresToday, durationMinutes)
                        JSONObject()
                            .put("status", "saved_memory")
                            .put("instruction", instruction)
                            .put("duration_minutes", durationMinutes)
                    }
                }

                "schedule_ai_call" -> {
                    if (!currentAllowOwnerAdminTools) {
                        JSONObject().put("status", "denied").put("reason", "Owner-only tool unavailable on caller lines.")
                    } else {
                        val recipientName = args.optString("recipient_name", "")
                        val phone = args.optString("phone_number", "").takeIf { it.isNotBlank() }
                        val objective = args.optString("objective", "Assist on call")
                        val isoIst = args.optString("scheduled_iso_ist", "").takeIf { it.isNotBlank() }
                        val delayMins = args.optInt("delay_minutes", 0)
                        currentCallbacks?.onScheduleAiCall(recipientName, phone, objective, isoIst, delayMins)
                        JSONObject().put("status", "scheduled").put("recipient", recipientName)
                    }
                }

                "query_call_logs",
                "read_call_transcript",
                "get_daily_briefing",
                "query_contacts",
                "switch_mode",
                "toggle_call_shield",
                "prepare_phone_call",
                "launch_outbound_ai_call",
                "draft_message",
                "block_or_unblock_number",
                "teach_training_rule",
                "save_contact_alias",
                "manage_speed_dial_or_star" -> {
                    if (!currentAllowOwnerAdminTools) {
                        JSONObject().put("status", "denied").put("reason", "Owner-only tool unavailable on caller lines.")
                    } else {
                        currentCallbacks?.onOwnerAgentToolCall(name, args)
                            ?: JSONObject().put("status", "unavailable").put("tool", name)
                    }
                }

                else -> JSONObject().put("error", "Unknown tool: $name")
            }

            responses.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("scheduling", if (name == "handoff_to_user") "INTERRUPT" else "WHEN_IDLE")
                    .put("response", JSONObject().put("result", resultObj)),
            )
        }
        val frame = JSONObject().put(
            "toolResponse",
            JSONObject().put("functionResponses", responses),
        )
        if (!webSocket.send(frame.toString()) && !intentionallyClosed.get()) {
            connected.set(false)
            scheduleReconnect()
        }
    }

    internal fun buildSetupFrame(
        resumeHandle: String?,
        allowHandoff: Boolean = currentAllowHandoff,
        manualTurnControl: Boolean = currentManualTurnControl,
        allowOwnerAdminTools: Boolean = currentAllowOwnerAdminTools,
    ): JSONObject {
        val vocabArr = JSONArray()
        currentVocabulary.take(120).forEach { vocabArr.put(it) }

        val declarations = JSONArray()
            .put(
                funcDecl(
                    name = "get_current_time_ist",
                    description = "Get the exact current date and time in India Standard Time (IST).",
                    properties = JSONObject(),
                    required = emptyList(),
                ),
            )
            .put(
                funcDecl(
                    name = "save_caller_message",
                    description = "Save a message from a caller when the owner is busy or cannot talk.",
                    properties = JSONObject()
                        .put("caller_name", prop("STRING", "Full name of the caller as known or given"))
                        .put("summary", prop("STRING", "Concise summary of the caller's message"))
                        .put("urgency", prop("STRING", "low, normal, or high"))
                        .put("callback_requested", prop("BOOLEAN", "True if caller requested a callback")),
                    required = listOf("caller_name", "summary"),
                ),
            )
            .put(
                funcDecl(
                    name = "create_reminder",
                    description = "Save a reminder mentioned during the call.",
                    properties = JSONObject()
                        .put("title", prop("STRING", "Reminder description"))
                        .put("when_text", prop("STRING", "When the reminder applies")),
                    required = listOf("title", "when_text"),
                ),
            )
        if (allowHandoff) {
            declarations.put(
                funcDecl(
                    name = "handoff_to_user",
                    description = "Alert the phone owner and hand the active call back to them immediately ONLY when allowed by the active mode rules.",
                    properties = JSONObject()
                        .put("reason", prop("STRING", "Brief reason why the owner should take over the call")),
                    required = listOf("reason"),
                ),
            )
        }
        if (allowOwnerAdminTools) {
            declarations.put(
                funcDecl(
                    name = "save_memory_rule",
                    description = "Save a persistent or timed caller instruction spoken by the owner (e.g., if anyone calls for next 2 hours tell them I'm at a party, or if Ayush calls in evening tell him I am at football).",
                    properties = JSONObject()
                        .put("instruction", prop("STRING", "Clear instruction to remember and follow"))
                        .put("scope", prop("STRING", "CONTACT_SPECIFIC, GENERAL_CALLERS, or OWNER_PRIVATE"))
                        .put("target_contact_name", prop("STRING", "Contact name if scope is CONTACT_SPECIFIC"))
                        .put("time_window", prop("STRING", "ANYTIME, MORNING, AFTERNOON, EVENING, or NIGHT"))
                        .put("expires_today", prop("BOOLEAN", "True if instruction only applies until midnight tonight"))
                        .put("duration_minutes", prop("INTEGER", "Exact lifetime in minutes from now (e.g. 120 for 'next 2 hours', 30 for 'next 30 mins'); 0 if permanent or expires_today")),
                    required = listOf("instruction", "scope"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "schedule_ai_call",
                    description = "Schedule an automated outgoing AI call at a requested time.",
                    properties = JSONObject()
                        .put("recipient_name", prop("STRING", "Contact name or recipient label"))
                        .put("phone_number", prop("STRING", "Phone number if spoken, else empty"))
                        .put("objective", prop("STRING", "What the AI should say or confirm on the scheduled call"))
                        .put("scheduled_iso_ist", prop("STRING", "Future IST ISO-8601 time like YYYY-MM-DDTHH:mm:ss+05:30"))
                        .put("delay_minutes", prop("INTEGER", "Minutes from now if relative time given")),
                    required = listOf("recipient_name", "objective"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "get_daily_briefing",
                    description = "Read live phone briefing: today's calls, missed calls, AI calls needing attention, pending schedules, active reminders, spam shields, and trained rules.",
                    properties = JSONObject(),
                    required = emptyList(),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "query_call_logs",
                    description = "Read the user's real device call log or CallPilot AI screened calls (all, missed, incoming, outgoing, blocked, ai, attention).",
                    properties = JSONObject()
                        .put("filter", prop("STRING", "all, missed, incoming, outgoing, blocked, ai, or attention"))
                        .put("query", prop("STRING", "Optional contact name, alias, or number filter"))
                        .put("limit", prop("INTEGER", "Maximum entries to return (1-10)")),
                    required = listOf("filter"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "read_call_transcript",
                    description = "Read the full transcript and summary of an AI-handled call.",
                    properties = JSONObject()
                        .put("query", prop("STRING", "Caller name, alias, or number"))
                        .put("record_id", prop("INTEGER", "Optional call record ID")),
                    required = emptyList(),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "query_contacts",
                    description = "Look up contacts, phone numbers, and saved aliases/nicknames like Papa or Boss.",
                    properties = JSONObject()
                        .put("query", prop("STRING", "Contact name, nickname/alias, or digits")),
                    required = listOf("query"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "switch_mode",
                    description = "Switch CallPilot screening mode immediately (forever until turned off OR for a timed duration) or schedule a future mode.",
                    properties = JSONObject()
                        .put("mode", prop("STRING", "BUSY, DRIVING, SLEEPING, EXAM, LECTURE, or OFF"))
                        .put("duration_minutes", prop("INTEGER", "Optional duration in minutes before auto-reverting (0 or omit for until turned off)"))
                        .put("start_iso_ist", prop("STRING", "Optional future IST ISO-8601 start time like YYYY-MM-DDTHH:mm:ss+05:30 to schedule later"))
                        .put("revert_to_mode", prop("STRING", "Mode to switch to when timer ends: OFF (default) or BUSY")),
                    required = listOf("mode"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "toggle_call_shield",
                    description = "Enable or disable CallPilot call/spam protection shields.",
                    properties = JSONObject()
                        .put("shield", prop("STRING", "block_unknown, block_hidden, or block_140_spam"))
                        .put("enabled", prop("BOOLEAN", "True to enable, false to disable")),
                    required = listOf("shield", "enabled"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "prepare_phone_call",
                    description = "Look up a contact or number and prepare a Call Card button (or place a direct call if owner clearly asked to call right now).",
                    properties = JSONObject()
                        .put("recipient_query", prop("STRING", "Contact name, alias, or phone number"))
                        .put("phone_number", prop("STRING", "Explicit digits if spoken"))
                        .put("place_call_now", prop("BOOLEAN", "True only if owner clearly wants to initiate the direct cellular call immediately")),
                    required = listOf("recipient_query"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "launch_outbound_ai_call",
                    description = "Prepare or start an autonomous AI call where Jarvis calls someone on behalf of the owner.",
                    properties = JSONObject()
                        .put("recipient_query", prop("STRING", "Recipient name, alias, or phone number"))
                        .put("phone_number", prop("STRING", "Explicit digits if spoken"))
                        .put("objective", prop("STRING", "Exact goal/message Jarvis should convey or verify"))
                        .put("start_now", prop("BOOLEAN", "True only if owner wants to start dialing immediately")),
                    required = listOf("recipient_query", "objective"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "draft_message",
                    description = "Prepare an SMS or WhatsApp message draft card with one-tap Send action.",
                    properties = JSONObject()
                        .put("channel", prop("STRING", "SMS or WHATSAPP"))
                        .put("recipient_query", prop("STRING", "Recipient name or alias"))
                        .put("phone_number", prop("STRING", "Optional explicit number"))
                        .put("body", prop("STRING", "Concise message body")),
                    required = listOf("channel", "recipient_query", "body"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "block_or_unblock_number",
                    description = "Block or unblock a phone number or recent spam caller (queues confirmation card or applies safely).",
                    properties = JSONObject()
                        .put("action", prop("STRING", "BLOCK or UNBLOCK"))
                        .put("target", prop("STRING", "Contact name, alias, or phone number"))
                        .put("phone_number", prop("STRING", "Explicit phone number if known")),
                    required = listOf("action", "target"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "teach_training_rule",
                    description = "Save a permanent user training preference for Jarvis chat and/or live call handling.",
                    properties = JSONObject()
                        .put("instruction", prop("STRING", "Clear permanent rule or preference taught by the owner"))
                        .put("category", prop("STRING", "STYLE, LANGUAGE, CALLER_RULE, DO_DONT, FACT, or CORRECTION"))
                        .put("applies_to_live_calls", prop("BOOLEAN", "True if Jarvis should also follow this rule on external caller lines")),
                    required = listOf("instruction"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "save_contact_alias",
                    description = "Save a nickname or relationship alias mapping (e.g. Papa, Mom, Boss) to a contact.",
                    properties = JSONObject()
                        .put("alias", prop("STRING", "Nickname or relationship word"))
                        .put("recipient_query", prop("STRING", "Saved contact name or phone number")),
                    required = listOf("alias", "recipient_query"),
                ),
            )
            declarations.put(
                funcDecl(
                    name = "manage_speed_dial_or_star",
                    description = "Star/unstar a contact or assign a speed dial slot 1-9.",
                    properties = JSONObject()
                        .put("operation", prop("STRING", "SET_SPEED_DIAL, STAR_CONTACT, or UNSTAR_CONTACT"))
                        .put("recipient_query", prop("STRING", "Contact name or alias"))
                        .put("slot", prop("INTEGER", "Speed dial digit 1-9 when operation is SET_SPEED_DIAL")),
                    required = listOf("operation", "recipient_query"),
                ),
            )
        }
        declarations.put(
            funcDecl(
                name = "end_call",
                description = "Hang up the active call cleanly after saying a polite goodbye.",
                properties = JSONObject()
                    .put("reason", prop("STRING", "Why the call is ending")),
                required = listOf("reason"),
            ),
        )

        val effectiveSystemPrompt = if (resumeHandle.isNullOrBlank() && !reconnectRecapNote.isNullOrBlank()) {
            "$currentSystemPrompt\n\n# LIVE RECONNECT CONTEXT\n" +
                "The call is ALREADY IN PROGRESS after a brief network reconnect. Do NOT re-introduce yourself or repeat your greeting. Continue naturally from the recent transcript:\n" +
                reconnectRecapNote
        } else {
            currentSystemPrompt
        }

        val setup = JSONObject()
            .put("model", "models/gemini-3.8-live")
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", currentVoiceName.ifBlank { "Charon" }),
                            ),
                        ),
                    ),
            )
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", effectiveSystemPrompt))),
            )
            .put(
                "realtimeInputConfig",
                if (manualTurnControl) {
                    JSONObject().put(
                        "automaticActivityDetection",
                        JSONObject().put("disabled", true),
                    )
                } else {
                    JSONObject()
                        .put(
                            "automaticActivityDetection",
                            JSONObject()
                                .put("disabled", false)
                                .put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                                .put("prefixPaddingMs", 100)
                                .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                                .put("silenceDurationMs", 280),
                        )
                        .put("turnCoverage", "TURN_INCLUDES_ONLY_ACTIVITY")
                },
            )
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
            .put(
                "inputAudioTranscription",
                JSONObject()
                    .put("languageCodes", JSONArray().put("en-IN").put("hi-IN"))
                    .put("customVocabulary", vocabArr),
            )
            .put("outputAudioTranscription", JSONObject())
            .put(
                "contextWindowCompression",
                JSONObject().put("slidingWindow", JSONObject()),
            )

        if (!resumeHandle.isNullOrBlank()) {
            setup.put("sessionResumption", JSONObject().put("handle", resumeHandle))
        } else {
            setup.put("sessionResumption", JSONObject())
        }
        return JSONObject().put("setup", setup)
    }

    private fun funcDecl(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>,
    ): JSONObject {
        val schema = JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            schema.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("behavior", "NON_BLOCKING")
            .put("parameters", schema)
    }

    private fun prop(type: String, description: String): JSONObject =
        JSONObject().put("type", type).put("description", description)
}
