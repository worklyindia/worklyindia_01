package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/** Dashboard for JARVIS specialist teams, task ownership, progress and verification. */
class JarvisAgentTeamActivity : Activity() {
    private lateinit var list: LinearLayout
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 22, 22, 22) }
        root.addView(TextView(this).apply { text = "JARVIS Agent Team Manager"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "One manager assigns each task to a specialist team, tracks checklist progress and asks for final verification. A plan is not proof that the task was completed."
            textSize = 14f; setPadding(0, 10, 0, 14)
        })
        root.addView(TextView(this).apply {
            text = "Available teams:\\n" + JarvisAgentTeamManager.teams.joinToString("\\n") { "• " + it.title + " — " + it.manager }
            textSize = 13f; setPadding(0, 0, 0, 12)
        })
        root.addView(Button(this).apply { text = "Create new Agent task"; isAllCaps = false; setOnClickListener { createTask() } })
        root.addView(Button(this).apply { text = "Refresh task status"; isAllCaps = false; setOnClickListener { renderTasks() } })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(Button(this).apply { text = "Back"; isAllCaps = false; setOnClickListener { finish() } })
        setContentView(root)
        renderTasks()
    }

    private fun createTask() {
        val input = EditText(this).apply { hint = "Tell JARVIS what work to assign"; minLines = 2; maxLines = 4 }
        AlertDialog.Builder(this).setTitle("New Agent Team task").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Assign team") { _, _ -> createTaskInBackground(input.text.toString().trim()) }
            .show()
    }

    private fun createTaskInBackground(goal: String) {
        if (goal.isBlank()) return
        Toast.makeText(this, "Manager is assigning a specialist team…", Toast.LENGTH_SHORT).show()
        executor.execute {
            val result = runCatching {
                val team = JarvisAgentTeamManager.teamFor(goal)
                val config = JarvisSettingsStore.read(this)
                val prompt = """
                    You are the manager of ${team.title}. The task is: $goal
                    Prepare 3 to 6 concise, verifiable checklist steps in the same language as the task.
                    Do not claim any step is complete. State where user approval or external access is needed.
                    Number each step.
                """.trimIndent()
                val plan = JarvisSettingsStore.generateReply(this, prompt, config)
                team to plan
            }
            runOnUiThread {
                val pair = result.getOrNull()
                if (pair == null) {
                    Toast.makeText(this, "Could not create the task plan: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val (team, plan) = pair
                val steps = plan.lines().map { it.trim().replace(Regex("^[0-9]+[.)]\\s*"), "").trim() }.filter { it.isNotBlank() }.take(6)
                val now = System.currentTimeMillis()
                val task = JarvisAgentTeamManager.Task(
                    java.util.UUID.randomUUID().toString(), goal.take(500), team.title, team.manager,
                    if (steps.isEmpty()) "NEEDS_REVIEW" else "AWAITING_APPROVAL", 0, steps, emptySet(),
                    plan.take(1600), now, now
                )
                JarvisAgentTeamManager.saveTask(this, task)
                renderTasks()
            }
        }
    }

    private fun renderTasks() {
        list.removeAllViews()
        val tasks = JarvisAgentTeamManager.tasks(this)
        if (tasks.isEmpty()) {
            list.addView(TextView(this).apply { text = "No tasks yet. Say: Agent, [your task], or create a task here."; textSize = 16f; setPadding(0, 24, 0, 24) })
        }
        tasks.forEach { task ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 16, 16, 16)
                setBackgroundResource(android.R.drawable.dialog_holo_light_frame)
            }
            card.addView(TextView(this).apply { text = task.team + " · " + task.manager; textSize = 14f })
            card.addView(TextView(this).apply { text = task.goal; textSize = 18f; setPadding(0, 8, 0, 8) })
            card.addView(TextView(this).apply { text = "Status: ${task.status.replace('_', ' ')}"; textSize = 14f })
            card.addView(TextView(this).apply { text = "Progress: ${task.progress}%  ·  ${task.completedSteps.size}/${task.steps.size} steps"; textSize = 14f })
            if (task.steps.isNotEmpty()) {
                card.addView(TextView(this).apply {
                    text = task.steps.mapIndexed { i, step -> (if (i in task.completedSteps) "✓ " else "○ ") + (i + 1) + ". " + step }.joinToString("\n")
                    textSize = 14f; setPadding(0, 10, 0, 10)
                })
            }
            card.addView(TextView(this).apply { text = "Manager report: ${task.report}"; textSize = 12f; setPadding(0, 4, 0, 8) })
            card.addView(TextView(this).apply {
                text = "Updated: " + DateFormat.getDateTimeInstance().format(Date(task.updatedAt))
                textSize = 11f
            })
            when (task.status) {
                "AWAITING_APPROVAL", "NEEDS_REVIEW" -> card.addView(Button(this).apply {
                    text = "Approve plan"; isAllCaps = false
                    setOnClickListener {
                        AlertDialog.Builder(this@JarvisAgentTeamActivity)
                            .setTitle("Approve Agent plan?")
                            .setMessage("This approves the checklist only. It does not automatically execute every step.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Approve") { _, _ -> JarvisAgentTeamManager.approve(this@JarvisAgentTeamActivity, task.id); renderTasks() }.show()
                    }
                })
                "IN_PROGRESS" -> {
                    if (task.team == "Mobile Control Team") card.addView(Button(this).apply {
                        text = "Run approved phone task"; isAllCaps = false
                        setOnClickListener { runApprovedMobileTask(task.id, task.goal) }
                    })
                    card.addView(Button(this).apply {
                        text = "Mark next step complete"; isAllCaps = false
                        setOnClickListener {
                            JarvisAgentTeamManager.markNextStepDone(this@JarvisAgentTeamActivity, task.id)
                            renderTasks()
                        }
                    })
                }
                "READY_FOR_VERIFICATION" -> card.addView(Button(this).apply {
                    text = "Verify and complete"; isAllCaps = false
                    setOnClickListener {
                        AlertDialog.Builder(this@JarvisAgentTeamActivity).setTitle("Confirm task completion")
                            .setMessage("Have you checked the actual result and confirmed that the task is complete?")
                            .setNegativeButton("Not yet", null)
                            .setPositiveButton("Yes, verified") { _, _ ->
                                JarvisAgentTeamManager.verifyComplete(this@JarvisAgentTeamActivity, task.id)
                                renderTasks()
                            }.show()
                    }
                })
            }
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 })
        }
    }

    private fun runApprovedMobileTask(taskId: String, goal: String) {
        AlertDialog.Builder(this).setTitle("Run approved phone task?")
            .setMessage("JARVIS will attempt supported Android actions for this request. Actions that are unavailable or blocked will be reported; success is not assumed.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Run") { _, _ ->
                JarvisAgentTeamManager.updateStatus(this, taskId, "IN_PROGRESS", "Mobile Manager started the approved phone task.")
                renderTasks()
                executor.execute {
                    val result = runCatching {
                        MobileActionEngine.execute(this, goal, JarvisSettingsStore.read(this))
                            ?: "No supported phone action was identified for this task."
                    }.getOrElse { "Action attempt failed: ${it.message ?: it.javaClass.simpleName}" }
                    JarvisAgentTeamManager.updateStatus(this, taskId, "IN_PROGRESS", "Mobile Manager action result: $result")
                    runOnUiThread { if (!isFinishing && !isDestroyed) renderTasks() }
                }
            }.show()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
