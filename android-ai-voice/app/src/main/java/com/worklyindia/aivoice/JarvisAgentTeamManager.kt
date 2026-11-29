package com.worklyindia.aivoice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local-first task manager for JARVIS specialist teams.
 * A task is not marked complete merely because a model generated a plan.
 */
object JarvisAgentTeamManager {
    data class Team(val id: String, val title: String, val manager: String, val purpose: String)
    data class Task(
        val id: String,
        val goal: String,
        val team: String,
        val manager: String,
        val status: String,
        val progress: Int,
        val steps: List<String>,
        val completedSteps: Set<Int>,
        val report: String,
        val createdAt: Long,
        val updatedAt: Long
    )

    val teams = listOf(
        Team("mobile", "Mobile Control Team", "Mobile Manager", "Android apps, navigation, visible controls and supported phone settings"),
        Team("research", "Research Team", "Research Manager", "Research, compare information and prepare sourced summaries"),
        Team("writing", "Communication Team", "Communication Manager", "Writing, translation, summaries and natural conversation"),
        Team("memory", "Memory Team", "Memory Manager", "User-approved memory and relevant conversation context"),
        Team("schedule", "Planning Team", "Planning Manager", "Reminders, calendar planning and task organization"),
        Team("developer", "Developer Team", "Technical Manager", "Code review, debugging, implementation plans and build diagnostics"),
        Team("general", "General Assistance Team", "Operations Manager", "Tasks that need coordination across specialist teams")
    )

    private const val PREFS = "jarvis_agent_team_manager"
    private const val KEY_TASKS = "tasks"
    private const val MAX_TASKS = 40

    fun teamFor(goal: String): Team {
        val s = goal.lowercase()
        return when {
            listOf("phone", "mobile", "app", "open", "tap", "scroll", "wifi", "bluetooth", "screen", "फोन", "मोबाइल", "ऐप", "खोल").any(s::contains) -> teams[0]
            listOf("search", "research", "find", "look up", "compare", "internet", "खोज", "ढूंढ").any(s::contains) -> teams[1]
            listOf("write", "draft", "translate", "summary", "email", "message", "likh", "anuvad", "लिख", "अनुवाद").any(s::contains) -> teams[2]
            listOf("remember", "memory", "yaad", "याद").any(s::contains) -> teams[3]
            listOf("remind", "reminder", "calendar", "schedule", "alarm", "याद दिला", "समय").any(s::contains) -> teams[4]
            listOf("code", "github", "build", "apk", "bug", "error", "debug", "developer", "कोड", "बिल्ड").any(s::contains) -> teams[5]
            else -> teams[6]
        }
    }

    fun createFromVoice(context: Context, spoken: String, config: JarvisSettingsStore.Config): String? {
        val request = spoken.trim()
        val lower = request.lowercase()
        val isAgentRequest = lower.startsWith("agent ") || lower.startsWith("agent,") ||
            lower.startsWith("agent team") || lower.startsWith("team ") ||
            lower.startsWith("manager ") || lower.startsWith("jarvis agent")
        if (!isAgentRequest) return null

        val goal = request.replace(Regex("(?i)^(jarvis\\s+)?(agent\\s+team|agent|team|manager)\\s*[:,-]?\\s*"), "").trim()
        if (goal.isBlank()) return "Haan, Agent Team Manager ready hai. Bataiye kaunsa kaam karna hai?"
        val team = teamFor(goal)
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val task = Task(id, goal.take(500), team.title, team.manager, "PLANNING", 0, emptyList(), emptySet(), "Agent team assigned. Preparing work plan.", now, now)
        save(context, listOf(task) + tasks(context))
        val prompt = """
You are the operations manager coordinating a specialist AI team for an Android mobile assistant.
Task: ${goal.take(500)}
Assigned specialist team: ${team.title}
Team manager: ${team.manager}
Create a practical execution checklist of 3 to 6 short steps.
Each step must be independently verifiable. Distinguish actions that can be performed with available app capabilities from steps needing user approval or external access.
Do not claim work is already done. Do not invent access, results, or capabilities.
Reply in the same language as the task. Format one step per line, numbered 1 to 6. No markdown decoration or emojis.
""".trimIndent()
        val planned = runCatching { JarvisSettingsStore.generateReply(context, prompt, config) }
        val steps = planned.getOrNull()?.lines()?.map {
            it.trim().replace(Regex("^[0-9]+[.)]\\s*"), "").trim()
        }?.filter { it.isNotBlank() }?.take(6).orEmpty()
        val ready = task.copy(
            status = if (steps.isEmpty()) "NEEDS_REVIEW" else "AWAITING_APPROVAL",
            steps = steps,
            report = planned.getOrNull()?.take(1600) ?: "Could not prepare a plan: ${planned.exceptionOrNull()?.message ?: "AI provider unavailable"}",
            updatedAt = System.currentTimeMillis()
        )
        save(context, listOf(ready) + tasks(context).filterNot { it.id == id })
        return if (steps.isEmpty()) {
            "${team.title} ko kaam assign karne ki koshish ki, lekin plan nahi ban saka. Agent Team Manager mein error dekhiye."
        } else {
            "${team.title} ko kaam assign kar diya hai. ${team.manager} ne ${steps.size} steps ka plan banaya hai. Abhi status approval ka wait kar raha hai; kaam complete nahi hua. Progress dekhne ke liye JARVIS Assistant Tools mein Agent Team Manager kholiye."
        }
    }

