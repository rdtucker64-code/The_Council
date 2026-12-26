package com.dmgallery.campfire

import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

data class AllyOrderOutcome(
    val accepted: Boolean,
    val costsTurn: Boolean,
    val message: String,
    val createdTask: AllyTask? = null,
    val createdHelp: PendingAllyHelp? = null
)

data class PlayerAllyHelpResult(
    val helped: Boolean = false,
    val allyId: String = "",
    val allyName: String = "",
    val grantAdvantage: Boolean = false,
    val dcAdjustment: Int = 0,
    val note: String = ""
)

object AllyBriefingEngine {

    const val BRIEFING_STEP_ROSTER_ID = "BRIEFING"
    const val BRIEFING_STEP_IDX = -1

    /**
     * Generic evidence group counter: counts distinct FOUND clue group codes that belong to [countingSet].
     * Reused across fixtures, endings, and the Journal counter so no fixture duplicates counting logic.
     */
    fun countEvidenceGroups(foundClues: List<ClueEntity>, countingSet: Set<String>): Int {
        if (countingSet.isEmpty()) return 0
        val normalizedSet = countingSet.map { it.trim().uppercase() }.toSet()
        return foundClues
            .filter { it.found }
            .map { PlayerInputRouter.clueGroupOf(it).uppercase() }
            .filter { it in normalizedSet }
            .toSet()
            .size
    }

    fun foundEvidenceCodes(foundClues: List<ClueEntity>, countingSet: Set<String>): Set<String> {
        if (countingSet.isEmpty()) return emptySet()
        val normalizedSet = countingSet.map { it.trim().uppercase() }.toSet()
        return foundClues
            .filter { it.found }
            .map { PlayerInputRouter.clueGroupOf(it).uppercase() }
            .filter { it in normalizedSet }
            .toSet()
    }

    // ------------------------------------------------------------------ Briefing

    fun formatBriefingStepText(briefing: OneShotBriefing): String {
        val parts = mutableListOf<String>()
        if (briefing.target.isNotBlank()) parts.add("Target: ${briefing.target}")
        if (briefing.exitOrRendezvous.isNotBlank()) parts.add("Exit/Rendezvous: ${briefing.exitOrRendezvous}")
        if (briefing.crew.isNotEmpty()) {
            val crewStr = briefing.crew.joinToString("; ") { "${it.name} (${it.jobSummary})" }
            parts.add("Crew: $crewStr")
        }
        if (briefing.successCondition.isNotBlank()) parts.add("Success: ${briefing.successCondition}")
        return "Briefing — " + parts.joinToString(" | ")
    }

    fun formatBriefingDialogue(briefing: OneShotBriefing): String {
        val nextStep = briefing.planSteps.firstOrNull { !it.completed }
        val stepPart = if (nextStep != null) {
            "Step ${nextStep.stepIndex}: ${nextStep.text}"
        } else {
            "All steps done — head for ${briefing.exitOrRendezvous.ifBlank { "the rendezvous" }}."
        }
        return "$stepPart (Full briefing is in your Journal under Quests.)"
    }

    /**
     * Seeds a [OneShotBriefing] into StoryState flags, mirrors it to a KB note,
     * inserts an always-visible DONE briefing step at [BRIEFING_STEP_IDX] (-1, never colliding with step 0),
     * and syncs plan-step completion.
     */
    suspend fun seedBriefing(
        repo: StoryRepository,
        campaignId: String,
        briefing: OneShotBriefing
    ) {
        val dao = repo
        val state = dao.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        NestedFlagsCodec.setOneShotBriefing(flagsObj, briefing)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

        repo.saveBriefingKbNote(campaignId, briefing)

        val briefingStep = QuestStepEntity(
            id = "${briefing.questId}_$BRIEFING_STEP_ROSTER_ID",
            campaignId = campaignId,
            questId = briefing.questId,
            rosterId = BRIEFING_STEP_ROSTER_ID,
            idx = BRIEFING_STEP_IDX,
            text = formatBriefingStepText(briefing),
            status = "DONE",
            triggerType = "MANUAL"
        )
        dao.saveQuestStep(briefingStep)
        syncBriefingProgress(repo, campaignId)
    }

