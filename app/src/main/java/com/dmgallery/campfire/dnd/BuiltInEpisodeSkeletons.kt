package com.dmgallery.campfire

/**
 * Pure-data built-in [EpisodeSkeleton] definitions.
 * Zero hardcoded character names, venue names, or per-skeleton engine branches.
 */
object BuiltInEpisodeSkeletons {

    val MURDER_MYSTERY_SKELETON: EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "murder_mystery_closed_circle",
        titleField = TextField(
            id = "ep_title",
            maxLength = 48,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Episode title",
            defaultFallback = "A Death Behind Locked Doors"
        ),
        hookField = TextField(
            id = "ep_hook",
            maxLength = 220,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Opening hook: body discovered, exits sealed until deadline",
            defaultFallback = "A prominent guest is found dead before the doors reopen."
        ),
        initialStage = "INVESTIGATION",
        isolationMode = EpisodeIsolationMode.CLOSED_CIRCLE,
        stageObjectives = listOf(
            StageObjectiveSpec(
                stageId = "INVESTIGATION",
                objectiveField = TextField(
                    id = "obj_inv",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain-language objective for the quest log (no counts)",
                    defaultFallback = "Question the guests, examine the rooms, and uncover who is responsible before the doors reopen."
                )
            )
        ),
        restPolicy = RestPolicy(
            shortRestMode = RestPolicyMode.ALLOWED,
            longRestMode = RestPolicyMode.DISALLOWED,
            longRestReason = "The killer will escape before dawn if you stop for an 8-hour rest."
        ),
        factionSlots = listOf(
            FactionSlot("local_authority", SignificanceTier.CONNECTED, archetypeTag = "law"),
            FactionSlot("guest_circle", SignificanceTier.BACKGROUND, archetypeTag = "elite")
        ),
        locationSlots = listOf(
            LocationSlot(
                slotId = "hub_lounge",
                layoutTag = "tavern",
                significance = SignificanceTier.CONNECTED,
                connectedTo = listOf("victim_room", "service_area", "locked_office"),
                initiallyLocked = false,
                dangerLevel = 0,
                descriptionField = TextField(
                    id = "loc_hub",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Main gathering room where guests wait",
                    defaultFallback = "A dimly lit main hall where tense guests linger."
                )
            ),
            LocationSlot(
                slotId = "victim_room",
                layoutTag = "cabin",
                significance = SignificanceTier.BACKGROUND,
                connectedTo = listOf("hub_lounge"),
                initiallyLocked = false,
                dangerLevel = 0,
                descriptionField = TextField(
                    id = "loc_victim",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Room where the victim was found",
                    defaultFallback = "A quiet room disturbed by a brief struggle."
                )
            ),
            LocationSlot(
                slotId = "service_area",
                layoutTag = "cellar",
                significance = SignificanceTier.BACKGROUND,
                connectedTo = listOf("hub_lounge"),
                initiallyLocked = false,
                dangerLevel = 1,
                descriptionField = TextField(
                    id = "loc_service",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Back-of-house room with a hearth or furnace",
                    defaultFallback = "A cramped utility room smelling of smoke and oil."
                )
            ),
            LocationSlot(
                slotId = "locked_office",
                layoutTag = "study",
                significance = SignificanceTier.BACKGROUND,
                connectedTo = listOf("hub_lounge"),
                initiallyLocked = true,
                dangerLevel = 0,
                descriptionField = TextField(
                    id = "loc_office",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Locked private office holding financial records",
                    defaultFallback = "A locked office lined with ledgers and cabinets."
                )
            )
        ),
        castSlots = listOf(
            CastSlot(
                slotId = "host_official",
                roleTag = "official",
                significance = SignificanceTier.CONNECTED,
                startLocationSlot = "hub_lounge",
                factionSlot = "local_authority",
                initialAttitude = 1,
                publicBioField = TextField(
                    id = "bio_official",
                    maxLength = 120,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Overworked local official seeking help",
                    defaultFallback = "An anxious official eager to see this resolved quietly."
                )
            ),
            CastSlot(
                slotId = "insider",
                roleTag = "trusted_aide",
                significance = SignificanceTier.CONNECTED,
                startLocationSlot = "hub_lounge",
                factionSlot = "guest_circle",
                canBeCombatant = true,
                enemyTemplate = "Spy",
                hiddenAttributes = setOf("culprit"),
                publicBioField = TextField(
                    id = "bio_insider",
                    maxLength = 120,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Polite, composed insider who manages affairs",
                    defaultFallback = "Composed and attentive, keeping careful track of everyone."
                )
            ),
            CastSlot(
                slotId = "sharp_guest",
                roleTag = "observant_guest",
                significance = SignificanceTier.BACKGROUND,
                startLocationSlot = "hub_lounge",
                factionSlot = "guest_circle",
                publicBioField = TextField(
                    id = "bio_guest",
                    maxLength = 120,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Observant bystander with a sharp tongue",
                    defaultFallback = "Sharp-eyed and impatient to leave."
                )
            ),
            CastSlot(
                slotId = "staff_member",
                roleTag = "worker",
                significance = SignificanceTier.BACKGROUND,
                startLocationSlot = "service_area",
                publicBioField = TextField(
                    id = "bio_staff",
                    maxLength = 120,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Nervous staff member afraid of losing their job",
                    defaultFallback = "Keeps their head down and avoids eye contact."
                )
            )
        ),
        itemSlots = listOf(
            ItemSlot(
                slotId = "office_key",
                holderCastSlot = "host_official",
                isClueItem = false,
                descriptionField = TextField(
                    id = "item_key",
                    maxLength = 80,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Key to the locked office",
                    defaultFallback = "A worn brass office key."
                )
            )
        ),
        knowledgeFacts = listOf(
            KnowledgeFact(
                factId = "f_official_free",
                holderSlot = "host_official",
                gate = GateTemplate(GateKind.FREE),
                topicKeywords = listOf("help", "victim", "start"),
                textField = TextField(
                    id = "txt_official_free",
                    maxLength = 160,
                    kind = TextFieldKind.SPOKEN,
                    roleHint = "Official explains the victim was found dead and asks you to investigate",
                    defaultFallback = "The victim was found dead an hour ago. No one leaves until we know what happened."
                )
            ),
            KnowledgeFact(
                factId = "f_insider_alibi",
                holderSlot = "insider",
                gate = GateTemplate(GateKind.FREE),
                topicKeywords = listOf("alibi", "whereabouts"),
                textField = TextField(
                    id = "txt_insider_alibi",
                    maxLength = 160,
                    kind = TextFieldKind.SPOKEN,
                    roleHint = "Insider describes a routine evening spent in the main hall",
                    defaultFallback = "I spent the evening in the main hall speaking with guests."
                )
            ),
            KnowledgeFact(
                factId = "f_guest_sighting",
                holderSlot = "sharp_guest",
                gate = GateTemplate(GateKind.ROLL, skill = "Persuasion", dc = 12),
                topicKeywords = listOf("corridor", "footsteps", "timing"),
                revealsClueId = "clue_broken_alibi",
                textField = TextField(
                    id = "txt_guest_sighting",
                    maxLength = 160,
                    kind = TextFieldKind.SPOKEN,
                    roleHint = "Guest recounts seeing the insider leaving the back corridor",
                    defaultFallback = "I saw them slip out of the back hall right before the alarm went up."
                )
            ),
            KnowledgeFact(
                factId = "f_staff_hearth",
                holderSlot = "staff_member",
                gate = GateTemplate(GateKind.TRUST, minAttitude = 1),
                topicKeywords = listOf("smoke", "burned", "furnace"),
                revealsClueId = "clue_burned_scrap",
                textField = TextField(
                    id = "txt_staff_hearth",
                    maxLength = 160,
                    kind = TextFieldKind.SPOKEN,
                    roleHint = "Staff member recalls someone burning papers in the service room",
                    defaultFallback = "Someone hurried in here and shoved papers into the hearth."
                )
            ),
            KnowledgeFact(
                factId = "f_insider_pressure",
                holderSlot = "insider",
                gate = GateTemplate(GateKind.CLUE, requiredClueId = "clue_motive_record"),
                topicKeywords = listOf("debt", "motive", "records"),
                revealsClueId = "clue_confession",
                textField = TextField(
                    id = "txt_insider_pressure",
                    maxLength = 160,
                    kind = TextFieldKind.SPOKEN,
                    roleHint = "Defensive outburst when confronted with altered account records",
                    defaultFallback = "You have no right to touch those records—they were going to ruin me!"
                )
            )
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = null,
                deadlineOffsetMinutes = 180,
                phaseCount = 3,
                deadlineOutcome = OutcomeTier.UNCHECKED
            ),
            MechanicModuleSpec.ClueVerdict(
                clues = listOf(
                    ClueSlotSpec(
                        clueId = "clue_victim_room",
                        locationSlot = "victim_room",
                        skill = "Investigation",
                        dc = 11,
                        textField = TextField(
                            id = "txt_clue_1",
                            maxLength = 140,
                            kind = TextFieldKind.DESCRIPTIVE,
                            roleHint = "Physical clue at the scene of the struggle",
                            defaultFallback = "A torn cufflink caught under the latch."
                        )
                    ),
                    ClueSlotSpec(
                        clueId = "clue_broken_alibi",
                        locationSlot = "hub_lounge",
                        viaKnowledgeFactId = "f_guest_sighting",
                        textField = TextField(
                            id = "txt_clue_2",
                            maxLength = 140,
                            kind = TextFieldKind.DESCRIPTIVE,
                            roleHint = "Guest account contradicting an evening alibi",
                            defaultFallback = "Witness testimony places the insider near the back corridor."
                        )
                    ),
                    ClueSlotSpec(
                        clueId = "clue_burned_scrap",
                        locationSlot = "service_area",
                        viaKnowledgeFactId = "f_staff_hearth",
                        textField = TextField(
                            id = "txt_clue_3",
                            maxLength = 140,
                            kind = TextFieldKind.DESCRIPTIVE,
                            roleHint = "Half-burned document recovered from the hearth",
                            defaultFallback = "A charred scrap bearing an official seal."
                        )
                    ),
                    ClueSlotSpec(
                        clueId = "clue_motive_record",
                        locationSlot = "locked_office",
                        skill = "Investigation",
                        dc = 12,
                        textField = TextField(
                            id = "txt_clue_4",
                            maxLength = 140,
                            kind = TextFieldKind.DESCRIPTIVE,
                            roleHint = "Financial record found inside the locked office",
                            defaultFallback = "Altered account records showing massive embezzlement."
                        )
                    ),
                    ClueSlotSpec(
                        clueId = "clue_confession",
                        locationSlot = "hub_lounge",
                        viaKnowledgeFactId = "f_insider_pressure",
                        textField = TextField(
                            id = "txt_clue_5",
                            maxLength = 140,
                            kind = TextFieldKind.DESCRIPTIVE,
                            roleHint = "Slip of the tongue under pressure",
                            defaultFallback = "A panicked admission about the altered records."
                        )
                    )
                ),
                minCluesForSuccess = 3,
                minCluesForPartial = 2,
                targetSlotId = "insider",
                authoritySlotId = "host_official",
                allowWrongAccusationRetry = false
            ),
            MechanicModuleSpec.Counter(
                counters = listOf(
                    WorldCounterState(
                        key = "tension",
                        label = "Tension",
                        value = 0,
                        min = 0,
                        max = 5,
                        deltaPerInterval = 1,
                        intervalMinutes = 60
                    )
                ),
                thresholds = listOf(
                    CounterThresholdSpec(
                        thresholdId = "tension_boiling_over",
                        counterKey = "tension",
                        op = CounterThresholdOp.AT_LEAST,
                        value = 2,
                        effects = listOf(
                            WorldEffectSpec(WorldEffectKind.DELTA_NPC_ATTITUDE, target = "sharp_guest", amount = -1),
                            WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "room_tense", value = "true")
                        ),
                        once = true
                    )
                )
            )
        ),
        rules = listOf(
            Rule(
                ruleId = "unlock_office_via_official",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                triggerFilter = "REQUEST_ACCESS",
                                        actionKeywords = listOf("office key", "unlock the office", "access to the office", "check the ledger", "key to the office"),
                conditions = ConditionExpr.Leaf(
                    WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_LEAST, target = "host_official", threshold = 1)
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.GIVE_ITEM, target = "office_key", amount = 1),
                    WorldEffectSpec(WorldEffectKind.UNLOCK_LOCATION, target = "locked_office")
                ),
                priority = 40,
                once = true
            ),
            Rule(
                ruleId = "unlock_office_via_lockpick",
                trigger = EpisodeTriggerKind.ON_ROLL_RESOLVED,
                triggerFilter = "pick_office_lock",
                actionKeywords = listOf("pick the lock", "pick lock", "lockpick", "force the door", "break down the door", "break into the office", "open the office door"),
                rollSkill = "Sleight of Hand",
                rollDc = 12,
                conditions = ConditionExpr.Leaf(
                    WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "pick_office_lock")
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.UNLOCK_LOCATION, target = "locked_office")
                ),
                priority = 40,
                once = true
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "insider", value = "ARRESTED")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "local_authority", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 75))
                ),
                gainingFactionSlots = listOf("local_authority"),
                losingFactionSlots = listOf("guest_circle"),
                epilogueField = TextField(
                    id = "epi_win",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: responsible party arrested with solid proof",
                    defaultFallback = "Confronted with airtight proof, the responsible party is taken into custody."
                )
            ),
            OutcomeTier.PARTIAL to OutcomeBlock(
                tier = OutcomeTier.PARTIAL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "insider", value = "FLED")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "local_authority", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("local_authority"),
                epilogueField = TextField(
                    id = "epi_partial",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: exposed suspect slips away in the chaos",
                    defaultFallback = "Your accusation exposes the truth, though they slip away in the chaos."
                )
            ),
            OutcomeTier.FAIL to OutcomeBlock(
                tier = OutcomeTier.FAIL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "local_authority", value = "standing", amount = -2))
                ),
                losingFactionSlots = listOf("local_authority"),
                epilogueField = TextField(
                    id = "epi_fail",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: wrong person detained while real threat escapes",
                    defaultFallback = "The wrong guest is detained while the real threat slips into the night."
                )
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "insider", value = "FLED")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "guest_circle", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("guest_circle"),
                losingFactionSlots = listOf("local_authority"),
                epilogueField = TextField(
                    id = "epi_timeout",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: deadline passes and the case goes cold",
                    defaultFallback = "The deadline passes with the doors thrown open and the truth left unproved."
                )
            )
        )
    )

    val CLEAR_SITE_SKELETON: EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "clear_site",
        titleField = TextField(
            id = "cs_title",
            maxLength = 48,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Title for clearing a dangerous site",
            defaultFallback = "Clear the Troubled Ground"
        ),
        hookField = TextField(
            id = "cs_hook",
            maxLength = 220,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Opening hook: local patron asks you to clear hostile presence at a nearby site",
            defaultFallback = "Hostile intruders have seized a nearby site and driven off the locals."
        ),
        initialStage = "APPROACH",
        isolationMode = EpisodeIsolationMode.OPEN_WORLD,
        stageObjectives = listOf(
            StageObjectiveSpec(
                stageId = "APPROACH",
                objectiveField = TextField(
                    id = "cs_obj_approach",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain objective: enter the site and drive out the threat",
                    defaultFallback = "Travel to the troubled site and drive out the hostile threat."
                )
            )
        ),
        restPolicy = RestPolicy(
            shortRestMode = RestPolicyMode.ALLOWED,
            longRestMode = RestPolicyMode.DANGER_CHECK
        ),
        factionSlots = listOf(
            FactionSlot("patron_faction", SignificanceTier.CONNECTED, archetypeTag = "civic"),
            FactionSlot("rival_faction", SignificanceTier.BACKGROUND, archetypeTag = "hostile")
        ),
        locationSlots = listOf(
            LocationSlot(
                slotId = "approach_yard",
                significance = SignificanceTier.CONNECTED,
                layoutTag = "EXTERIOR",
                dangerLevel = 1,
                connectedTo = listOf("infested_site"),
                descriptionField = TextField(
                    id = "cs_loc_approach",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Staging yard or trailhead outside the troubled site",
                    defaultFallback = "A windswept trailhead where abandoned tools lie scattered near the fence."
                )
            ),
            LocationSlot(
                slotId = "infested_site",
                significance = SignificanceTier.ANCHOR,
                layoutTag = "INTERIOR",
                dangerLevel = 3,
                connectedTo = listOf("approach_yard"),
                descriptionField = TextField(
                    id = "cs_loc_site",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Main troubled cabin, ruin, or hideout to be cleared",
                    defaultFallback = "A dim timber hall echoing with scrapes and hostile movement in the shadows."
                )
            )
        ),
        castSlots = listOf(
            CastSlot(
                slotId = "site_patron",
                significance = SignificanceTier.CONNECTED,
                factionSlot = "patron_faction",
                startLocationSlot = "approach_yard",
                roleTag = "local_patron",
                initialAttitude = 1,
                publicBioField = TextField(
                    id = "cs_bio_patron",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the local patron who needs the site cleared",
                    defaultFallback = "A weathered caretaker waiting at a safe distance for someone to clear the place."
                )
            )
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = null,
                deadlineOffsetMinutes = 720,
                phaseCount = 2,
                deadlineOutcome = OutcomeTier.UNCHECKED
            ),
            MechanicModuleSpec.SiteClear(
                siteLocationSlot = "infested_site",
                targetClears = 1,
                enemyRole = "Site Raider",
                enemyCount = 2,
                successOutcome = OutcomeTier.SUCCESS,
                defeatOutcome = OutcomeTier.FAIL,
                fleeOutcome = OutcomeTier.PARTIAL
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "patron_faction", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 60)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.GRANT_XP, amount = 150))
                ),
                gainingFactionSlots = listOf("patron_faction"),
                losingFactionSlots = listOf("rival_faction"),
                epilogueField = TextField(
                    id = "cs_epi_success",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: site is cleared and safe for locals to return",
                    defaultFallback = "The threat is driven out and the site is safe for the locals to reclaim."
                )
            ),
            OutcomeTier.PARTIAL to OutcomeBlock(
                tier = OutcomeTier.PARTIAL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "patron_faction", value = "standing", amount = 1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 25))
                ),
                gainingFactionSlots = listOf("patron_faction"),
                epilogueField = TextField(
                    id = "cs_epi_partial",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: pulled back after testing the threat",
                    defaultFallback = "You pull back to safety with a clearer picture of the danger still lurking inside."
                )
            ),
            OutcomeTier.FAIL to OutcomeBlock(
                tier = OutcomeTier.FAIL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "patron_faction", value = "standing", amount = -1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "rival_faction", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("rival_faction"),
                losingFactionSlots = listOf("patron_faction"),
                epilogueField = TextField(
                    id = "cs_epi_fail",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: driven back from the site",
                    defaultFallback = "The hostiles hold the ground and force a retreat before the place can be secured."
                )
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "rival_faction", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("rival_faction"),
                losingFactionSlots = listOf("patron_faction"),
                epilogueField = TextField(
                    id = "cs_epi_timeout",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: site left unchecked and intruders dig in",
                    defaultFallback = "Left unchallenged, the intruders fortify the site and tighten their hold on the road."
                )
            )
        )
    )

    val EXTRACT_RESCUE_SKELETON: EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "extract_rescue",
        titleField = TextField(
            id = "er_title",
            maxLength = 48,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Title for a timed rescue mission",
            defaultFallback = "Race Against the Rope"
        ),
        hookField = TextField(
            id = "er_hook",
            maxLength = 220,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Opening hook: a captive is bound in danger with time running short",
            defaultFallback = "A local captive has been tied up at a hazardous crossing and time is running out."
        ),
        initialStage = "RESCUE",
        isolationMode = EpisodeIsolationMode.OPEN_WORLD,
        stageObjectives = listOf(
            StageObjectiveSpec(
                stageId = "RESCUE",
                objectiveField = TextField(
                    id = "er_obj_rescue",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain objective: reach the captive and cut them free before time runs out",
                    defaultFallback = "Reach the crossing and free the captive before disaster strikes."
                )
            )
        ),
        restPolicy = RestPolicy(
            shortRestMode = RestPolicyMode.DANGER_CHECK,
            longRestMode = RestPolicyMode.DISALLOWED,
            longRestReason = "There is no time for an 8-hour rest while the captive is in immediate danger."
        ),
        factionSlots = listOf(
            FactionSlot("ally_faction", SignificanceTier.CONNECTED, archetypeTag = "civic"),
            FactionSlot("captor_faction", SignificanceTier.CONNECTED, archetypeTag = "outlaw")
        ),
        locationSlots = listOf(
            LocationSlot(
                slotId = "staging_edge",
                significance = SignificanceTier.CONNECTED,
                layoutTag = "EXTERIOR",
                dangerLevel = 1,
                connectedTo = listOf("hazard_point"),
                descriptionField = TextField(
                    id = "er_loc_staging",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Overlook or brush line just before the hazard crossing",
                    defaultFallback = "A low ridge overlooking the crossing where hurried hoofprints cut into the mud."
                )
            ),
            LocationSlot(
                slotId = "hazard_point",
                significance = SignificanceTier.ANCHOR,
                layoutTag = "EXTERIOR",
                dangerLevel = 2,
                connectedTo = listOf("staging_edge"),
                descriptionField = TextField(
                    id = "er_loc_hazard",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "The crossing, tracks, or ledge where the captive is bound",
                    defaultFallback = "An exposed crossing humming with rising danger as heavy ropes pin the captive down."
                )
            )
        ),
        castSlots = listOf(
            CastSlot(
                slotId = "captive",
                significance = SignificanceTier.ANCHOR,
                factionSlot = "ally_faction",
                startLocationSlot = "hazard_point",
                roleTag = "captive",
                initialAttitude = 1,
                initialState = "BOUND",
                publicBioField = TextField(
                    id = "er_bio_captive",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the bound captive",
                    defaultFallback = "A bound local struggling against knotted hemp ropes and calling for help."
                )
            ),
            CastSlot(
                slotId = "lookout",
                significance = SignificanceTier.BACKGROUND,
                factionSlot = "captor_faction",
                startLocationSlot = "hazard_point",
                roleTag = "lookout",
                initialAttitude = -2,
                canBeCombatant = true,
                publicBioField = TextField(
                    id = "er_bio_lookout",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the captor lookout watching the crossing",
                    defaultFallback = "A nervous outlaw lookout keeping watch beside the crossing."
                )
            )
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = null,
                deadlineOffsetMinutes = 120,
                phaseCount = 3,
                deadlineOutcome = OutcomeTier.UNCHECKED
            ),
            MechanicModuleSpec.Counter(
                counters = listOf(
                    WorldCounterState(
                        key = "danger",
                        label = "Approaching Danger",
                        value = 0,
                        min = 0,
                        max = 3,
                        deltaPerInterval = 1,
                        intervalMinutes = 40
                    )
                )
            )
        ),
        rules = listOf(
            Rule(
                ruleId = "free_captive",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                triggerFilter = "FREE_CAPTIVE",
                actionKeywords = listOf("untie", "cut the ropes", "free the captive", "release"),
                conditions = ConditionExpr.AllOf(
                    listOf(
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "hazard_point")),
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.NPC_STATE_IS, target = "captive", value = "BOUND"))
                    )
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "captive", value = "RESCUED"),
                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.SUCCESS.name)
                ),
                priority = 20,
                once = true
            ),
            Rule(
                ruleId = "rescue_combat_defeat",
                trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                triggerFilter = "DEFEAT",
                conditions = ConditionExpr.AllOf(emptyList()),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.FAIL.name)
                ),
                priority = 25,
                once = true
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "captive", value = "RESCUED")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "ally_faction", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 70)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.GRANT_XP, amount = 175))
                ),
                gainingFactionSlots = listOf("ally_faction"),
                losingFactionSlots = listOf("captor_faction"),
                epilogueField = TextField(
                    id = "er_epi_success",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: captive cut free in time and brought to safety",
                    defaultFallback = "You slash the ropes and pull the captive clear just before danger sweeps through."
                )
            ),
            OutcomeTier.FAIL to OutcomeBlock(
                tier = OutcomeTier.FAIL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "captive", value = "DEAD")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "ally_faction", value = "standing", amount = -2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "captor_faction", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("captor_faction"),
                losingFactionSlots = listOf("ally_faction"),
                epilogueField = TextField(
                    id = "er_epi_fail",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: defeated before the captive could be freed",
                    defaultFallback = "You are driven back before the ropes can be cut, and the captive is lost."
                )
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "captive", value = "DEAD")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "ally_faction", value = "standing", amount = -1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "captor_faction", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("captor_faction"),
                losingFactionSlots = listOf("ally_faction"),
                epilogueField = TextField(
                    id = "er_epi_timeout",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: time ran out before the captive could be reached",
                    defaultFallback = "Time runs out before anyone reaches the crossing, leaving only silence behind."
                )
            )
        )
    )

    val HEIST_INFILTRATION_SKELETON: EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "heist_infiltration",
        titleField = TextField(
            id = "hi_title",
            maxLength = 48,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Title for a stealth vault infiltration",
            defaultFallback = "Quiet Hands in the Vault"
        ),
        hookField = TextField(
            id = "hi_hook",
            maxLength = 220,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Opening hook: slip past guards, open the vault, and escape with the prize",
            defaultFallback = "A guarded strongbox sits behind a locked door waiting for quiet hands."
        ),
        initialStage = "INFILTRATE",
        isolationMode = EpisodeIsolationMode.OPEN_WORLD,
        stageObjectives = listOf(
            StageObjectiveSpec(
                stageId = "INFILTRATE",
                objectiveField = TextField(
                    id = "hi_obj_infiltrate",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain objective: bypass security into the locked vault",
                    defaultFallback = "Slip past the watch, open the locked vault, and secure the prize without raising the alarm."
                )
            ),
            StageObjectiveSpec(
                stageId = "EXTRACT",
                objectiveField = TextField(
                    id = "hi_obj_extract",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain objective: grab the prize and return to the outer entry",
                    defaultFallback = "Take the prize from the vault and slip back out through the outer entry."
                )
            )
        ),
        restPolicy = RestPolicy(
            shortRestMode = RestPolicyMode.DANGER_CHECK,
            longRestMode = RestPolicyMode.DISALLOWED,
            longRestReason = "The guard shift changes before dawn; you cannot stop for an 8-hour rest here."
        ),
        factionSlots = listOf(
            FactionSlot("client_faction", SignificanceTier.CONNECTED, archetypeTag = "guild"),
            FactionSlot("target_faction", SignificanceTier.CONNECTED, archetypeTag = "authority")
        ),
        locationSlots = listOf(
            LocationSlot(
                slotId = "outer_entry",
                significance = SignificanceTier.CONNECTED,
                layoutTag = "INTERIOR",
                dangerLevel = 1,
                connectedTo = listOf("secure_vault"),
                descriptionField = TextField(
                    id = "hi_loc_entry",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Shadowed service hall outside the locked vault door",
                    defaultFallback = "A shadowed service hall with lantern light pooling beneath an iron-bound door."
                )
            ),
            LocationSlot(
                slotId = "secure_vault",
                significance = SignificanceTier.ANCHOR,
                layoutTag = "INTERIOR",
                initiallyLocked = true,
                dangerLevel = 2,
                connectedTo = listOf("outer_entry"),
                descriptionField = TextField(
                    id = "hi_loc_vault",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Locked vault room holding the target strongbox",
                    defaultFallback = "A cool stone strongroom lined with shelves and a heavy sealed strongbox at its center."
                )
            )
        ),
        itemSlots = listOf(
            ItemSlot(
                slotId = "vault_prize",
                locationSlot = "secure_vault",
                descriptionField = TextField(
                    id = "hi_item_prize",
                    maxLength = 120,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Target strongbox or ledger inside the vault",
                    defaultFallback = "A wax-sealed iron strongbox heavy with ledgers and stamped coin."
                )
            )
        ),
        castSlots = listOf(
            CastSlot(
                slotId = "guard_watcher",
                significance = SignificanceTier.BACKGROUND,
                factionSlot = "target_faction",
                startLocationSlot = "outer_entry",
                roleTag = "sentry",
                initialAttitude = -1,
                canBeCombatant = true,
                publicBioField = TextField(
                    id = "hi_bio_sentry",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the sentry patrolling the outer hall",
                    defaultFallback = "A bored sentry pacing the hall with a ring of keys clinking at the belt."
                )
            )
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = null,
                deadlineOffsetMinutes = 240,
                phaseCount = 3,
                deadlineOutcome = OutcomeTier.UNCHECKED
            ),
            MechanicModuleSpec.Counter(
                counters = listOf(
                    WorldCounterState(
                        key = "alert",
                        label = "Security Alert",
                        value = 0,
                        min = 0,
                        max = 3
                    )
                ),
                thresholds = listOf(
                    CounterThresholdSpec(
                        thresholdId = "high_alert_alarm",
                        counterKey = "alert",
                        op = CounterThresholdOp.AT_LEAST,
                        value = 3,
                        effects = listOf(
                            WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "alarm_raised", value = "true"),
                            WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.FAIL.name)
                        ),
                        once = true
                    )
                )
            )
        ),
        rules = listOf(
            Rule(
                ruleId = "heist_unlock_vault",
                trigger = EpisodeTriggerKind.ON_ROLL_RESOLVED,
                triggerFilter = "stealth",
                actionKeywords = listOf(
                    "pick the lock",
                    "pick the vault lock",
                    "unlock the vault",
                    "open the vault",
                    "slip into the vault",
                    "bypass the lock"
                ),
                rollSkill = "Stealth",
                rollDc = 12,
                conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "stealth")),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.UNLOCK_LOCATION, target = "secure_vault"),
                    WorldEffectSpec(WorldEffectKind.SET_STAGE, value = "EXTRACT")
                ),
                priority = 15,
                once = true
            ),
            Rule(
                ruleId = "heist_failed_stealth_alert",
                trigger = EpisodeTriggerKind.ON_ROLL_RESOLVED,
                triggerFilter = "stealth",
                conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "stealth", negate = true)),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "alert", amount = 2)
                ),
                priority = 18,
                once = false
            ),
            Rule(
                ruleId = "heist_take_prize",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                triggerFilter = "TAKE_PRIZE",
                actionKeywords = listOf("take the strongbox", "grab the prize", "seize the strongbox", "pocket the ledger"),
                conditions = ConditionExpr.AllOf(
                    listOf(
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "secure_vault")),
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.ITEM_HELD, target = "vault_prize", negate = true))
                    )
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.GIVE_ITEM, target = "vault_prize", amount = 1),
                    WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "prize_taken", value = "true")
                ),
                priority = 20,
                once = true
            ),
            Rule(
                ruleId = "heist_extract_success",
                trigger = EpisodeTriggerKind.ON_LOCATION_ENTERED,
                triggerFilter = "outer_entry",
                conditions = ConditionExpr.AllOf(
                    listOf(
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "outer_entry")),
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.ITEM_HELD, target = "vault_prize"))
                    )
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.SUCCESS.name)
                ),
                priority = 20,
                once = true
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "client_faction", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "target_faction", value = "standing", amount = -1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 100)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.GRANT_XP, amount = 200))
                ),
                gainingFactionSlots = listOf("client_faction"),
                losingFactionSlots = listOf("target_faction"),
                epilogueField = TextField(
                    id = "hi_epi_success",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: clean escape with the vault prize",
                    defaultFallback = "You slip out into the dark with the prize secured before anyone notices the open vault."
                )
            ),
            OutcomeTier.PARTIAL to OutcomeBlock(
                tier = OutcomeTier.PARTIAL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "client_faction", value = "standing", amount = 1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 40))
                ),
                gainingFactionSlots = listOf("client_faction"),
                epilogueField = TextField(
                    id = "hi_epi_partial",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: escaped with partial spoils",
                    defaultFallback = "You make it clear of the perimeter with only part of the haul."
                )
            ),
            OutcomeTier.FAIL to OutcomeBlock(
                tier = OutcomeTier.FAIL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "target_faction", value = "standing", amount = -2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "client_faction", value = "standing", amount = -1))
                ),
                gainingFactionSlots = listOf("target_faction"),
                losingFactionSlots = listOf("client_faction"),
                epilogueField = TextField(
                    id = "hi_epi_fail",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: alarm bells ring and the vault is sealed",
                    defaultFallback = "Warning bells clang through the halls as guards seal the vault and force you out empty-handed."
                )
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "client_faction", value = "standing", amount = -1))
                ),
                losingFactionSlots = listOf("client_faction"),
                epilogueField = TextField(
                    id = "hi_epi_timeout",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: window closes as fresh guards arrive",
                    defaultFallback = "Fresh patrols relieve the watch and the chance to slip inside closes."
                )
            )
        )
    )

    val OUTPOST_DEFENSE_SKELETON: EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "outpost_defense",
        titleField = TextField(
            id = "od_title",
            maxLength = 48,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Title for holding an outpost against waves of attackers",
            defaultFallback = "Hold the Outpost Wall"
        ),
        hookField = TextField(
            id = "od_hook",
            maxLength = 220,
            kind = TextFieldKind.DESCRIPTIVE,
            roleHint = "Opening hook: raiders mass outside the wall and the defenders must hold until dawn",
            defaultFallback = "Torches gather beyond the timber wall as raiders prepare to test the gate."
        ),
        initialStage = "DEFEND",
        isolationMode = EpisodeIsolationMode.CLOSED_CIRCLE,
        stageObjectives = listOf(
            StageObjectiveSpec(
                stageId = "DEFEND",
                objectiveField = TextField(
                    id = "od_obj_defend",
                    maxLength = 120,
                    kind = TextFieldKind.OBJECTIVE,
                    roleHint = "Plain objective: hold the gate against every assault wave",
                    defaultFallback = "Brace the defenses and repel the raiders until the assault breaks."
                )
            )
        ),
        restPolicy = RestPolicy(
            shortRestMode = RestPolicyMode.ALLOWED,
            longRestMode = RestPolicyMode.DISALLOWED,
            longRestReason = "The walls won't hold until dawn if you stop for an 8-hour rest."
        ),
        factionSlots = listOf(
            FactionSlot("garrison_faction", SignificanceTier.CONNECTED, archetypeTag = "military"),
            FactionSlot("raider_faction", SignificanceTier.CONNECTED, archetypeTag = "raider")
        ),
        locationSlots = listOf(
            LocationSlot(
                slotId = "outer_gate",
                significance = SignificanceTier.ANCHOR,
                layoutTag = "EXTERIOR",
                dangerLevel = 3,
                connectedTo = listOf("inner_courtyard"),
                descriptionField = TextField(
                    id = "od_loc_gate",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Fortified outer gate and timber palisade facing the assault",
                    defaultFallback = "A scarred timber gatehouse lit by pitch braziers facing the dark approach."
                )
            ),
            LocationSlot(
                slotId = "inner_courtyard",
                significance = SignificanceTier.CONNECTED,
                layoutTag = "EXTERIOR",
                dangerLevel = 1,
                connectedTo = listOf("outer_gate"),
                descriptionField = TextField(
                    id = "od_loc_courtyard",
                    maxLength = 160,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Supply yard behind the outer wall",
                    defaultFallback = "A mud-churned courtyard stacked with arrow crates, timber braces, and water barrels."
                )
            )
        ),
        castSlots = listOf(
            CastSlot(
                slotId = "gate_captain",
                significance = SignificanceTier.CONNECTED,
                factionSlot = "garrison_faction",
                startLocationSlot = "outer_gate",
                roleTag = "gate_captain",
                initialAttitude = 1,
                publicBioField = TextField(
                    id = "od_bio_captain",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the officer holding the outer gate",
                    defaultFallback = "A hoarse-voiced officer watching the dark ridge with a drawn blade."
                )
            ),
            CastSlot(
                slotId = "quartermaster",
                significance = SignificanceTier.BACKGROUND,
                factionSlot = "garrison_faction",
                startLocationSlot = "inner_courtyard",
                roleTag = "quartermaster",
                initialAttitude = 0,
                publicBioField = TextField(
                    id = "od_bio_qm",
                    maxLength = 140,
                    kind = TextFieldKind.DESCRIPTIVE,
                    roleHint = "Public bio of the supply keeper in the courtyard",
                    defaultFallback = "A soot-streaked supply keeper handing out bundles of arrows and pitch."
                )
            )
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = null,
                deadlineOffsetMinutes = 240,
                phaseCount = 3,
                deadlineOutcome = OutcomeTier.SUCCESS
            ),
            MechanicModuleSpec.WaveDefense(
                defenseLocationSlot = "outer_gate",
                totalWaves = 3,
                waveIntervalMinutes = 60,
                enemyRole = "Siege Raider",
                baseEnemyCount = 2,
                maxBreaches = 2,
                holdOutcome = OutcomeTier.SUCCESS,
                breachOutcome = OutcomeTier.FAIL
            )
        ),
        rules = listOf(
            Rule(
                ruleId = "fortify_outer_gate",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                triggerFilter = "FORTIFY",
                actionKeywords = listOf("barricade the gate", "fortify the wall", "brace the gate"),
                conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "outer_gate")),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "gate_fortified", value = "true"),
                    WorldEffectSpec(WorldEffectKind.DELTA_NPC_ATTITUDE, target = "gate_captain", amount = 1)
                ),
                priority = 15,
                once = true
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "garrison_faction", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "raider_faction", value = "standing", amount = -1)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 90)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.GRANT_XP, amount = 225))
                ),
                gainingFactionSlots = listOf("garrison_faction"),
                losingFactionSlots = listOf("raider_faction"),
                epilogueField = TextField(
                    id = "od_epi_success",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: the assault breaks and the outpost stands",
                    defaultFallback = "First light breaks over the ridge as the raiders scatter and the gate still stands."
                )
            ),
            OutcomeTier.FAIL to OutcomeBlock(
                tier = OutcomeTier.FAIL,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "garrison_faction", value = "standing", amount = -2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "raider_faction", value = "standing", amount = 1))
                ),
                gainingFactionSlots = listOf("raider_faction"),
                losingFactionSlots = listOf("garrison_faction"),
                epilogueField = TextField(
                    id = "od_epi_fail",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: the outer gate splinters and defenders fall back",
                    defaultFallback = "The gate timbers give way under the breach, forcing the defenders to abandon the wall."
                )
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "garrison_faction", value = "standing", amount = -1))
                ),
                losingFactionSlots = listOf("garrison_faction"),
                epilogueField = TextField(
                    id = "od_epi_timeout",
                    maxLength = 180,
                    kind = TextFieldKind.EPILOGUE,
                    roleHint = "Epilogue: outpost left undefended",
                    defaultFallback = "Without reinforcement at the wall, the outpost suffers heavy losses before morning."
                )
            )
        )
    )

    val ALL: List<EpisodeSkeleton>
        get() = listOf(
            MURDER_MYSTERY_SKELETON,
            CLEAR_SITE_SKELETON,
            EXTRACT_RESCUE_SKELETON,
            HEIST_INFILTRATION_SKELETON,
            OUTPOST_DEFENSE_SKELETON
        )

    fun byId(skeletonId: String): EpisodeSkeleton? {
        val clean = skeletonId.trim()
        if (clean.isBlank()) return null
        return ALL.firstOrNull { it.skeletonId.equals(clean, ignoreCase = true) }
    }
}
