package ir.mrsiavash.elagent

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class PlanStepState {
    PENDING,
    WAITING_FOR_RESOURCE,
    DISPATCHED,
    COMPLETED,
    FAILED,
    UNKNOWN_OUTCOME
}

data class PlanStepRecord(
    val stepId: String,
    val actionId: String,
    val state: PlanStepState,
    val detail: String
)

/**
 * In-memory, fail-closed execution ledger for one reviewed plan.
 *
 * External intents are only marked DISPATCHED; the owner must return and explicitly
 * acknowledge the result before dependent steps become runnable. An interrupted process
 * therefore loses the session rather than replaying external side effects.
 */
class AgentPlanExecutionSession(
    val plan: AgentPlan,
    val sessionId: String = UUID.randomUUID().toString()
) {
    private val records = linkedMapOf<String, PlanStepRecord>()

    init {
        require(sessionId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) { "Execution session ID is invalid." }
        require(plan.steps.size in 1..AgentPlanParser.MAX_STEPS) {
            "Execution plan step count is outside the supported range."
        }
        val earlierIds = linkedSetOf<String>()
        plan.steps.forEach { step ->
            require(step.id.matches(Regex("[a-z][a-z0-9_-]{0,31}")) && step.id !in earlierIds) {
                "Execution plan contains an invalid or duplicate step ID."
            }
            require(step.dependsOn.all { it in earlierIds }) {
                "Execution plan dependencies must refer only to earlier steps."
            }
            require(AgentPlanPolicy.isSafeForExecution(step)) {
                "Execution plan contains a step outside the Android execution allowlist."
            }
            earlierIds.add(step.id)
            records[step.id] = PlanStepRecord(
                stepId = step.id,
                actionId = actionIdFor(step.id),
                state = PlanStepState.PENDING,
                detail = "منتظر تأیید شما"
            )
        }
    }

    fun actionIdFor(stepId: String): String {
        require(stepId in records || plan.steps.any { it.id == stepId }) { "Unknown plan step." }
        return "$sessionId:$stepId"
    }

    fun record(stepId: String): PlanStepRecord =
        records[stepId] ?: throw IllegalArgumentException("Unknown plan step.")

    fun records(): List<PlanStepRecord> = records.values.toList()

    /** Only the first unfinished step can run; failed or unacknowledged work blocks the plan. */
    fun nextRunnableStep(): AgentPlanStep? {
        if (records.values.any { it.state == PlanStepState.FAILED }) return null
        val next = plan.steps.firstOrNull { records.getValue(it.id).state != PlanStepState.COMPLETED }
            ?: return null
        if (records.getValue(next.id).state != PlanStepState.PENDING) return null
        if (next.dependsOn.any { records[it]?.state != PlanStepState.COMPLETED }) return null
        return next
    }

    fun markWaitingForResource(stepId: String) {
        val step = requireNextRunnable(stepId)
        require(step.operation == AgentOperation.READ_SELECTED_DOCUMENT) {
            "Only selected-document steps can wait for a resource."
        }
        update(stepId, PlanStepState.WAITING_FOR_RESOURCE, "منتظر انتخاب فایل توسط شما")
    }

    fun markDispatched(stepId: String) {
        val step = requireNextRunnable(stepId)
        require(step.operation == AgentOperation.OPEN_APP || step.operation == AgentOperation.OPEN_URL) {
            "Only external-intent steps can be dispatched."
        }
        update(
            stepId,
            PlanStepState.DISPATCHED,
            "درخواست به Android سپرده شد؛ نتیجه هنوز توسط شما تأیید نشده است"
        )
    }

    fun markCompleted(
        stepId: String,
        ownerVerified: Boolean = false,
        resourceVerified: Boolean = false,
        detail: String = "انجام شد"
    ) {
        val step = plan.steps.firstOrNull { it.id == stepId }
            ?: throw IllegalArgumentException("Unknown plan step.")
        val current = record(stepId).state
        when (current) {
            PlanStepState.PENDING -> {
                requireNextRunnable(stepId)
                require(step.operation == AgentOperation.SHOW_TEXT) {
                    "Only local text display can complete directly from pending state."
                }
            }
            PlanStepState.WAITING_FOR_RESOURCE -> {
                requireEarlierStepsCompleted(stepId)
                require(step.operation == AgentOperation.READ_SELECTED_DOCUMENT) {
                    "Only selected-document work can complete after resource selection."
                }
                require(resourceVerified) {
                    "A selected-document step requires verified Android read-grant evidence."
                }
            }
            PlanStepState.DISPATCHED -> {
                requireEarlierStepsCompleted(stepId)
                require(ownerVerified) {
                    "An external action requires explicit owner verification before completion."
                }
            }
            PlanStepState.COMPLETED, PlanStepState.FAILED, PlanStepState.UNKNOWN_OUTCOME ->
                throw IllegalStateException("This step is already in a terminal or uncertain state.")
        }
        update(stepId, PlanStepState.COMPLETED, detail)
    }

    fun markFailed(stepId: String, detail: String) {
        val state = record(stepId).state
        if (state == PlanStepState.PENDING) requireNextRunnable(stepId)
        else requireEarlierStepsCompleted(stepId)
        require(state == PlanStepState.PENDING ||
            state == PlanStepState.WAITING_FOR_RESOURCE ||
            state == PlanStepState.DISPATCHED) {
            "Only an active or pending step can be marked failed."
        }
        update(stepId, PlanStepState.FAILED, detail.take(MAX_DETAIL_CHARS))
    }

    fun isComplete(): Boolean = records.values.all { it.state == PlanStepState.COMPLETED }

    /** Serialize the complete execution ledger; callers must store this only in SecureStore. */
    fun toSnapshot(): JSONObject {
        val steps = JSONArray()
        plan.steps.forEach { step ->
            steps.put(JSONObject().apply {
                put("id", step.id)
                put("operation", step.operation.wireName)
                put("depends_on", JSONArray(step.dependsOn))
                put("target", step.target ?: JSONObject.NULL)
                put("text", step.text ?: JSONObject.NULL)
            })
        }
        val recordArray = JSONArray()
        records.values.forEach { record ->
            recordArray.put(JSONObject().apply {
                put("step_id", record.stepId)
                put("action_id", record.actionId)
                put("state", record.state.name)
                put("detail", record.detail)
            })
        }
        return JSONObject().apply {
            put("schema_version", SNAPSHOT_SCHEMA_VERSION)
            put("session_id", sessionId)
            put("summary", plan.summary)
            put("steps", steps)
            put("records", recordArray)
        }
    }

    private fun requireNextRunnable(stepId: String): AgentPlanStep {
        val next = nextRunnableStep()
            ?: throw IllegalStateException("The plan is blocked until the previous step is verified.")
        require(next.id == stepId) { "Only the next ordered plan step can be executed." }
        return next
    }

    private fun requireEarlierStepsCompleted(stepId: String) {
        val index = plan.steps.indexOfFirst { it.id == stepId }
        require(index >= 0) { "Unknown plan step." }
        require(plan.steps.take(index).all { records.getValue(it.id).state == PlanStepState.COMPLETED }) {
            "Previous plan steps must be completed first."
        }
    }

    private fun update(stepId: String, state: PlanStepState, detail: String) {
        val old = record(stepId)
        records[stepId] = old.copy(state = state, detail = detail.take(MAX_DETAIL_CHARS))
    }

    companion object {
        const val MAX_DETAIL_CHARS = 300
        const val SNAPSHOT_SCHEMA_VERSION = 1

        /**
         * Restore a persisted ledger without replaying work whose outcome may be ambiguous.
         * DISPATCHED and WAITING_FOR_RESOURCE become UNKNOWN_OUTCOME after process death.
         */
        fun restore(snapshot: JSONObject): AgentPlanExecutionSession {
            require(snapshot.optInt("schema_version", -1) == SNAPSHOT_SCHEMA_VERSION) {
                "Unsupported execution snapshot version."
            }
            val sessionId = snapshot.getString("session_id")
            val stepsJson = snapshot.getJSONArray("steps")
            require(stepsJson.length() in 1..AgentPlanParser.MAX_STEPS) {
                "Persisted execution plan has an invalid step count."
            }
            val steps = ArrayList<AgentPlanStep>(stepsJson.length())
            for (index in 0 until stepsJson.length()) {
                val item = stepsJson.getJSONObject(index)
                val dependenciesJson = item.getJSONArray("depends_on")
                val dependencies = (0 until dependenciesJson.length()).map { dependenciesJson.getString(it) }
                val target = if (item.isNull("target")) null else item.getString("target")
                val text = if (item.isNull("text")) null else item.getString("text")
                steps.add(
                    AgentPlanStep(
                        id = item.getString("id"),
                        operation = AgentOperation.fromWireName(item.getString("operation")),
                        dependsOn = dependencies,
                        target = target,
                        text = text
                    )
                )
            }
            val session = AgentPlanExecutionSession(
                AgentPlan(snapshot.getString("summary"), steps),
                sessionId
            )
            val recordsJson = snapshot.getJSONArray("records")
            require(recordsJson.length() == steps.size) {
                "Persisted execution ledger does not match its plan."
            }
            val seen = linkedSetOf<String>()
            for (index in 0 until recordsJson.length()) {
                val item = recordsJson.getJSONObject(index)
                val stepId = item.getString("step_id")
                require(stepId in session.records && seen.add(stepId)) {
                    "Persisted execution ledger contains an unknown or duplicate step."
                }
                require(item.getString("action_id") == session.actionIdFor(stepId)) {
                    "Persisted action identity does not match its execution session."
                }
                val persistedState = PlanStepState.valueOf(item.getString("state"))
                val safeState = when (persistedState) {
                    PlanStepState.DISPATCHED, PlanStepState.WAITING_FOR_RESOURCE ->
                        PlanStepState.UNKNOWN_OUTCOME
                    else -> persistedState
                }
                val detail = if (safeState == PlanStepState.UNKNOWN_OUTCOME) {
                    "وضعیت اقدام پس از توقف برنامه نامشخص است؛ اجرای مجدد مسدود شد"
                } else {
                    item.optString("detail", "").take(MAX_DETAIL_CHARS)
                }
                session.records[stepId] = PlanStepRecord(
                    stepId = stepId,
                    actionId = session.actionIdFor(stepId),
                    state = safeState,
                    detail = detail
                )
            }
            require(seen.size == steps.size) { "Persisted execution ledger is incomplete." }
            return session
        }
    }
}