    /**
     * Synchronizes [OneShotBriefing.planSteps] against found clue groups, persisted flags,
     * and DONE [AllyTask]s so Briefing and Quest Log always read the exact same state.
     * Returns the updated briefing (or null if none is seeded).
     */
    suspend fun syncBriefingProgress(
        repo: StoryRepository,
        campaignId: String
    ): OneShotBriefing? {
        val dao = repo
        val state = dao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val briefing = NestedFlagsCodec.getOneShotBriefing(flagsObj) ?: return null

        val foundClueGroups = dao.getClues(campaignId)
            .filter { it.found }
            .map { PlayerInputRouter.clueGroupOf(it).uppercase() }
            .toSet()
        val doneJobIds = NestedFlagsCodec.getAllyTasks(flagsObj)
            .filter { it.status == AllyTaskStatus.DONE }
            .map { it.jobId.uppercase() }
            .toSet()
        val extraObj = flagsObj.optJSONObject("oneShotExtra")
        val hasEnding = NestedFlagsCodec.getOneShotResult(flagsObj) != null

        var changed = false
        val updatedSteps = briefing.planSteps.map { step ->
            if (step.completed) {
                step
            } else {
                val clueHit = step.completionClueGroup.isNotBlank() &&
                    step.completionClueGroup.uppercase() in foundClueGroups
                val anyClueHit = step.completionClueGroupsAny.isNotEmpty() &&
                    step.completionClueGroupsAny.any { it.uppercase() in foundClueGroups }
                val flagHit = step.completionFlag.isNotBlank() && (
                    flagsObj.optBoolean(step.completionFlag, false) ||
                        (extraObj?.optBoolean(step.completionFlag, false) == true)
                    )
                val jobHit = step.completionJobId.isNotBlank() &&
                    step.completionJobId.uppercase() in doneJobIds
                val endingHit = step.completeOnEnding && hasEnding
                if (clueHit || anyClueHit || flagHit || jobHit || endingHit) {
                    changed = true
                    step.copy(completed = true)
                } else {
                    step
                }
            }
        }
        val updatedBriefing = briefing.copy(planSteps = updatedSteps)
        if (changed) {
            NestedFlagsCodec.setOneShotBriefing(flagsObj, updatedBriefing)
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        }

        // Keep any mirrored briefing plan quest_steps in sync if present
        val existingSteps = dao.getStepsForQuest(briefing.questId)
        val firstUncompleted = updatedSteps.firstOrNull { !it.completed }?.stepIndex
        for (planStep in updatedSteps) {
            val match = existingSteps.firstOrNull {
                it.rosterId.equals("BRIEFING_PLAN_${planStep.stepIndex}", ignoreCase = true)
            }
            if (match != null) {
                val desiredStatus = when {
                    planStep.completed -> "DONE"
                    planStep.stepIndex == firstUncompleted -> "ACTIVE"
                    else -> "PENDING"
                }
                if (match.status != desiredStatus) {
                    dao.saveQuestStep(match.copy(status = desiredStatus))
                }
            }
        }
        return updatedBriefing
    }

    fun nextUncompletedStepText(briefing: OneShotBriefing?): String? {
        if (briefing == null) return null
        val next = briefing.planSteps.firstOrNull { !it.completed }
        return next?.text ?: briefing.exitOrRendezvous.takeIf { it.isNotBlank() }?.let { "Rendezvous at $it" }
    }

    // ------------------------------------------------------------------ Orders & Presence

    fun currentLocationOf(npc: NpcEntity): String =
        npc.lastSeenLocationId.ifBlank { npc.homeLocationId }