    fun tasks(context: Context): List<Task> {
        val array = runCatching { JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TASKS, "[]")) }.getOrNull() ?: JSONArray()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                Task(
                    o.getString("id"), o.getString("goal"), o.getString("team"), o.getString("manager"),
                    o.getString("status"), o.optInt("progress"), o.optJSONArray("steps").toStringList(),
                    o.optJSONArray("completed").toIntSet(), o.optString("report"),
                    o.optLong("createdAt"), o.optLong("updatedAt")
                )
            }.getOrNull()
        }
    }

    fun approve(context: Context, id: String): Task? = update(context, id) {
        if (it.status != "AWAITING_APPROVAL" && it.status != "NEEDS_REVIEW") it
        else it.copy(status = "IN_PROGRESS", report = "Plan approved. Steps are tracked; execution still requires supported actions and verification.", updatedAt = System.currentTimeMillis())
    }

    fun markNextStepDone(context: Context, id: String): Task? = update(context, id) {
        val next = it.steps.indices.firstOrNull { index -> index !in it.completedSteps }
        if (next == null) it
        else {
            val completed = it.completedSteps + next
            val progress = if (it.steps.isEmpty()) 0 else completed.size * 100 / it.steps.size
            it.copy(completedSteps = completed, progress = progress, status = if (progress == 100) "READY_FOR_VERIFICATION" else "IN_PROGRESS", report = "Step ${next + 1} marked complete by the user. This is not automatic device verification.", updatedAt = System.currentTimeMillis())
        }
    }

    fun verifyComplete(context: Context, id: String): Task? = update(context, id) {
        if (it.progress != 100) it
        else it.copy(status = "COMPLETED", report = "All checklist steps were marked complete and the user confirmed the result.", updatedAt = System.currentTimeMillis())
    }

    fun updateStatus(context: Context, id: String, status: String, report: String): Task? = update(context, id) {
        it.copy(status = status, report = report.take(1200), updatedAt = System.currentTimeMillis())
    }

    private fun update(context: Context, id: String, transform: (Task) -> Task): Task? {
        var changed: Task? = null
        val updated = tasks(context).map { task ->
            if (task.id == id) transform(task).also { changed = it } else task
        }
        if (changed != null) save(context, updated)
        return changed
    }

    fun saveTask(context: Context, task: Task) { save(context, listOf(task) + tasks(context).filterNot { it.id == task.id }) }

    private fun save(context: Context, list: List<Task>) {
        val array = JSONArray()
        list.take(MAX_TASKS).forEach { t ->
            val steps = JSONArray(); t.steps.forEach { steps.put(it) }
            val completed = JSONArray(); t.completedSteps.sorted().forEach { completed.put(it) }
            array.put(JSONObject().put("id", t.id).put("goal", t.goal).put("team", t.team)
                .put("manager", t.manager).put("status", t.status).put("progress", t.progress)
                .put("steps", steps).put("completed", completed).put("report", t.report)
                .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TASKS, array.toString()).apply()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
    }

    private fun JSONArray?.toIntSet(): Set<Int> {
        if (this == null) return emptySet()
        return (0 until length()).mapNotNull { optInt(it, -1).takeIf { n -> n >= 0 } }.toSet()
    }

}
