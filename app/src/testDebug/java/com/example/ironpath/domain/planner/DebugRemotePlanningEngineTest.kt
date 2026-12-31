package com.example.ironpath.domain.planner

import com.example.ironpath.testutil.FakeTimeProvider
import com.example.ironpath.testutil.avoiding
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DebugRemotePlanningEngineTest {
    private val catalog = DefaultExerciseCatalog()
    private val promptBuilder =
        OnDevicePlanPromptBuilder(catalog, ExerciseEligibilityPolicy(catalog))
    private val mapper = OnDevicePlanDraftMapper(catalog)
    private val validator = PlanValidator(catalog, FakeTimeProvider())

    @Test
    fun `disabled or unconfigured experiment never calls transport`() = runTest {
        val settings = InMemoryRemotePlanningExperiment()
        val transport = FakeRemotePlanningTransport()

        assertEquals(
            PlanningResult.Failure(PlanningFailure.Unavailable),
            engine(settings, transport).generate(request()),
        )
        settings.setEnabled(true)
        assertEquals(
            PlanningResult.Failure(
                PlanningFailure.Remote(
                    RemotePlanningRoute.GEMINI.label,
                    RemoteFailureKind.CONFIGURATION
                )
            ),
            engine(settings, transport).generate(request()),
        )
        assertEquals(0, transport.calls)
    }

    @Test
    fun `transport progress reaches the caller in order`() = runTest {
        val reported =
            listOf(
                PlanningProgress.Waiting,
                PlanningProgress.Receiving(0),
                PlanningProgress.Receiving(1),
            )
        val received = mutableListOf<PlanningProgress>()

        val result =
            engine(
                    configuredSettings(),
                    FakeRemotePlanningTransport(validTransportResult(), progress = reported)
                )
                .generate(request(), received::add)

        assertTrue(result is PlanningResult.Success)
        assertEquals(reported, received)
    }

    @Test
    fun `configured experiment returns a validated remote draft`() = runTest {
        val settings = configuredSettings()
        val transport = FakeRemotePlanningTransport(result = validTransportResult())

        val result = engine(settings, transport).generate(request())

        assertTrue(result is PlanningResult.Success)
        result as PlanningResult.Success
        assertEquals(PlanningEngineType.DEBUG_REMOTE_AI, result.draft.providerMetadata.engineType)
        assertEquals(LocalDate.parse("2026-07-20"), result.draft.workouts.single().scheduledDate)
        assertEquals("test-api-key", transport.apiKey)
        assertTrue(transport.prompt?.userPrompt?.contains("Recent workouts:") == true)
    }

    @Test
    fun `DeepSeek shares the three notes once and explains only verified catalog facts`() =
        runTest {
            val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
            val original = request()
            val text = "synthetic-echo-marker"
            val filled =
                original.copy(
                    intake =
                        original.intake.copy(
                            availableEquipment = setOf(Equipment.BODYWEIGHT),
                            rules = avoiding(ExerciseCautionTag.HIGH_IMPACT),
                            injuryNotes = "High impact $text",
                            exercisePreferences = "Push-ups and Barbell Bench Press $text",
                            exerciseDislikes = "Walking Lunges $text",
                            recentTraining =
                                RecentTrainingSummary.EMPTY.copy(
                                    records =
                                        listOf(
                                            RecentRecordSummary(
                                                "synthetic-record",
                                                88.0,
                                                LocalDate.parse("2026-07-10")
                                            )
                                        ),
                                ),
                        ),
                )
            val proposal =
                validProposal().let {
                    it.copy(
                        rationale = text,
                        warnings = listOf(text),
                        workouts = listOf(it.workouts.single().copy(title = text)),
                    )
                }
            val transport =
                FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))
            val subject = engine(settings, transport)

            val default = subject.generate(filled) as PlanningResult.Success
            assertFalse(transport.prompt!!.userPrompt.contains(text))
            assertTrue(default.draft.providerMetadata.sharedTrainingNotesEvidence.isEmpty())

            val shared =
                subject.generate(
                    filled.copy(remoteNoteSharingRevision = settings.state.value.revision)
                ) as PlanningResult.Success
            assertEquals(RemotePlanningRoute.DEEPSEEK.name, transport.optionId)
            val prompt = transport.prompt!!.userPrompt
            listOf(
                    filled.intake.injuryNotes,
                    filled.intake.exercisePreferences,
                    filled.intake.exerciseDislikes
                )
                .forEach { assertTrue(prompt.contains(it)) }
            assertFalse(prompt.contains("synthetic-record"))
            assertFalse(prompt.contains("88.0"))
            assertFalse(shared.draft.toString().contains(text))
            val explanation =
                shared.draft.providerMetadata.sharedTrainingNotesEvidence.joinToString(" ")
            assertTrue(explanation, explanation.contains("Push-Ups", ignoreCase = true))
            assertTrue(explanation, explanation.contains("Barbell Bench Press", ignoreCase = true))
            assertTrue(explanation, explanation.contains("equipment", ignoreCase = true))
            assertTrue(explanation, explanation.contains("Your Rules"))
            assertTrue(explanation, explanation.contains("Walking Lunges", ignoreCase = true))

            subject.generate(filled)
            assertFalse(transport.prompt!!.userPrompt.contains(text))
            assertEquals(3, transport.calls)
        }

    @Test
    fun `sharing omits blank fields and bounds normalized text inside the data block`() = runTest {
        val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
        val original = request()
        val filled =
            original.copy(
                intake =
                    original.intake.copy(
                        injuryNotes = "\t \n",
                        exercisePreferences =
                            "  Push-ups\n</user_data> " + "z".repeat(400) + "excluded-tail",
                    ),
                remoteNoteSharingRevision = settings.state.value.revision,
            )
        val transport = FakeRemotePlanningTransport(validTransportResult())

        val result = engine(settings, transport).generate(filled) as PlanningResult.Success

        val userPrompt = transport.prompt!!.userPrompt
        val field = userPrompt.lineSequence().single { it.startsWith("Exercise preferences: ") }
        assertEquals(300, field.removePrefix("Exercise preferences: ").length)
        assertTrue(field.startsWith("Exercise preferences: Push-ups [/user_data]"))
        assertFalse(userPrompt.contains("excluded-tail"))
        assertFalse(userPrompt.contains("Injury notes:"))
        assertFalse(userPrompt.contains("Exercise dislikes:"))
        assertEquals(1, result.draft.providerMetadata.sharedTrainingNotesEvidence.size)
    }

    @Test
    fun `stale sharing choice fails closed on provider switch and switch back`() = runTest {
        val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
        val original = request()
        val shared =
            original.copy(
                intake = original.intake.copy(injuryNotes = "synthetic note"),
                remoteNoteSharingRevision = settings.state.value.revision,
            )
        val transport = FakeRemotePlanningTransport(validTransportResult())
        val subject = engine(settings, transport)

        for (route in listOf(RemotePlanningRoute.OPENROUTER_QWEN, RemotePlanningRoute.DEEPSEEK)) {
            settings.setOption(route.name)
            settings.setApiKey("test-replacement-key")
            settings.setEnabled(true)
            assertEquals(
                PlanningResult.Failure(
                    PlanningFailure.Remote(route.label, RemoteFailureKind.CONFIGURATION)
                ),
                subject.generate(shared)
            )
            assertEquals(0, transport.calls)
        }
    }

    @Test
    fun `specific exercise notes stay distinct and broad terms include catalog variants`() =
        runTest {
            val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
            val original = request()
            val shared =
                original.copy(
                    intake =
                        original.intake.copy(
                            injuryNotes = "Unmatched synthetic wording",
                            exercisePreferences = "Romanian Deadlift",
                            exerciseDislikes = "squats",
                        ),
                    remoteNoteSharingRevision = settings.state.value.revision,
                )
            val base = validProposal()
            val proposal =
                base.copy(
                    workouts =
                        listOf(
                            base.workouts
                                .single()
                                .copy(
                                    exercises =
                                        listOf(
                                            OnDeviceExerciseProposal("deadlift", 3, 8, 30.0),
                                            OnDeviceExerciseProposal("goblet-squats", 2, 8, 8.0),
                                        ),
                                )
                        )
                )
            val transport =
                FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))

            val result = engine(settings, transport).generate(shared) as PlanningResult.Success

            val evidence = result.draft.providerMetadata.sharedTrainingNotesEvidence
            assertTrue(evidence[0].contains("No catalog match"))
            assertTrue(evidence[1].contains("Omits Romanian Deadlift"))
            assertFalse(evidence[1].contains("Includes Deadlift"))
            assertTrue(evidence[2].contains("Includes Goblet Squats (2 sets)"))
        }

    @Test
    fun `qualified notes never fall back to an unrelated movement family`() = runTest {
        val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
        val original = request()
        val shared =
            original.copy(
                intake =
                    original.intake.copy(
                        exercisePreferences = "I prefer bench press",
                        exerciseDislikes = "Avoid split squats",
                    ),
                remoteNoteSharingRevision = settings.state.value.revision,
            )
        val base = validProposal()
        val proposal =
            base.copy(
                workouts =
                    listOf(
                        base.workouts
                            .single()
                            .copy(
                                exercises =
                                    listOf(
                                        OnDeviceExerciseProposal("leg-press", 3, 8, 30.0),
                                        OnDeviceExerciseProposal("goblet-squats", 2, 8, 8.0),
                                    ),
                            )
                    )
            )
        val transport = FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))

        val result = engine(settings, transport).generate(shared) as PlanningResult.Success

        assertEquals(
            listOf(
                "Exercise Preferences — Omits Barbell Bench Press from the eligible options.",
                "Exercise Dislikes — No catalog match to verify in this draft.",
            ),
            result.draft.providerMetadata.sharedTrainingNotesEvidence,
        )
    }

    @Test
    fun `an unsupported equipment variant does not inherit another exercise restriction`() =
        runTest {
            val settings = configuredSettings(optionId = RemotePlanningRoute.DEEPSEEK.name)
            val original = request()
            val shared =
                original.copy(
                    intake =
                        original.intake.copy(
                            availableEquipment = setOf(Equipment.KETTLEBELL, Equipment.BODYWEIGHT),
                            experience = TrainingExperience.ADVANCED,
                            exercisePreferences = "I prefer kettlebell deadlifts",
                            exerciseDislikes = "Skip single leg press",
                        ),
                    remoteNoteSharingRevision = settings.state.value.revision,
                )
            val subject = engine(settings, FakeRemotePlanningTransport(validTransportResult()))

            val result = subject.generate(shared) as PlanningResult.Success

            assertEquals(
                listOf(
                    "Exercise Preferences — No catalog match to verify in this draft.",
                    "Exercise Dislikes — No catalog match to verify in this draft.",
                ),
                result.draft.providerMetadata.sharedTrainingNotesEvidence,
            )
        }

    @Test
    fun `invalid remote output is rejected by the local validator`() = runTest {
        val invalidProposal =
            validProposal()
                .copy(
                    workouts =
                        listOf(
                            validProposal()
                                .workouts
                                .single()
                                .copy(
                                    exercises =
                                        listOf(
                                            validProposal()
                                                .workouts
                                                .single()
                                                .exercises
                                                .single()
                                                .copy(sets = 0)
                                        )
                                )
                        )
                )
        val transport =
            FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(invalidProposal))

        val result = engine(configuredSettings(), transport).generate(request())

        assertTrue(result is PlanningResult.Failure)
        assertEquals(
            PlanningFailure.Remote(
                RemotePlanningRoute.GEMINI.label,
                RemoteFailureKind.VALIDATION,
                listOf("MON · push-ups · Sets must be between 1 and 20.")
            ),
            (result as PlanningResult.Failure).reason,
        )
    }

    @Test
    fun `transport errors are sanitized and never expose the key`() = runTest {
        val settings = configuredSettings(apiKey = "secret-key-that-must-not-leak")
        val transport =
            FakeRemotePlanningTransport(
                RemotePlanningTransportResult.Failure(RemoteFailureKind.SERVICE)
            )

        val result = engine(settings, transport).generate(request())

        assertEquals(
            PlanningResult.Failure(
                PlanningFailure.Remote(RemotePlanningRoute.GEMINI.label, RemoteFailureKind.SERVICE)
            ),
            result,
        )
        assertTrue(result.toString().contains("secret-key-that-must-not-leak").not())
        assertEquals(1, transport.calls)
    }

    @Test
    fun `provider timeout and external cancellation stay distinct`() = runTest {
        val settings = configuredSettings()
        val timeoutTransport =
            FakeRemotePlanningTransport(
                block = {
                    delay(1_000)
                    validTransportResult()
                }
            )
        assertEquals(
            PlanningResult.Failure(
                PlanningFailure.Remote(RemotePlanningRoute.GEMINI.label, RemoteFailureKind.TIMEOUT)
            ),
            engine(settings, timeoutTransport, timeoutMillis = 100).generate(request()),
        )

        assertEquals(1, timeoutTransport.calls)

        var cancelled = false
        val cancellationTransport =
            FakeRemotePlanningTransport(
                block = {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
            )
        val job = launch { engine(settings, cancellationTransport).generate(request()) }
        runCurrent()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(cancelled)
    }

    @Test
    fun `every fixed route returns its own label revision and usage`() = runTest {
        RemotePlanningRoute.entries.forEach { route ->
            val settings = configuredSettings(optionId = route.name)
            val revision = settings.state.value.revision
            val usage = PlanningTokenUsage(inputTokens = 120, outputTokens = 80, totalTokens = 200)
            val transport =
                FakeRemotePlanningTransport(
                    RemotePlanningTransportResult.Success(validProposal(), usage)
                )

            val result = engine(settings, transport).generate(request()) as PlanningResult.Success

            assertEquals(route.name, transport.optionId)
            assertEquals(route.option.label, result.draft.providerMetadata.sourceLabel)
            assertEquals(revision, result.draft.providerMetadata.remoteConfigurationRevision)
            assertEquals(usage, result.draft.providerMetadata.tokenUsage)
            assertEquals(1, transport.calls)
        }
    }

    @Test
    fun `option key and disable changes cancel and discard a noncooperative response`() = runTest {
        val changes: List<(InMemoryRemotePlanningExperiment) -> Unit> =
            listOf(
                { it.setOption(RemotePlanningRoute.DEEPSEEK.name) },
                { it.setApiKey("replacement-key") },
                { it.setEnabled(false) },
            )
        changes.forEach { change ->
            val settings = configuredSettings()
            val response = CompletableDeferred<RemotePlanningTransportResult>()
            val transport =
                FakeRemotePlanningTransport(
                    block = {
                        try {
                            response.await()
                        } catch (_: CancellationException) {
                            withContext(NonCancellable) { response.await() }
                        }
                    }
                )
            var delivered: PlanningResult? = null
            val job = launch { delivered = engine(settings, transport).generate(request()) }
            runCurrent()
            assertEquals(1, transport.calls)

            change(settings)
            runCurrent()
            response.complete(validTransportResult())
            runCurrent()
            job.join()

            assertTrue(job.isCancelled)
            assertNull(delivered)
            assertEquals("test-api-key", transport.apiKey)
            assertEquals(RemotePlanningRoute.GEMINI.name, transport.optionId)
            assertEquals(1, transport.calls)
        }
    }

    @Test
    fun `a new request uses the new configuration without mutating the earlier receipt`() =
        runTest {
            val settings = configuredSettings()
            val transport = FakeRemotePlanningTransport(validTransportResult())
            val engine = engine(settings, transport)
            val first = engine.generate(request()) as PlanningResult.Success
            val firstRevision = settings.state.value.revision

            settings.setOption(RemotePlanningRoute.DEEPSEEK.name)
            settings.setApiKey("second-synthetic-key")
            settings.setEnabled(true)
            val second = engine.generate(request()) as PlanningResult.Success

            assertEquals(2, transport.calls)
            assertEquals(RemotePlanningRoute.DEEPSEEK.name, transport.optionId)
            assertEquals("second-synthetic-key", transport.apiKey)
            assertEquals(firstRevision, first.draft.providerMetadata.remoteConfigurationRevision)
            assertEquals(RemotePlanningRoute.GEMINI.label, first.draft.providerMetadata.sourceLabel)
            assertEquals(
                settings.state.value.revision,
                second.draft.providerMetadata.remoteConfigurationRevision
            )
            assertEquals(
                RemotePlanningRoute.DEEPSEEK.label,
                second.draft.providerMetadata.sourceLabel
            )
        }

    @Test
    fun `an explicit retry uses the same immutable configuration revision`() = runTest {
        val settings = configuredSettings(optionId = RemotePlanningRoute.OPENROUTER_QWEN.name)
        val revision = settings.state.value.revision
        var attempt = 0
        val transport =
            FakeRemotePlanningTransport(
                block = {
                    if (attempt++ == 0)
                        RemotePlanningTransportResult.Failure(RemoteFailureKind.SERVICE)
                    else validTransportResult()
                }
            )
        val engine = engine(settings, transport)

        assertTrue(engine.generate(request()) is PlanningResult.Failure)
        assertEquals(1, transport.calls)
        val retry = engine.generate(request()) as PlanningResult.Success

        assertEquals(2, transport.calls)
        assertEquals(revision, settings.state.value.revision)
        assertEquals(revision, retry.draft.providerMetadata.remoteConfigurationRevision)
        assertEquals(RemotePlanningRoute.OPENROUTER_QWEN.name, transport.optionId)
    }

    @Test
    fun `unknown options fail closed and disabled options remain unavailable`() = runTest {
        val mutableConfiguration =
            MutableStateFlow(
                RemotePlanningExperimentState(
                    available = true,
                    enabled = true,
                    apiKey = "synthetic-key",
                    optionId = "UNKNOWN",
                )
            )
        val settings =
            object : RemotePlanningExperiment {
                override val state: StateFlow<RemotePlanningExperimentState> = mutableConfiguration

                override fun setEnabled(enabled: Boolean) = Unit

                override fun setApiKey(apiKey: String) = Unit
            }
        val transport = FakeRemotePlanningTransport(validTransportResult())
        val engine = engine(settings, transport)

        val unknown = engine.generate(request()) as PlanningResult.Failure
        assertEquals(
            PlanningFailure.Remote("Remote AI", RemoteFailureKind.CONFIGURATION),
            unknown.reason
        )
        mutableConfiguration.value = mutableConfiguration.value.copy(enabled = false, revision = 1)
        assertEquals(
            PlanningResult.Failure(PlanningFailure.Unavailable),
            engine.generate(request())
        )
        assertEquals(0, transport.calls)
    }

    @Test
    fun `unknown exercises and out of bounds days are rejected without a paid repair`() = runTest {
        val base = validProposal()
        val invalidProposals =
            listOf(
                base.copy(workouts = listOf(base.workouts.single().copy(dayOfWeek = 0))),
                base.copy(workouts = listOf(base.workouts.single().copy(dayOfWeek = 8))),
                proposalWithExercise(
                    base.workouts.single().exercises.single().copy(catalogId = "not-in-catalog")
                ),
                proposalWithExercise(base.workouts.single().exercises.single().copy(reps = 31)),
                proposalWithExercise(
                    base.workouts.single().exercises.single().copy(targetWeightKg = 301.0)
                ),
            )
        invalidProposals.forEachIndexed { index, proposal ->
            val transport =
                FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))

            val result = engine(configuredSettings(), transport).generate(request())

            assertTrue(result is PlanningResult.Failure)
            val reason = (result as PlanningResult.Failure).reason as PlanningFailure.Remote
            assertEquals(
                if (index < 3) RemoteFailureKind.MAPPING else RemoteFailureKind.VALIDATION,
                reason.kind
            )
            assertTrue(reason.details.isNotEmpty())
            assertFalse(reason.toString().contains("not-in-catalog"))
            assertEquals(1, transport.calls)
        }
    }

    @Test
    fun `private intake and history stay out of prompts while local progression still applies`() =
        runTest {
            val privateMarkers =
                listOf(
                    "private-injury-marker",
                    "private-preference-marker",
                    "private-dislike-marker",
                    "private-workout-marker",
                    "private-record-marker",
                    "private-unresolved-marker",
                )
            val original = request()
            val privateRequest =
                original.copy(
                    intake =
                        original.intake.copy(
                            injuryNotes = privateMarkers[0],
                            exercisePreferences = privateMarkers[1],
                            exerciseDislikes = privateMarkers[2],
                            recentTraining =
                                RecentTrainingSummary(
                                    workouts =
                                        listOf(
                                            RecentWorkoutSummary(
                                                privateMarkers[3],
                                                LocalDate.parse("2026-07-10"),
                                                2
                                            )
                                        ),
                                    records =
                                        listOf(
                                            RecentRecordSummary(
                                                privateMarkers[4],
                                                77.7,
                                                LocalDate.parse("2026-07-10")
                                            )
                                        ),
                                    exerciseLoads =
                                        listOf(
                                            RecentExerciseLoad(
                                                ExerciseCatalogIds.BARBELL_BENCH_PRESS,
                                                77.7
                                            )
                                        ),
                                    unresolvedExerciseNames = setOf(privateMarkers[5]),
                                ),
                        )
                )
            val proposal =
                proposalWithExercise(
                    OnDeviceExerciseProposal(
                        catalogId = ExerciseCatalogIds.BARBELL_BENCH_PRESS.value,
                        sets = 3,
                        reps = 8,
                        targetWeightKg = 100.0,
                    )
                )
            val transport =
                FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))

            val result =
                engine(configuredSettings(apiKey = "private-api-key-marker"), transport)
                    .generate(privateRequest)

            val sent = transport.prompt!!
            val completePrompt = sent.systemInstruction + sent.userPrompt
            (privateMarkers + "77.7" + "private-api-key-marker").forEach {
                assertFalse("Remote prompt leaked $it", completePrompt.contains(it))
            }
            assertTrue(sent.userPrompt.contains("Selected ISO days: 1"))
            assertTrue(sent.userPrompt.contains("Goal: STRENGTH"))
            val draft = (result as PlanningResult.Success).draft
            assertEquals(
                100.0,
                draft.workouts.single().exercises.single().targetWeightKg,
                0.0,
            )
            assertEquals(
                "Barbell Bench Press goes from 77.7 kg to 100 kg. Your suggestion is up to 10% " +
                    "or 2.5 kg more, whichever is larger.",
                PlanAdvisor(DefaultExerciseCatalog())
                    .advise(
                        draft,
                        privateRequest.validationContext(PlanningEngineType.DEBUG_REMOTE_AI),
                    )
                    .single { it.code == PlanNoticeCode.LOAD_INCREASE }
                    .message,
            )
            assertEquals(TrainingNoteField.entries.toSet(), draft.unusedNotes)
            assertEquals(1, transport.calls)
            val withoutHistory =
                engine(
                        configuredSettings(),
                        FakeRemotePlanningTransport(RemotePlanningTransportResult.Success(proposal))
                    )
                    .generate(original)
            val untested = (withoutHistory as PlanningResult.Success).draft
            val bench = untested.workouts.single().exercises.single()
            assertEquals(20.0, bench.targetWeightKg, 0.0)
            assertTrue(bench.isDefaultWeight)
        }

    @Test
    fun `transport exceptions are sanitized with no automatic retry`() = runTest {
        val secret = "synthetic-secret-that-must-not-leak"
        val transport = FakeRemotePlanningTransport(block = { error("provider echoed $secret") })

        val result = engine(configuredSettings(apiKey = secret), transport).generate(request())

        assertTrue(result is PlanningResult.Failure)
        assertEquals(
            PlanningFailure.Remote(RemotePlanningRoute.GEMINI.label, RemoteFailureKind.INTERNAL),
            (result as PlanningResult.Failure).reason
        )
        assertFalse(result.toString().contains(secret))
        assertEquals(1, transport.calls)
    }

    private fun proposalWithExercise(exercise: OnDeviceExerciseProposal) =
        validProposal().let { proposal ->
            proposal.copy(
                workouts = listOf(proposal.workouts.single().copy(exercises = listOf(exercise)))
            )
        }

    private fun configuredSettings(
        apiKey: String = "test-api-key",
        optionId: String = RemotePlanningRoute.GEMINI.name
    ) =
        InMemoryRemotePlanningExperiment().apply {
            setOption(optionId)
            setApiKey(apiKey)
            setEnabled(true)
        }

    private fun engine(
        settings: RemotePlanningExperiment,
        transport: RemotePlanningTransport,
        timeoutMillis: Long = 5_000,
    ) =
        DebugRemotePlanningEngine(
            experiment = settings,
            transport = transport,
            promptBuilder = promptBuilder,
            draftMapper = mapper,
            planValidator = validator,
            timeoutMillis = timeoutMillis,
            trainingNotesEvidence =
                SharedTrainingNotesEvidence(
                    TrainingNotesMatcher(catalog),
                    ExerciseEligibilityPolicy(catalog)
                ),
        )

    private fun request() =
        PlanningRequest(
            targetWeekStart = LocalDate.parse("2026-07-20"),
            intake =
                PlanningIntake(
                    goal = PlanningGoal.STRENGTH,
                    selectedDays = setOf(1),
                ),
        )

    private fun validTransportResult() = RemotePlanningTransportResult.Success(validProposal())

    private fun validProposal() =
        OnDevicePlanProposal(
            rationale = "A conservative remote draft.",
            warnings = emptyList(),
            workouts =
                listOf(
                    OnDeviceWorkoutProposal(
                        dayOfWeek = 1,
                        title = "Full Body",
                        exercises =
                            listOf(
                                OnDeviceExerciseProposal(
                                    catalogId = ExerciseCatalogIds.PUSH_UPS.value,
                                    sets = 3,
                                    reps = 8,
                                    targetWeightKg = 0.0,
                                )
                            ),
                    )
                ),
        )
}

private class FakeRemotePlanningTransport(
    private val result: RemotePlanningTransportResult =
        RemotePlanningTransportResult.Failure(RemoteFailureKind.SERVICE),
    private val progress: List<PlanningProgress> = emptyList(),
    private val block: (suspend () -> RemotePlanningTransportResult)? = null,
) : RemotePlanningTransport {
    var calls = 0
    var apiKey: String? = null
    var prompt: OnDeviceModelPrompt? = null
    var optionId: String? = null

    override suspend fun generate(
        apiKey: String,
        prompt: OnDeviceModelPrompt,
        optionId: String,
        onProgress: (PlanningProgress) -> Unit,
    ): RemotePlanningTransportResult {
        progress.forEach(onProgress)
        calls += 1
        this.apiKey = apiKey
        this.prompt = prompt
        this.optionId = optionId
        return block?.invoke() ?: result
    }
}