    fun resolveJobForAlly(
        allyJobs: List<AllyJobSpec>,
        allyId: String,
        jobHint: String?
    ): AllyJobSpec? {
        val candidates = allyJobs.filter { it.allyId == allyId }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1 || jobHint.isNullOrBlank()) return candidates.first()
        val hintLower = jobHint.lowercase()
        val hintTokens = hintLower.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
        return candidates.maxByOrNull { job ->
            val haystack = "${job.jobId.replace('_', ' ')} ${job.skill} ${job.description}".lowercase()
            hintTokens.count { haystack.contains(it) }
        } ?: candidates.first()
    }

    suspend fun handleAllyOrder(
        repo: StoryRepository,
        campaignId: String,
        allyId: String,
        jobHint: String?,
        currentLocationId: String,
        currentTurn: Int,
        currentBell: Int,
        sheet: CharacterSheet? = null,
        random: Random = Random.Default
    ): AllyOrderOutcome {
        val dao = repo
        val state = dao.getState(campaignId)
            ?: return AllyOrderOutcome(false, false, "Unable to issue that order right now.")
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val allNpcs = dao.getNpcs(campaignId)
        val allLocs = dao.getLocations(campaignId).associateBy { it.id }
        val ally = allNpcs.firstOrNull { it.id == allyId }
            ?: return AllyOrderOutcome(false, false, "No such ally is on your crew.")

        if (!ally.status.equals("ALIVE", ignoreCase = true)) {
            return AllyOrderOutcome(false, false, "${ally.name} is unable to act right now.")
        }

        val allyJobs = NestedFlagsCodec.getAllyJobs(flagsObj)
        val job = resolveJobForAlly(allyJobs, ally.id, jobHint)
            ?: return AllyOrderOutcome(false, false, "${ally.name} doesn't have an assigned crew job for that.")

        val currentRoomName = allLocs[currentLocationId]?.name ?: "here"
        val allyLocId = currentLocationOf(ally)
        val allyRoomName = allLocs[allyLocId]?.name ?: "elsewhere"

        // Step A (Player-to-Ally presence): ally must be in the player's room to receive the order. Never silently swap.
        if (job.requiresPresence && allyLocId != currentLocationId) {
            return AllyOrderOutcome(
                accepted = false,
                costsTurn = false,
                message = "${ally.name} isn't in $currentRoomName — they're in $allyRoomName."
            )
        }

        val taskLocId = job.homeTaskLocationId.ifBlank { currentLocationId }
        val taskRoomName = allLocs[taskLocId]?.name ?: currentRoomName
        var travelNote = ""

        // Step B (Ally-to-TaskLocation travel): if the job is in another room, verify an unlocked path and move the ally there on the order
        if (taskLocId != allyLocId) {
            val edges = dao.getEdges(campaignId)
            val path = TieredMapEngine.findShortestUnlockedPath(allyLocId, taskLocId, edges)
            if (path == null) {
                return AllyOrderOutcome(
                    accepted = false,
                    costsTurn = false,
                    message = "${ally.name} can't reach $taskRoomName from $allyRoomName right now — the way is blocked."
                )
            }
            dao.saveNpc(ally.copy(lastSeenLocationId = taskLocId, lastSeenDay = state.day))
            travelNote = "${ally.name} heads from $allyRoomName to $taskRoomName and "
            dao.saveLocationEvent(
                LocationEventEntity(
                    id = UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    locationId = taskLocId,
                    turnNumber = state.clockValue,
                    day = state.day,
                    minute = state.minuteOfDay,
                    text = "${ally.name} arrived in $taskRoomName to begin ${job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }}.",
                    source = "APP"
                )
            )
        }

        val existingTasks = NestedFlagsCodec.getAllyTasks(flagsObj)
        val busyTask = existingTasks.firstOrNull {
            it.allyId == ally.id && (it.status == AllyTaskStatus.ORDERED || it.status == AllyTaskStatus.IN_PROGRESS)
        }
        if (busyTask != null) {
            val busyLabel = busyTask.jobId.replace('_', ' ').lowercase()
            return AllyOrderOutcome(
                accepted = false,
                costsTurn = false,
                message = "${ally.name} is already working on $busyLabel. One job at a time."
            )
        }

        // Enforce once-per-bell cooldown
        val bellCooldownKey = "allyJobLastBell_${ally.id}_${job.jobId}"
        if (job.oncePerBell && flagsObj.has(bellCooldownKey) && flagsObj.optInt(bellCooldownKey, -999) == currentBell) {
            return AllyOrderOutcome(
                accepted = false,
                costsTurn = false,
                message = "${ally.name} already used ${job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }} this bell — wait until the next bell."
            )
        }

        // Immediate on-order crew jobs
        if (job.immediate) {
            val summary = "${ally.name} completes ${job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }}."

            if (job.oncePerBell) {
                flagsObj.put(bellCooldownKey, currentBell)
            }
            val worldFacts = NestedFlagsCodec.getWorldFacts(flagsObj)
            NestedFlagsCodec.setWorldFacts(flagsObj, worldFacts + summary)
            val prevBellActions = NestedFlagsCodec.getLastBellAllyActions(flagsObj)
            NestedFlagsCodec.setLastBellAllyActions(flagsObj, prevBellActions + summary)
            val doneTask = AllyTask(
                id = "${ally.id}_${job.jobId}_imm_b${currentBell}_${UUID.randomUUID().toString().take(6)}",
                allyId = ally.id,
                jobId = job.jobId,
                targetClueId = job.targetClueId,
                locationId = currentLocationId,
                orderedTurn = currentTurn,
                dueBell = currentBell,
                status = AllyTaskStatus.DONE,
                progressNotes = summary
            )
            NestedFlagsCodec.setAllyTasks(flagsObj, existingTasks + doneTask)
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            dao.saveLocationEvent(
                LocationEventEntity(
                    id = UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    locationId = currentLocationId,
                    turnNumber = state.clockValue,
                    day = state.day,
                    minute = state.minuteOfDay,
                    text = summary,
                    source = "APP"
                )
            )
            return AllyOrderOutcome(
                accepted = true,
                costsTurn = true,
                message = summary,
                createdTask = doneTask
            )
        }

        val dueBell = (currentBell + 1).coerceAtLeast(1)
        val newTask = AllyTask(
            id = "${ally.id}_${job.jobId}_b${dueBell}_${UUID.randomUUID().toString().take(6)}",
            allyId = ally.id,
            jobId = job.jobId,
            targetClueId = job.targetClueId,
            locationId = taskLocId,
            orderedTurn = currentTurn,
            dueBell = dueBell,
            status = AllyTaskStatus.ORDERED
        )
        NestedFlagsCodec.setAllyTasks(flagsObj, existingTasks + newTask)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

        val jobLabel = job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }
        if (job.immediate) {
            val immediateOutcomes = runAllyTurns(
                repo = repo,
                campaignId = campaignId,
                newBell = dueBell,
                sheet = sheet,
                random = random
            )
            val thisOutcome = immediateOutcomes.firstOrNull { it.jobId == job.jobId && it.allyId == ally.id }
            val resultNote = thisOutcome?.summary ?: "${ally.name} finishes $jobLabel in $taskRoomName."
            val ackText = if (travelNote.isNotBlank()) {
                "${travelNote}gets right to work in $taskRoomName. $resultNote"
            } else {
                resultNote
            }
            return AllyOrderOutcome(
                accepted = true,
                costsTurn = true,
                message = ackText,
                createdTask = newTask.copy(status = thisOutcome?.status ?: AllyTaskStatus.DONE)
            )
        }

        val ackText = if (travelNote.isNotBlank()) {
            "${travelNote}gets to work on $jobLabel."
        } else {
            "${ally.name} acknowledges your order and gets to work on $jobLabel in $taskRoomName."
        }
        return AllyOrderOutcome(
            accepted = true,
            costsTurn = true,
            message = ackText,
            createdTask = newTask
        )
    }

    // ------------------------------------------------------------------ Help (Both Directions)

    /**
     * Player spends their action to Help an ally on their job.
     * Expires on use OR at the task's due bell (never a short fixed turn count).
     * Requires presence and availability; still costs the action on a fail.
     */
    suspend fun handlePlayerHelpsAlly(
        repo: StoryRepository,
        campaignId: String,
        allyId: String,
        jobHint: String?,
        currentLocationId: String,
        currentBell: Int
    ): AllyOrderOutcome {
        val dao = repo
        val state = dao.getState(campaignId)
            ?: return AllyOrderOutcome(false, true, "You try to lend a hand, but can't coordinate right now.")
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val allNpcs = dao.getNpcs(campaignId)
        val allLocs = dao.getLocations(campaignId).associateBy { it.id }
        val ally = allNpcs.firstOrNull { it.id == allyId }
            ?: return AllyOrderOutcome(false, true, "There's no ally by that name here to help.")

        val currentRoomName = allLocs[currentLocationId]?.name ?: "here"
        val allyLocId = currentLocationOf(ally)
        val allyRoomName = allLocs[allyLocId]?.name ?: "elsewhere"

        if (!ally.status.equals("ALIVE", ignoreCase = true)) {
            return AllyOrderOutcome(false, true, "${ally.name} isn't able to receive help right now.")
        }
        if (allyLocId != currentLocationId) {
            return AllyOrderOutcome(
                accepted = false,
                costsTurn = true,
                message = "${ally.name} isn't in $currentRoomName — they're in $allyRoomName."
            )
        }

        // Generic first-Help attitude rule: first Help directed at any alive, present NPC raises attitude by +1, once per NPC per campaign
        val helpAttKey = "helpAttitudeRaised_${ally.id}"
        var attitudeNote = ""
        if (!flagsObj.optBoolean(helpAttKey, false)) {
            flagsObj.put(helpAttKey, true)
            val newAtt = (ally.attitude + 1).coerceIn(-3, 3)
            if (newAtt != ally.attitude) {
                dao.saveNpc(ally.copy(attitude = newAtt))
                attitudeNote = " ${ally.name} appreciates the help (attitude improved)."
            }
        }

        val allyJobs = NestedFlagsCodec.getAllyJobs(flagsObj)
        val job = resolveJobForAlly(allyJobs, ally.id, jobHint)
        if (job == null) {
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            val msg = if (attitudeNote.isNotBlank()) {
                "You lend ${ally.name} a hand.$attitudeNote"
            } else {
                "You lend ${ally.name} a hand, though you've already earned their goodwill here."
            }
            return AllyOrderOutcome(accepted = true, costsTurn = true, message = msg)
        }

        val tasks = NestedFlagsCodec.getAllyTasks(flagsObj)
        val activeTask = tasks.firstOrNull {
            it.allyId == ally.id && it.jobId == job.jobId &&
                (it.status == AllyTaskStatus.ORDERED || it.status == AllyTaskStatus.IN_PROGRESS)
        }
        val expiresBell = activeTask?.dueBell ?: (currentBell + 1).coerceAtLeast(1)

        val existingHelps = NestedFlagsCodec.getPendingAllyHelps(flagsObj)
            .filter { it.expiresBell >= currentBell }
        if (existingHelps.any { it.helpedAllyId == ally.id && it.jobId == job.jobId }) {
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            return AllyOrderOutcome(
                accepted = false,
                costsTurn = true,
                message = "You're already assisting ${ally.name} on that check — Help doesn't stack.$attitudeNote"
            )
        }

        val help = PendingAllyHelp(
            helpedAllyId = ally.id,
            jobId = job.jobId,
            expiresBell = expiresBell
        )
        NestedFlagsCodec.setPendingAllyHelps(flagsObj, existingHelps + help)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

        val jobLabel = job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }
        return AllyOrderOutcome(
            accepted = true,
            costsTurn = true,
            message = "You step in to assist ${ally.name} with $jobLabel — their next check on it has advantage.$attitudeNote",
            createdHelp = help
        )
    }

    /**
     * Ally helps player: if an alive, present, non-busy ally has a job matching [skill],
     * grants advantage (or DC -4 if the player already has advantage). Max one Help per check.
     */
    suspend fun resolveAllyHelpForPlayer(
        repo: StoryRepository,
        campaignId: String,
        currentLocationId: String,
        skill: String,
        alreadyHasAdvantage: Boolean = false
    ): PlayerAllyHelpResult {
        if (skill.isBlank()) return PlayerAllyHelpResult()
        val dao = repo
        val state = dao.getState(campaignId) ?: return PlayerAllyHelpResult()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val allyJobs = NestedFlagsCodec.getAllyJobs(flagsObj)
        if (allyJobs.isEmpty()) return PlayerAllyHelpResult()

        val busyAllyIds = NestedFlagsCodec.getAllyTasks(flagsObj)
            .filter { it.status == AllyTaskStatus.ORDERED || it.status == AllyTaskStatus.IN_PROGRESS }
            .map { it.allyId }
            .toSet()

        val npcs = dao.getNpcs(campaignId).associateBy { it.id }
        val matchingJob = allyJobs.firstOrNull { job ->
            if (!job.skill.equals(skill, ignoreCase = true)) return@firstOrNull false
            if (job.allyId in busyAllyIds) return@firstOrNull false
            val npc = npcs[job.allyId] ?: return@firstOrNull false
            npc.status.equals("ALIVE", ignoreCase = true) && currentLocationOf(npc) == currentLocationId
        } ?: return PlayerAllyHelpResult()

        val helper = npcs[matchingJob.allyId] ?: return PlayerAllyHelpResult()
        return if (alreadyHasAdvantage) {
            PlayerAllyHelpResult(
                helped = true,
                allyId = helper.id,
                allyName = helper.name,
                grantAdvantage = false,
                dcAdjustment = -4,
                note = "${helper.name} assists your $skill check (DC -4)."
            )
        } else {
            PlayerAllyHelpResult(
                helped = true,
                allyId = helper.id,
                allyName = helper.name,
                grantAdvantage = true,
                dcAdjustment = 0,
                note = "${helper.name} assists your $skill check (advantage)."
            )
        }
    }

    // ------------------------------------------------------------------ Autonomous Bell Execution

    /**
     * Runs all due ally tasks (ordered or autonomous) on a bell tick.
     * - Rolls d20 + bonus vs clue triggerDc (or job.dc), applying RollMode.ADVANTAGE if player Helped.
     * - Success unlocks the same clue group / flag as the player action and syncs the briefing.
     * - Miss by 1-3 = fail-forward partial progress (IN_PROGRESS, lower DC next bell, optional partial flag).
     * - Bigger miss = FAILED with concrete setback note (never silent, never ends the run).
     * - Writes LocationEvent + world fact + lastBellAllyActions for the narrator prompt.
     */
    suspend fun runAllyTurns(
        repo: StoryRepository,
        campaignId: String,
        newBell: Int,
        sheet: CharacterSheet? = null,
        random: Random = Random.Default
    ): List<AllyTurnOutcome> {
        val dao = repo
        val state = dao.getState(campaignId) ?: return emptyList()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val allyJobs = NestedFlagsCodec.getAllyJobs(flagsObj)
        if (allyJobs.isEmpty()) return emptyList()

        val allNpcs = dao.getNpcs(campaignId).associateBy { it.id }
        val allClues = dao.getClues(campaignId)
        val tasks = NestedFlagsCodec.getAllyTasks(flagsObj).toMutableList()
        val helps = NestedFlagsCodec.getPendingAllyHelps(flagsObj)
            .filter { it.expiresBell >= newBell }
            .toMutableList()

        // Queue autonomous allies at their homeTaskLocationId if not already busy or done
        val foundGroups = allClues.filter { it.found }.map { PlayerInputRouter.clueGroupOf(it).uppercase() }.toSet()
        for (job in allyJobs.filter { it.autonomous }) {
            if (job.onlyOnBell > 0 && newBell != job.onlyOnBell) continue
            val ally = allNpcs[job.allyId] ?: continue
            if (!ally.status.equals("ALIVE", ignoreCase = true)) continue
            val allyLoc = currentLocationOf(ally)
            val targetLoc = job.homeTaskLocationId.ifBlank { allyLoc }
            if (job.requiresPresence && allyLoc != targetLoc) continue

            // Optional fact-reveal or clue-group activation gates
            if (job.requiredRevealedFactId.isNotBlank()) {
                val revealedForAlly = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, job.allyId)
                if (job.requiredRevealedFactId !in revealedForAlly) continue
            }
            if (job.requiresClueGroup.isNotBlank() && job.requiresClueGroup.uppercase() !in foundGroups) {
                continue
            }

            val alreadyTracked = if (job.repeatablePerBell) {
                tasks.any { it.allyId == job.allyId && it.jobId == job.jobId && it.dueBell == newBell }
            } else {
                tasks.any {
                    it.allyId == job.allyId && it.jobId == job.jobId &&
                        (it.status == AllyTaskStatus.ORDERED || it.status == AllyTaskStatus.IN_PROGRESS || it.status == AllyTaskStatus.DONE)
                }
            }
            if (alreadyTracked) continue

            // Skip non-repeatable jobs if target clue group or success flag is already unlocked
            if (!job.repeatablePerBell) {
                val clueAlreadyFound = job.unlockClueGroup.isNotBlank() && job.unlockClueGroup.uppercase() in foundGroups
                val flagAlreadySet = job.setFlagOnSuccess.isNotBlank() && flagsObj.optBoolean(job.setFlagOnSuccess, false)
                if (clueAlreadyFound || flagAlreadySet) continue
            }

            tasks.add(
                AllyTask(
                    id = "${job.allyId}_${job.jobId}_auto_b$newBell",
                    allyId = job.allyId,
                    jobId = job.jobId,
                    targetClueId = job.targetClueId,
                    locationId = targetLoc,
                    orderedTurn = 0,
                    dueBell = newBell,
                    status = AllyTaskStatus.ORDERED
                )
            )
        }

        val dueIndices = tasks.indices.filter { idx ->
            val t = tasks[idx]
            (t.status == AllyTaskStatus.ORDERED || t.status == AllyTaskStatus.IN_PROGRESS) && t.dueBell <= newBell
        }
        if (dueIndices.isEmpty()) {
            NestedFlagsCodec.setPendingAllyHelps(flagsObj, helps)
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            return emptyList()
        }

        val outcomes = mutableListOf<AllyTurnOutcome>()
        val narratorLines = mutableListOf<String>()

        for (idx in dueIndices) {
            val task = tasks[idx]
            val job = allyJobs.firstOrNull { it.allyId == task.allyId && it.jobId == task.jobId } ?: continue
            val ally = allNpcs[task.allyId] ?: continue
            if (!ally.status.equals("ALIVE", ignoreCase = true)) continue

            val allyLoc = currentLocationOf(ally)
            val taskLoc = task.locationId.ifBlank { job.homeTaskLocationId.ifBlank { allyLoc } }
            if (job.requiresPresence && allyLoc != taskLoc) {
                continue
            }

            // Reuse clue's triggerDc if available, unless job explicitly specifies a dcOverride
            val linkedClue = allClues.firstOrNull { c ->
                (task.targetClueId.isNotBlank() && (c.id == task.targetClueId || c.rosterId.equals(task.targetClueId, ignoreCase = true))) ||
                    (job.unlockClueGroup.isNotBlank() && PlayerInputRouter.clueGroupOf(c).equals(job.unlockClueGroup, ignoreCase = true))
            }
            val baseDc = when {
                job.dcOverride > 0 -> job.dcOverride
                linkedClue != null && linkedClue.triggerDc > 0 -> linkedClue.triggerDc
                else -> job.dc
            }
            val effectiveDc = (baseDc - task.dcPenaltyBonus).coerceAtLeast(6)

            // Check & consume single-use player Help
            val helpIdx = helps.indexOfFirst { it.helpedAllyId == ally.id && it.jobId == job.jobId && it.expiresBell >= newBell }
            val usedAdvantage = helpIdx >= 0
            if (usedAdvantage) {
                helps.removeAt(helpIdx)
            }

            val d1 = if (job.noRoll) 20 else random.nextInt(1, 21)
            val rolled = if (!job.noRoll && usedAdvantage) maxOf(d1, random.nextInt(1, 21)) else d1
            val total = rolled + job.bonus
            val jobLabel = job.description.ifBlank { job.jobId.replace('_', ' ').lowercase() }

            val (newStatus, summary) = when {
                job.repeatablePerBell && job.unlockClueGroup.isBlank() && job.setFlagOnSuccess.isBlank() -> {
                    // Generic every-bell observation report driven strictly by existing gossip/tamper flags — never invents sightings
                    val pendingTampers = NestedFlagsCodec.getPendingTampers(flagsObj)
                    val gossip = NestedFlagsCodec.getPendingCrewGossip(flagsObj)
                    val sighting = when {
                        pendingTampers.isNotEmpty() -> {
                            val moverName = allNpcs[pendingTampers.first().sourceNpcId]?.name ?: "someone"
                            "${ally.name} watched the area — spotted $moverName hurrying past."
                        }
                        gossip.isNotEmpty() -> {
                            "${ally.name} watched the area — overheard crew whispers about ${gossip.joinToString(", ")}."
                        }
                        else -> {
                            "${ally.name} kept watch ($jobLabel) — nobody passed through."
                        }
                    }
                    tasks[idx] = task.copy(status = AllyTaskStatus.DONE, progressNotes = sighting)
                    AllyTaskStatus.DONE to sighting
                }
                job.noRoll || total >= effectiveDc -> {
                    val clueKey = job.unlockClueGroup.ifBlank { task.targetClueId }
                    if (clueKey.isNotBlank()) {
                        NpcConversationEngine.unlockClueGroupOrId(repo, campaignId, clueKey, sheet, ally.name)
                    }
                    if (job.grantItemOnSuccess.isNotBlank()) {
                        val curSheet = repo.getCharacterSheet(campaignId) ?: sheet
                        if (curSheet != null && curSheet.inventory.none { it.name.equals(job.grantItemOnSuccess, ignoreCase = true) }) {
                            repo.saveCharacterSheet(campaignId, curSheet.withItemAdded(job.grantItemOnSuccess))
                        }
                    }
                    if (job.setFlagOnSuccess.isNotBlank()) {
                        flagsObj.put(job.setFlagOnSuccess, true)
                        flagsObj.optJSONObject("oneShotExtra")?.put(job.setFlagOnSuccess, true)
                    }
                    if (job.alertDeltaOnSuccess != 0) {
                        val extraObj = flagsObj.optJSONObject("oneShotExtra") ?: JSONObject().also { flagsObj.put("oneShotExtra", it) }
                        val alreadyApplied = job.alertOnceFlag.isNotBlank() && extraObj.optBoolean(job.alertOnceFlag, false)
                        if (!alreadyApplied) {
                            if (job.alertOnceFlag.isNotBlank()) extraObj.put(job.alertOnceFlag, true)
                            val curAlert = extraObj.optInt("alert", 0)
                            extraObj.put("alert", (curAlert + job.alertDeltaOnSuccess).coerceIn(0, 3))
                        }
                    }
                    tasks[idx] = task.copy(
                        status = AllyTaskStatus.DONE,
                        progressNotes = if (job.noRoll) "Completed." else "Completed ($total vs DC $effectiveDc)."
                    )
                    val doneText = job.customSuccessMessage.ifBlank {
                        if (job.noRoll) "${ally.name} completed $jobLabel."
                        else "${ally.name} completed $jobLabel — succeeded ($total vs DC $effectiveDc)."
                    }
                    AllyTaskStatus.DONE to doneText
                }
                effectiveDc - total in 1..3 -> {
                    if (job.partialFlagOnNearMiss.isNotBlank()) {
                        flagsObj.put(job.partialFlagOnNearMiss, true)
                    }
                    val nextBonus = (task.dcPenaltyBonus + 2).coerceAtMost(4)
                    tasks[idx] = task.copy(
                        status = AllyTaskStatus.IN_PROGRESS,
                        dueBell = newBell + 1,
                        dcPenaltyBonus = nextBonus,
                        progressNotes = "Partial progress ($total vs DC $effectiveDc); easier on the next attempt."
                    )
                    AllyTaskStatus.IN_PROGRESS to "${ally.name} made partial progress on $jobLabel ($total vs DC $effectiveDc) — nearly there and keeping at it."
                }
                else -> {
                    tasks[idx] = task.copy(
                        status = AllyTaskStatus.FAILED,
                        progressNotes = "Hit a snag ($total vs DC $effectiveDc); needs help or another push."
                    )
                    AllyTaskStatus.FAILED to "${ally.name} hit a snag on $jobLabel ($total vs DC $effectiveDc) — still open to try again or assist."
                }
            }

            // Write LocationEvent at task location + world fact
            dao.saveLocationEvent(
                LocationEventEntity(
                    id = UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    locationId = taskLoc,
                    turnNumber = state.clockValue,
                    day = state.day,
                    minute = state.minuteOfDay,
                    text = summary,
                    source = "APP"
                )
            )
            dao.saveEvent(
                StoryEventEntity(
                    id = UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    day = state.day,
                    minute = state.minuteOfDay,
                    type = "ALLY_ACTION",
                    payload = summary,
                    source = "APP",
                    applied = true
                )
            )

            narratorLines.add(summary)
            outcomes.add(
                AllyTurnOutcome(
                    allyId = ally.id,
                    allyName = ally.name,
                    jobId = job.jobId,
                    locationId = taskLoc,
                    rolled = rolled,
                    bonus = job.bonus,
                    total = total,
                    dc = effectiveDc,
                    usedAdvantage = usedAdvantage,
                    status = newStatus,
                    summary = summary
                )
            )
        }

        // Persist updated tasks, remaining helps, flags, and narrator bell actions
        val freshState = dao.getState(campaignId) ?: state
        val freshFlags = runCatching { JSONObject(freshState.flags) }.getOrDefault(JSONObject())
        // Copy any success/partial/alert flags written above into freshFlags
        for (job in allyJobs) {
            if (job.setFlagOnSuccess.isNotBlank() && flagsObj.optBoolean(job.setFlagOnSuccess, false)) {
                freshFlags.put(job.setFlagOnSuccess, true)
                freshFlags.optJSONObject("oneShotExtra")?.put(job.setFlagOnSuccess, true)
            }
            if (job.partialFlagOnNearMiss.isNotBlank() && flagsObj.optBoolean(job.partialFlagOnNearMiss, false)) {
                freshFlags.put(job.partialFlagOnNearMiss, true)
            }
        }
        flagsObj.optJSONObject("oneShotExtra")?.let { srcExtra ->
            val dstExtra = freshFlags.optJSONObject("oneShotExtra") ?: JSONObject().also { freshFlags.put("oneShotExtra", it) }
            val keys = srcExtra.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                dstExtra.put(k, srcExtra.get(k))
            }
        }
        NestedFlagsCodec.setAllyTasks(freshFlags, tasks)
        NestedFlagsCodec.setPendingAllyHelps(freshFlags, helps)
        NestedFlagsCodec.setLastBellAllyActions(freshFlags, narratorLines)
        repo.saveStateLocked(campaignId, freshState.copy(flags = freshFlags.toString()))

        syncBriefingProgress(repo, campaignId)
        return outcomes
    }
}