data class PlanPolicyContext(
    val actionId: String,
    val appInForeground: Boolean,
    val ownerConfirmed: Boolean,
    val resourceSelected: Boolean = false
)

/** Maps one owner-reviewed plan step into the central Android capability policy. */
object AgentPlanExecutionPolicy {
    fun evaluate(step: AgentPlanStep, context: PlanPolicyContext): PolicyDecision {
        if (!AgentPlanPolicy.isSafeForExecution(step)) {
            return PolicyDecision(false, false, "The typed action is outside the Android execution allowlist.")
        }
        if (context.actionId.isBlank()) {
            return PolicyDecision(false, false, "A stable action identifier is required.")
        }
        if (!context.appInForeground) {
            return PolicyDecision(false, false, "The app must be in the foreground.")
        }
        if (!context.ownerConfirmed) {
            return PolicyDecision(false, true, "The owner must confirm this exact action.")
        }

        if (step.operation == AgentOperation.READ_SELECTED_DOCUMENT && !context.resourceSelected) {
            // This authorizes only opening the system picker, not reading any content.
            return PolicyDecision(true, false, "Owner approved opening the Android document picker.")
        }

        val requirement = AgentPlanPolicy.requirement(step)
        val capability = requirement.capability
            ?: return PolicyDecision(true, false, "Local display action approved.")
        val selected = if (step.operation == AgentOperation.READ_SELECTED_DOCUMENT && context.resourceSelected) {
            setOf(CapabilityId.SELECTED_FILE_READ)
        } else {
            emptySet()
        }
        val actionContext = ActionContext(
            actionId = context.actionId,
            appInForeground = context.appInForeground,
            userSelectedResources = selected,
            confirmedActionIds = setOf(context.actionId)
        )
        return CapabilityCatalog.evaluate(capability, requirement.effect ?: ActionEffect.READ_ONLY, actionContext)
    }
}
